package atrium.core.realtime

import atrium.core.js.BrowserWebSocket
import atrium.core.js.browser
import atrium.core.js.clearInterval
import atrium.core.js.clearTimeout
import atrium.core.js.setInterval
import atrium.core.js.setTimeout
import atrium.core.server.RunEvent
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.state.Store
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.min
import kotlin.random.Random

/** The connection, as the status bar shows it (realtime.md §9: "Connecting…", "Offline" after 3 failures). */
enum class RealtimeStatus {
    /** Not started (signed out). */
    Idle,
    Connecting,
    Connected,

    /** Three attempts failed in a row; still retrying with backoff. */
    Offline,
}

data class RealtimeState(
    val status: RealtimeStatus = RealtimeStatus.Idle,
    val connectionId: String? = null,
    /** Failed attempts since the last successful connection. */
    val failures: Int = 0,
    /** Topics the server confirmed (`ready` subscriptions plus `subscribed`). */
    val topics: Set<String> = emptySet(),
    /** Successful connections so far (1 after the first; more after reconnects). */
    val connections: Int = 0,
)

/** One `event` frame: [data] is the payload; decode it with [decode] or an [EventType]. */
data class RealtimeEvent(
    val topic: String,
    val event: String,
    val data: JsonObject,
    val ts: String?,
    val seq: Int,
) {
    fun <T> decode(serializer: KSerializer<T>): T = ServerJson.decodeFromJsonElement(serializer, data)

    fun <T> decode(type: EventType<T>): T = decode(type.serializer)
}

/** Why the server ended a subscription (`unsubscribed.reason`) or refused one (`error.code`). */
data class TopicEnded(
    val topic: String,
    /** `requested`, `access_revoked`, `deleted`, `feature_disabled`, or an error code (`not_found`, `forbidden`, ...). */
    val reason: String,
)

/**
 * The one realtime connection (spec/realtime.md): a browser WebSocket to `/api/v1/realtime` with the `atrium.v1`
 * subprotocol, authenticated by the session cookie.
 *
 * - The shell calls [connect] after sign-in and [disconnect] on sign-out; features never do.
 * - `user:<me>`, `instance` (and `admin` for admins) are subscribed by the server; [on] listens on them.
 * - [subscribe] adds a topic (`chat:<id>`, `note:<id>`, `channel:<id>`, ...), reference-counted: the last handler
 *   removed unsubscribes. Subscriptions survive reconnects (they are sent again).
 * - [onReconnect] runs after every reconnect: refetch what the view shows (events are not replayed, §7).
 * - Heartbeat: `ping` every `heartbeatSeconds`; no answer within the next interval closes and reconnects.
 * - Reconnect: backoff from 1 s doubling to 30 s with ±30 % jitter, reset after 60 s connected (§9). Close code 4401
 *   (session ended) stops and tells the session store ([onSessionEnded]); 4403 stops.
 */
object Realtime : Store<RealtimeState>(RealtimeState()) {
    /** Called when the server closed the socket because the session ended (4401). The session store sets it. */
    var onSessionEnded: () -> Unit = {}

    /** Overridable for tests: opens the socket. */
    internal var openSocket: () -> BrowserWebSocket = { Server.platform.openRealtime() }

    private var socket: BrowserWebSocket? = null
    private var wanted = false
    private var heartbeatSeconds = 25
    private var heartbeatTimer: Int? = null
    private var reconnectTimer: Int? = null
    private var stableTimer: Int? = null
    private var awaitingPong = false
    private var attempt = 0
    private var refCounter = 0

    private val topicHandlers = mutableMapOf<String, MutableList<(RealtimeEvent) -> Unit>>()
    private val eventHandlers = mutableMapOf<String, MutableList<(RealtimeEvent) -> Unit>>()
    private val anyHandlers = mutableListOf<(RealtimeEvent) -> Unit>()
    private val reconnectHandlers = mutableListOf<() -> Unit>()
    private val endedHandlers = mutableListOf<(TopicEnded) -> Unit>()
    private val autoTopics = mutableSetOf<String>()

    /** Topics the server ended or refused while handlers were still registered: no `unsubscribe` is sent for them. */
    private val endedTopics = mutableSetOf<String>()

    /** Open the connection (idempotent). */
    fun connect() {
        if (wanted) return
        wanted = true
        attempt = 0
        set(RealtimeState(status = RealtimeStatus.Connecting))
        open()
    }

    /** Close it and forget the server's state (signed out). Handlers stay registered. */
    fun disconnect() {
        wanted = false
        clearTimers()
        socket?.let { drop(it, 1000, "signed out") }
        autoTopics.clear()
        endedTopics.clear()
        set(RealtimeState())
    }

    /** Listen to every event named [type] on any topic (the automatic ones included). Returns the unsubscribe function. */
    fun <T> on(
        type: EventType<T>,
        handler: (T, RealtimeEvent) -> Unit,
    ): () -> Unit =
        on(type.name) { e ->
            val data =
                try {
                    e.decode(type)
                } catch (x: Throwable) {
                    console.error("atrium.core.realtime: unreadable ${e.event} on ${e.topic}: ${x.message}")
                    return@on
                }
            handler(data, e)
        }

    /** Listen to every event named [event] (untyped). Returns the unsubscribe function. */
    fun on(
        event: String,
        handler: (RealtimeEvent) -> Unit,
    ): () -> Unit {
        val list = eventHandlers.getOrPut(event) { mutableListOf() }
        list += handler
        return { list -= handler }
    }

    /** Every event frame (diagnostics). */
    fun onAny(handler: (RealtimeEvent) -> Unit): () -> Unit {
        anyHandlers += handler
        return { anyHandlers -= handler }
    }

    /**
     * Subscribe to [topic] and receive its events. The subscription is sent when the first handler is added (and
     * again after reconnects) and ended when the last one is removed. Returns the unsubscribe function.
     */
    fun subscribe(
        topic: String,
        handler: (RealtimeEvent) -> Unit,
    ): () -> Unit {
        val list = topicHandlers.getOrPut(topic) { mutableListOf() }
        val first = list.isEmpty()
        list += handler
        if (first) endedTopics -= topic
        if (first && topic !in autoTopics) send(frame("subscribe", topic))
        return {
            list -= handler
            if (list.isEmpty()) {
                topicHandlers.remove(topic)
                if (!endedTopics.remove(topic) && topic !in autoTopics) {
                    send(frame("unsubscribe", topic))
                    update { it.copy(topics = it.topics - topic) }
                }
            }
        }
    }

    /** Run events of a chat's runs, relayed on `chat:<chatId>` (same `seq` as the SSE stream). */
    fun runEvents(
        chatId: String,
        handler: (RunEvent) -> Unit,
    ): () -> Unit =
        subscribe("chat:$chatId") { e ->
            if (e.data["runId"] == null || e.data["seq"] == null) return@subscribe
            val event =
                try {
                    ServerJson.decodeFromJsonElement(RunEvent.serializer(), e.data)
                } catch (x: Throwable) {
                    console.error("atrium.core.realtime: unreadable run event ${e.event}: ${x.message}")
                    return@subscribe
                }
            handler(event)
        }

    /** Called after each reconnect (not the first connection): refetch what you show. */
    fun onReconnect(handler: () -> Unit): () -> Unit {
        reconnectHandlers += handler
        return { reconnectHandlers -= handler }
    }

    /** Called when the server ends or refuses a subscription. */
    fun onTopicEnded(handler: (TopicEnded) -> Unit): () -> Unit {
        endedHandlers += handler
        return { endedHandlers -= handler }
    }

    /** Publish a client event the topic allows (realtime.md §5: `channel.typing`, `yjs.sync`, `yjs.awareness`). */
    fun publish(
        topic: String,
        event: String,
        data: JsonObject,
        ref: String? = null,
    ) {
        send(
            buildJsonObject {
                put("type", "publish")
                put("topic", topic)
                put("event", event)
                put("data", data)
                if (ref != null) put("ref", ref)
            },
        )
    }

    /** True while the socket is open and the server sent `ready`. */
    val connected: Boolean get() = value.status == RealtimeStatus.Connected

    // ------------------------------------------------------------------------------------------------- internals

    private fun frame(
        type: String,
        topic: String,
    ): JsonObject =
        buildJsonObject {
            put("type", type)
            put("topic", topic)
            put("ref", "r${++refCounter}")
        }

    private fun send(frame: JsonElement): Boolean {
        val s = socket ?: return false
        if (s.readyState != 1 || !connected) return false
        return try {
            s.send(frame.toString())
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun open() {
        if (!wanted) return
        val s =
            try {
                openSocket()
            } catch (e: Throwable) {
                console.error("atrium.core.realtime: cannot open the socket: ${e.message}")
                scheduleReconnect()
                return
            }
        socket = s
        s.onmessage = { m -> if (socket === s) onFrame(m.data.unsafeCast<String>()) }
        s.onclose = { e -> if (socket === s) onClosed(e.code.unsafeCast<Int>()) }
        s.onerror = { _ -> }
    }

    internal fun onFrame(text: String) {
        val f =
            try {
                ServerJson.parseToJsonElement(text) as? JsonObject
            } catch (_: Throwable) {
                null
            } ?: return
        when (f.string("type")) {
            "ready" -> {
                onReady(f)
            }

            "event" -> {
                dispatch(f)
            }

            "subscribed" -> {
                f.string("topic")?.let { t -> update { it.copy(topics = it.topics + t) } }
            }

            "unsubscribed" -> {
                topicEnded(f.string("topic"), f.string("reason") ?: "requested")
            }

            "error" -> {
                if (f.string("topic") != null &&
                    f.string("code") != "publish_not_allowed"
                ) {
                    topicEnded(f.string("topic"), f.string("code") ?: "error")
                }
            }

            "pong" -> {
                awaitingPong = false
            }

            else -> {}
        }
    }

    private fun onReady(f: JsonObject) {
        val reconnect = value.connections > 0
        heartbeatSeconds = (f["heartbeatSeconds"] as? JsonPrimitive)?.intOrNull ?: 25
        val subs =
            (f["subscriptions"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .orEmpty()
        autoTopics.clear()
        autoTopics += subs
        set(
            RealtimeState(
                status = RealtimeStatus.Connected,
                connectionId = f.string("connectionId"),
                failures = 0,
                topics = subs.toSet(),
                connections = value.connections + 1,
            ),
        )
        for (topic in topicHandlers.keys) if (topic !in autoTopics && topic !in endedTopics) send(frame("subscribe", topic))
        startHeartbeat()
        // Reset the backoff only after a stable minute (§9).
        stableTimer?.let { clearTimeout(it) }
        stableTimer = setTimeout({ attempt = 0 }, 60_000)
        if (reconnect) for (h in reconnectHandlers.toList()) runCatching { h() }.onFailure { console.error(it) }
    }

    private fun dispatch(f: JsonObject) {
        val e =
            RealtimeEvent(
                topic = f.string("topic") ?: "",
                event = f.string("event") ?: "",
                data = f["data"] as? JsonObject ?: JsonObject(emptyMap()),
                ts = f.string("ts"),
                seq = (f["seq"] as? JsonPrimitive)?.intOrNull ?: 0,
            )
        for (h in anyHandlers.toList()) h(e)
        topicHandlers[e.topic]?.toList()?.forEach { h -> h(e) }
        eventHandlers[e.event]?.toList()?.forEach { h -> h(e) }
    }

    private fun topicEnded(
        topic: String?,
        reason: String,
    ) {
        if (topic == null) return
        if (reason != "requested" && topic in topicHandlers) endedTopics += topic
        update { it.copy(topics = it.topics - topic) }
        if (reason != "requested") for (h in endedHandlers.toList()) h(TopicEnded(topic, reason))
    }

    private fun onClosed(code: Int) {
        socket = null
        clearTimers()
        when (code) {
            4401 -> {
                wanted = false
                set(RealtimeState())
                onSessionEnded()
            }

            4403, 1009, 4400 -> {
                wanted = false
                set(value.copy(status = RealtimeStatus.Offline))
                console.error("atrium.core.realtime: the server closed the socket with $code; not reconnecting")
            }

            else -> {
                scheduleReconnect()
            }
        }
    }

    private fun scheduleReconnect() {
        if (!wanted) return
        attempt++
        val failures = value.failures + 1
        set(
            value.copy(
                status =
                    if (failures >=
                        3
                    ) {
                        RealtimeStatus.Offline
                    } else {
                        RealtimeStatus.Connecting
                    },
                failures = failures,
                connectionId = null,
                topics = emptySet(),
            ),
        )
        reconnectTimer = setTimeout({ open() }, backoffMs(attempt, Random.nextDouble()).toInt())
    }

    private fun startHeartbeat() {
        heartbeatTimer?.let { clearInterval(it) }
        awaitingPong = false
        heartbeatTimer =
            setInterval({
                val s = socket
                if (s != null && connected) {
                    if (awaitingPong) {
                        // No pong for a whole interval: the connection is dead; drop it and reconnect.
                        drop(s, 4000, "heartbeat timeout")
                        onClosed(1006)
                    } else {
                        awaitingPong = true
                        send(buildJsonObject { put("type", "ping") })
                    }
                }
            }, heartbeatSeconds * 1000)
    }

    /**
     * Close [s] without its handlers firing. A socket still connecting is closed as soon as it opens: closing it
     * earlier makes the browser report "closed before the connection is established" as an error.
     */
    private fun drop(
        s: BrowserWebSocket,
        code: Int,
        reason: String,
    ) {
        s.onclose = null
        s.onmessage = null
        s.onerror = null
        if (socket === s) socket = null
        if (s.readyState == 0) {
            s.onopen = { closeQuietly(s, code, reason) }
            s.onerror = {}
            return
        }
        s.onopen = null
        closeQuietly(s, code, reason)
    }

    private fun closeQuietly(
        s: BrowserWebSocket,
        code: Int,
        reason: String,
    ) {
        try {
            s.close(code, reason)
        } catch (_: Throwable) {
            // already closed
        }
    }

    private fun clearTimers() {
        heartbeatTimer?.let { clearInterval(it) }
        reconnectTimer?.let { clearTimeout(it) }
        stableTimer?.let { clearTimeout(it) }
        heartbeatTimer = null
        reconnectTimer = null
        stableTimer = null
    }

    /** Delay before reconnect [attempt] (1-based): 1 s doubling to 30 s, ±30 % jitter ([jitter] in 0..1). */
    fun backoffMs(
        attempt: Int,
        jitter: Double,
    ): Double {
        val base = min(30_000.0, 1_000.0 * (1 shl (attempt - 1).coerceIn(0, 5)))
        return base * (0.7 + 0.6 * jitter)
    }

    init {
        // The back/forward cache freezes pages with open sockets; close cleanly and reopen on the way back.
        browser.addEventListener("pagehide", { e: dynamic ->
            if (e.persisted == true) {
                clearTimers()
                socket?.let { drop(it, 1000, "page hidden") }
            }
        })
        browser.addEventListener("pageshow", { e: dynamic -> if (e.persisted == true && wanted && socket == null) open() })
    }
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

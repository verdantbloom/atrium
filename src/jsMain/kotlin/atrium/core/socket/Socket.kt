package atrium.core.socket

import atrium.core.api.ApiJson
import atrium.core.api.dynamicToJson
import atrium.core.api.toDynamic
import atrium.core.auth.Session
import atrium.core.js.IoSocket
import atrium.core.js.browser
import atrium.core.js.clearInterval
import atrium.core.js.io
import atrium.core.js.setInterval
import atrium.core.state.Store
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.js.json

enum class SocketStatus { Offline, Connecting, Connected }

/**
 * The server→client `events` envelope (contract/socket.md §4.1): `{chat_id, message_id, data: {type, data}}`.
 * Some emits have no chat or message id (`chat:list`, `calendar:alert`).
 */
@Serializable
data class ServerEvent(
    @SerialName("chat_id") val chatId: String? = null,
    @SerialName("message_id") val messageId: String? = null,
    val internal: Boolean? = null,
    val data: EventData = EventData(),
)

@Serializable
data class EventData(
    val type: String = "",
    val data: JsonElement? = null,
)

/**
 * The one socket.io connection (`/ws/socket.io`, EIO 4, auth `{token}`), shared by every feature.
 *
 * - [connect] after sign-in, [disconnect] on sign-out (the app shell does both).
 * - `user-join` is sent on every (re)connect; a heartbeat every 30 s.
 * - Subscribe with [onEvent] (chat `events`), or [on] for other event names (`events:channel`, `ydoc:*`, ...).
 * - RPC events (`execute:*`, `confirmation`, `input`) carry an ack: reply with [ServerEventCall.reply].
 */
object Socket : Store<SocketStatus>(SocketStatus.Offline) {
    private var socket: IoSocket? = null
    private var heartbeat: Int? = null
    private val eventHandlers = mutableListOf<(ServerEventCall) -> Unit>()
    private val rawHandlers = mutableMapOf<String, MutableList<(JsonElement) -> Unit>>()
    private var token: String? = null

    init {
        // The back/forward cache freezes a page with its connection open (the browser then cuts it and logs an
        // error). Close it cleanly when the page goes in, and reopen it on the way back if the session is the same
        // one (otherwise the session store starts the page over).
        browser.addEventListener("pagehide", { e: dynamic -> if (e.persisted == true) socket?.disconnect() })
        browser.addEventListener("pageshow", { e: dynamic ->
            val s = socket
            if (e.persisted == true && s != null && !s.connected && token != null && Session.token == token) s.connect()
        })
    }

    /** The socket.io session id (`session_id` of chat completions), or null while disconnected. */
    val id: String? get() = socket?.id?.takeIf { socket?.connected == true }

    fun connect(
        token: String,
        websocket: Boolean = true,
        heartbeatSeconds: Int = 30,
    ) {
        disconnect()
        this.token = token
        set(SocketStatus.Connecting)
        val opts =
            json(
                "path" to "/ws/socket.io",
                "transports" to if (websocket) arrayOf("websocket") else arrayOf("polling", "websocket"),
                "reconnection" to true,
                "reconnectionDelay" to 1000,
                "reconnectionDelayMax" to 5000,
                "randomizationFactor" to 0.5,
                "auth" to json("token" to token),
            )
        val s = io(js("window.location.origin").unsafeCast<String>(), opts)
        socket = s
        s.on("connect") {
            set(SocketStatus.Connected)
            s.emit("user-join", json("auth" to json("token" to token)))
        }
        s.on("disconnect") { reason: String ->
            set(SocketStatus.Connecting)
            // A server-side disconnect (sign-out elsewhere, role change) does not auto-reconnect.
            if (reason == "io server disconnect" && socket === s) s.connect()
        }
        s.on("connect_error") { _: dynamic -> set(SocketStatus.Connecting) }
        s.on("events") { payload: dynamic, ack: dynamic -> dispatchEvent(payload, ack) }
        for (name in rawHandlers.keys) attachRaw(s, name)
        heartbeat = setInterval({ if (s.connected) s.emit("heartbeat", json()) }, heartbeatSeconds * 1000)
    }

    fun disconnect() {
        heartbeat?.let { clearInterval(it) }
        heartbeat = null
        socket?.disconnect()
        socket = null
        token = null
        set(SocketStatus.Offline)
    }

    /** Subscribe to chat `events`. Returns the unsubscribe function. */
    fun onEvent(handler: (ServerEventCall) -> Unit): () -> Unit {
        eventHandlers += handler
        return { eventHandlers -= handler }
    }

    /** Subscribe to another server event by name (payload as JSON). Returns the unsubscribe function. */
    fun on(
        event: String,
        handler: (JsonElement) -> Unit,
    ): () -> Unit {
        val list = rawHandlers.getOrPut(event) { mutableListOf() }
        if (list.isEmpty()) socket?.let { attachRaw(it, event) }
        list += handler
        return { list -= handler }
    }

    /** Emit a client event (`usage`, `events:chat`, `join-note`, `ydoc:*`, ...). [payload] is sent as plain JSON. */
    fun emit(
        event: String,
        payload: JsonElement,
    ) {
        socket?.emit(event, payload.toDynamic())
    }

    private fun attachRaw(
        s: IoSocket,
        event: String,
    ) {
        s.on(event) { payload: dynamic ->
            val value = dynamicToJson(payload)
            rawHandlers[event]?.toList()?.forEach { it(value) }
        }
    }

    private fun dispatchEvent(
        payload: dynamic,
        ack: dynamic,
    ) {
        val event =
            try {
                ApiJson.decodeFromJsonElement(ServerEvent.serializer(), dynamicToJson(payload))
            } catch (_: Throwable) {
                return
            }
        val call = ServerEventCall(event, if (jsTypeOf(ack) == "function") ack else null)
        for (h in eventHandlers.toList()) h(call)
    }
}

/** One received `events` envelope; [reply] answers an RPC (`sio.call`) at most once. */
class ServerEventCall(
    val event: ServerEvent,
    private val ack: dynamic,
) {
    private var replied = false
    val type: String get() = event.data.type
    val payload: JsonElement? get() = event.data.data
    val chatId: String? get() = event.chatId
    val messageId: String? get() = event.messageId
    val expectsReply: Boolean get() = ack != null

    fun reply(value: JsonElement) {
        if (replied || ack == null) return
        replied = true
        ack(value.toDynamic())
    }

    /** The payload as an object (most event types), or an empty one. */
    val payloadObject: JsonObject get() = payload as? JsonObject ?: JsonObject(emptyMap())
}

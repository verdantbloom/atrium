package atrium.core.socket

import atrium.core.api.toDynamic
import atrium.core.state.Store
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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
 * LEGACY, inert. The old server's socket connection does not exist on atrium-server: live updates come from
 * [atrium.core.realtime.Realtime] (spec/realtime.md). This object keeps its old surface so features that have not
 * moved to the new core yet still compile; it never connects, its status stays [SocketStatus.Offline], handlers
 * never fire and [emit] does nothing. The integration task deletes it with the rest of the old client.
 */
object Socket : Store<SocketStatus>(SocketStatus.Offline) {
    private val eventHandlers = mutableListOf<(ServerEventCall) -> Unit>()
    private val rawHandlers = mutableMapOf<String, MutableList<(JsonElement) -> Unit>>()

    /** Always null: there is no connection. */
    val id: String? get() = null

    @Suppress("UNUSED_PARAMETER")
    fun connect(
        token: String,
        websocket: Boolean = true,
        heartbeatSeconds: Int = 30,
    ) {
        set(SocketStatus.Offline)
    }

    fun disconnect() {
        set(SocketStatus.Offline)
    }

    /** Registers [handler]; it is never called. Returns the unsubscribe function. */
    fun onEvent(handler: (ServerEventCall) -> Unit): () -> Unit {
        eventHandlers += handler
        return { eventHandlers -= handler }
    }

    /** Registers [handler]; it is never called. Returns the unsubscribe function. */
    fun on(
        event: String,
        handler: (JsonElement) -> Unit,
    ): () -> Unit {
        val list = rawHandlers.getOrPut(event) { mutableListOf() }
        list += handler
        return { list -= handler }
    }

    /** Does nothing. */
    @Suppress("UNUSED_PARAMETER")
    fun emit(
        event: String,
        payload: JsonElement,
    ) {}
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

package atrium.core.socket

import atrium.core.api.ApiJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.serializer

/** Socket event names and `events` data types from contract/socket.md (§3 inventory, §4.3 catalogue). */
object SocketEvents {
    // client → server
    const val USER_JOIN = "user-join"
    const val HEARTBEAT = "heartbeat"
    const val USAGE = "usage"
    const val CHAT = "events:chat"
    const val JOIN_CHANNELS = "join-channels"
    const val CHANNEL = "events:channel"
    const val JOIN_NOTE = "join-note"
    const val YDOC_JOIN = "ydoc:document:join"
    const val YDOC_STATE = "ydoc:document:state"
    const val YDOC_UPDATE = "ydoc:document:update"
    const val YDOC_LEAVE = "ydoc:document:leave"
    const val YDOC_AWARENESS = "ydoc:awareness:update"

    // server → client
    const val EVENTS = "events"
    const val NOTE = "events:note"
}

/** `data.type` values of the `events` envelope. Message-level ones are reduced by `MessageEvents.apply`. */
object EventTypes {
    const val CHAT_ACTIVE = "chat:active"
    const val RESPONSE_COMPLETION = "response:completion"
    const val CHAT_COMPLETION = "chat:completion"
    const val MESSAGE_ERROR = "chat:message:error"
    const val TASKS_CANCEL = "chat:tasks:cancel"
    const val CHAT_LIST = "chat:list"
    const val CHAT_TITLE = "chat:title"
    const val CHAT_TAGS = "chat:tags"
    const val STATUS = "status"
    const val SOURCE = "source"
    const val CITATION = "citation"
    const val FOLLOW_UPS = "chat:message:follow_ups"
    const val OUTLET = "chat:outlet"
    const val FILES = "files"
    const val MESSAGE_FILES = "chat:message:files"
    const val EMBEDS = "embeds"
    const val MESSAGE_EMBEDS = "chat:message:embeds"
    const val MESSAGE_TASKS = "chat:message:tasks"
    const val CONTEXT_COMPACTION = "context_compaction"
    const val MESSAGE = "chat:message"
    const val RELOAD = "chat:reload"
    const val NOTIFICATION = "notification"
    const val CALENDAR_ALERT = "calendar:alert"

    // RPC (the server waits for `ServerEventCall.reply`)
    const val EXECUTE_PYTHON = "execute:python"
    const val EXECUTE_TOOL = "execute:tool"
    const val REQUEST_CHAT_COMPLETION = "request:chat:completion"
    const val REQUEST_TERMINAL_STATE = "request:terminal:state"
    const val REQUEST_USER_INPUT = "request:user_input"
    const val CONFIRMATION = "confirmation"
    const val INPUT = "input"
    const val EXECUTE = "execute"
}

/** `chat:active` payload. */
@Serializable
data class ChatActive(
    val active: Boolean = false,
    @SerialName("folder_id") val folderId: String? = null,
)

/** `chat:list` payload (absent for some emitters). */
@Serializable
data class ChatListEvent(
    @SerialName("chat_id") val chatId: String? = null,
    @SerialName("folder_id") val folderId: String? = null,
    @SerialName("last_read_at") val lastReadAt: Long? = null,
)

/** `notification` payload (plugins): `type` is `info`, `success`, `warning` or `error`. */
@Serializable
data class NotificationEvent(
    val type: String = "info",
    val content: String = "",
)

/** `status` payload (a step of web search, retrieval, tools, ...). */
@Serializable
data class StatusEvent(
    val action: String? = null,
    val description: String? = null,
    val done: Boolean = false,
    val hidden: Boolean = false,
    val query: String? = null,
    val queries: List<String>? = null,
    val urls: List<String>? = null,
    val error: Boolean? = null,
)

/** `usage` C→S payload (sent every second while a reply is in flight). */
@Serializable
data class UsageEvent(
    val action: String = "chat",
    val model: String,
    @SerialName("chat_id") val chatId: String = "",
)

/** Decode a payload with [ApiJson][atrium.core.api.ApiJson], or null if it doesn't fit. */
inline fun <reified T> JsonElement?.decodeAs(): T? {
    val element = this ?: return null
    return runCatching {
        atrium.core.api.ApiJson
            .decodeFromJsonElement(serializer<T>(), element)
    }.getOrNull()
}

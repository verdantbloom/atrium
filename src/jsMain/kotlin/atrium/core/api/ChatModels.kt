package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Shapes from contract/fixtures/chats/*.json, inference/socket.json and contract/streaming.md §4.5.

/** A row of the chat lists (`GET /api/v1/chats/`, `/pinned`, `/search`, `/folder/{id}/list`, ...). */
@Serializable
data class ChatListItem(
    val id: String,
    val title: String = "",
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("last_read_at") val lastReadAt: Long? = null,
    val snippet: String? = null,
    /** A completion task is running for this chat. */
    val active: Boolean = false,
    val archived: Boolean = false,
    val pinned: Boolean? = null,
    @SerialName("folder_id") val folderId: String? = null,
) {
    /** Updated since the user last opened it. */
    val unread: Boolean get() = lastReadAt != null && updatedAt > lastReadAt
}

/** A full chat (`ChatResponse`: `GET/POST /api/v1/chats/{id}`, `POST /api/v1/chats/new`, ...). */
@Serializable
data class Chat(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val title: String = "",
    val chat: ChatBody = ChatBody(),
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("share_id") val shareId: String? = null,
    val archived: Boolean = false,
    val pinned: Boolean? = false,
    val meta: JsonObject? = null,
    @SerialName("folder_id") val folderId: String? = null,
    @SerialName("current_message_id") val currentMessageId: String? = null,
) {
    val tags: List<String> get() = meta?.get("tags").arr?.mapNotNull { it.str } ?: emptyList()
}

/** The `chat` JSON blob of a chat. */
@Serializable
data class ChatBody(
    val id: String? = null,
    val title: String = "",
    val models: List<String> = emptyList(),
    val params: JsonObject? = null,
    val history: ChatHistory = ChatHistory(),
    /** Legacy flat list; the history tree is authoritative. */
    val messages: JsonArray? = null,
    val tags: JsonArray? = null,
    val files: JsonArray? = null,
    /** Milliseconds. */
    val timestamp: Long? = null,
    val system: String? = null,
)

/** The message tree: every message by id, and the leaf of the branch on screen. */
@Serializable
data class ChatHistory(
    val messages: Map<String, ChatMessage> = emptyMap(),
    val currentId: String? = null,
)

/**
 * One message of the tree. Assistant output is stored as OpenResponses-style [output] items (`message`,
 * `reasoning`, `function_call`, ...); [content] is the text of the `message` items (contract/streaming.md).
 */
@Serializable
data class ChatMessage(
    val id: String,
    val parentId: String? = null,
    val childrenIds: List<String> = emptyList(),
    val role: String = "user",
    val content: String = "",
    /** Assistant: the model id that answered. */
    val model: String? = null,
    val modelName: String? = null,
    val modelIdx: Int? = null,
    /** User: the models the message was sent to. */
    val models: List<String>? = null,
    /** Assistant: false while streaming. */
    val done: Boolean? = null,
    /** Epoch seconds. */
    val timestamp: Long? = null,
    val output: JsonArray? = null,
    val usage: JsonObject? = null,
    val sources: JsonArray? = null,
    val statusHistory: JsonArray? = null,
    /** `{content: "..."}` or a string. */
    val error: JsonElement? = null,
    val files: JsonArray? = null,
    val embeds: JsonArray? = null,
    val followUps: List<String>? = null,
    val selectedModelId: String? = null,
    val annotation: JsonObject? = null,
    @SerialName("code_executions") val codeExecutions: JsonArray? = null,
) {
    val isUser: Boolean get() = role == "user"
    val isAssistant: Boolean get() = role == "assistant"

    /** The error as display text, or null. */
    val errorText: String?
        get() =
            error?.let { e ->
                e.str ?: e.obj?.get("content")?.let { it.str ?: it.obj?.get("message")?.str ?: it.toString() }
                    ?: e.toString()
            }
}

/** `POST /api/v1/chats/new` body. */
@Serializable
data class NewChatForm(
    val chat: ChatBody,
    @SerialName("folder_id") val folderId: String? = null,
)

/** A tag (`TagModel`). */
@Serializable
data class Tag(
    val id: String,
    val name: String,
    @SerialName("user_id") val userId: String? = null,
    val meta: JsonObject? = null,
)

@Serializable
data class TagForm(
    val name: String,
)

@Serializable
data class ChatFolderForm(
    @SerialName("folder_id") val folderId: String?,
)

/** `GET /api/tasks/chat/{id}`. */
@Serializable
data class ChatTasks(
    @SerialName("task_ids") val taskIds: List<String> = emptyList(),
)

/** `POST /api/chat/completions` response in socket mode (contract/streaming.md §1.2, case A). */
@Serializable
data class CompletionStarted(
    val status: Boolean = false,
    @SerialName("task_ids") val taskIds: List<String> = emptyList(),
    @SerialName("task_id") val taskId: String? = null,
    @SerialName("chat_id") val chatId: String? = null,
)

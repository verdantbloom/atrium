package atrium.features.chatthread

import atrium.core.api.Api
import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.arr
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.streaming.applyCompletionChunk
import atrium.core.streaming.readSse
import kotlinx.coroutines.await
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Direct mode (contract/streaming.md §1.2 case C, §3): without a socket the completion streams back on the HTTP
 * response as server-sent events. Nothing is saved by the server in this mode; the store saves the tree itself.
 */
object DirectStream {
    /** Fields that would switch the server to socket or emitter mode (or make it create a chat). */
    private val socketOnly =
        setOf("session_id", "chat_id", "id", "message_ids", "parent_id", "user_message", "background_tasks", "folder_id")

    /** The direct-mode body: the socket-mode body without its routing fields, with the whole conversation. */
    fun body(
        socketBody: JsonObject,
        messages: List<JsonObject>,
    ): JsonObject =
        JsonObject(
            socketBody.filterKeys { it !in socketOnly } + ("messages" to kotlinx.serialization.json.JsonArray(messages)),
        )

    /** POST [body] and hand every SSE `data:` payload (or a whole JSON reply) to [onData]. */
    suspend fun run(
        body: JsonObject,
        signal: dynamic,
        onData: (String) -> Unit,
    ) {
        val response = Api.send("POST", "/api/chat/completions", body, signal = signal, accept = "text/event-stream")
        val type = response.headers.get("content-type").orEmpty()
        if ("text/event-stream" in type || "ndjson" in type) {
            readSse(response.body, onData)
        } else {
            onData(response.text().await())
        }
    }

    /** Apply one payload: a streamed chunk, or a non-streamed `chat.completion` (`choices[0].message`). */
    fun apply(
        message: ChatMessage,
        payload: String,
    ): ChatMessage {
        val parsed = runCatching { ApiJson.parseToJsonElement(payload) }.getOrNull().obj ?: return message
        val whole =
            parsed["choices"]
                .arr
                ?.firstOrNull()
                .obj
                ?.get("message")
                .obj
        val m =
            if (whole != null) {
                message.applyCompletionChunk(JsonObject(parsed - "choices").toString()).let {
                    it.copy(content = it.content + (whole["content"].str ?: ""))
                }
            } else {
                message.applyCompletionChunk(payload)
            }
        // Error frames are `{"error": {"message": ...}}`; messages show `error.content`.
        val error = m.error.obj
        if (error != null && "content" !in error) {
            val text = error["message"].str ?: error["detail"].str
            if (text != null) return m.copy(error = JsonObject(mapOf("content" to JsonPrimitive(text))))
        }
        return m
    }
}

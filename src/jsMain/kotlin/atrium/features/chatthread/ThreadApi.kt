package atrium.features.chatthread

import atrium.core.api.Api
import atrium.core.api.ApiJson
import atrium.core.api.Chat
import atrium.core.api.ChatHistory
import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Endpoints the thread needs beyond `ChatsApi` / `TasksApi` / `CompletionsApi` (contract/endpoints.json, modules
 * `chats`, `tasks` and the app's `/api/chat/...`).
 */
object ThreadApi {
    /** `DELETE /api/v1/chats/{id}/messages/{message_id}`: drops the message and its direct replies; returns the chat. */
    suspend fun deleteMessage(
        chatId: String,
        messageId: String,
    ): Chat = Api.decode(Chat.serializer(), "DELETE", "/api/v1/chats/$chatId/messages/$messageId")

    /** Save the whole message tree (branch switches, direct-mode replies). */
    suspend fun saveHistory(
        chatId: String,
        history: ChatHistory,
        models: List<String>,
    ): Chat =
        Api.post(
            "/api/v1/chats/$chatId",
            jsonObject(
                "chat" to
                    jsonObject(
                        "history" to ApiJson.encodeToJsonElement(ChatHistory.serializer(), history),
                        "models" to models,
                    ),
            ),
        )

    suspend fun rename(
        chatId: String,
        title: String,
    ): Chat = Api.post("/api/v1/chats/$chatId", jsonObject("chat" to jsonObject("title" to title)))

    /**
     * `POST /api/chat/completed`: runs the model's outlet filters over a finished reply and returns the (possibly
     * changed) messages. Socket-mode replies get this from the server (`chat:outlet`); direct-mode replies ask here.
     */
    suspend fun completed(body: JsonObject): JsonElement = Api.json("POST", "/api/chat/completed", body)

    /** `POST /api/chat/actions/{action_id}`: run one of the model's actions on a reply. */
    suspend fun action(
        actionId: String,
        body: JsonObject,
    ): JsonElement = Api.json("POST", "/api/chat/actions/$actionId", body)

    /** `POST /api/v1/tasks/{title,tags,follow_up}/completions`: a non-streamed completion whose text is JSON. */
    suspend fun task(
        kind: TaskKind,
        model: String,
        messages: List<JsonObject>,
    ): JsonElement = Api.json("POST", "/api/v1/tasks/${kind.path}/completions", jsonObject("model" to model, "messages" to messages))
}

enum class TaskKind(
    val path: String,
) {
    Title("title"),
    Tags("tags"),
    FollowUps("follow_up"),
}

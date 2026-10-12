package atrium.core.streaming

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.Model
import atrium.core.api.SessionUser
import atrium.core.api.jsonOf
import atrium.core.settings.UserSettings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Date

/**
 * Builds the `POST /api/chat/completions` body for socket mode (contract/streaming.md §2).
 *
 * - New saved chat: [chatId] null and [parentId] null → the server creates the chat and returns its id.
 * - Existing chat: [chatId] set, [parentId] = the previous assistant message (null for a new root).
 * - Temporary chat: [chatId] = `temporary:<socket id>`, and [history] carries the whole conversation.
 */
data class CompletionRequest(
    val model: Model,
    val userMessage: ChatMessage,
    val assistantId: String,
    val sessionId: String?,
    val chatId: String? = null,
    val parentId: String? = null,
    /** Full message list (`[{role, content}]`) for temporary chats; for saved chats only the system prompt, if any. */
    val history: List<JsonObject>? = null,
    /** System prompt sent first in `messages` (default: the user's system prompt from settings; null or "" = none). */
    val system: String? = UserSettings.systemPrompt,
    val features: Map<String, Boolean> = emptyMap(),
    val params: JsonObject? = null,
    val files: List<JsonObject> = emptyList(),
    val toolIds: List<String> = emptyList(),
    val folderId: String? = null,
    val user: SessionUser? = null,
    /** Title/tags generation for the first message of a new saved chat. */
    val newChat: Boolean = false,
    /** Extra top-level fields (merged last). */
    val extra: JsonObject? = null,
    val stream: Boolean = true,
) {
    fun toJson(): JsonObject {
        val body = linkedMapOf<String, JsonElement>()
        body["stream"] = JsonPrimitive(stream)
        body["model"] = JsonPrimitive(model.id)
        val systemMessage =
            system?.takeIf { it.isNotBlank() }?.let { JsonObject(mapOf("role" to JsonPrimitive("system"), "content" to JsonPrimitive(it))) }
        if (history != null || systemMessage != null) body["messages"] = JsonArray(listOfNotNull(systemMessage) + history.orEmpty())
        body["params"] = params ?: JsonObject(emptyMap())
        if (files.isNotEmpty()) body["files"] = JsonArray(files)
        if (toolIds.isNotEmpty()) body["tool_ids"] = jsonOf(toolIds)
        body["tool_servers"] = JsonArray(emptyList())
        body["features"] =
            jsonOf(
                mapOf(
                    "voice" to false,
                    "image_generation" to false,
                    "code_interpreter" to false,
                    "web_search" to false,
                ) + features,
            )
        body["variables"] = jsonOf(variables(user))
        body["model_item"] = ApiJson.encodeToJsonElement(Model.serializer(), model)
        sessionId?.let { body["session_id"] = JsonPrimitive(it) }
        chatId?.let { body["chat_id"] = JsonPrimitive(it) }
        folderId?.let { body["folder_id"] = JsonPrimitive(it) }
        body["id"] = JsonPrimitive(assistantId)
        body["message_ids"] = jsonOf(listOf(mapOf("model_id" to model.id, "message_id" to assistantId, "modelIdx" to 0)))
        // The key must be present with an explicit null for a new root (and for a new saved chat).
        body["parent_id"] = parentId?.let { JsonPrimitive(it) } ?: JsonNull
        body["user_message"] = ApiJson.encodeToJsonElement(ChatMessage.serializer(), userMessage)
        body["background_tasks"] =
            jsonOf(
                if (newChat) {
                    mapOf("title_generation" to true, "tags_generation" to true, "follow_up_generation" to true)
                } else {
                    mapOf("follow_up_generation" to true)
                },
            )
        extra?.let { body.putAll(it) }
        return JsonObject(body)
    }

    companion object {
        /** Prompt variables the server substitutes into system prompts. */
        fun variables(user: SessionUser?): Map<String, String> {
            val now = Date()

            fun pad(n: Int) = n.toString().padStart(2, '0')
            val date = "${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}"
            val time = "${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}"
            val weekday = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")[now.getDay()]
            val tz: String = js("Intl.DateTimeFormat().resolvedOptions().timeZone") ?: ""
            val lang: String = js("navigator.language") ?: "en-US"
            return mapOf(
                "{{USER_NAME}}" to (user?.name ?: ""),
                "{{USER_EMAIL}}" to (user?.email ?: ""),
                "{{USER_LOCATION}}" to "Unknown",
                "{{CURRENT_DATETIME}}" to "$date $time",
                "{{CURRENT_DATE}}" to date,
                "{{CURRENT_TIME}}" to time,
                "{{CURRENT_WEEKDAY}}" to weekday,
                "{{CURRENT_TIMEZONE}}" to tz,
                "{{USER_LANGUAGE}}" to lang,
            )
        }
    }
}

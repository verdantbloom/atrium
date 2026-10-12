package atrium.core.streaming

import atrium.core.api.ChatMessage
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * How one socket `events` payload changes an assistant message (contract/socket.md §4.3–4.5, streaming.md §4.3).
 *
 * Message-level types are reduced here; chat-level types (`chat:title`, `chat:tags`, `chat:active`, `chat:list`,
 * `chat:reload`) are for the chat store and leave the message unchanged.
 */
object MessageEvents {
    /** Chat-level event types (not about one message). */
    val chatLevel = setOf("chat:title", "chat:tags", "chat:active", "chat:list", "chat:reload")

    /** True when this event ends the message's stream (successfully, with an error, or cancelled). */
    fun isTerminal(
        type: String,
        data: JsonElement?,
    ): Boolean =
        when (type) {
            "chat:completion" -> data.obj?.get("done").bool == true
            "chat:message:error" -> data.obj?.get("done").bool == true
            "chat:tasks:cancel" -> true
            else -> false
        }

    fun apply(
        message: ChatMessage,
        type: String,
        data: JsonElement?,
    ): ChatMessage {
        val d = data.obj
        return when (type) {
            "response:completion" -> {
                if (d == null || d["choices"] != null) return message
                val output = OutputItems.applyResponseStreamEvent(message.output, d)
                val eventType = d["type"].str.orEmpty()
                val content =
                    when {
                        eventType == "response.output_text.delta" -> message.content + (d["delta"].str ?: "")

                        eventType == "response.completed" ||
                            eventType.endsWith(
                                ".done",
                            )
                        -> OutputItems.text(output).ifEmpty { message.content }

                        else -> message.content
                    }
                message.copy(output = output, content = content)
            }

            "chat:completion" -> {
                if (d == null) return message
                completion(message, d)
            }

            "chat:message:error" -> {
                message.copy(
                    error = d?.get("error") ?: data,
                    done = if (d?.get("done").bool == true) true else message.done,
                )
            }

            "chat:tasks:cancel" -> {
                val output = d?.get("output").arr
                if (output != null) {
                    message.copy(output = output, content = OutputItems.text(output).ifEmpty { message.content }, done = true)
                } else {
                    message.copy(done = true)
                }
            }

            "status" -> {
                if (d == null) return message
                message.copy(statusHistory = JsonArray(message.statusHistory.orEmpty() + d))
            }

            "source", "citation" -> {
                if (d == null) return message
                if (d["type"].str == "code_execution") {
                    val id = d["id"].str
                    val list = message.codeExecutions.orEmpty().toMutableList()
                    val i = list.indexOfFirst { it.obj?.get("id").str == id }
                    if (i >= 0) list[i] = JsonObject(list[i].obj!! + d) else list.add(d)
                    message.copy(codeExecutions = JsonArray(list))
                } else {
                    message.copy(sources = JsonArray(message.sources.orEmpty() + d))
                }
            }

            "chat:message:follow_ups" -> {
                message.copy(followUps = d?.get("follow_ups").arr?.mapNotNull { it.str } ?: message.followUps)
            }

            "files", "chat:message:files" -> {
                message.copy(files = d?.get("files").arr ?: message.files)
            }

            "embeds", "chat:message:embeds" -> {
                val embeds = d?.get("embeds")?.arr ?: return message
                val replace = d["replace"].bool == true
                message.copy(embeds = JsonArray(if (replace) embeds else message.embeds.orEmpty() + embeds))
            }

            "message", "chat:message:delta" -> {
                message.copy(content = message.content + (d?.get("content").str ?: ""))
            }

            "replace", "chat:message" -> {
                message.copy(content = d?.get("content").str ?: message.content)
            }

            else -> {
                message
            }
        }
    }

    private fun completion(
        message: ChatMessage,
        d: JsonObject,
    ): ChatMessage {
        var m = message
        d["output"].arr?.let { output -> m = m.copy(output = output, content = OutputItems.text(output)) }
        d["error"]?.let { e -> m = m.copy(error = if (e is JsonObject) e else JsonObject(mapOf("content" to e))) }
        if (m.sources == null) d["sources"].arr?.let { m = m.copy(sources = it) }
        d["choices"].arr?.firstOrNull()?.obj?.let { choice ->
            val piece = choice["message"].obj?.get("content").str ?: choice["delta"].obj?.get("content").str
            if (piece != null) m = m.copy(content = m.content + piece)
        }
        if (d["output"] == null) d["content"].str?.let { m = m.copy(content = it) }
        d["selected_model_id"].str?.let { m = m.copy(selectedModelId = it) }
        d["usage"].obj?.let { m = m.copy(usage = it) }
        if (d["done"].bool == true) m = m.copy(done = true)
        return m
    }

    /** A user-visible status line from a `status` entry (`description`, else `action`). */
    fun statusText(status: JsonElement): String? = status.obj?.let { it["description"].str ?: it["action"].str }

    /** Whether a status entry is finished (`done: true`). */
    fun statusDone(status: JsonElement): Boolean = status.obj?.get("done").bool == true
}

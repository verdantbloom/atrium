package atrium.features.chatthread

import atrium.core.api.ApiJson
import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.chat.MessageTree
import atrium.core.seams.ChatState
import atrium.core.streaming.MessageEvents
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Where one message sits among its siblings (regenerated answers, edited questions). */
data class Siblings(
    val ids: List<String>,
    val index: Int,
) {
    val count: Int get() = ids.size
    val previous: String? get() = ids.getOrNull(index - 1)
    val next: String? get() = ids.getOrNull(index + 1)
}

/** One socket `events` envelope, decoupled from the socket client so the reducer can be tested. */
data class ThreadEvent(
    val type: String,
    val chatId: String?,
    val messageId: String?,
    val payload: JsonElement?,
)

/** What a chat-level event asks the store to do besides changing the state. */
enum class EventEffect { None, RefreshList, Reconcile, Refresh }

/** The pure parts of the thread: tree edits, event reduction, task-result parsing. Unit-tested. */
object ThreadLogic {
    const val TEMPORARY_PREFIX = "temporary:"

    fun siblings(
        history: ChatHistory,
        id: String,
    ): Siblings {
        val ids = MessageTree.siblings(history, id).filter { it in history.messages }
        return Siblings(ids, ids.indexOf(id).coerceAtLeast(0))
    }

    /**
     * Remove [id] and its direct replies; their replies move up to [id]'s parent. Mirrors the server's
     * `DELETE /api/v1/chats/{id}/messages/{message_id}`, so a temporary chat behaves like a saved one. The current
     * branch moves to the newest leaf under the parent.
     */
    fun deleteMessage(
        history: ChatHistory,
        id: String,
    ): ChatHistory {
        val messages = history.messages.toMutableMap()
        val message = messages[id] ?: return history
        val parentId = message.parentId?.takeIf { it in messages }
        val childIds = message.childrenIds.filter { it in messages }
        val grandchildIds = childIds.flatMap { messages.getValue(it).childrenIds }.filter { it in messages }
        if (parentId != null) {
            val parent = messages.getValue(parentId)
            messages[parentId] = parent.copy(childrenIds = parent.childrenIds.filter { it != id } + grandchildIds)
        }
        for (g in grandchildIds) messages[g] = messages.getValue(g).copy(parentId = parentId)
        messages.remove(id)
        childIds.forEach { messages.remove(it) }

        var current: String? = parentId
        var children =
            if (current == null) {
                messages.values.filter { it.parentId == null }.map { it.id }
            } else {
                messages.getValue(current).childrenIds
            }
        val seen = HashSet<String>()
        while (children.isNotEmpty() && seen.add(children.last())) {
            current = children.last()
            children = messages[current]?.childrenIds.orEmpty()
        }
        return ChatHistory(messages, current?.takeIf { it in messages })
    }

    /** Ids of assistant messages that were left unfinished (`done: false`): a reply still running on the server. */
    fun unfinished(history: ChatHistory): Set<String> =
        history.messages.values
            .filter { it.isAssistant && it.done == false && it.error == null }
            .map { it.id }
            .toSet()

    /**
     * Does [event] belong to the conversation on screen? Message events match by message id (ids are random
     * UUIDs we created), so the first deltas of a new chat are kept even before the server's chat id is known.
     * Chat-level events need the chat id.
     */
    fun accepts(
        state: ChatState,
        event: ThreadEvent,
    ): Boolean {
        val chatId = event.chatId
        val sameChat = chatId != null && chatId == state.chatId
        val known = event.messageId != null && event.messageId in state.history.messages
        if (event.type in MessageEvents.chatLevel) return sameChat || (state.chatId == null && known)
        return known && (sameChat || state.chatId == null)
    }

    /**
     * Apply one event to the state. Message events go through the shared reducer ([MessageEvents]); terminal ones
     * end the stream. A new chat adopts the server's chat id from its first event.
     */
    fun apply(
        state: ChatState,
        event: ThreadEvent,
    ): ChatState {
        if (!accepts(state, event)) return state
        val type = event.type
        var s = state
        val chatId = event.chatId
        if (s.chatId == null && !s.temporary && chatId != null && !chatId.startsWith(TEMPORARY_PREFIX)) {
            s = s.copy(chatId = chatId, title = s.title.ifEmpty { "New Chat" })
        }
        when (type) {
            "chat:title" -> {
                val title =
                    event.payload.str
                        ?.trim()
                        .orEmpty()
                return if (title.isEmpty()) s else s.copy(title = title)
            }

            "chat:tags", "chat:list", "chat:active", "chat:reload" -> {
                return s
            }
        }
        if (type == "chat:outlet") {
            return s.copy(
                history =
                    applyOutlet(
                        s.history,
                        event.payload.obj
                            ?.get("messages")
                            .arr,
                    ),
            )
        }
        val messageId = event.messageId ?: return s
        val payload = event.payload
        var history = MessageTree.update(s.history, messageId) { MessageEvents.apply(it, type, payload) }
        var streaming = s.streaming
        if (MessageEvents.isTerminal(type, payload)) {
            streaming = streaming - messageId
            history = MessageTree.update(history, messageId) { it.copy(done = true) }
        }
        if (type == "chat:tasks:cancel") {
            // Stopping cancels every reply of the chat: the answers to the same question are done too.
            val parent = history.messages[messageId]?.parentId
            val siblings =
                history.messages[parent]
                    ?.childrenIds
                    .orEmpty()
                    .toSet()
            for (id in streaming.filter { it in siblings }) history = MessageTree.update(history, id) { it.copy(done = true) }
            streaming = streaming - siblings
        }
        var title = s.title
        if (type == "chat:completion" && payload.obj?.get("done").bool == true) {
            payload.obj
                ?.get("title")
                ?.str
                ?.takeIf { it.isNotBlank() }
                ?.let { title = it }
        }
        return s.copy(history = history, streaming = streaming, title = title)
    }

    /** What else a chat-level event of the open chat asks for. */
    fun effect(
        state: ChatState,
        event: ThreadEvent,
    ): EventEffect {
        val ours = event.chatId != null && event.chatId == state.chatId
        return when (event.type) {
            "chat:list", "chat:title", "chat:tags" -> {
                EventEffect.RefreshList
            }

            "chat:reload" -> {
                if (ours) EventEffect.Refresh else EventEffect.None
            }

            "chat:active" -> {
                val active =
                    event.payload.obj
                        ?.get("active")
                        .bool == true
                val known = event.messageId != null && event.messageId in state.history.messages
                // An unsaved chat (temporary, or new before its id is known) can only be reconciled locally.
                if (!ours) {
                    return if (state.chatId == null && known && !active &&
                        state.streaming.isNotEmpty()
                    ) {
                        EventEffect.Reconcile
                    } else {
                        EventEffect.RefreshList
                    }
                }
                when {
                    // A reply started from another tab or device: load it, its deltas follow.
                    active && !known -> EventEffect.Refresh

                    // Everything finished on the server; if we still think something streams, we missed the end.
                    !active && state.streaming.isNotEmpty() -> EventEffect.Reconcile

                    !active && !known -> EventEffect.Refresh

                    else -> EventEffect.RefreshList
                }
            }

            else -> {
                EventEffect.None
            }
        }
    }

    /** The tags of a `chat:tags` payload. */
    fun tags(payload: JsonElement?): List<String>? = payload.arr?.mapNotNull { it.str }

    /** Merge a freshly loaded tree into the open one: server data wins, but replies we know are finished stay so. */
    fun mergeHistory(
        local: ChatHistory,
        server: ChatHistory,
        keepCurrent: Boolean,
    ): ChatHistory {
        val messages =
            server.messages.mapValues { (id, m) ->
                val mine = local.messages[id]
                if (mine != null && mine.done == true && m.done == false) mine else m
            }
        val current = if (keepCurrent && local.currentId in messages) local.currentId else server.currentId
        return ChatHistory(messages, current)
    }

    /** `[{role, content}]` for a branch (temporary and direct-mode chats send the whole conversation). */
    fun promptMessages(branch: List<ChatMessage>): List<JsonObject> =
        branch
            .filter { it.isUser || (it.content.isNotEmpty() && it.error == null) }
            .map { jsonObject("role" to it.role, "content" to it.content) }

    /** The JSON object inside a task completion's text (`{"title": ...}`), the way the server parses it. */
    fun taskObject(response: JsonElement?): JsonObject? {
        val choices = response.obj?.get("choices").arr ?: return null
        val text =
            choices
                .firstOrNull()
                .obj
                ?.get("message")
                .obj
                ?.get("content")
                .str ?: return null
        val a = text.indexOf('{')
        val b = text.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return runCatching { ApiJson.parseToJsonElement(text.substring(a, b + 1)) }.getOrNull().obj
    }

    /** A title from a title task (falls back to the question, shortened, like the server's background task). */
    fun titleFrom(
        response: JsonElement?,
        question: String,
    ): String {
        val title =
            taskObject(response)
                ?.get("title")
                .str
                ?.trim()
                .orEmpty()
        if (title.isNotEmpty()) return title
        val q = question.trim().replace(Regex("\\s+"), " ")
        return if (q.length > 100) q.take(100) + "..." else q
    }

    fun tagsFrom(response: JsonElement?): List<String> =
        taskObject(response)
            ?.get("tags")
            .arr
            ?.mapNotNull { it.str?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

    fun followUpsFrom(response: JsonElement?): List<String> =
        taskObject(response)
            ?.get("follow_ups")
            .arr
            ?.mapNotNull { it.str?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

    /** Prefix of throw-away chat ids for hooks on chats the server doesn't store (it skips the ownership check). */
    const val LOCAL_PREFIX = "local:"

    /** The body of `/api/chat/completed` and `/api/chat/actions/{id}` for the reply [messageId] of [branch]. */
    fun hookBody(
        model: String,
        branch: List<ChatMessage>,
        chatId: String,
        messageId: String,
        sessionId: String,
    ): JsonObject =
        jsonObject(
            "model" to model,
            "messages" to branch.map { jsonObject("id" to it.id, "role" to it.role, "content" to it.content) },
            "chat_id" to chatId,
            "id" to messageId,
            "session_id" to sessionId,
        )

    /** Apply the messages an outlet returned (`chat:outlet`, `/api/chat/completed`): their content replaces ours. */
    fun applyOutlet(
        history: ChatHistory,
        messages: JsonArray?,
    ): ChatHistory {
        var h = history
        for (item in messages.orEmpty()) {
            val m = item.obj ?: continue
            val id = m["id"].str ?: continue
            val content = m["content"].str ?: continue
            h = MessageTree.update(h, id) { if (it.content == content) it else it.copy(content = content) }
        }
        return h
    }

    /** A user-facing error text for a failed reply. */
    fun errorObject(text: String): JsonObject = jsonObject("content" to text)

    /** The text to copy for a message: its visible content. */
    fun copyText(message: ChatMessage): String = message.content.trim()

    /** Model output kept as JSON (`output` items) for the files of a user message to send back. */
    fun fileRecords(files: JsonArray?): List<JsonObject> = files?.mapNotNull { it as? JsonObject }.orEmpty()

    /**
     * The prompt suggestions a new chat offers: the model's own (`meta.suggestion_prompts`), else the server's
     * (`default_prompt_suggestions`). Each is `{title: [line, line] | "line", content}`; ones without content are dropped.
     */
    fun suggestions(
        model: List<JsonObject>?,
        server: JsonElement?,
        max: Int = 4,
    ): List<PromptSuggestion> {
        fun parse(items: List<JsonElement>) =
            items.mapNotNull { it.obj }.mapNotNull { o ->
                val content = o["content"].str?.trim().orEmpty()
                if (content.isEmpty()) return@mapNotNull null
                val lines = o["title"].arr?.mapNotNull { it.str?.trim() }
                val title = lines?.filter { it.isNotEmpty() } ?: listOfNotNull(o["title"].str?.trim())
                PromptSuggestion(title.getOrNull(0) ?: content.lineSequence().first().take(60), title.getOrNull(1), content)
            }
        val own = parse(model.orEmpty())
        return (own.ifEmpty { parse(server.arr.orEmpty()) }).take(max)
    }
}

/** A suggestion card under the centred composer: a title, an optional second line, and the prompt it fills in. */
data class PromptSuggestion(
    val title: String,
    val detail: String?,
    val content: String,
)

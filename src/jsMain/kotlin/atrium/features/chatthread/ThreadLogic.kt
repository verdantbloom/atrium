package atrium.features.chatthread

import atrium.core.conversation.ConversationState
import atrium.core.conversation.Draft
import atrium.core.runs.RunView
import atrium.core.runs.toMessage
import atrium.core.server.Attachment
import atrium.core.server.ChatThread
import atrium.core.server.FileAttachment
import atrium.core.server.FinishReason
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.Model
import atrium.core.server.NoteAttachment
import atrium.core.server.Suggestion
import atrium.core.server.TemporaryCompletionRequestMessagesItem
import atrium.core.server.WebPageAttachment

// Pure thread logic (no DOM, no server calls): unit-tested in src/jsTest/kotlin/atrium/features/chatthread.

/** A suggestion card under the centred composer of a new chat. */
data class PromptSuggestion(
    val title: String,
    val detail: String?,
    val content: String,
)

/** Replies being written now: in a run that has not ended, and still pending or streaming. */
val ConversationState.writingIds: Set<String>
    get() =
        runs.values
            .filter { !it.finished }
            .flatMap { r -> r.messages.filter { it.status == MessageStatus.Pending || it.status == MessageStatus.Streaming }.map { it.id } }
            .toSet()

/**
 * A reply is being written (or a run has not announced its replies yet): the composer shows Stop and changes to the
 * tree wait. A run whose replies are done but that still writes the title or follow-ups does not count.
 */
val ConversationState.writing: Boolean
    get() =
        runs.values.any { r ->
            !r.finished &&
                (r.replyIds.isEmpty() || r.messages.any { it.status == MessageStatus.Pending || it.status == MessageStatus.Streaming })
        }

object ThreadLogic {
    /** How many messages one page of the thread holds (the server's default and the "show earlier" step). */
    const val PAGE = 60

    /** The state with a freshly loaded branch (`GET /chats/{id}/thread`). */
    fun withThread(
        s: ConversationState,
        thread: ChatThread,
    ): ConversationState =
        s.copy(
            messages = thread.items.map { it.toMessage() },
            siblings = thread.items.associate { it.id to it.siblingIds },
            earlierCount = thread.earlierCount,
        )

    /**
     * Older messages of the branch (`before=<first>`) put in front, if the branch still starts where they end (the
     * branch may have changed while they loaded).
     */
    fun withEarlier(
        s: ConversationState,
        older: ChatThread,
    ): ConversationState {
        val first = s.messages.firstOrNull() ?: return s
        val items = older.items.filter { o -> s.messages.none { it.id == o.id } }
        if (items.isEmpty() || items.last().id != first.parentId) return s
        return s.copy(
            messages = items.map { it.toMessage() } + s.messages,
            siblings = s.siblings + items.associate { it.id to it.siblingIds },
            earlierCount = older.earlierCount,
        )
    }

    /**
     * A run's replies merged into the branch:
     * - its user message (from `run.created`) replaces our local copy (same id), cutting what followed;
     * - its first reply replaces a message with the same id in place (continue, a resumed reply), or follows its
     *   parent (cutting what followed it: a regenerated answer replaces the old one on the branch);
     * - the other replies of a multi-model run are versions of the first ([ConversationState.siblings]); the store
     *   adds the versions of a regenerated answer or an edited question itself (it chose their ids).
     * [ignoreUser]: temporary chats keep their local user message (the server makes up new ids per call).
     */
    fun mergeRun(
        s: ConversationState,
        view: RunView,
        ignoreUser: Boolean = false,
    ): ConversationState {
        var list = s.messages
        val user = view.userMessage.takeUnless { ignoreUser }
        if (user != null) {
            val i = list.indexOfFirst { it.id == user.id }
            list = if (i >= 0) list.subList(0, i) + user else list + user
        }
        val replies = view.messages
        val first = replies.firstOrNull()
        if (first != null) {
            val same = list.indexOfFirst { it.id == first.id }
            list =
                when {
                    same >= 0 -> {
                        val m = if (ignoreUser) first.copy(parentId = list.getOrNull(same - 1)?.id) else first
                        list.subList(0, same) + m + list.subList(same + 1, list.size)
                    }

                    ignoreUser -> {
                        list + first.copy(parentId = list.lastOrNull()?.id)
                    }

                    else -> {
                        val parent = list.indexOfFirst { it.id == (first.parentId ?: user?.id) }
                        val sibling = list.indexOfFirst { m -> replies.any { it.id == m.id } }
                        when {
                            sibling >= 0 -> list.subList(0, sibling) + first
                            parent >= 0 -> list.subList(0, parent + 1) + first
                            else -> list + first
                        }
                    }
                }
        }
        var siblings = s.siblings
        if (replies.size > 1) {
            val ids = replies.map { it.id }
            for (r in replies) siblings = siblings + (r.id to ((siblings[r.id].orEmpty() - ids.toSet()) + ids).distinct())
        }
        return s.copy(
            messages = list,
            siblings = siblings,
            runs = s.runs + (view.runId to view),
            chat = if (view.title != null && s.chat != null) s.chat.copy(title = view.title) else s.chat,
        )
    }

    /** The versions to compare side by side with [reply]: the other replies of its multi-model run, in order. */
    fun compareGroup(
        s: ConversationState,
        known: Map<String, Message>,
        reply: Message,
    ): List<Message> {
        if (reply.role != MessageRole.Assistant) return emptyList()
        val live = s.runs.values.firstOrNull { reply.id in it.replyIds }
        if (live != null && live.replyIds.size > 1) {
            return live.replyIds.mapNotNull { id -> if (id == reply.id) reply else live.replies[id] ?: known[id] }
        }
        val runId = reply.runId ?: return emptyList()
        val versions = s.siblings[reply.id].orEmpty()
        if (versions.size < 2) return emptyList()
        val group = versions.mapNotNull { id -> if (id == reply.id) reply else known[id]?.takeIf { it.runId == runId } }
        return if (group.size > 1) group else emptyList()
    }

    /** Replace one message (an edit in place) wherever it is on the branch. */
    fun replaceMessage(
        s: ConversationState,
        m: Message,
    ): ConversationState = s.copy(messages = s.messages.map { if (it.id == m.id) m else it })

    /**
     * A temporary chat's message removed locally: a question goes with the answers to it; what followed moves up to
     * its parent (as the server does for stored chats, chats.md rule 19).
     */
    fun deleteLocal(
        messages: List<Message>,
        id: String,
    ): List<Message> {
        val m = messages.firstOrNull { it.id == id } ?: return messages
        val gone = mutableSetOf(id)
        if (m.role == MessageRole.User) messages.filter { it.parentId == id && it.role == MessageRole.Assistant }.forEach { gone += it.id }
        val anchor = m.parentId
        return messages.filter { it.id !in gone }.map { if (it.parentId in gone) it.copy(parentId = anchor) else it }
    }

    /** "Continue" makes sense for a reply that stopped before it was done (length, stop, a cut-off error). */
    fun canContinue(m: Message): Boolean {
        if (m.role != MessageRole.Assistant || m.content.isBlank()) return false
        return m.finishReason == FinishReason.Length ||
            m.finishReason == FinishReason.Cancelled ||
            m.status == MessageStatus.Cancelled
    }

    /** Still marked as being written, but no run is writing it any more (shown as interrupted, streaming.md §4). */
    fun interrupted(
        m: Message,
        s: ConversationState,
    ): Boolean =
        m.role == MessageRole.Assistant &&
            (m.status == MessageStatus.Pending || m.status == MessageStatus.Streaming) &&
            m.id !in s.streamingIds &&
            !s.loading &&
            s.runs.values.none { m.id in it.replyIds && !it.finished }

    /** The conversation a temporary chat sends with each turn: user messages and finished replies, oldest first. */
    fun temporaryHistory(messages: List<Message>): List<TemporaryCompletionRequestMessagesItem> =
        messages
            .filter { it.role == MessageRole.User || (it.status != MessageStatus.Failed && it.content.isNotBlank()) }
            .map { TemporaryCompletionRequestMessagesItem(it.role, it.content, it.attachments.ifEmpty { null }) }

    /** What "Copy" puts on the clipboard. */
    fun copyText(m: Message): String = m.content.trim()

    /** A user message shown at once while the send request is on its way (replaced by the server's copy). */
    fun localUserMessage(
        id: String,
        chatId: String,
        parentId: String?,
        draft: Draft,
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            parentId = parentId,
            role = MessageRole.User,
            content = draft.text,
            parts = emptyList(),
            attachments = draft.ready,
            model = null,
            modelName = null,
            arena = null,
            status = MessageStatus.Completed,
            finishReason = null,
            error = null,
            citations = emptyList(),
            statusSteps = emptyList(),
            usage = null,
            followUps = emptyList(),
            rating = null,
            runId = null,
            edited = false,
            createdAt = "",
            updatedAt = "",
            completedAt = null,
        )

    /** The name an attachment chip shows. */
    fun attachmentName(a: Attachment): String =
        when (a) {
            is FileAttachment -> a.name ?: "File"
            is KnowledgeAttachment -> a.name ?: "Knowledge"
            is NoteAttachment -> a.title ?: "Note"
            is WebPageAttachment -> a.title ?: a.url
            else -> "Attachment"
        }

    /** True when the attachment's item is gone (deleted, or no longer readable). */
    fun attachmentDeleted(a: Attachment): Boolean =
        when (a) {
            is FileAttachment -> a.deleted == true
            is KnowledgeAttachment -> a.deleted == true
            is NoteAttachment -> a.deleted == true
            else -> false
        }

    /**
     * Suggestions for a new chat: the model's own when it has some, else the server's list (`GET /suggestions`).
     * At most [max].
     */
    fun suggestions(
        model: Model?,
        server: List<Suggestion>,
        max: Int = 4,
    ): List<PromptSuggestion> {
        val own =
            model
                ?.suggestions
                .orEmpty()
                .mapNotNull { card(it.title, it.subtitle, it.prompt) }
        if (own.isNotEmpty()) return own.take(max)
        return server.mapNotNull { card(it.title, it.subtitle, it.prompt) }.take(max)
    }

    private fun card(
        title: String,
        subtitle: String?,
        prompt: String,
    ): PromptSuggestion? {
        val text = prompt.trim()
        if (text.isEmpty()) return null
        return PromptSuggestion(title.trim().ifEmpty { text }, subtitle?.trim()?.ifEmpty { null }, text)
    }

    /** "3 versions" navigation: the 1-based position of [id] among [versions], or null when there is only one. */
    fun position(
        versions: List<String>,
        id: String,
    ): Pair<Int, Int>? {
        if (versions.size < 2) return null
        val i = versions.indexOf(id)
        return if (i < 0) null else (i + 1) to versions.size
    }
}

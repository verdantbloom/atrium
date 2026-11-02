package atrium.core.runs

import atrium.core.server.ChatTagsUpdatedEvent
import atrium.core.server.ChatThreadMessage
import atrium.core.server.ChatTitleUpdatedEvent
import atrium.core.server.CitationAddedEvent
import atrium.core.server.CodeExecutionUpdatedEvent
import atrium.core.server.ContextSummarizedEvent
import atrium.core.server.EmbedAddedEvent
import atrium.core.server.FileAddedEvent
import atrium.core.server.FollowUpsReadyEvent
import atrium.core.server.InputRequestedEvent
import atrium.core.server.InputResolvedEvent
import atrium.core.server.Message
import atrium.core.server.MessageCompletedEvent
import atrium.core.server.MessageDeltaEvent
import atrium.core.server.MessagePart
import atrium.core.server.MessageProgressEvent
import atrium.core.server.MessageRole
import atrium.core.server.MessageStartedEvent
import atrium.core.server.MessageStatus
import atrium.core.server.MessageWarningEvent
import atrium.core.server.Problem
import atrium.core.server.ReasoningCompletedEvent
import atrium.core.server.ReasoningDeltaEvent
import atrium.core.server.ReasoningPart
import atrium.core.server.Run
import atrium.core.server.RunCompletedEvent
import atrium.core.server.RunCreatedEvent
import atrium.core.server.RunEvent
import atrium.core.server.RunEventUnknown
import atrium.core.server.RunInputRequest
import atrium.core.server.RunSnapshotEvent
import atrium.core.server.RunStartedEvent
import atrium.core.server.RunStatus
import atrium.core.server.RunWithSnapshot
import atrium.core.server.StatusUpdatedEvent
import atrium.core.server.TextPart
import atrium.core.server.ToolCallArgumentsDeltaEvent
import atrium.core.server.ToolCallPart
import atrium.core.server.ToolCallStartedEvent
import atrium.core.server.ToolCallStatus
import atrium.core.server.ToolCallUpdatedEvent
import atrium.core.server.UsageUpdatedEvent
import kotlinx.serialization.json.JsonObject

/** A `message.warning`: something was skipped and the reply went on (`context_truncated`, `models.no_vision`, ...). */
data class RunWarning(
    val code: String,
    val detail: String,
)

/**
 * One run as the client sees it: the replies being written (`Message`s, the same type the thread endpoint returns),
 * open input requests, and what the run generated for the chat. Built by [RunReducer] from events; UI-free.
 */
data class RunView(
    val runId: String,
    val chatId: String? = null,
    val status: RunStatus = RunStatus.Queued,
    /** The last full run record (`run.created`, `run.snapshot`, `GET /runs/{id}`). */
    val run: Run? = null,
    /** The user message the run answers (from `run.created`; null when attached later). */
    val userMessage: Message? = null,
    /** Reply ids in the order the run reported them (one per model). */
    val replyIds: List<String> = emptyList(),
    val replies: Map<String, Message> = emptyMap(),
    /** Raw argument JSON of tool calls still being written, by tool call id. */
    val argumentDrafts: Map<String, String> = emptyMap(),
    val warnings: Map<String, List<RunWarning>> = emptyMap(),
    /** `context.summarized` events, by the reply whose context needed the summary. */
    val summaries: Map<String, ContextSummarizedEvent> = emptyMap(),
    /** The latest `message.progress` while the reply still has nothing to show (`wait-progress.md`), by messageId. */
    val progress: Map<String, MessageProgressEvent> = emptyMap(),
    /** Open input requests (confirmations, browser code), in arrival order. */
    val pendingInputs: List<RunInputRequest> = emptyList(),
    /** A title / tags the run generated for the chat. */
    val title: String? = null,
    val tags: List<String>? = null,
    /** The last applied event's `seq` (resume with `Last-Event-ID: lastSeq`). */
    val lastSeq: Int = 0,
    val error: Problem? = null,
) {
    /** `run.completed` arrived (or the run record says it ended). */
    val finished: Boolean get() = status == RunStatus.Completed || status == RunStatus.Failed || status == RunStatus.Cancelled

    /** The replies in order. */
    val messages: List<Message> get() = replyIds.mapNotNull { replies[it] }

    fun reply(id: String): Message? = replies[id]
}

/**
 * Applies run events to a [RunView] with the rules of streaming.md §3.3:
 *
 * - parts are addressed by `partIndex`; a text or reasoning delta whose index equals the number of parts starts a new
 *   part of that type, otherwise it appends to that part; tool calls, code runs, files and embeds take their index;
 * - a reply's `content` is the concatenation of its text parts;
 * - `message.completed` and `run.snapshot` carry authoritative state that replaces the local copy;
 * - events whose `seq` is not above the last applied one are ignored (resume and the realtime mirror may repeat
 *   them), and unknown event types are ignored.
 */
object RunReducer {
    /** A view for a run known only by id (before its first event). */
    fun empty(runId: String): RunView = RunView(runId)

    /** The view of a late join: `GET /runs/{runId}` gives the replies as of `lastEventId`. */
    fun fromSnapshot(run: RunWithSnapshot): RunView {
        val replies = run.snapshot.filter { it.role != MessageRole.User }
        return RunView(
            runId = run.id,
            chatId = run.chatId,
            status = run.status,
            run = run.toRun(),
            userMessage = run.snapshot.firstOrNull { it.role == MessageRole.User },
            replyIds = run.messageIds.ifEmpty { replies.map { it.id } },
            replies = replies.associateBy { it.id },
            pendingInputs = run.pendingInputs.filter { it.status == "open" },
            lastSeq = run.lastEventId,
            error = run.error,
        )
    }

    fun applyAll(
        state: RunView,
        events: Iterable<RunEvent>,
    ): RunView = events.fold(state) { s, e -> apply(s, e) }

    fun apply(
        state: RunView,
        event: RunEvent,
    ): RunView {
        if (event.seq <= state.lastSeq && event !is RunSnapshotEvent) return state
        val s = state.copy(lastSeq = maxOf(state.lastSeq, event.seq))
        return when (event) {
            is RunCreatedEvent -> {
                val ids = event.run.messageIds
                s.copy(
                    chatId = event.run.chatId ?: s.chatId,
                    run = event.run,
                    status = event.run.status,
                    userMessage = event.userMessage ?: s.userMessage,
                    replyIds = ids,
                    replies = ids.associateWith { s.replies[it] ?: placeholder(it, event.run.chatId, event.userMessage?.id, null) },
                )
            }

            is RunStartedEvent -> {
                s.copy(
                    chatId = event.chatId ?: s.chatId,
                    status = if (s.status == RunStatus.Queued) RunStatus.Running else s.status,
                    replyIds = event.messageIds,
                    replies =
                        event.messageIds.withIndex().associate { (i, id) ->
                            id to (s.replies[id] ?: placeholder(id, event.chatId, s.userMessage?.id, event.models.getOrNull(i)))
                        },
                )
            }

            is RunSnapshotEvent -> {
                val replies = event.messages.filter { it.role != MessageRole.User }
                s.copy(
                    lastSeq = event.seq,
                    chatId = event.run.chatId ?: s.chatId,
                    run = event.run,
                    status = event.run.status,
                    userMessage = event.messages.firstOrNull { it.role == MessageRole.User } ?: s.userMessage,
                    replyIds = event.run.messageIds.ifEmpty { replies.map { it.id } },
                    replies = replies.associateBy { it.id },
                    argumentDrafts = emptyMap(),
                    progress = emptyMap(),
                    pendingInputs = event.run.pendingInputs.filter { it.status == "open" },
                    error = event.run.error,
                )
            }

            is MessageStartedEvent -> {
                s.edit(event.messageId) {
                    it.copy(parentId = event.parentId, model = event.model, modelName = event.modelName, status = MessageStatus.Streaming)
                }
            }

            is MessageProgressEvent -> {
                // Cold-start progress (`wait-progress.md`): shown as one status line while the reply has
                // nothing yet; never rendered after the first token and never stored.
                s.copy(progress = s.progress + (event.messageId to event))
            }

            is MessageDeltaEvent -> {
                s.copy(progress = s.progress - event.messageId)
                    .edit(event.messageId) { m -> m.withParts(appendText(m.parts, event.partIndex, event.text, reasoning = false)) }
            }

            is ReasoningDeltaEvent -> {
                s.copy(progress = s.progress - event.messageId)
                    .edit(event.messageId) { m -> m.withParts(appendText(m.parts, event.partIndex, event.text, reasoning = true)) }
            }

            is ReasoningCompletedEvent -> {
                s.edit(event.messageId) { m ->
                    val part = m.parts.getOrNull(event.partIndex) as? ReasoningPart ?: return@edit m
                    m.withParts(m.parts.set(event.partIndex, part.copy(durationMs = event.durationMs, redacted = event.redacted)))
                }
            }

            is ToolCallStartedEvent -> {
                val part =
                    ToolCallPart(
                        id = event.toolCallId,
                        toolId = event.toolId,
                        name = event.name,
                        displayName = event.displayName,
                        arguments = JsonObject(emptyMap()),
                        status = ToolCallStatus.Running,
                        result = null,
                        startedAt = "",
                        finishedAt = null,
                    )
                s.copy(progress = s.progress - event.messageId)
                    .edit(event.messageId) { m -> m.withParts(m.parts.put(event.partIndex, part)) }
                    .let {
                        it.copy(argumentDrafts = it.argumentDrafts + (event.toolCallId to ""))
                    }
            }

            is ToolCallArgumentsDeltaEvent -> {
                s.copy(argumentDrafts = s.argumentDrafts + (event.toolCallId to (s.argumentDrafts[event.toolCallId] ?: "") + event.delta))
            }

            is ToolCallUpdatedEvent -> {
                val call = event.toolCall
                s
                    .edit(event.messageId) { m ->
                        val i = m.parts.indexOfFirst { it is ToolCallPart && it.id == call.id }
                        m.withParts(if (i >= 0) m.parts.set(i, call) else m.parts + call)
                    }.let { if (call.status == ToolCallStatus.Running) it else it.copy(argumentDrafts = it.argumentDrafts - call.id) }
            }

            is CodeExecutionUpdatedEvent -> {
                s.edit(event.messageId) { m -> m.withParts(m.parts.put(event.partIndex, event.codeExecution)) }
            }

            is FileAddedEvent -> {
                s.edit(event.messageId) { m -> m.withParts(m.parts.put(event.partIndex, event.part)) }
            }

            is EmbedAddedEvent -> {
                s.edit(event.messageId) { m -> m.withParts(m.parts.put(event.partIndex, event.part)) }
            }

            is CitationAddedEvent -> {
                s.edit(event.messageId) { m ->
                    val i = m.citations.indexOfFirst { it.index == event.citation.index }
                    m.copy(citations = if (i >= 0) m.citations.set(i, event.citation) else m.citations + event.citation)
                }
            }

            is StatusUpdatedEvent -> {
                s.edit(event.messageId) { m ->
                    val i = m.statusSteps.indexOfFirst { it.id == event.step.id }
                    m.copy(statusSteps = if (i >= 0) m.statusSteps.set(i, event.step) else m.statusSteps + event.step)
                }
            }

            is UsageUpdatedEvent -> {
                s.edit(event.messageId) { it.copy(usage = event.usage) }
            }

            is InputRequestedEvent -> {
                s.copy(
                    status = RunStatus.WaitingInput,
                    pendingInputs = s.pendingInputs.filter { it.id != event.request.id } + event.request,
                )
            }

            is InputResolvedEvent -> {
                val rest = s.pendingInputs.filter { it.id != event.requestId }
                s.copy(
                    pendingInputs = rest,
                    status =
                        if (rest.isEmpty() &&
                            s.status == RunStatus.WaitingInput
                        ) {
                            RunStatus.Running
                        } else {
                            s.status
                        },
                )
            }

            is MessageWarningEvent -> {
                s.copy(
                    warnings =
                        s.warnings + (event.messageId to (s.warnings[event.messageId].orEmpty() + RunWarning(event.code, event.detail))),
                )
            }

            is ContextSummarizedEvent -> {
                s.copy(summaries = s.summaries + (event.messageId to event))
            }

            is MessageCompletedEvent -> {
                val m = event.message
                val drafts =
                    s.argumentDrafts -
                        m.parts
                            .filterIsInstance<ToolCallPart>()
                            .map { it.id }
                            .toSet()
                val ids = if (m.id in s.replyIds) s.replyIds else s.replyIds + m.id
                s.copy(replies = s.replies + (m.id to m), replyIds = ids, argumentDrafts = drafts, progress = s.progress - m.id)
            }

            is FollowUpsReadyEvent -> {
                s.edit(event.messageId) { it.copy(followUps = event.followUps) }
            }

            is ChatTitleUpdatedEvent -> {
                s.copy(title = event.title)
            }

            is ChatTagsUpdatedEvent -> {
                s.copy(tags = event.tags)
            }

            is RunCompletedEvent -> {
                s.copy(status = RunStatus(event.status), error = event.error, pendingInputs = emptyList())
            }

            is RunEventUnknown -> {
                s
            }
        }
    }

    /** A reply the run announced but has not started yet (`pending`). */
    fun placeholder(
        id: String,
        chatId: String?,
        parentId: String?,
        model: String?,
    ): Message =
        Message(
            id = id,
            chatId = chatId ?: "",
            parentId = parentId,
            role = MessageRole.Assistant,
            content = "",
            parts = emptyList(),
            attachments = emptyList(),
            model = model,
            modelName = null,
            arena = null,
            status = MessageStatus.Pending,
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

    /** The text of a reply's text parts, joined (equals `content`, §3.3). */
    fun textOf(parts: List<MessagePart>): String = parts.filterIsInstance<TextPart>().joinToString("") { it.text }

    private fun appendText(
        parts: List<MessagePart>,
        index: Int,
        text: String,
        reasoning: Boolean,
    ): List<MessagePart> {
        val existing = parts.getOrNull(index)
        return when {
            !reasoning && existing is TextPart -> {
                parts.set(index, existing.copy(text = existing.text + text))
            }

            reasoning && existing is ReasoningPart -> {
                parts.set(index, existing.copy(text = existing.text + text))
            }

            else -> {
                parts.put(
                    index,
                    if (reasoning) ReasoningPart(text = text, durationMs = null, redacted = false) else TextPart(text = text),
                )
            }
        }
    }

    private fun Message.withParts(parts: List<MessagePart>): Message = copy(parts = parts, content = textOf(parts))

    private fun RunView.edit(
        messageId: String,
        transform: (Message) -> Message,
    ): RunView {
        val current = replies[messageId] ?: placeholder(messageId, chatId, userMessage?.id, null)
        val ids = if (messageId in replyIds) replyIds else replyIds + messageId
        return copy(replies = replies + (messageId to transform(current)), replyIds = ids)
    }

    private fun <T> List<T>.set(
        index: Int,
        value: T,
    ): List<T> = toMutableList().also { it[index] = value }

    /** Put [value] at [index]: replace, or append when the index is at (or past) the end. */
    private fun <T> List<T>.put(
        index: Int,
        value: T,
    ): List<T> = if (index in indices) set(index, value) else this + value

    private fun RunWithSnapshot.toRun(): Run =
        Run(id, kind, chatId, status, messageIds, models, error, lastEventId, eventsUrl, pendingInputs, createdAt, startedAt, finishedAt)
}

/** A thread message without its tree links, as the run stream's [Message]. */
fun ChatThreadMessage.toMessage(): Message =
    Message(
        id,
        chatId,
        parentId,
        role,
        content,
        parts,
        attachments,
        model,
        modelName,
        arena,
        status,
        finishReason,
        error,
        citations,
        statusSteps,
        usage,
        followUps,
        rating,
        runId,
        edited,
        createdAt,
        updatedAt,
        completedAt,
    )

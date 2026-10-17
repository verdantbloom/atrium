package atrium.features.chatthread

import atrium.core.conversation.Draft
import atrium.core.conversation.DraftAttachment
import atrium.core.server.ChatContext
import atrium.core.server.FileAttachment
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.round

/** What the meter shows: the server's measure of the path plus the client's estimate of the unsent draft. */
data class Meter(
    /** The model's context window; null when unknown. */
    val window: Int?,
    /** Window minus the reply reserve; null when the window is unknown. */
    val budget: Int?,
    val reserve: Int,
    /** The server's measure without the draft (system, summary, history, attachments, tools). */
    val used: Int,
    /** The draft's text (rule 18). */
    val draft: Int,
    /** The draft's attachments. */
    val attachments: Int,
    /** [used] + [draft] + [attachments]. */
    val total: Int,
    /** [total] of [budget] in percent; null when the window is unknown. */
    val percent: Double?,
    /** The reply after this draft will summarise older messages. */
    val willSummarize: Boolean,
    /** The reply after this draft will leave the oldest messages out (summaries off, or nothing left to summarise). */
    val willDrop: Boolean,
    /** Every count is exact (the draft never is, so this says it of the server's part). */
    val exact: Boolean,
)

/**
 * The context meter's arithmetic (features/context-usage.md rules 17–18). The server measures the path
 * (`GET /chats/{id}/context`); the client adds `ceil(draft.length / 4) + 4` tokens for the draft (UTF-16 length, a
 * JavaScript string's), 800 per attached image, and its own estimate for other attachments: text files by their size
 * (4 bytes per token), anything the server reads or searches as five passages of 400 tokens.
 */
object ContextLogic {
    const val IMAGE_TOKENS = 800
    const val FRAMING_TOKENS = 4
    const val RETRIEVAL_TOKENS = 5 * 400

    /** Text files at most this large go into the context whole (the server's default for `auto` mode is near it). */
    private const val WHOLE_TEXT_TOKENS = 8_000

    private val TEXT_TYPES = listOf("text/", "application/json", "application/xml", "application/x-yaml", "application/yaml")

    /** The draft's text: `ceil(length / 4) + 4`, nothing for an empty draft. */
    fun draftTokens(
        text: String,
        hasAttachments: Boolean = false,
    ): Int = if (text.isEmpty() && !hasAttachments) 0 else ceil(text.length / 4.0).toInt() + FRAMING_TOKENS

    /** One attachment of the draft, estimated. */
    fun attachmentTokens(a: DraftAttachment): Int {
        if (a.status == DraftAttachment.Status.Failed) return 0
        val file = a.attachment as? FileAttachment
        val type = a.mediaType.ifEmpty { file?.mediaType.orEmpty() }
        val size = a.sizeBytes.takeIf { it > 0 } ?: file?.sizeBytes?.toDouble() ?: 0.0
        return when {
            type.startsWith("image/") -> IMAGE_TOKENS
            a.attachment != null && file == null -> RETRIEVAL_TOKENS
            TEXT_TYPES.any { type.startsWith(it) } && size > 0 -> min(ceil(size / 4).toInt(), WHOLE_TEXT_TOKENS)
            else -> RETRIEVAL_TOKENS
        }
    }

    /** The reply reserve of a model without a measure (a new chat): min(4,096, window ÷ 4) (rule 17). */
    fun reserveFor(window: Int): Int = min(4096, window / 4)

    /**
     * The meter for [context] (null: a chat with nothing on the server yet, measured from [window] alone) and the
     * [draft] being written. [summariesOn] is the chat's switch for a new chat (the server says it otherwise).
     */
    fun meter(
        context: ChatContext?,
        window: Int?,
        draft: Draft,
        triggerPercent: Int = 80,
        summariesOn: Boolean = true,
    ): Meter {
        val draftT = draftTokens(draft.text, draft.attachments.isNotEmpty())
        val attachT = draft.attachments.sumOf { attachmentTokens(it) }
        val win = context?.window ?: window
        val reserve = context?.reserve ?: win?.let { reserveFor(it) } ?: 0
        val budget = if (context != null) context.budget else win?.let { it - reserve }
        val used = context?.used ?: 0
        val total = used + draftT + attachT
        val percent = budget?.takeIf { it > 0 }?.let { round(total * 1000.0 / it) / 10 }
        val trigger = context?.triggerPercent ?: triggerPercent
        val on = context?.summaryEnabled ?: summariesOn
        val sent = context?.historyMessages?.sent ?: 0
        // Older messages beyond the two kept turns (rule 20); the server's own verdict counts too.
        val canSummarize = context?.nextAction == "summarize" || sent > 4
        val overTrigger = budget != null && total * 100.0 > budget.toDouble() * trigger
        val overBudget = budget != null && total > budget
        val willSummarize = on && overTrigger && canSummarize
        return Meter(
            window = win,
            budget = budget,
            reserve = reserve,
            used = used,
            draft = draftT,
            attachments = attachT,
            total = total,
            percent = percent,
            willSummarize = willSummarize,
            willDrop = !willSummarize && (context?.nextAction == "drop_oldest" || overBudget),
            exact = context?.exact ?: false,
        )
    }

    /** Short token counts for the meter: 950, "1.2k", "41k", "262k", "1M", "1.5M". */
    fun compact(n: Int): String =
        when {
            n < 1000 -> n.toString()
            n < 10_000 -> "${(round(n / 100.0) / 10).toString().removeSuffix(".0")}k"
            n < 999_500 -> "${round(n / 1000.0).toLong()}k"
            else -> "${(round(n / 100_000.0) / 10).toString().removeSuffix(".0")}M"
        }

    /** The ring's level: `ok` below 60 %, `warn` up to the trigger, `full` past it (or past the budget). */
    fun level(m: Meter): String =
        when {
            m.percent == null -> "unknown"
            m.willSummarize || m.willDrop || m.percent >= 100 -> "full"
            m.percent >= 60 -> "warn"
            else -> "ok"
        }
}

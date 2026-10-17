package atrium.features.chatthread

import atrium.core.conversation.ConversationState
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.session.ModelCatalog
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import atrium.core.ui.toastError
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState
import web.html.ButtonType

/** Where the thread shows "Earlier messages summarised": after [coversUpTo], with what it saved. */
data class SummaryMark(
    val coversUpTo: String,
    val covered: Int,
    val saved: Int,
)

/**
 * The summary the open path uses: the last measure of the path (`ChatContext.summary`) once it is for the leaf on
 * screen; until then (a reply being written, or just finished) the one its run just made (`context.summarized`).
 */
fun summaryMark(
    state: ConversationState,
    context: ContextState,
    writing: Boolean,
): SummaryMark? {
    val live =
        state.runs.values
            .flatMap { it.summaries.values }
            .lastOrNull()
            ?.let { SummaryMark(it.coversUpToMessageId, it.coveredMessages, it.tokensBefore - it.tokensAfter) }
    val ctx = context.context?.takeIf { it.chatId == state.chatId } ?: return live
    val measured = ctx.summary?.let { SummaryMark(it.coversUpToMessageId, it.coveredMessages, it.tokensSaved) }
    val current = !writing && ctx.leafId != null && ctx.leafId == state.leafId
    return if (current) measured else live ?: measured
}

external interface SummaryDividerProps : Props {
    var mark: SummaryMark
}

/** Whether the summary dialog is open (one per page: the divider it is opened from moves when the summary changes). */
object SummaryDialogOpen : Store<Boolean>(false)

/** The summary dialog of the page, while [SummaryDialogOpen]. */
val SummaryDialogHost =
    FC<Props>("ChatThreadSummaryDialogHost") {
        val open = useStore(SummaryDialogOpen)
        if (open) SummaryDialog { onClose = { SummaryDialogOpen.set(false) } }
    }

/** A quiet line in the thread: "Earlier messages summarised · saved 38k tokens · View". */
val SummaryDivider =
    FC<SummaryDividerProps>("ChatThreadSummaryDivider") { props ->
        div {
            className = cx("chat-thread-summary")
            asDynamic()["data-testid"] = "summary-divider"
            asDynamic()["data-covers"] = props.mark.coversUpTo
            span {
                className = cx("chat-thread-summary-line")
                ariaHidden = true
            }
            span {
                className = cx("chat-thread-summary-text")
                Icon {
                    name = IconName.Book
                    size = 13
                }
                span { +t("chat-thread.summary.mark", "Earlier messages summarised") }
                if (props.mark.saved > 0) {
                    span {
                        className = cx("chat-thread-summary-saved")
                        asDynamic()["data-testid"] = "summary-saved"
                        +t("chat-thread.summary.saved", "saved {n} tokens", "n" to ContextLogic.compact(props.mark.saved))
                    }
                }
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("chat-thread-summary-view")
                    asDynamic()["data-testid"] = "summary-view"
                    ariaLabel = t("chat-thread.summary.view-label", "View the summary of earlier messages")
                    onClick = { SummaryDialogOpen.set(true) }
                    +t("chat-thread.summary.view", "View")
                }
            }
            span {
                className = cx("chat-thread-summary-line")
                ariaHidden = true
            }
        }
    }

external interface SummaryDialogProps : Props {
    var onClose: () -> Unit
}

/** The summary in use on this path, with Refresh (summarise again now), Clear (delete every summary) and the switch. */
val SummaryDialog =
    FC<SummaryDialogProps>("ChatThreadSummaryDialog") { props ->
        val ctx = useStore(ContextStore)
        val thread = useStore(ThreadStore.instance.state)
        useStore(ModelCatalog)
        val (clearing, setClearing) = useState(false)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (saving, setSaving) = useState(false)
        // The path in view (a reply finished meanwhile, a branch switched): its summaries.
        useEffect(ctx.key) { ContextStore.loadSummaries() }
        val list = ctx.summaries
        val current = list?.firstOrNull { it.inUse } ?: list?.firstOrNull()
        val summariesOn = thread.chat?.contextSummaryEnabled ?: true
        Modal {
            open = true
            title = t("chat-thread.summary.title", "Summary of earlier messages")
            onClose = props.onClose
            testId = "summary-dialog"
            wide = true
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Danger
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        testId = "summary-clear"
                        disabled = ctx.working || list.isNullOrEmpty()
                        onClick = { setClearing(true) }
                        +t("chat-thread.summary.clear", "Clear")
                    }
                    span { className = cx("spacer") }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        testId = "summary-refresh"
                        loading = ctx.working
                        onClick = {
                            setProblem(null)
                            ContextStore.refreshSummary { e ->
                                if (e == null) {
                                    toast(t("chat-thread.summary.refreshed", "Summarised again"), ToastKind.Ok)
                                } else {
                                    setProblem(e)
                                }
                            }
                        }
                        +t("chat-thread.summary.refresh", "Refresh")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        testId = "summary-close"
                        onClick = { props.onClose() }
                        +t("chat-thread.summary.close", "Close")
                    }
                }
            div {
                className = cx("chat-thread-summary-dialog")
                when {
                    list == null -> {
                        Skeleton { lines = 4 }
                    }

                    current == null -> {
                        p {
                            className = cx("chat-thread-summary-empty")
                            asDynamic()["data-testid"] = "summary-none"
                            +t(
                                "chat-thread.summary.none",
                                "No summary is in use. The next reply summarises older messages again when the conversation needs it.",
                            )
                        }
                    }

                    else -> {
                        p {
                            className = cx("chat-thread-summary-meta")
                            asDynamic()["data-testid"] = "summary-meta"
                            +t(
                                "chat-thread.summary.meta",
                                "Stands for {n} messages · {before} → {after} tokens · by {model} · {when}",
                                "n" to current.coveredMessages,
                                "before" to number(current.tokensBefore),
                                "after" to number(current.tokenCount),
                                "model" to (ModelCatalog.byId(current.modelId)?.name ?: current.modelId),
                                "when" to Format.age(Format.epochSeconds(current.createdAt)),
                            )
                        }
                        div {
                            className = cx("chat-thread-summary-body")
                            asDynamic()["data-testid"] = "summary-text"
                            asDynamic()["data-summary-id"] = current.id
                            tabIndex = 0
                            ariaLabel = t("chat-thread.summary.text", "Summary text")
                            +current.text
                        }
                        if (list.size > 1) {
                            p {
                                className = cx("chat-thread-summary-meta")
                                +t("chat-thread.summary.older", "{n} older summaries of this path are kept.", "n" to (list.size - 1))
                            }
                        }
                    }
                }
                if (problem != null) {
                    div {
                        asDynamic()["data-testid"] = "summary-problem"
                        Notice {
                            kind = if (problem.code == "runs.nothing_to_summarize") NoticeKind.Plain else NoticeKind.Error
                            +if (problem.code == "runs.nothing_to_summarize") {
                                t("chat-thread.summary.nothing", "There is nothing older to summarise yet.")
                            } else {
                                problem.text
                            }
                        }
                    }
                }
                div {
                    className = cx("chat-thread-summary-switch")
                    asDynamic()["data-testid"] = "summary-auto"
                    Toggle {
                        label = t("chat-thread.ctx.auto", "Summarise older messages automatically")
                        checked = summariesOn
                        disabled = saving
                        onChange = { on ->
                            setSaving(true)
                            ContextStore.setSummaries(ThreadStore.instance, on) { e ->
                                setSaving(false)
                                if (e != null) toastError(e)
                            }
                        }
                    }
                    p {
                        className = cx("chat-thread-summary-meta")
                        +t(
                            "chat-thread.summary.auto-hint",
                            "Off: when the conversation no longer fits, the oldest messages are left out instead.",
                        )
                    }
                }
            }
        }
        ConfirmDialog {
            open = clearing
            title = t("chat-thread.summary.clear-title", "Clear the summaries?")
            message =
                t(
                    "chat-thread.summary.clear-body",
                    "Every summary of this chat is deleted. The next reply measures again and may summarise anew.",
                )
            confirmLabel = t("chat-thread.summary.clear", "Clear")
            danger = true
            onCancel = { setClearing(false) }
            onConfirm = {
                setClearing(false)
                ContextStore.clearSummaries { e -> if (e != null) setProblem(e) }
            }
        }
    }

/** 12345 → "12,345". */
internal fun number(n: Int): String = n.asDynamic().toLocaleString("en-US").unsafeCast<String>()

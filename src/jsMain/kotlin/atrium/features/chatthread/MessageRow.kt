package atrium.features.chatthread

import atrium.app.Seams
import atrium.core.conversation.Draft
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.js.browser
import atrium.core.runs.CodeConsent
import atrium.core.runs.CodeDecision
import atrium.core.runs.RunWarning
import atrium.core.server.Message
import atrium.core.server.MessageProgressEvent
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.RunInputRequest
import atrium.core.server.Usage
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.memo
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLSpanElement
import web.html.HTMLTextAreaElement

/** What the signed-in user may do to messages (permissions.md §3, `chat.*`). */
data class Rights(
    val edit: Boolean,
    val delete: Boolean,
    val regenerate: Boolean,
    val continueReply: Boolean,
)

external interface MessageRowProps : Props {
    var message: Message
    var streaming: Boolean
    var chatId: String?

    /** Versions of this message (its parent's children), itself included; one entry when there are none. */
    var versions: List<String>

    /** Some reply of the chat is being written: actions that change the tree wait. */
    var busy: Boolean

    /** The last message of the branch (its actions stay visible; follow-ups show under it). */
    var last: Boolean

    /** Far from the end of the thread: the browser may skip laying it out while off screen. */
    var far: Boolean
    var rights: Rights
    var temporary: Boolean

    /** Marked as being written, but nothing is writing it (the run is gone). */
    var interrupted: Boolean

    /** Raw argument JSON of its tool calls being written. */
    var argumentDrafts: Map<String, String>?

    /** The latest cold-start progress event of this reply (null otherwise). */
    var progress: MessageProgressEvent?

    /** Tool confirmations waiting for the user. */
    var inputs: List<RunInputRequest>

    /** Things the run skipped (`message.warning`). */
    var warnings: List<RunWarning>

    /** The other replies of the same multi-model run, this one included (empty: none). */
    var compare: List<Message>

    /** The chat's currency for reply costs (null while costs are hidden from this user). */
    var currency: String?

    /** Automatic summaries are on for this chat (the wording of `context_truncated` warnings). */
    var summariesOn: Boolean
}

/**
 * One message of the thread. Memoised: the props are the message object (replaced only when that message changes),
 * stable lists and primitives, so a streaming reply re-renders itself and nothing else.
 */
val MessageRow =
    memo(
        FC<MessageRowProps>("ChatThreadMessage") { props ->
            if (props.message.role == MessageRole.User) UserMessage { copyFrom(props) } else AssistantMessage { copyFrom(props) }
        },
    )

private fun MessageRowProps.copyFrom(p: MessageRowProps) {
    message = p.message
    streaming = p.streaming
    chatId = p.chatId
    versions = p.versions
    busy = p.busy
    last = p.last
    far = p.far
    rights = p.rights
    temporary = p.temporary
    interrupted = p.interrupted
    argumentDrafts = p.argumentDrafts
    progress = p.progress
    inputs = p.inputs
    warnings = p.warnings
    compare = p.compare
    currency = p.currency
    summariesOn = p.summariesOn
}

private val UserMessage =
    FC<MessageRowProps>("ChatThreadUserMessage") { props ->
        val m = props.message
        val (editing, setEditing) = useState(false)
        div {
            className = cx("chat-thread-msg", "chat-thread-msg--user", "chat-thread-msg--far".takeIf { props.far })
            asDynamic()["data-testid"] = "message-user"
            asDynamic()["data-message-id"] = m.id
            if (editing) {
                EditForm {
                    message = m
                    question = true
                    canResend = true
                    canSave = true
                    onDone = { setEditing(false) }
                }
            } else {
                div {
                    className = cx("chat-thread-bubble")
                    asDynamic()["data-testid"] = "message-user-text"
                    +m.content
                }
                Attachments { message = m }
                div {
                    className = cx("chat-thread-actions", "chat-thread-actions--user", "chat-thread-actions--shown".takeIf { props.last })
                    if (m.edited) EditedMark {}
                    Versions { copyFrom(props) }
                    if (props.rights.edit) {
                        IconButton {
                            icon = IconName.Pencil
                            label = t("chat-thread.edit", "Edit")
                            size = ButtonSize.Sm
                            disabled = props.busy
                            testId = "message-edit"
                            onClick = { setEditing(true) }
                        }
                    }
                    CopyButton { message = m }
                    if (props.rights.delete) {
                        IconButton {
                            icon = IconName.Trash
                            label = t("chat-thread.delete", "Delete")
                            size = ButtonSize.Sm
                            disabled = props.busy
                            testId = "message-delete"
                            onClick = { ThreadStore.instance.askDelete(m.id) }
                        }
                    }
                }
            }
        }
    }

private val AssistantMessage =
    FC<MessageRowProps>("ChatThreadAssistantMessage") { props ->
        val m = props.message
        val (editing, setEditing) = useState(false)
        if (props.compare.size > 1) {
            CompareRow { copyFrom(props) }
            return@FC
        }
        div {
            className = cx("chat-thread-msg", "chat-thread-msg--ai", "chat-thread-msg--far".takeIf { props.far })
            asDynamic()["data-testid"] = "message-assistant"
            asDynamic()["data-message-id"] = m.id
            asDynamic()["data-status"] = if (props.interrupted) "interrupted" else m.status.value
            asDynamic()["data-streaming"] = props.streaming.toString()
            if (props.streaming) ariaBusy = true
            if (editing) {
                EditForm {
                    message = m
                    question = false
                    canResend = false
                    canSave = true
                    onDone = { setEditing(false) }
                }
            } else {
                Seams.messageView {
                    message = m
                    streaming = props.streaming
                    chatId = props.chatId
                    argumentDrafts = props.argumentDrafts
                    progress = props.progress
                }
            }
            Warnings {
                warnings = props.warnings
                summariesOn = props.summariesOn
            }
            for (input in props.inputs) {
                if (input.kind == "browser_code") {
                    CodeConfirmation {
                        key = react.Key(input.id)
                        request = input
                    }
                } else {
                    Confirmation {
                        key = react.Key(input.id)
                        request = input
                    }
                }
            }
            div {
                className = cx("chat-thread-meta")
                span {
                    className = cx("chat-thread-model")
                    asDynamic()["data-testid"] = "message-model"
                    +modelLabel(m)
                }
                StateLabel { copyFrom(props) }
                div {
                    className = cx("chat-thread-actions", "chat-thread-actions--shown".takeIf { props.last })
                    Versions { copyFrom(props) }
                    if (!props.streaming) {
                        CopyButton { message = m }
                        for (action in Seams.replyActions) {
                            action.component {
                                key = react.Key(action.id)
                                message = m
                                chatId = props.chatId
                            }
                        }
                        m.usage?.let { u ->
                            UsageButton {
                                usage = u
                                currency = props.currency
                            }
                        }
                        if (props.rights.continueReply && !props.temporary && ThreadLogic.canContinue(m)) {
                            IconButton {
                                icon = IconName.Right
                                label = t("chat-thread.continue", "Continue")
                                size = ButtonSize.Sm
                                disabled = props.busy
                                testId = "message-continue"
                                onClick = {
                                    ThreadStore.instance.continueReply(m.id)
                                    FocusAfter.composer()
                                }
                            }
                        }
                        if (props.rights.regenerate) {
                            IconButton {
                                icon = IconName.Refresh
                                label = t("chat-thread.regenerate", "Regenerate")
                                size = ButtonSize.Sm
                                disabled = props.busy
                                testId = "message-regenerate"
                                onClick = {
                                    ThreadStore.instance.regenerate(m.id)
                                    // This button goes with the old answer: keep the focus in reach of Stop.
                                    FocusAfter.composer()
                                }
                            }
                        }
                        if (props.rights.edit && m.content.isNotBlank()) {
                            IconButton {
                                icon = IconName.Pencil
                                label = t("chat-thread.edit-answer", "Edit answer")
                                size = ButtonSize.Sm
                                disabled = props.busy
                                testId = "message-edit"
                                onClick = { setEditing(true) }
                            }
                        }
                        if (props.rights.delete) {
                            IconButton {
                                icon = IconName.Trash
                                label = t("chat-thread.delete", "Delete")
                                size = ButtonSize.Sm
                                disabled = props.busy
                                testId = "message-delete"
                                onClick = { ThreadStore.instance.askDelete(m.id) }
                            }
                        }
                    }
                }
            }
            if (props.last && !props.streaming && m.followUps.isNotEmpty()) {
                FollowUps { message = m }
            }
        }
    }

/** Several models answered the same question: their replies side by side; one of them carries the conversation on. */
private val CompareRow =
    FC<MessageRowProps>("ChatThreadCompare") { props ->
        val shown = props.message
        div {
            className = cx("chat-thread-msg", "chat-thread-msg--ai", "chat-thread-compare")
            asDynamic()["data-testid"] = "message-compare"
            role = role("group")
            ariaLabel = t("chat-thread.compare", "Answers from {n} models", "n" to props.compare.size)
            div {
                className = cx("chat-thread-compare-grid")
                for (r in props.compare) {
                    val selected = r.id == shown.id
                    val writing = props.busy && (r.status == MessageStatus.Streaming || r.status == MessageStatus.Pending)
                    div {
                        key = react.Key(r.id)
                        className = cx("chat-thread-compare-col", "chat-thread-compare-col--selected".takeIf { selected })
                        asDynamic()["data-testid"] = "message-assistant"
                        asDynamic()["data-message-id"] = r.id
                        asDynamic()["data-status"] = r.status.value
                        if (writing) ariaBusy = true
                        div {
                            className = cx("chat-thread-compare-head")
                            span {
                                className = cx("chat-thread-model")
                                asDynamic()["data-testid"] = "message-model"
                                +modelLabel(r)
                            }
                            if (selected) {
                                span {
                                    className = cx("ui-tag", "ui-tag--muted", "chat-thread-compare-tag")
                                    +t("chat-thread.compare-selected", "continues")
                                }
                            }
                        }
                        Seams.messageView {
                            message = r
                            streaming = writing
                            chatId = props.chatId
                            argumentDrafts = props.argumentDrafts
                            progress = if (selected) props.progress else null
                        }
                        div {
                            className = cx("chat-thread-actions", "chat-thread-actions--shown")
                            if (!props.busy) {
                                CopyButton { message = r }
                                for (action in Seams.replyActions) {
                                    action.component {
                                        key = react.Key(action.id)
                                        message = r
                                        chatId = props.chatId
                                    }
                                }
                                if (!selected && !props.temporary) {
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        icon = IconName.Check
                                        testId = "compare-choose"
                                        onClick = { ThreadStore.instance.switchBranch(r.id) }
                                        +t("chat-thread.compare-choose", "Continue with this")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Warnings {
                warnings = props.warnings
                summariesOn = props.summariesOn
            }
            for (input in props.inputs) {
                if (input.kind == "browser_code") {
                    CodeConfirmation {
                        key = react.Key(input.id)
                        request = input
                    }
                } else {
                    Confirmation {
                        key = react.Key(input.id)
                        request = input
                    }
                }
            }
            if (props.last && !props.busy && shown.followUps.isNotEmpty()) {
                FollowUps { message = shown }
            }
        }
    }

/** "model name" for a reply: the model's current name if it is still listed, else the name stored with it. */
fun modelLabel(m: Message): String =
    ModelCatalog.byId(m.model)?.name ?: m.modelName ?: m.model ?: t("chat-thread.unknown-model", "unknown model")

/** The reply's state next to its model: writing, stopped, interrupted, failed, edited. */
private val StateLabel =
    FC<MessageRowProps>("ChatThreadState") { props ->
        val m = props.message
        val text =
            when {
                props.streaming && props.inputs.isNotEmpty() -> t("chat-thread.waiting", "waiting for you")
                props.streaming -> t("chat-thread.streaming", "writing…")
                props.interrupted -> t("chat-thread.interrupted", "interrupted")
                m.status == MessageStatus.Cancelled -> t("chat-thread.stopped", "stopped")
                m.status == MessageStatus.Failed -> t("chat-thread.failed", "failed")
                else -> null
            }
        if (text != null) {
            span {
                className = cx("chat-thread-live", "chat-thread-live--${m.status.value}")
                asDynamic()["data-testid"] = "message-state"
                +text
            }
        }
        if (m.edited) EditedMark {}
    }

private val EditedMark =
    FC<Props>("ChatThreadEdited") {
        span {
            className = cx("chat-thread-edited")
            asDynamic()["data-testid"] = "message-edited"
            +t("chat-thread.edited", "edited")
        }
    }

private external interface WarningsProps : Props {
    var warnings: List<RunWarning>
    var summariesOn: Boolean
}

/** What the run skipped for this reply ("Web search is not available for this reply."). */
private val Warnings =
    FC<WarningsProps>("ChatThreadWarnings") { props ->
        if (props.warnings.isEmpty()) return@FC
        div {
            className = cx("chat-thread-warnings")
            asDynamic()["data-testid"] = "message-warnings"
            for ((i, w) in props.warnings.distinct().withIndex()) {
                div {
                    key = react.Key("w$i")
                    className = cx("chat-thread-warning")
                    asDynamic()["data-code"] = w.code
                    Icon {
                        name = IconName.Info
                        size = 14
                    }
                    span { +warningText(w, props.summariesOn) }
                }
            }
        }
    }

/**
 * A warning in our words where we know the code; the server's detail otherwise. `context_truncated` says why the
 * oldest messages were left out: the summary failed (features/context-usage.md rule 25), summaries are off for the
 * chat (rule 19), or even the summary left too little room.
 */
fun warningText(
    w: RunWarning,
    summariesOn: Boolean = true,
): String =
    when (w.code) {
        "context_truncated" -> {
            when {
                w.detail.contains("summar", ignoreCase = true) -> {
                    t(
                        "chat-thread.warn.summary-failed",
                        "Summarising earlier messages failed, so the oldest messages were left out of this reply.",
                    )
                }

                !summariesOn -> {
                    t(
                        "chat-thread.warn.truncated-off",
                        "The conversation was too long for this model: the oldest messages were left out. " +
                            "Automatic summaries are off for this chat.",
                    )
                }

                else -> {
                    t(
                        "chat-thread.warn.truncated",
                        "The conversation was too long for this model: the oldest messages were left out.",
                    )
                }
            }
        }

        "models.no_vision" -> {
            t("chat-thread.warn.vision", "This model can't see images: they were left out.")
        }

        else -> {
            w.detail.ifBlank { w.code.replace('_', ' ') }
        }
    }

private external interface ConfirmationProps : Props {
    var request: RunInputRequest
}

/** A tool waits for the user's go-ahead (streaming.md §7): Allow (optionally for the rest of the reply) or Deny. */
private val Confirmation =
    FC<ConfirmationProps>("ChatThreadConfirmation") { props ->
        val r = props.request
        val (always, setAlways) = useState(false)
        val (sent, setSent) = useState(false)
        div {
            className = cx("chat-thread-confirm")
            role = role("group")
            ariaLabel = t("chat-thread.confirm-label", "Approval needed")
            asDynamic()["data-testid"] = "tool-confirmation"
            div {
                className = cx("chat-thread-confirm-head")
                Icon { name = IconName.Shield }
                span {
                    className = cx("chat-thread-confirm-prompt")
                    +r.prompt.ifBlank { t("chat-thread.confirm-default", "Allow this tool to run?") }
                }
            }
            val args = r.payload["arguments"]?.toString()
            if (!args.isNullOrBlank() && args != "{}") {
                div {
                    className = cx("chat-thread-confirm-args")
                    tabIndex = 0
                    ariaLabel = t("chat-thread.confirm-args", "What it will send")
                    +args
                }
            }
            div {
                className = cx("chat-thread-confirm-bar")
                Toggle {
                    label = t("chat-thread.confirm-always", "Allow for the rest of this reply")
                    checked = always
                    onChange = { setAlways(it) }
                }
                span { className = cx("spacer") }
                Button {
                    size = ButtonSize.Sm
                    variant = ButtonVariant.Ghost
                    disabled = sent
                    testId = "tool-deny"
                    onClick = {
                        setSent(true)
                        ThreadStore.instance.answer(r, approve = false, alwaysAllow = false)
                    }
                    +t("chat-thread.confirm-deny", "Deny")
                }
                Button {
                    size = ButtonSize.Sm
                    variant = ButtonVariant.Primary
                    disabled = sent
                    testId = "tool-allow"
                    onClick = {
                        setSent(true)
                        ThreadStore.instance.answer(r, approve = true, alwaysAllow = always)
                    }
                    +t("chat-thread.confirm-allow", "Allow")
                }
            }
        }
    }

/**
 * The model wants to run code in the browser (a `browser_code` request, asked by [CodeConsent]): Run, Always for this
 * chat, or Don't run. The code is shown as it will run; it runs in a sandbox without the user's session.
 */
private val CodeConfirmation =
    FC<ConfirmationProps>("ChatThreadCodeConfirmation") { props ->
        val r = props.request
        val question = useStore(CodeConsent)[r.id]
        val (sent, setSent) = useState(false)
        if (question == null) return@FC
        val decide = { d: CodeDecision ->
            setSent(true)
            CodeConsent.decide(r.id, d)
        }
        div {
            className = cx("chat-thread-confirm", "chat-thread-confirm--code")
            role = role("group")
            ariaLabel = t("chat-thread.code-label", "Run code in your browser?")
            asDynamic()["data-testid"] = "code-confirmation"
            div {
                className = cx("chat-thread-confirm-head")
                Icon { name = IconName.Terminal }
                span {
                    className = cx("chat-thread-confirm-prompt")
                    +t(
                        "chat-thread.code-prompt",
                        "The model wants to run this {language} code in your browser. It runs in a sandbox, without access to your account.",
                        "language" to question.language.replaceFirstChar { it.uppercase() },
                    )
                }
            }
            div {
                className = cx("chat-thread-confirm-args", "chat-thread-confirm-code")
                tabIndex = 0
                ariaLabel = t("chat-thread.code-code", "The code")
                asDynamic()["data-testid"] = "code-confirmation-code"
                +question.code
            }
            div {
                className = cx("chat-thread-confirm-bar")
                span { className = cx("spacer") }
                Button {
                    size = ButtonSize.Sm
                    variant = ButtonVariant.Ghost
                    disabled = sent
                    testId = "code-dont-run"
                    onClick = { decide(CodeDecision.DontRun) }
                    +t("chat-thread.code-dont", "Don't run")
                }
                Button {
                    size = ButtonSize.Sm
                    variant = ButtonVariant.Secondary
                    disabled = sent
                    testId = "code-always"
                    onClick = { decide(CodeDecision.AlwaysForChat) }
                    +t("chat-thread.code-always", "Always for this chat")
                }
                Button {
                    size = ButtonSize.Sm
                    variant = ButtonVariant.Primary
                    disabled = sent
                    testId = "code-run"
                    onClick = { decide(CodeDecision.Run) }
                    +t("chat-thread.code-run", "Run")
                }
            }
        }
    }

/** Where the focus goes when the control that had it goes away with the message it belonged to. */
private object FocusAfter {
    /** The message whose version controls take the focus when they mount (its id), and which of the two. */
    var sibling: Pair<String, String>? = null

    /** The composer's text field (the only text field in this feature's dock). */
    fun composer() {
        val el: dynamic = browser.document.querySelector(".chat-layout-dock textarea")
        el?.focus()
    }
}

/** "‹ 2/3 ›": switch between versions of a question or an answer (the choice is saved as the chat's branch). */
private val Versions =
    FC<MessageRowProps>("ChatThreadVersions") { props ->
        val group = useRef<web.html.HTMLDivElement>(null)
        val pos = ThreadLogic.position(props.versions, props.message.id)
        // Switching shows another message (another row): its controls take over the focus from the old ones.
        useEffect(props.message.id, pos?.second) {
            val (id, testId) = FocusAfter.sibling ?: return@useEffect
            if (id != props.message.id) return@useEffect
            FocusAfter.sibling = null
            val el: dynamic = group.current?.asDynamic()?.querySelector("[data-testid=\"$testId\"]")
            el?.focus()
        }
        if (pos == null || props.temporary) return@FC
        val (index, count) = pos
        val isUser = props.message.role == MessageRole.User
        val what = if (isUser) t("chat-thread.version", "version") else t("chat-thread.answer", "answer")

        fun go(delta: Int) {
            val target = props.versions.getOrNull(index - 1 + delta) ?: return
            val next = index + delta
            // The same button, unless the new version is the first or the last (then that button is disabled).
            val keep = if (delta < 0) next > 1 else next < count
            FocusAfter.sibling = target to if ((delta < 0) == keep) "sibling-prev" else "sibling-next"
            ThreadStore.instance.switchBranch(target)
        }
        div {
            this.ref = group
            className = cx("chat-thread-siblings")
            role = role("group")
            ariaLabel =
                if (isUser) t("chat-thread.versions", "Versions of this message") else t("chat-thread.answers", "Answers to this message")
            asDynamic()["data-testid"] = "message-siblings"
            IconButton {
                icon = IconName.Left
                label = t("chat-thread.previous", "Previous {what}", "what" to what)
                size = ButtonSize.Sm
                disabled = props.busy || index <= 1
                testId = "sibling-prev"
                onClick = { go(-1) }
            }
            span {
                className = cx("chat-thread-sibling-pos")
                asDynamic()["data-testid"] = "sibling-position"
                +"$index/$count"
            }
            IconButton {
                icon = IconName.Right
                label = t("chat-thread.next", "Next {what}", "what" to what)
                size = ButtonSize.Sm
                disabled = props.busy || index >= count
                testId = "sibling-next"
                onClick = { go(1) }
            }
        }
    }

external interface MessageProps : Props {
    var message: Message
}

/** What the user attached to a question: files, knowledge, notes, web pages. */
private val Attachments =
    FC<MessageProps>("ChatThreadAttachments") { props ->
        val list = props.message.attachments
        if (list.isEmpty()) return@FC
        div {
            className = cx("chat-thread-files")
            asDynamic()["data-testid"] = "message-attachments"
            for ((i, a) in list.withIndex()) {
                val deleted = ThreadLogic.attachmentDeleted(a)
                span {
                    key = react.Key("$i")
                    className = cx("ui-chip", "ui-chip--sm", "chat-thread-file", "chat-thread-file--gone".takeIf { deleted })
                    asDynamic()["data-testid"] = "message-attachment"
                    title = if (deleted) t("chat-thread.attachment-gone", "No longer available") else ThreadLogic.attachmentName(a)
                    Icon {
                        name =
                            when (a) {
                                is atrium.core.server.KnowledgeAttachment -> {
                                    IconName.Book
                                }

                                is atrium.core.server.NoteAttachment -> {
                                    IconName.Note
                                }

                                is atrium.core.server.WebPageAttachment -> {
                                    IconName.Globe
                                }

                                is atrium.core.server.FileAttachment -> {
                                    if (a.mediaType?.startsWith("image/") ==
                                        true
                                    ) {
                                        IconName.Image
                                    } else {
                                        IconName.Clip
                                    }
                                }

                                else -> {
                                    IconName.Clip
                                }
                            }
                    }
                    span {
                        className = cx("truncate")
                        +ThreadLogic.attachmentName(a)
                    }
                }
            }
        }
    }

private val CopyButton =
    FC<MessageProps>("ChatThreadCopy") { props ->
        val (copied, setCopied) = useState(false)
        useEffect(copied) {
            if (copied) {
                delay(1500)
                setCopied(false)
            }
        }
        IconButton {
            icon = if (copied) IconName.Check else IconName.Copy
            label = if (copied) t("chat-thread.copied", "Copied") else t("chat-thread.copy", "Copy")
            size = ButtonSize.Sm
            testId = "message-copy"
            onClick = {
                AppScope.launch {
                    if (Clipboard.copy(ThreadLogic.copyText(props.message))) {
                        setCopied(true)
                        toast(t("chat-thread.copied-toast", "Copied to the clipboard"), ToastKind.Ok)
                    } else {
                        toast(t("chat-thread.copy-failed", "Couldn't copy. Select the text and copy it instead."), ToastKind.Error)
                    }
                }
            }
        }
    }

private external interface UsageProps : Props {
    var usage: Usage

    /** The chat's currency (null: costs are hidden from this user). */
    var currency: String?
}

/** Tokens, cost and timing of a reply (`usage`, features/context-usage.md rule 9), behind an info button. */
private val UsageButton =
    FC<UsageProps>("ChatThreadUsage") { props ->
        val u = props.usage
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLSpanElement>(null)
        span {
            this.ref = anchor
            IconButton {
                icon = IconName.Info
                label = t("chat-thread.usage", "Usage")
                size = ButtonSize.Sm
                hasPopup = true
                expanded = open
                testId = "message-usage"
                onClick = { setOpen(!open) }
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.TopStart
            ariaLabel = t("chat-thread.usage", "Usage")
            extraClass = "chat-thread-usage"
            dl {
                className = cx("chat-thread-usage-list")
                asDynamic()["data-testid"] = "usage-details"

                fun row(
                    name: String,
                    value: String,
                ) {
                    div {
                        dt { +name }
                        dd { +value }
                    }
                }
                row(t("chat-thread.usage.in", "Input tokens"), number(u.inputTokens))
                row(t("chat-thread.usage.out", "Output tokens"), number(u.outputTokens))
                u.costMicros?.let { c -> row(t("chat-thread.usage.cost", "Cost"), Format.cost(c.toLong(), props.currency)) }
                if (u.reasoningTokens > 0) row(t("chat-thread.usage.reasoning", "Reasoning tokens"), number(u.reasoningTokens))
                if (u.cachedInputTokens > 0) row(t("chat-thread.usage.cached", "Cached input"), number(u.cachedInputTokens))
                if (u.modelCalls > 1) row(t("chat-thread.usage.calls", "Model calls"), number(u.modelCalls))
                u.timeToFirstTokenMs?.let { row(t("chat-thread.usage.first", "First token"), seconds(it)) }
                u.durationMs?.let { row(t("chat-thread.usage.duration", "Duration"), seconds(it)) }
            }
            if (u.estimated) {
                div {
                    className = cx("chat-thread-usage-note")
                    +t("chat-thread.usage.estimated", "Estimated: the model's service did not report usage.")
                }
            }
        }
    }

private fun seconds(ms: Int): String = if (ms < 1000) "$ms ms" else "${(ms / 100) / 10.0} s"

external interface EditFormProps : Props {
    var message: Message

    /** A question (it can be sent again as a new version) or an answer (fixed in place only). */
    var question: Boolean
    var canResend: Boolean
    var canSave: Boolean
    var onDone: () -> Unit
}

/**
 * Edit a message: "Send" asks again with the edited question (a new version; the old branch stays); "Save" fixes the
 * text in place without asking again (chats.md rule 20).
 */
private val EditForm =
    FC<EditFormProps>("ChatThreadEdit") { props ->
        val (text, setText) = useState(props.message.content)
        val ref = useRef<HTMLTextAreaElement>(null)
        val fieldId = "edit-${props.message.id}"
        useEffect(Unit) {
            val el = ref.current.asDynamic() ?: return@useEffect
            el.focus()
            el.setSelectionRange(el.value.length, el.value.length)
        }
        useEffect(text) {
            val el = ref.current.asDynamic() ?: return@useEffect
            el.style.height = "auto"
            el.style.height = "${el.scrollHeight}px"
        }
        val changed = text.trim() != props.message.content.trim()

        fun resend() {
            if (text.isBlank()) return
            if (changed) ThreadStore.instance.editAndResend(props.message.id, text)
            props.onDone()
        }

        fun save() {
            if (text.isBlank()) return
            if (changed) ThreadStore.instance.editInPlace(props.message.id, text)
            props.onDone()
        }
        div {
            className = cx("chat-thread-edit", "chat-thread-edit--answer".takeIf { !props.question })
            asDynamic()["data-testid"] = "message-edit-form"
            label {
                htmlFor = atrium.core.ui.id(fieldId)
                className = cx("sr-only")
                +if (props.question) {
                    t(
                        "chat-thread.edit-label",
                        "Edit your message",
                    )
                } else {
                    t("chat-thread.edit-answer-label", "Edit the answer")
                }
            }
            textarea {
                this.ref = ref
                id = atrium.core.ui.id(fieldId)
                className = cx("chat-thread-edit-input")
                value = text
                rows = 2
                onChange = { e -> setText(e.target.value) }
                onKeyDown = { e ->
                    when {
                        e.key == "Escape" -> {
                            e.preventDefault()
                            e.stopPropagation()
                            props.onDone()
                        }

                        e.key == "Enter" && (e.ctrlKey || e.metaKey) -> {
                            e.preventDefault()
                            if (props.question && props.canResend) resend() else save()
                        }
                    }
                }
            }
            div {
                className = cx("chat-thread-edit-bar")
                span {
                    className = cx("chat-thread-edit-hint")
                    +if (props.question) {
                        t("chat-thread.edit-hint", "Send asks again as a new version; Save only fixes the text.")
                    } else {
                        t("chat-thread.edit-answer-hint", "Your change replaces the answer's text.")
                    }
                }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    testId = "message-edit-cancel"
                    onClick = props.onDone
                    +t("chat-thread.cancel", "Cancel")
                }
                if (props.canSave) {
                    Button {
                        variant = if (props.question) ButtonVariant.Secondary else ButtonVariant.Primary
                        size = ButtonSize.Sm
                        disabled = text.isBlank() || !changed
                        testId = "message-edit-save"
                        onClick = { save() }
                        +t("chat-thread.save", "Save")
                    }
                }
                if (props.question && props.canResend) {
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        disabled = text.isBlank()
                        testId = "message-edit-send"
                        onClick = { resend() }
                        +t("chat-thread.send", "Send")
                    }
                }
            }
        }
    }

/** The confirmation for [ThreadExtras.deleting] (one per page, so it survives layout changes). */
val DeleteDialog =
    FC<Props>("ChatThreadDelete") {
        val store = ThreadStore.instance
        val id = useStore(store.extras).deleting
        val message =
            id?.let { i ->
                store.state.value.messages
                    .firstOrNull { it.id == i }
            } ?: return@FC
        ConfirmDialog {
            open = true
            title = t("chat-thread.delete-title", "Delete this message?")
            this.message =
                if (message.role == MessageRole.User) {
                    t("chat-thread.delete-user", "The question and the answers to it are removed. What came after them stays.")
                } else {
                    t("chat-thread.delete-ai", "The answer is removed. What came after it stays.")
                }
            confirmLabel = t("chat-thread.delete", "Delete")
            danger = true
            onConfirm = { store.deleteMessage(message.id) }
            onCancel = { store.askDelete(null) }
        }
    }

/** Suggested next questions under the last answer; choosing one sends it. */
private val FollowUps =
    FC<MessageProps>("ChatThreadFollowUps") { props ->
        val items = props.message.followUps
        div {
            className = cx("chat-thread-followups")
            asDynamic()["data-testid"] = "follow-ups"
            div {
                className = cx("ui-section-label")
                id = atrium.core.ui.id("followups-${props.message.id}")
                +t("chat-thread.follow-ups", "Ask next")
            }
            div {
                className = cx("chat-thread-followup-list")
                role = role("list")
                ariaLabelledBy = atrium.core.ui.id("followups-${props.message.id}")
                for ((i, q) in items.withIndex()) {
                    div {
                        key = react.Key("$i")
                        role = role("listitem")
                        button {
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("chat-thread-followup")
                            asDynamic()["data-testid"] = "follow-up"
                            onClick = { ThreadStore.instance.send(Draft(text = q)) }
                            Icon { name = IconName.Right }
                            span { +q }
                        }
                    }
                }
            }
        }
    }

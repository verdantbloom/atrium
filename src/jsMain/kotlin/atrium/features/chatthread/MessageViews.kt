package atrium.features.chatthread

import atrium.app.Seams
import atrium.core.api.ChatMessage
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.js.browser
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.memo
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLTextAreaElement
import kotlin.js.Promise

external interface MessageRowProps : Props {
    var message: ChatMessage
    var streaming: Boolean
    var chatId: String?

    /** Position among the sibling versions (0-based) and how many there are. */
    var siblingIndex: Int
    var siblingCount: Int

    /** Some reply of the chat is streaming: actions that change the tree wait. */
    var busy: Boolean

    /** The last message of the branch (its actions stay visible). */
    var last: Boolean

    /** Far from the end of the thread: the browser may skip laying it out while off screen. */
    var far: Boolean
    var canEdit: Boolean
    var canDelete: Boolean
    var canRegenerate: Boolean
}

/**
 * One message of the thread. Memoised: props are the message object (replaced only when that message changes)
 * and primitives, so a streaming reply re-renders itself and nothing else.
 */
val MessageRow =
    memo(
        FC<MessageRowProps>("ChatThreadMessage") { props ->
            if (props.message.isUser) UserMessage { copyFrom(props) } else AssistantMessage { copyFrom(props) }
        },
    )

private fun MessageRowProps.copyFrom(p: MessageRowProps) {
    message = p.message
    streaming = p.streaming
    chatId = p.chatId
    siblingIndex = p.siblingIndex
    siblingCount = p.siblingCount
    busy = p.busy
    last = p.last
    far = p.far
    canEdit = p.canEdit
    canDelete = p.canDelete
    canRegenerate = p.canRegenerate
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
                    onDone = { setEditing(false) }
                }
            } else {
                div {
                    className = cx("chat-thread-bubble")
                    +m.content
                    Attachments { message = m }
                }
                div {
                    className = cx("chat-thread-actions", "chat-thread-actions--user", "chat-thread-actions--shown".takeIf { props.last })
                    SiblingNav { copyFrom(props) }
                    if (props.canEdit) {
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
                    if (props.canDelete) {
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
        div {
            className = cx("chat-thread-msg", "chat-thread-msg--ai", "chat-thread-msg--far".takeIf { props.far })
            asDynamic()["data-testid"] = "message-assistant"
            asDynamic()["data-message-id"] = m.id
            asDynamic()["data-streaming"] = props.streaming.toString()
            if (props.streaming) ariaBusy = true
            if (props.streaming && m.content.isEmpty() && m.output == null && m.error == null) {
                div {
                    className = cx("chat-thread-pending")
                    span { className = cx("chat-thread-dot") }
                    span { className = cx("chat-thread-dot") }
                    span { className = cx("chat-thread-dot") }
                    span {
                        className = cx("sr-only")
                        +t("chat-thread.thinking", "Waiting for the reply")
                    }
                }
            }
            Seams.messageRenderer {
                message = m
                streaming = props.streaming
                chatId = props.chatId
            }
            div {
                className = cx("chat-thread-meta")
                span {
                    className = cx("chat-thread-model")
                    asDynamic()["data-testid"] = "message-model"
                    +modelLabel(m)
                }
                if (props.streaming) {
                    span {
                        className = cx("chat-thread-live")
                        +t("chat-thread.streaming", "writing…")
                    }
                } else if (m.content.isEmpty() && m.error == null && m.done == true && m.output.isNullOrEmpty()) {
                    span {
                        className = cx("chat-thread-live")
                        +t("chat-thread.stopped", "stopped")
                    }
                }
                div {
                    className = cx("chat-thread-actions", "chat-thread-actions--shown".takeIf { props.last })
                    SiblingNav { copyFrom(props) }
                    if (!props.streaming) {
                        CopyButton { message = m }
                        for (action in Seams.messageActions) {
                            action.component {
                                key = react.Key(action.id)
                                message = m
                                chatId = props.chatId
                            }
                        }
                        ModelActions { message = m }
                        if (props.canRegenerate) {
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
                        if (props.canDelete) {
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
            if (props.last && !props.streaming && !m.followUps.isNullOrEmpty()) {
                FollowUps { message = m }
            }
        }
    }

/** "model name" for a reply: the model's display name if it is still listed, else the stored id. */
fun modelLabel(m: ChatMessage): String {
    val id = m.selectedModelId ?: m.model
    return Models.byId(id)?.name ?: m.modelName ?: id ?: t("chat-thread.unknown-model", "unknown model")
}

/** Buttons for the actions the reply's model offers (`model.actions`: `{id, name}`). */
private val ModelActions =
    FC<MessageProps>("ChatThreadModelActions") { props ->
        val models = useStore(Models)
        val actions = models.firstOrNull { it.id == props.message.model }?.actions.orEmpty()
        for (a in actions) {
            val actionId = a["id"].str ?: continue
            IconButton {
                key = react.Key(actionId)
                icon = IconName.Spark
                label = a["name"].str ?: actionId
                size = ButtonSize.Sm
                testId = "message-action"
                onClick = { ThreadStore.instance.runAction(actionId, props.message.id) }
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

private val SiblingNav =
    FC<MessageRowProps>("ChatThreadSiblings") { props ->
        val group = useRef<web.html.HTMLDivElement>(null)
        // Switching shows another message (another row): its controls take over the focus from the old ones.
        useEffect(props.message.id, props.siblingCount) {
            val (id, testId) = FocusAfter.sibling ?: return@useEffect
            if (id != props.message.id) return@useEffect
            FocusAfter.sibling = null
            val el: dynamic = group.current?.asDynamic()?.querySelector("[data-testid=\"$testId\"]")
            el?.focus()
        }
        if (props.siblingCount < 2) return@FC
        val store = ThreadStore.instance
        val what = if (props.message.isUser) "version" else "answer"

        fun go(delta: Int) {
            val target = siblingAt(props, delta) ?: return
            val index = props.siblingIndex + delta
            // The same button, unless the new version is the first or the last (then that button is disabled).
            val keep = if (delta < 0) index > 0 else index < props.siblingCount - 1
            FocusAfter.sibling = target to if ((delta < 0) == keep) "sibling-prev" else "sibling-next"
            store.switchBranch(target)
        }
        div {
            this.ref = group
            className = cx("chat-thread-siblings")
            role = atrium.core.ui.role("group")
            ariaLabel = if (props.message.isUser) "Versions of this message" else "Answers to this message"
            asDynamic()["data-testid"] = "message-siblings"
            IconButton {
                icon = IconName.Left
                label = "Previous $what"
                size = ButtonSize.Sm
                disabled = props.busy || props.siblingIndex == 0
                testId = "sibling-prev"
                onClick = { go(-1) }
            }
            span {
                className = cx("chat-thread-sibling-pos")
                asDynamic()["data-testid"] = "sibling-position"
                +"${props.siblingIndex + 1}/${props.siblingCount}"
            }
            IconButton {
                icon = IconName.Right
                label = "Next $what"
                size = ButtonSize.Sm
                disabled = props.busy || props.siblingIndex >= props.siblingCount - 1
                testId = "sibling-next"
                onClick = { go(1) }
            }
        }
    }

private fun siblingAt(
    props: MessageRowProps,
    delta: Int,
): String? {
    val history = ThreadStore.instance.state.value.history
    val siblings = ThreadLogic.siblings(history, props.message.id)
    return siblings.ids.getOrNull(siblings.index + delta)
}

external interface MessageProps : Props {
    var message: ChatMessage
}

private val Attachments =
    FC<MessageProps>("ChatThreadAttachments") { props ->
        val files =
            props.message.files
                .orEmpty()
                .mapNotNull { it.obj }
        if (files.isEmpty()) return@FC
        div {
            className = cx("chat-thread-files")
            for ((i, f) in files.withIndex()) {
                val fileName = f["name"].str ?: f["file"]?.obj?.get("filename")?.str ?: f["type"].str ?: "file"
                span {
                    key = react.Key("$i")
                    className = cx("ui-chip", "ui-chip--sm")
                    atrium.core.ui.Icon {
                        name =
                            when (f["type"].str) {
                                "image" -> IconName.Image
                                "collection" -> IconName.Book
                                else -> IconName.Clip
                            }
                    }
                    span {
                        className = cx("truncate")
                        +fileName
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
                kotlinx.coroutines.delay(1500)
                setCopied(false)
            }
        }
        IconButton {
            icon = if (copied) IconName.Check else IconName.Copy
            label = if (copied) t("chat-thread.copied", "Copied") else t("chat-thread.copy", "Copy")
            size = ButtonSize.Sm
            testId = "message-copy"
            onClick = {
                atrium.core.state.AppScope.launch {
                    if (copyText(ThreadLogic.copyText(props.message))) {
                        setCopied(true)
                        toast(t("chat-thread.copied-toast", "Copied to the clipboard"), ToastKind.Ok)
                    } else {
                        toast(t("chat-thread.copy-failed", "Couldn't copy. Select the text and copy it instead."), ToastKind.Error)
                    }
                }
            }
        }
    }

/** Copy with the Clipboard API, falling back to a hidden textarea where it is unavailable. */
suspend fun copyText(text: String): Boolean = Clipboard.copy(text)

external interface EditFormProps : Props {
    var message: ChatMessage
    var onDone: () -> Unit
}

/** Edit a question: sending it adds a new version (a new branch) and asks again. */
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

        fun save() {
            if (text.isBlank()) return
            if (text.trim() != props.message.content.trim()) ThreadStore.instance.editAndResend(props.message.id, text)
            props.onDone()
        }
        div {
            className = cx("chat-thread-edit")
            asDynamic()["data-testid"] = "message-edit-form"
            label {
                htmlFor = atrium.core.ui.id(fieldId)
                className = cx("sr-only")
                +t("chat-thread.edit-label", "Edit your message")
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
                            save()
                        }
                    }
                }
            }
            div {
                className = cx("chat-thread-edit-bar")
                span {
                    className = cx("chat-thread-edit-hint")
                    +t("chat-thread.edit-hint", "Sending makes a new version; the old one stays.")
                }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    testId = "message-edit-cancel"
                    onClick = props.onDone
                    +t("chat-thread.cancel", "Cancel")
                }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    disabled = text.isBlank()
                    testId = "message-edit-send"
                    onClick = { save() }
                    +t("chat-thread.send", "Send")
                }
            }
        }
    }

/** The confirmation for [ThreadExtras.deleting] (one per page, so it survives layout changes). */
val DeleteDialog =
    FC<Props>("ChatThreadDelete") {
        val store = ThreadStore.instance
        val id = useStore(store.extras).deleting
        val message = id?.let { store.state.value.history.messages[it] } ?: return@FC
        ConfirmDialog {
            open = true
            title = t("chat-thread.delete-title", "Delete this message?")
            this.message =
                if (message.isUser) {
                    t("chat-thread.delete-user", "The question and the answers to it are removed from this chat.")
                } else {
                    t("chat-thread.delete-ai", "The answer and anything sent after it in this branch are removed from this chat.")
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
        val items = props.message.followUps.orEmpty()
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
                role = atrium.core.ui.role("list")
                ariaLabelledBy = atrium.core.ui.id("followups-${props.message.id}")
                for ((i, q) in items.withIndex()) {
                    div {
                        key = react.Key("$i")
                        role = atrium.core.ui.role("listitem")
                        button {
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("chat-thread-followup")
                            asDynamic()["data-testid"] = "follow-up"
                            onClick = { ThreadStore.instance.send(atrium.core.seams.ComposerSubmission(q)) }
                            atrium.core.ui.Icon { name = IconName.Right }
                            span { +q }
                        }
                    }
                }
            }
        }
    }

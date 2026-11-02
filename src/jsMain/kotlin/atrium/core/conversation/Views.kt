package atrium.core.conversation

import atrium.core.server.Message
import atrium.core.server.MessageProgressEvent
import atrium.core.server.MessageStatus
import atrium.core.server.ReasoningPart
import atrium.core.server.TextPart
import atrium.core.server.ToolCallPart
import atrium.core.session.MySettings
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.useEffect
import react.useRef
import web.html.ButtonType
import web.html.HTMLTextAreaElement

// ---------------------------------------------------------------------------------------------- message view

external interface MessageViewProps : Props {
    /** The message (`parts` hold text, reasoning, tool calls, code, files and embeds in order; `content` the text). */
    var message: Message

    /** True while it is being written (show a caret; don't run expensive work on every delta). */
    var streaming: Boolean

    /** The chat it belongs to (null for a new or temporary chat). */
    var chatId: String?

    /** Raw argument JSON of its tool calls still being written, by tool call id. */
    var argumentDrafts: Map<String, String>?

    /** The latest cold-start progress event while the reply has nothing to show yet (null otherwise). */
    var progress: MessageProgressEvent?
}

/**
 * SEAM: how one message's body is drawn (markdown, code, math, citations, reasoning, tool calls, files). Implemented
 * by the `message-render` feature (`Feature.messageView`); the conversation view renders `Seams.messageView`.
 * It draws the body only; the thread draws the frame (bubble, model name, actions).
 */
typealias MessageView = FC<MessageViewProps>

/** The default: text as typed, a reasoning and tool-call summary, the latest status step, the error. */
val DefaultMessageView: MessageView =
    FC("DefaultMessageView") { props ->
        val m = props.message
        val step = m.statusSteps.lastOrNull { !it.hidden && !it.done }
        if (step != null) {
            div {
                className = cx("seam-msg-status")
                +step.text
            }
        }
        for ((i, part) in m.parts.withIndex()) {
            when (part) {
                is ReasoningPart -> {
                    div {
                        key = react.Key("p$i")
                        className = cx("seam-msg-status")
                        +(if (part.durationMs != null) "Thought for ${(part.durationMs / 1000).coerceAtLeast(1)} s" else "Thinking…")
                    }
                }

                is ToolCallPart -> {
                    div {
                        key = react.Key("p$i")
                        className = cx("seam-msg-status")
                        +"${part.displayName} · ${part.status}"
                    }
                }

                else -> {}
            }
        }
        val text =
            m.parts
                .filterIsInstance<TextPart>()
                .joinToString("") { it.text }
                .ifEmpty { m.content }
        div {
            className = cx("seam-msg-text")
            asDynamic()["data-testid"] = "message-text"
            +text
            if (props.streaming) {
                span {
                    className = cx("seam-caret")
                    ariaHidden = true
                }
            }
        }
        val error = m.error
        if (error != null || m.status == MessageStatus.Failed) {
            div {
                className = cx("seam-msg-error")
                role = atrium.core.ui.role("alert")
                +(error?.detail ?: error?.title ?: "The reply failed.")
            }
        }
    }

// ---------------------------------------------------------------------------------------------- reply actions, images

external interface ReplyActionProps : Props {
    /** The finished reply. */
    var message: Message
    var chatId: String?
}

/** A button a feature adds to the action row of finished replies (read aloud, ...): `Feature.replyActions`. */
data class ReplyAction(
    val id: String,
    val component: FC<ReplyActionProps>,
    val order: Int = 100,
)

/** One image of a message (an attachment or a generated image), already checked to be safe to load. */
data class MessageImage(
    val url: String,
    /** File name or alt text, if known. */
    val name: String? = null,
    /** Server file id, when the image is a stored file (`/api/v1/files/<id>/content`). */
    val fileId: String? = null,
)

external interface ReplyImagesProps : Props {
    var images: List<MessageImage>
    var message: Message
}

/**
 * SEAM: how a message's images are drawn (thumbnails, viewer, download). Implemented by the `images` feature
 * (`Feature.replyImages`); renderers call `Seams.replyImages` when set and draw plain `<img>` otherwise.
 */
typealias ReplyImagesView = FC<ReplyImagesProps>

// ---------------------------------------------------------------------------------------------- composer

/** Where the composer sits: centred on the empty chat screen, or docked under a thread. */
enum class ComposerPlacement { Centered, Docked }

/** Where an extension renders in the composer. */
enum class ComposerSlot {
    /** Inside the box, before the text (attach, tools). */
    Leading,

    /** Inside the box, before send (voice, toggles). */
    Trailing,

    /** Above the box (attachment previews, selected knowledge). */
    Above,

    /** Under the box, centred placement only (tool chips: web search, image, knowledge, code). */
    Below,
}

external interface ComposerViewProps : Props {
    var controller: DraftController
    var onSend: (Draft) -> Unit

    /** Stop the running replies (shown instead of send while [streaming]). */
    var onStop: (() -> Unit)?
    var streaming: Boolean
    var disabled: Boolean?
    var placement: ComposerPlacement
    var placeholder: String?
    var autoFocus: Boolean?

    /** Registered extensions (`Seams.draftExtensions`), sorted; render each in its [ComposerSlot]. */
    var extensions: List<DraftExtension>
}

/** SEAM: the message composer. Implemented by the `composer` feature (`Feature.composerView`). */
typealias ComposerView = FC<ComposerViewProps>

external interface DraftExtensionProps : Props {
    var controller: DraftController
    var placement: ComposerPlacement
    var streaming: Boolean

    /**
     * Send the draft now, as the Send button does (dictation's "send after dictation"); it reads the draft when called.
     * Null when the composer gives extensions no way to send.
     */
    var send: (() -> Unit)?
}

/** UI a feature adds to the composer (attach, voice, knowledge, tools): `Feature.draftExtensions`. */
data class DraftExtension(
    val id: String,
    val slot: ComposerSlot,
    val component: FC<DraftExtensionProps>,
    val order: Int = 100,
)

/** Whether a key press sends: Enter (or Mod+Enter when the user turned "send with Enter" off); never Shift+Enter. */
fun isSendKey(
    key: String,
    shift: Boolean,
    mod: Boolean,
    composing: Boolean,
    sendWithEnter: Boolean = MySettings.value?.sendWithEnter ?: true,
): Boolean {
    if (key != "Enter" || shift || composing) return false
    return if (sendWithEnter) true else mod
}

/** The default composer: an auto-growing textarea, send / stop, and the extensions in their slots. */
val DefaultComposerView: ComposerView =
    FC("DefaultComposerView") { props ->
        val draft = useStore(props.controller)
        val ref = useRef<HTMLTextAreaElement>(null)

        fun slot(which: ComposerSlot): List<DraftExtension> = props.extensions.filter { it.slot == which }

        fun submit() {
            if (props.streaming || props.disabled == true || !draft.canSend) return
            props.onSend(props.controller.value)
            props.controller.clearMessage()
        }

        // For extensions: the draft as it is when they call (they may just have changed it).
        fun sendNow() {
            val current = props.controller.value
            if (props.streaming || props.disabled == true || !current.canSend) return
            props.onSend(current)
            props.controller.clearMessage()
        }
        useEffect(draft.text) {
            val el = ref.current.asDynamic() ?: return@useEffect
            el.style.height = "auto"
            el.style.height = "${el.scrollHeight}px"
        }
        useEffect(props.autoFocus) {
            if (props.autoFocus == true) ref.current.asDynamic()?.focus()
        }

        // An extension of the builder it is called in (inside the form, above or below it), not of the component's.
        fun react.ChildrenBuilder.renderSlot(which: ComposerSlot) {
            for (ext in slot(which)) {
                ext.component {
                    key = react.Key(ext.id)
                    controller = props.controller
                    placement = props.placement
                    streaming = props.streaming
                    send = { sendNow() }
                }
            }
        }
        div {
            className = cx("seam-composer-wrap")
            if (slot(ComposerSlot.Above).isNotEmpty()) {
                div {
                    className = cx("seam-composer-above")
                    renderSlot(ComposerSlot.Above)
                }
            }
            form {
                className = cx("seam-composer")
                asDynamic()["data-testid"] = "composer"
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                renderSlot(ComposerSlot.Leading)
                label {
                    className = cx("sr-only")
                    htmlFor = atrium.core.ui.id("composer-input")
                    +"Message"
                }
                textarea {
                    this.ref = ref
                    id = atrium.core.ui.id("composer-input")
                    rows = 1
                    placeholder = props.placeholder ?: "Ask anything…"
                    value = draft.text
                    disabled = props.disabled == true
                    onChange = { e -> props.controller.setText(e.target.value) }
                    onKeyDown = { e ->
                        val composing = e.asDynamic().isComposing.unsafeCast<Boolean>()
                        if (isSendKey(e.key, e.shiftKey, e.ctrlKey || e.metaKey, composing)) {
                            e.preventDefault()
                            submit()
                        }
                    }
                }
                renderSlot(ComposerSlot.Trailing)
                if (props.streaming) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("seam-send", "seam-send--stop")
                        ariaLabel = "Stop"
                        asDynamic()["data-testid"] = "composer-stop"
                        onClick = { props.onStop?.invoke() }
                        Icon { name = IconName.Stop }
                    }
                } else {
                    button {
                        type = "submit".unsafeCast<ButtonType>()
                        className = cx("seam-send", "seam-send--ready".takeIf { draft.canSend })
                        ariaLabel = "Send"
                        disabled = !draft.canSend || props.disabled == true
                        asDynamic()["data-testid"] = "composer-send"
                        Icon { name = IconName.Up }
                    }
                }
            }
            if (props.placement == ComposerPlacement.Centered && slot(ComposerSlot.Below).isNotEmpty()) {
                div {
                    className = cx("chat-layout-below")
                    renderSlot(ComposerSlot.Below)
                }
            }
        }
    }

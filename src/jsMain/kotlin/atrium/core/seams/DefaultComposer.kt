package atrium.core.seams

import atrium.core.settings.UserSettings
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.textarea
import react.useEffect
import react.useRef
import web.html.ButtonType
import web.html.HTMLTextAreaElement

/**
 * Default composer: an auto-growing textarea (Enter sends, or Ctrl+Enter per the user's settings; Shift+Enter adds a
 * line), a send / stop button, and the registered extensions in their slots. The `composer` feature replaces it.
 */
val DefaultComposer: ComposerComponent =
    FC("DefaultComposer") { props ->
        val state = useStore(props.controller)
        val ref = useRef<HTMLTextAreaElement>(null)
        val extensions = props.extensions

        fun slot(which: ComposerSlot): List<ComposerExtension> = extensions.filter { it.slot == which }

        fun submit() {
            if (props.streaming || props.disabled == true || !state.canSend) return
            props.onSend(props.controller.submission())
            props.controller.clearDraft()
        }
        useEffect(state.text) {
            val el = ref.current.asDynamic() ?: return@useEffect
            el.style.height = "auto"
            el.style.height = "${el.scrollHeight}px"
        }
        useEffect(props.autoFocus) {
            if (props.autoFocus == true) ref.current.asDynamic()?.focus()
        }

        fun renderSlot(which: ComposerSlot) {
            for (ext in slot(which)) {
                ext.component {
                    key = react.Key(ext.id)
                    controller = props.controller
                    placement = props.placement
                    streaming = props.streaming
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
                    value = state.text
                    disabled = props.disabled == true
                    onChange = { e -> props.controller.setText(e.target.value) }
                    onKeyDown = { e ->
                        val composing = e.asDynamic().isComposing.unsafeCast<Boolean>()
                        if (UserSettings.isSendKey(e.key, e.shiftKey, e.ctrlKey || e.metaKey, composing)) {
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
                        className = cx("seam-send", "seam-send--ready".takeIf { state.canSend })
                        ariaLabel = "Send"
                        disabled = !state.canSend || props.disabled == true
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

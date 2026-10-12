package atrium.core.ui

import atrium.core.js.browser
import react.FC
import react.PropsWithChildren
import react.ReactNode
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.useEffect
import react.useId
import react.useRef
import web.html.HTMLDivElement

external interface ModalProps : PropsWithChildren {
    var open: Boolean
    var title: String
    var onClose: () -> Unit

    /** Buttons for the footer (right-aligned). */
    var footer: ReactNode?
    var wide: Boolean?

    /** Clicking the backdrop or pressing Escape does nothing (for flows that must be finished). */
    var locked: Boolean?

    /** Render as a side sheet (a bottom sheet on phones) instead of a centred dialog. */
    var sheet: Boolean?
    var testId: String?
}

/** Open dialogs, innermost last: only the innermost one handles Escape and traps Tab (a confirm over a dialog). */
private val openModals = mutableListOf<Any>()

/**
 * A dialog (`role="dialog"`, `aria-modal`): focus moves inside and is trapped, Escape closes, focus returns to
 * where it was. Use `sheet = true` for side panels. Dialogs may open over dialogs.
 */
val Modal =
    FC<ModalProps>("Modal") { props ->
        val ref = useRef<HTMLDivElement>(null)
        val titleId = "m" + useId()
        useEffect(props.open) {
            if (!props.open) return@useEffect
            val previous = browser.document.activeElement
            val root = ref.current
            val autofocus = root.asDynamic()?.querySelector("[autofocus], [data-autofocus]")
            (autofocus ?: focusables(root).firstOrNull() ?: root.asDynamic())?.focus()
            val token = Any()
            openModals += token
            try {
                listenDocument("keydown") { e ->
                    if (openModals.lastOrNull() !== token) {
                        // a dialog opened over this one handles the keys
                    } else if (e.key == "Escape" && props.locked != true) {
                        e.stopPropagation()
                        props.onClose()
                    } else if (e.key == "Tab") {
                        val items = focusables(ref.current)
                        if (items.isEmpty()) {
                            e.preventDefault()
                        } else {
                            val first = items.first()
                            val last = items.last()
                            val active = browser.document.activeElement
                            val inside = ref.current.asDynamic()?.contains(active) == true
                            if (e.shiftKey == true && (active === first || !inside)) {
                                e.preventDefault()
                                last.focus()
                            } else if (e.shiftKey != true && (active === last || !inside)) {
                                e.preventDefault()
                                first.focus()
                            }
                        }
                    }
                }
            } finally {
                // A dialog opened while this one closes (palette -> settings) keeps the focus.
                val innermost = openModals.lastOrNull() === token
                openModals -= token
                if (innermost) previous?.focus()
            }
        }
        if (!props.open) return@FC
        val sheet = props.sheet == true
        +portal(
            div.create {
                className = cx(if (sheet) "ui-sheet-backdrop" else "ui-modal-backdrop")
                onMouseDown = { e -> if (e.target === e.currentTarget && props.locked != true) props.onClose() }
                div {
                    this.ref = ref
                    className = cx(if (sheet) "ui-sheet" else "ui-modal", "ui-modal--wide".takeIf { props.wide == true && !sheet })
                    role = role("dialog")
                    ariaModal = true
                    asDynamic()["aria-labelledby"] = titleId
                    tabIndex = -1
                    props.testId?.let { asDynamic()["data-testid"] = it }
                    div {
                        className = cx("ui-modal-head")
                        h2 {
                            id = id(titleId)
                            className = cx("ui-modal-title")
                            +props.title
                        }
                        if (props.locked != true) {
                            IconButton {
                                icon = IconName.Close
                                label = "Close"
                                noTooltip = true
                                onClick = props.onClose
                            }
                        }
                    }
                    div {
                        className = cx("ui-modal-body")
                        if (sheet) asDynamic().style = js("({flex: 1})")
                        +props.children
                    }
                    props.footer?.let { f ->
                        div {
                            className = cx("ui-modal-foot")
                            +f
                        }
                    }
                }
            },
        )
    }

external interface ConfirmDialogProps : react.Props {
    var open: Boolean
    var title: String
    var message: String
    var confirmLabel: String?
    var danger: Boolean?
    var busy: Boolean?
    var onConfirm: () -> Unit
    var onCancel: () -> Unit
}

/** "Are you sure?" with Cancel / confirm buttons. */
val ConfirmDialog =
    FC<ConfirmDialogProps>("ConfirmDialog") { props ->
        Modal {
            open = props.open
            title = props.title
            onClose = props.onCancel
            footer =
                react.Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onCancel
                        +"Cancel"
                    }
                    Button {
                        variant = if (props.danger == true) ButtonVariant.Danger else ButtonVariant.Primary
                        loading = props.busy == true
                        onClick = props.onConfirm
                        testId = "confirm-dialog-confirm"
                        +(props.confirmLabel ?: "Confirm")
                    }
                }
            react.dom.html.ReactHTML
                .p { +props.message }
        }
    }

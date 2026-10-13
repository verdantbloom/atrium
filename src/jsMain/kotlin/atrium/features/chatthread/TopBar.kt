package atrium.features.chatthread

import atrium.app.Registry
import atrium.app.RouteProps
import atrium.app.TopBarItemProps
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.useStore
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Menu
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.small
import react.dom.html.ReactHTML.span
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/**
 * The chat page's top bar: which model answers the next message. The picker a feature provides (`composer`'s, with
 * search, recent models and compare) wins; [ModelMenu] is the fallback.
 */
val ModelPicker =
    FC<RouteProps>("ChatThreadModelPicker") { props ->
        val provided = Registry.features.firstNotNullOfOrNull { it.modelPicker }
        if (provided != null) {
            provided {
                params = props.params
                location = props.location
            }
        } else {
            ModelMenu {}
        }
    }

/** A plain menu of the listed models. */
private val ModelMenu =
    FC<Props>("ChatThreadModelMenu") {
        val store = ThreadStore.instance
        val state = useStore(store.state)
        val models = useStore(Models)
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        val listed = models.filter { !it.isHidden }
        val selected = Models.byId(state.models.firstOrNull()) ?: Models.byId(Models.defaultIds().firstOrNull())
        button {
            this.ref = anchor
            type = "button".unsafeCast<ButtonType>()
            className = cx("chat-thread-model-btn")
            ariaHasPopup = atrium.core.ui.popupMenu
            ariaExpanded = open
            disabled = listed.isEmpty()
            asDynamic()["data-testid"] = "model-picker"
            onClick = { setOpen(!open) }
            span {
                className = cx("sr-only")
                +t("chat-thread.model", "Model: ")
            }
            span {
                className = cx("chat-thread-model-name")
                +(selected?.name ?: state.models.firstOrNull() ?: t("chat-thread.no-model", "No model"))
            }
            selected?.ownedBy?.let { small { +it } }
            Icon {
                name = IconName.Down
                size = 14
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.BottomStart
            surfaceRole = "presentation"
            Menu {
                ariaLabel = t("chat-thread.models", "Models")
                onDone = { setOpen(false) }
                items =
                    listOf(MenuGroup(t("chat-thread.models", "Models"))) +
                    listed.map { mdl ->
                        MenuItem(
                            label = mdl.name,
                            meta = mdl.ownedBy,
                            checked = mdl.id == selected?.id,
                            testId = "model-option-${mdl.id}",
                            onSelect = { store.selectModels(listOf(mdl.id)) },
                        )
                    }
            }
        }
    }

/** "Temporary" in the top bar of a new chat (`/?temporary=1`): a chat that is never saved. */
val TemporaryToggle =
    FC<TopBarItemProps>("ChatThreadTemporary") {
        val store = ThreadStore.instance
        val state = useStore(store.state)
        val (confirm, setConfirm) = useState(false)
        if (state.chatId != null || state.loading || state.error != null) return@FC
        if (store.temporaryEnforced()) {
            span {
                asDynamic()["data-testid"] = "temporary-enforced"
                Tag {
                    tone = TagTone.Warn
                    icon = IconName.Clock
                    +t("chat-thread.temporary", "Temporary")
                }
            }
            return@FC
        }
        if (!store.temporaryAllowed()) return@FC
        val on = state.temporary
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("chat-thread-temp-btn")
            ariaPressed = atrium.core.ui.ariaPressed(on)
            ariaLabel = t("chat-thread.temporary-toggle", "Temporary chat")
            title =
                if (on) {
                    t(
                        "chat-thread.temporary-on",
                        "This chat isn't saved",
                    )
                } else {
                    t("chat-thread.temporary-off", "Start a chat that isn't saved")
                }
            asDynamic()["data-testid"] = "temporary-toggle"
            onClick = {
                when {
                    !on -> Nav.go("/?temporary=1")
                    state.isEmpty -> Nav.go("/")
                    else -> setConfirm(true)
                }
            }
            Icon { name = IconName.Clock }
            span {
                className = cx("chat-thread-temp-label")
                +t("chat-thread.temporary", "Temporary")
            }
        }
        if (confirm) {
            ConfirmDialog {
                open = true
                title = t("chat-thread.leave-title", "Leave this temporary chat?")
                message = t("chat-thread.leave-body", "It isn't saved, so its messages will be gone.")
                confirmLabel = t("chat-thread.leave", "Leave")
                danger = true
                onConfirm = {
                    setConfirm(false)
                    Nav.go("/")
                }
                onCancel = { setConfirm(false) }
            }
        }
    }

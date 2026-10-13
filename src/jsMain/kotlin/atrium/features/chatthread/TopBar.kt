package atrium.features.chatthread

import atrium.app.RouteProps
import atrium.app.Seams
import atrium.app.TopBarItemProps
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.useStore
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import react.FC
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.span
import react.useState
import web.html.ButtonType

/** The chat page's top bar: which model answers the next message (the picker a feature provides, see [Seams.modelPicker]). */
val ModelPicker =
    FC<RouteProps>("ChatThreadModelPicker") { props ->
        Seams.modelPicker {
            params = props.params
            location = props.location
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

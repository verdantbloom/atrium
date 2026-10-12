package atrium.app.pages

import atrium.core.auth.Session
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Delayed
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p

/** While the app boots (config, session). */
val BootScreen =
    FC<Props>("BootScreen") {
        div {
            className = cx("shell-center")
            Delayed {
                div {
                    className = cx("shell-boot")
                    Icon { name = IconName.Mark }
                    Spinner { label = "Starting Atrium" }
                }
            }
        }
    }

external interface ServerErrorProps : Props {
    var message: String
    var onRetry: () -> Unit
}

/** The server can't be reached at startup. */
val ServerErrorScreen =
    FC<ServerErrorProps>("ServerErrorScreen") { props ->
        div {
            className = cx("shell-center")
            div {
                className = cx("ui-card", "stack")
                asDynamic().style = js("({maxWidth: '420px', textAlign: 'center', alignItems: 'center'})")
                Icon {
                    name = IconName.Alert
                    size = 28
                }
                h1 { +"Can't reach the server" }
                p {
                    className = cx("muted")
                    +props.message
                }
                Button {
                    variant = ButtonVariant.Primary
                    icon = IconName.Refresh
                    onClick = props.onRetry
                    +"Try again"
                }
            }
        }
    }

/** A signed-in account that an admin hasn't approved yet. */
val PendingScreen =
    FC<Props>("PendingScreen") {
        val session = useStore(Session)
        div {
            className = cx("shell-center")
            div {
                className = cx("ui-card", "stack")
                asDynamic().style = js("({maxWidth: '440px', textAlign: 'center', alignItems: 'center'})")
                Icon {
                    name = IconName.Clock
                    size = 28
                }
                h1 { +"Waiting for approval" }
                p {
                    className = cx("muted")
                    +(
                        "Your account (${session.user?.email ?: ""}) was created. " +
                            "An administrator needs to activate it before you can use Atrium."
                    )
                }
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.SignOut
                    onClick = { AppScope.launch { Session.signOut() } }
                    +"Sign out"
                }
            }
        }
    }

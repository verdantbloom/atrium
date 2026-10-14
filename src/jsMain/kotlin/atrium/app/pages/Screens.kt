package atrium.app.pages

import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Delayed
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useEffectOnce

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

/**
 * A signed-in account that an admin hasn't approved yet (auth.md rule 10): the admin's waiting notice, polling
 * `GET /me` every 15 seconds (and on `user.changed`); the app moves on by itself once the account is approved.
 */
val PendingScreen =
    FC<Props>("PendingScreen") {
        val auth = useStore(Auth)
        val me = auth.me
        val notice = me?.pendingNotice
        useEffectOnce {
            while (true) {
                delay(15_000)
                Auth.refreshMe()
            }
        }
        div {
            className = cx("shell-center")
            div {
                className = cx("ui-card", "stack")
                asDynamic().style = js("({maxWidth: '440px', textAlign: 'center', alignItems: 'center'})")
                asDynamic()["data-testid"] = "pending"
                Icon {
                    name = IconName.Clock
                    size = 28
                }
                h1 { +(notice?.title ?: "Waiting for approval") }
                p {
                    className = cx("muted")
                    +(
                        notice?.message ?: (
                            "Your account (${me?.email ?: ""}) was created. " +
                                "An administrator needs to activate it before you can use Atrium."
                        )
                    )
                }
                notice?.adminContact?.let { c ->
                    p {
                        className = cx("muted")
                        +"Contact: "
                        a {
                            href = "mailto:${c.email}"
                            +(c.name?.let { "$it <${c.email}>" } ?: c.email)
                        }
                    }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.SignOut
                    onClick = { AppScope.launch { Auth.signOut() } }
                    +"Sign out"
                }
            }
        }
    }

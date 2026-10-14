package atrium.features.authscreens

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.MePendingNoticeAdminContact
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.strong
import react.useEffectOnce
import react.useState

/** How often the waiting screen asks the server whether the account was approved (auth.md rule 10). */
const val PENDING_POLL_MS = 15_000L

/**
 * The screen of a signed-in account that an administrator hasn't approved yet (`pending`): the admin's own title and
 * message (`/me` `pendingNotice`), who to ask, a check every [PENDING_POLL_MS] (and on demand; the session store also
 * refetches on `user.changed`), and sign-out. Once approved the router opens Atrium by itself.
 */
val PendingPage =
    FC<Props>("PendingPage") {
        val auth = useStore(Auth)
        val me = auth.me
        val (checking, setChecking) = useState(false)
        val (status, setStatus) = useState<String?>(null)
        val (signingOut, setSigningOut) = useState(false)

        suspend fun check(manual: Boolean) {
            if (manual) setChecking(true)
            try {
                val fresh = Server.auth.getMe()
                Auth.updateMe(fresh)
                if (fresh.pending) {
                    if (manual) setStatus(t("auth.pending.still", "Still waiting. Atrium keeps checking."))
                } else {
                    setStatus(t("auth.pending.approved", "Approved. Opening Atrium…"))
                }
            } catch (e: ApiProblem) {
                // A 401 (account removed) ends the session through the store.
                if (e.isNetwork) setStatus(t("auth.pending.offline", "Can't reach the server right now."))
            } finally {
                if (manual) setChecking(false)
            }
        }

        useEffectOnce {
            while (true) {
                delay(PENDING_POLL_MS)
                check(manual = false)
            }
        }

        val notice = me?.pendingNotice
        div {
            className = cx("shell-center", "auth-screens")
            asDynamic()["data-testid"] = "pending"
            div {
                className = cx("auth-screens-card")
                asDynamic()["data-testid"] = "pending-screen"
                div {
                    className = cx("auth-screens-brand")
                    Icon { name = IconName.Mark }
                    span { +"Atrium" }
                }
                div {
                    className = cx("auth-screens-pending-icon")
                    Icon {
                        name = IconName.Clock
                        size = 22
                    }
                }
                h1 {
                    className = cx("auth-screens-title")
                    asDynamic()["data-testid"] = "pending-title"
                    +(notice?.title?.takeIf { it.isNotBlank() } ?: t("auth.pending.title", "Waiting for approval"))
                }
                p {
                    className = cx("auth-screens-sub", "auth-screens-pre")
                    asDynamic()["data-testid"] = "pending-message"
                    +(
                        notice?.message?.takeIf { it.isNotBlank() }
                            ?: t(
                                "auth.pending.sub",
                                "Your account is set up. An administrator needs to approve it before you can use Atrium.",
                            )
                    )
                }
                div {
                    className = cx("auth-screens-facts")
                    p {
                        span {
                            className = cx("muted")
                            +t("auth.pending.as", "Signed in as ")
                        }
                        strong {
                            className = cx("auth-screens-wrap")
                            +(me?.email ?: "")
                        }
                    }
                    notice?.adminContact?.let { contact -> AdminContact { this.contact = contact } }
                }
                p {
                    className = cx("auth-screens-status")
                    role = role("status")
                    asDynamic()["data-testid"] = "pending-status"
                    +(status ?: t("auth.pending.auto", "This page opens Atrium as soon as you're approved."))
                }
                div {
                    className = cx("auth-screens-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Refresh
                        loading = checking
                        testId = "pending-check"
                        onClick = { AppScope.launch { check(manual = true) } }
                        +t("auth.pending.check", "Check now")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        icon = IconName.SignOut
                        loading = signingOut
                        testId = "pending-sign-out"
                        onClick = {
                            setSigningOut(true)
                            AppScope.launch { Auth.signOut() }
                        }
                        +t("auth.pending.sign-out", "Sign out")
                    }
                }
            }
        }
    }

private external interface AdminContactProps : Props {
    var contact: MePendingNoticeAdminContact
}

private val AdminContact =
    FC<AdminContactProps>("PendingAdminContact") { props ->
        val c = props.contact
        p {
            asDynamic()["data-testid"] = "pending-admin"
            span {
                className = cx("muted")
                +t("auth.pending.ask", "Administrator: ")
            }
            a {
                className = cx("auth-screens-wrap")
                href = "mailto:${c.email}"
                +(c.name?.takeIf { it.isNotBlank() }?.let { "$it <${c.email}>" } ?: c.email)
            }
        }
    }

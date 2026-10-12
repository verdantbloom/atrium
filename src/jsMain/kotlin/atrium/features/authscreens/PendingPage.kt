package atrium.features.authscreens

import atrium.core.api.ApiError
import atrium.core.api.AuthApi
import atrium.core.api.ConfigApi
import atrium.core.api.path
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.i18n.t
import atrium.core.js.MarkdownIt
import atrium.core.js.browser
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.SafeHtml
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.main
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.strong
import react.useEffectOnce
import react.useState

/** How often the waiting screen asks the server whether the account was approved. */
const val PENDING_POLL_MS = 15_000L

/**
 * The screen of a signed-in account that an administrator hasn't approved yet (`role == "pending"`): the server's
 * own message if an admin wrote one, who to ask, a check every [PENDING_POLL_MS] (and on demand) that opens Atrium
 * once the account is approved, and sign-out.
 */
val PendingPage =
    FC<Props>("PendingPage") {
        val session = useStore(Session)
        val (overlay, setOverlay) = useState<Pair<String?, String?>>(null to null)
        val (admin, setAdmin) = useState<AdminDetails?>(null)
        val (checking, setChecking) = useState(false)
        val (status, setStatus) = useState<String?>(null)
        val (signingOut, setSigningOut) = useState(false)

        suspend fun check(manual: Boolean) {
            if (manual) setChecking(true)
            try {
                val me = AuthApi.session()
                if (!me.isPending) {
                    setStatus(t("auth.pending.approved", "Approved. Opening Atrium…"))
                    // A full start loads everything a member needs (config, models, the socket).
                    browser.location.reload()
                    return
                }
                if (manual) setStatus(t("auth.pending.still", "Still waiting. Atrium keeps checking."))
            } catch (e: ApiError) {
                // 401 (account removed): the session store signs out by itself.
                if (e.status == 0) setStatus(t("auth.pending.offline", "Can't reach the server right now."))
            } finally {
                if (manual) setChecking(false)
            }
        }

        useEffectOnce {
            SessionSync.install()
            AppScope.launch {
                try {
                    val ui = ConfigApi.config().ui
                    setOverlay(ui.path("pending_user_overlay_title").str to ui.path("pending_user_overlay_content").str)
                } catch (_: ApiError) {
                }
            }
            AppScope.launch {
                try {
                    setAdmin(AuthScreensApi.adminDetails())
                } catch (_: ApiError) {
                    // The server may hide its admin (400): the screen just doesn't name anyone.
                }
            }
            while (true) {
                delay(PENDING_POLL_MS)
                check(manual = false)
            }
        }

        val (customTitle, customBody) = overlay
        main {
            id = atrium.core.ui.id("main")
            className = cx("shell-bare")
            PendingCard {
                this.customTitle = customTitle
                this.customBody = customBody
                email = session.user?.email ?: ""
                this.admin = admin
                this.status = status
                this.checking = checking
                this.signingOut = signingOut
                onCheck = { AppScope.launch { check(manual = true) } }
                onSignOut = {
                    setSigningOut(true)
                    AppScope.launch { Session.signOut() }
                }
            }
        }
    }

private external interface PendingCardProps : Props {
    var customTitle: String?
    var customBody: String?
    var email: String
    var admin: AdminDetails?
    var status: String?
    var checking: Boolean
    var signingOut: Boolean
    var onCheck: () -> Unit
    var onSignOut: () -> Unit
}

private val PendingCard =
    FC<PendingCardProps>("PendingCard") { props ->
        val customTitle = props.customTitle
        val customBody = props.customBody
        val admin = props.admin
        div {
            className = cx("shell-center", "auth-screens")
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
                    +(customTitle?.takeIf { it.isNotBlank() } ?: t("auth.pending.title", "Waiting for approval"))
                }
                if (!customBody.isNullOrBlank()) {
                    SafeHtml {
                        html = MarkdownIt(js("({linkify: true})")).render(customBody)
                        extraClass = "auth-screens-sub auth-screens-md"
                    }
                } else {
                    p {
                        className = cx("auth-screens-sub")
                        +t("auth.pending.sub", "Your account is set up. An administrator needs to approve it before you can use Atrium.")
                    }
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
                            +props.email
                        }
                    }
                    admin?.email?.takeIf { it.isNotBlank() }?.let { email ->
                        p {
                            asDynamic()["data-testid"] = "pending-admin"
                            span {
                                className = cx("muted")
                                +t("auth.pending.ask", "Administrator: ")
                            }
                            a {
                                className = cx("auth-screens-wrap")
                                href = "mailto:$email"
                                +(admin.name?.takeIf { it.isNotBlank() }?.let { "$it <$email>" } ?: email)
                            }
                        }
                    }
                }
                p {
                    className = cx("auth-screens-status")
                    role = role("status")
                    asDynamic()["data-testid"] = "pending-status"
                    +(props.status ?: t("auth.pending.auto", "This page opens Atrium as soon as you're approved."))
                }
                div {
                    className = cx("auth-screens-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Refresh
                        loading = props.checking
                        testId = "pending-check"
                        onClick = props.onCheck
                        +t("auth.pending.check", "Check now")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        icon = IconName.SignOut
                        loading = props.signingOut
                        testId = "pending-sign-out"
                        onClick = props.onSignOut
                        +t("auth.pending.sign-out", "Sign out")
                    }
                }
            }
        }
    }

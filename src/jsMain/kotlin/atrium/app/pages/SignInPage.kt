package atrium.app.pages

import atrium.app.RouteProps
import atrium.core.nav.safeAppPath
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useEffectOnce
import react.useState

/** Display text for a sign-in problem (auth.md rules 3–6). */
fun signInProblemText(e: ApiProblem): String =
    when (e.code) {
        "auth.invalid_credentials" -> "Wrong email or password."
        ApiProblem.RATE_LIMITED -> "Too many attempts. Try again in ${e.retryAfterSeconds ?: 60} seconds."
        ApiProblem.ACCOUNT_DEACTIVATED -> "This account has been deactivated."
        "auth.setup_done" -> "Atrium is already set up. Sign in instead."
        "users.email_taken" -> "An account with this email already exists."
        ApiProblem.VALIDATION_FAILED -> e.errors.firstOrNull()?.let { "${it.field}: ${it.message}" } ?: e.text
        else -> e.text
    }

/**
 * The shell's plain sign-in page (`/auth`), used until the `auth-screens` feature provides its own: first-run setup,
 * email and password, the directory (LDAP), single sign-on buttons and "Continue" behind an authenticating proxy.
 */
val DefaultSignInPage =
    FC<RouteProps>("DefaultSignInPage") { props ->
        val auth = useStore(Auth)
        val methods = auth.methods
        val (email, setEmail) = useState("")
        val (password, setPassword) = useState("")
        val (fullName, setFullName) = useState("")
        val (ldap, setLdap) = useState(false)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val notice = auth.notice
        val oauthError = props.location.query("error")
        val returnTo = safeAppPath(props.location.query("redirect"))?.takeIf { !it.startsWith("/auth") }
        useEffectOnce { Auth.refreshMethods() }

        fun run(block: suspend () -> Unit) {
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiProblem) {
                    setError(signInProblemText(e))
                } finally {
                    setBusy(false)
                }
            }
        }
        val setup = methods?.setupRequired == true
        div {
            className = cx("shell-center")
            div {
                className = cx("ui-card", "stack")
                asDynamic().style = js("({width: 'min(400px, 100%)'})")
                asDynamic()["data-testid"] = "sign-in"
                Icon {
                    name = IconName.Mark
                    extraClass = "chat-layout-mark"
                }
                h1 { +(if (setup) "Set up Atrium" else "Sign in to Atrium") }
                if (setup) {
                    p {
                        className = cx("muted")
                        +"Create the administrator account. Sign-ups close afterwards."
                    }
                }
                if (notice != null) {
                    Notice {
                        kind = NoticeKind.Info
                        +notice
                    }
                }
                if (oauthError != null) {
                    Notice {
                        kind = NoticeKind.Error
                        +"Single sign-on did not work ($oauthError)."
                    }
                }
                if (error != null) {
                    Notice {
                        kind = NoticeKind.Error
                        +error
                    }
                }
                val passwordForm = setup || methods?.passwordLogin == true || (ldap && methods?.ldap != null)
                if (methods != null && passwordForm) {
                    form {
                        className = cx("stack")
                        onSubmit = { e ->
                            e.preventDefault()
                            Auth.clearNotice()
                            run {
                                when {
                                    setup -> Auth.setup(fullName, email, password)
                                    ldap -> Auth.signInWithLdap(email, password)
                                    else -> Auth.signIn(email, password)
                                }
                            }
                        }
                        if (setup) {
                            TextField {
                                label = "Name"
                                value = fullName
                                onChange = { setFullName(it) }
                                autoComplete = "name"
                                required = true
                            }
                        }
                        TextField {
                            label = if (ldap) "${methods.ldap?.label ?: "Directory"} username" else "Email"
                            value = email
                            onChange = { setEmail(it) }
                            type = if (ldap) "text" else "email"
                            autoComplete = if (ldap) "username" else "email"
                            required = true
                            autoFocus = true
                            inputId = "email"
                        }
                        TextField {
                            label = "Password"
                            value = password
                            onChange = { setPassword(it) }
                            type = "password"
                            autoComplete = if (setup) "new-password" else "current-password"
                            required = true
                            inputId = "password"
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            submit = true
                            block = true
                            loading = busy
                            testId = "auth-submit"
                            +(if (setup) "Create account" else "Sign in")
                        }
                    }
                }
                if (!setup && methods?.ldap != null && methods.passwordLogin) {
                    Button {
                        variant = ButtonVariant.Ghost
                        block = true
                        onClick = { setLdap(!ldap) }
                        +(if (ldap) "Use email instead" else "Use ${methods.ldap.label}")
                    }
                }
                if (!setup) {
                    for (provider in methods?.oauthProviders.orEmpty()) {
                        a {
                            key = react.Key(provider.id)
                            className = cx("ui-btn", "ui-btn--block")
                            href = Server.auth.startOauthSignIn(provider.id, returnTo)
                            +"Continue with ${provider.label}"
                        }
                    }
                    if (methods?.trustedHeader == true) {
                        Button {
                            variant = ButtonVariant.Secondary
                            block = true
                            loading = busy
                            onClick = { run { Auth.signInWithTrustedHeader() } }
                            +"Continue"
                        }
                    }
                    if (methods != null && !methods.passwordLogin && methods.ldap == null && methods.oauthProviders.isEmpty() &&
                        !methods.trustedHeader
                    ) {
                        p {
                            className = cx("muted")
                            +"Sign-in is turned off. Ask your administrator."
                        }
                    }
                }
            }
        }
    }

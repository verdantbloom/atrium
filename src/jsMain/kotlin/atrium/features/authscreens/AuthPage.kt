package atrium.features.authscreens

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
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
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

private enum class Mode { SignIn, SignUp }

/**
 * `/auth`: sign in with email and password; on a fresh server (`onboarding`), create the first (admin) account.
 * After success the session store updates and the router sends the user on (`?redirect=` or `/`).
 */
val AuthPage =
    FC<RouteProps>("AuthPage") { props ->
        val config = useStore(Config)
        val session = useStore(Session)
        val onboarding = config?.onboarding == true
        val features = config?.features
        val (mode, setMode) = useState(if (onboarding) Mode.SignUp else Mode.SignIn)
        val (fullName, setFullName) = useState("")
        val (email, setEmail) = useState("")
        val (password, setPassword) = useState("")
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)

        // OAuth providers redirect back to /auth#token=<jwt>.
        useEffect(props.location.hash) {
            val token =
                props.location.hash
                    .removePrefix("#")
                    .split('&')
                    .firstOrNull { it.startsWith("token=") }
                    ?.removePrefix("token=")
            if (!token.isNullOrEmpty()) Session.adoptToken(token)
        }
        useEffect(onboarding) { if (onboarding) setMode(Mode.SignUp) }

        val signUp = mode == Mode.SignUp
        val canSignUp = onboarding || features?.enableSignup == true
        val loginForm = features?.enableLoginForm != false || onboarding

        fun submit() {
            if (busy) return
            setError(null)
            setBusy(true)
            AppScope.launch {
                try {
                    if (signUp) Session.signUp(fullName, email, password) else Session.signIn(email, password)
                } catch (e: ApiError) {
                    setError(e.detail)
                    setBusy(false)
                }
            }
        }

        div {
            className = cx("shell-center")
            div {
                className = cx("auth-screens-card")
                asDynamic()["data-testid"] = "auth-card"
                div {
                    className = cx("auth-screens-brand")
                    Icon { name = IconName.Mark }
                    span { +"Atrium" }
                }
                h1 {
                    className = cx("auth-screens-title")
                    +when {
                        onboarding -> t("auth.onboarding.title", "Create the admin account")
                        signUp -> t("auth.signup.title", "Create an account")
                        else -> t("auth.signin.title", "Sign in")
                    }
                }
                p {
                    className = cx("auth-screens-sub")
                    +when {
                        onboarding -> t("auth.onboarding.sub", "This is a new server. The first account becomes its administrator.")
                        signUp -> t("auth.signup.sub", "New accounts may need an administrator's approval.")
                        else -> t("auth.signin.sub", "Welcome back.")
                    }
                }
                session.notice?.let { notice ->
                    Notice {
                        kind = NoticeKind.Warn
                        +notice
                    }
                }
                error?.let { err ->
                    Notice {
                        kind = NoticeKind.Error
                        +err
                    }
                }
                if (loginForm) {
                    form {
                        className = cx("auth-screens-form")
                        asDynamic().noValidate = true
                        onSubmit = { e ->
                            e.preventDefault()
                            submit()
                        }
                        if (signUp) {
                            TextField {
                                label = t("auth.name", "Name")
                                inputId = "name"
                                value = fullName
                                onChange = { setFullName(it) }
                                autoComplete = "name"
                                required = true
                            }
                        }
                        TextField {
                            label = t("auth.email", "Email")
                            inputId = "email"
                            type = "email"
                            value = email
                            onChange = { setEmail(it) }
                            autoComplete = "email"
                            required = true
                            autoFocus = !signUp
                        }
                        TextField {
                            label = t("auth.password", "Password")
                            inputId = "password"
                            type = "password"
                            value = password
                            onChange = { setPassword(it) }
                            autoComplete = if (signUp) "new-password" else "current-password"
                            required = true
                        }
                        Button {
                            submit = true
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Lg
                            block = true
                            loading = busy
                            disabled = email.isBlank() || password.isEmpty() || (signUp && fullName.isBlank())
                            testId = "auth-submit"
                            +when {
                                onboarding -> t("auth.onboarding.submit", "Create admin account")
                                signUp -> t("auth.signup.submit", "Create account")
                                else -> t("auth.signin.submit", "Sign in")
                            }
                        }
                    }
                }
                val providers = config?.oauth?.providers.orEmpty()
                if (providers.isNotEmpty() && !onboarding) {
                    div {
                        className = cx("auth-screens-oauth")
                        for ((providerId, label) in providers) {
                            a {
                                key = react.Key(providerId)
                                className = cx("ui-btn", "ui-btn--block")
                                href = "/oauth/$providerId/login"
                                +t("auth.oauth", "Continue with {name}", "name" to label)
                            }
                        }
                    }
                }
                if (!onboarding && canSignUp && loginForm) {
                    div {
                        className = cx("auth-screens-switch")
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            onClick = {
                                setError(null)
                                setMode(if (signUp) Mode.SignIn else Mode.SignUp)
                            }
                            +if (signUp) t("auth.to-signin", "Have an account? Sign in") else t("auth.to-signup", "No account? Create one")
                        }
                    }
                }
            }
        }
    }

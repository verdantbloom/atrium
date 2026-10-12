package atrium.features.authscreens

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.auth.SessionStatus
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useEffectOnce
import react.useState

/**
 * `/auth`: every way into Atrium the server offers (see [AuthOptions]):
 * email and password (sign-in, sign-up, the first admin on a new server), LDAP, OAuth/OIDC providers, and the
 * automatic sign-in of trusted-header and no-account servers. Also the landing point of the OAuth round trip (the
 * server sets a readable `token` cookie, or reports `?error=`). After sign-in the router sends the user on to
 * `?redirect=` (or `/`).
 */
val AuthPage =
    FC<RouteProps>("AuthPage") { props ->
        val config = useStore(Config)
        val session = useStore(Session)
        val options = authOptions(config)
        val location = props.location
        val redirect = location.query("redirect")
        val oauthError = location.query("error")?.takeIf { it.isNotBlank() }
        // Sign-up is a URL (`/auth?mode=signup`): linkable, and Back returns to sign-in.
        val signUp = options.onboarding || (options.signUp && location.query("mode") == "signup")

        val (landing, setLanding) = useState { oauthError == null && landingToken(location.hash) != null }
        val (showOauthError, setShowOauthError) = useState(true)
        val (method, setMethod) = useState { options.initialMethod(PreferredMethod.get()) }
        val (error, setError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        useEffectOnce { SessionSync.install() }
        useEffect(options.ldap, options.passwordForm) { setMethod(options.initialMethod(PreferredMethod.get())) }

        // The OAuth round trip ends here with the session token in a cookie (or, older servers, in the fragment).
        useEffectOnce {
            if (!landing) return@useEffectOnce
            val token = landingToken(location.hash) ?: return@useEffectOnce
            browser.document.cookie = "token=; Max-Age=0; Path=/"
            val back = ReturnTo.take() ?: safeRedirect(redirect)
            Nav.go(if (back == null) "/auth" else "/auth?redirect=${encodeURIComponent(back)}", replace = true)
            try {
                Session.adoptToken(token)
            } catch (_: ApiError) {
                // Unreachable server: reported below like any other failed landing.
            }
            if (Session.value.status != SessionStatus.SignedIn) {
                setLanding(false)
                setError(t("auth.landing.failed", "That sign-in didn't complete. Try again."))
            }
        }

        val autoProvider =
            options.autoRedirect?.takeIf {
                !landing && oauthError == null && session.notice == null && !SessionSync.endedHere
            }
        useEffect(autoProvider?.id) {
            if (autoProvider != null) {
                ReturnTo.remember(redirect)
                browser.location.assign(autoProvider.loginUrl)
            }
        }

        fun attempt(block: suspend () -> Unit) {
            if (busy) return
            setError(null)
            setShowOauthError(false)
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiError) {
                    setError(signInError(e))
                    setBusy(false)
                }
            }
        }

        div {
            className = cx("shell-center", "auth-screens")
            div {
                className = cx("auth-screens-card")
                asDynamic()["data-testid"] = "auth-card"
                div {
                    className = cx("auth-screens-brand")
                    Icon { name = IconName.Mark }
                    span { +"Atrium" }
                }
                when {
                    landing || autoProvider != null -> {
                        Working {
                            title = t("auth.landing.title", "Signing you in")
                            message =
                                if (autoProvider != null) {
                                    t("auth.redirect.sub", "Taking you to {name}…", "name" to autoProvider.label)
                                } else {
                                    t("auth.landing.sub", "Finishing sign-in…")
                                }
                        }
                    }

                    options.automatic -> {
                        AutomaticSignIn {
                            this.error = error
                            notice = session.notice
                            this.busy = busy
                            onSignIn = { attempt { Session.signIn("", "") } }
                        }
                    }

                    else -> {
                        val ldapActive = !signUp && method == Method.Ldap && options.ldap
                        val passwordActive = !ldapActive && (options.passwordForm || (signUp && options.signUp))
                        h1 {
                            className = cx("auth-screens-title")
                            +when {
                                options.onboarding -> t("auth.onboarding.title", "Set up Atrium")
                                signUp -> t("auth.signup.title", "Create an account")
                                !options.hasAnyMethod -> t("auth.none.title", "Sign-in is turned off")
                                else -> t("auth.signin.title", "Sign in")
                            }
                        }
                        p {
                            className = cx("auth-screens-sub")
                            +when {
                                options.onboarding -> {
                                    t("auth.onboarding.sub", "No accounts exist yet. The account you create now is the administrator.")
                                }

                                signUp -> {
                                    t("auth.signup.sub", "An administrator may need to approve new accounts.")
                                }

                                !options.hasAnyMethod -> {
                                    t("auth.none.sub", "This server has no sign-in method turned on. Ask your administrator.")
                                }

                                ldapActive -> {
                                    t("auth.ldap.sub", "Use your organisation's directory account.")
                                }

                                !options.passwordForm && !options.ldap -> {
                                    t("auth.providers.sub", "Choose how to sign in.")
                                }

                                else -> {
                                    t("auth.signin.sub", "Welcome back.")
                                }
                            }
                        }
                        if (options.methodChoice && !signUp) {
                            Tabs {
                                items =
                                    listOf(
                                        TabItem(Method.Password.name, t("auth.method.email", "Email")),
                                        TabItem(Method.Ldap.name, t("auth.method.ldap", "LDAP")),
                                    )
                                selected = method.name
                                idPrefix = "auth-method"
                                ariaLabel = t("auth.method.label", "Sign-in method")
                                extraClass = "auth-screens-methods"
                                onSelect = { picked ->
                                    val m = Method.valueOf(picked)
                                    setMethod(m)
                                    PreferredMethod.set(m)
                                    setError(null)
                                }
                            }
                        }
                        Notices {
                            notice = session.notice?.takeIf { error == null }
                            this.error = error ?: oauthError?.takeIf { showOauthError }
                        }
                        div {
                            if (options.methodChoice && !signUp) {
                                id = id("auth-method-panel-${method.name}")
                                role = role("tabpanel")
                                asDynamic()["aria-labelledby"] = "auth-method-tab-${method.name}"
                            }
                            when {
                                ldapActive -> {
                                    LdapSignInForm {
                                        this.busy = busy
                                        onSubmit = { user, password ->
                                            attempt {
                                                val u = AuthScreensApi.ldap(LdapForm(user.trim(), password))
                                                Session.adoptToken(u.token ?: throw ApiError(500, "The server sent no session."))
                                                if (Session.value.status != SessionStatus.SignedIn) {
                                                    throw ApiError(
                                                        401,
                                                        t("auth.landing.failed", "That sign-in didn't complete. Try again."),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                passwordActive -> {
                                    PasswordForm {
                                        this.signUp = signUp
                                        onboarding = options.onboarding
                                        confirmPassword = options.confirmPassword
                                        this.busy = busy
                                        onSubmit = { name, email, password ->
                                            attempt {
                                                if (signUp) Session.signUp(name, email, password) else Session.signIn(email, password)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (options.providers.isNotEmpty() && !signUp) {
                            ProviderList {
                                providers = options.providers
                                divider = options.passwordForm || options.ldap
                                onPick = { ReturnTo.remember(redirect) }
                            }
                        }
                        if (!options.onboarding && options.signUp) {
                            div {
                                className = cx("auth-screens-switch")
                                span {
                                    className = cx("muted")
                                    +if (signUp) t("auth.have-account", "Have an account?") else t("auth.no-account", "New here?")
                                }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    testId = "auth-switch"
                                    onClick = {
                                        setError(null)
                                        setShowOauthError(false)
                                        Nav.go(authPath(signUp = !signUp, redirect = redirect))
                                    }
                                    +if (signUp) t("auth.to-signin", "Sign in") else t("auth.to-signup", "Create an account")
                                }
                            }
                        }
                    }
                }
            }
            div {
                className = cx("auth-screens-foot")
                Link {
                    to = "/licences"
                    +t("auth.licences", "Licences")
                }
            }
        }
    }

/** `/auth` with the sign-up mode and the redirect target kept. */
fun authPath(
    signUp: Boolean,
    redirect: String?,
): String {
    val query = listOfNotNull("mode=signup".takeIf { signUp }, safeRedirect(redirect)?.let { "redirect=${encodeURIComponent(it)}" })
    return if (query.isEmpty()) "/auth" else "/auth?" + query.joinToString("&")
}

/** The token an OAuth round trip leaves behind: the fragment (`#token=`) or the readable `token` cookie. */
private fun landingToken(hash: String): String? = hashToken(hash) ?: cookieValue(browser.document.cookie as String, "token")

private external interface NoticesProps : Props {
    var notice: String?
    var error: String?
}

private val Notices =
    FC<NoticesProps>("AuthNotices") { props ->
        props.notice?.let { n ->
            Notice {
                kind = NoticeKind.Warn
                +n
            }
        }
        props.error?.let { err ->
            Notice {
                kind = NoticeKind.Error
                +err
            }
        }
    }

private external interface WorkingProps : Props {
    var title: String
    var message: String
}

private val Working =
    FC<WorkingProps>("AuthWorking") { props ->
        h1 {
            className = cx("auth-screens-title")
            +props.title
        }
        div {
            className = cx("auth-screens-working")
            role = role("status")
            Spinner { small = true }
            span { +props.message }
        }
    }

private external interface AutomaticProps : Props {
    var error: String?
    var notice: String?
    var busy: Boolean
    var onSignIn: () -> Unit
}

/**
 * Trusted-header and no-account servers: no form. Sign in by itself when the page opens; after a sign-out (or a
 * failure) wait for a click, so signing out doesn't bounce straight back in.
 */
private val AutomaticSignIn =
    FC<AutomaticProps>("AutomaticSignIn") { props ->
        val waiting = SessionSync.endedHere || props.notice != null
        useEffectOnce { if (!waiting) props.onSignIn() }
        val failed = props.error != null
        h1 {
            className = cx("auth-screens-title")
            +when {
                failed -> t("auth.auto.failed", "Couldn't sign you in")
                props.busy || !waiting -> t("auth.landing.title", "Signing you in")
                else -> t("auth.auto.out", "You're signed out")
            }
        }
        Notices {
            notice = props.notice?.takeIf { !failed }
            error = props.error
        }
        if (props.busy || (!waiting && !failed)) {
            div {
                className = cx("auth-screens-working")
                role = role("status")
                Spinner { small = true }
                span { +t("auth.auto.sub", "Your organisation signs you in automatically…") }
            }
        } else {
            if (!failed) {
                p {
                    className = cx("auth-screens-sub")
                    +t("auth.auto.again", "Your organisation signs you in. Continue when you're ready.")
                }
            }
            Button {
                variant = ButtonVariant.Primary
                size = ButtonSize.Lg
                block = true
                testId = "auth-continue"
                onClick = props.onSignIn
                +if (failed) t("auth.auto.retry", "Try again") else t("auth.auto.continue", "Continue")
            }
        }
    }

private external interface ProviderListProps : Props {
    var providers: List<Provider>
    var divider: Boolean
    var onPick: () -> Unit
}

private val ProviderList =
    FC<ProviderListProps>("ProviderList") { props ->
        if (props.divider) {
            div {
                className = cx("auth-screens-or")
                ariaHidden = true
                span { +t("auth.or", "or") }
            }
        }
        div {
            className = cx("auth-screens-oauth")
            for (provider in props.providers) {
                a {
                    key = react.Key(provider.id)
                    className = cx("ui-btn", "ui-btn--block", "ui-btn--lg")
                    href = provider.loginUrl
                    asDynamic()["data-testid"] = "oauth-${provider.id}"
                    onClick = { props.onPick() }
                    Icon { name = providerIcon(provider.id) }
                    +t("auth.oauth", "Continue with {name}", "name" to provider.label)
                }
            }
        }
    }

private fun providerIcon(id: String): IconName =
    when (id.lowercase()) {
        "github" -> IconName.Code
        "google", "microsoft", "feishu" -> IconName.Globe
        else -> IconName.Shield
    }

private external interface PasswordFormProps : Props {
    var signUp: Boolean
    var onboarding: Boolean
    var confirmPassword: Boolean
    var busy: Boolean
    var onSubmit: (name: String, email: String, password: String) -> Unit
}

/** Email and password: sign in, or create an account (the first admin while onboarding). */
private val PasswordForm =
    FC<PasswordFormProps>("PasswordForm") { props ->
        val (fullName, setFullName) = useState("")
        val (email, setEmail) = useState("")
        val (password, setPassword) = useState("")
        val (confirm, setConfirm) = useState("")
        val (confirmError, setConfirmError) = useState<String?>(null)
        val signUp = props.signUp
        val askConfirm = signUp && props.confirmPassword
        form {
            className = cx("auth-screens-form")
            asDynamic().noValidate = true
            asDynamic()["data-testid"] = if (signUp) "auth-signup-form" else "auth-signin-form"
            onSubmit = { e ->
                e.preventDefault()
                val problem = if (signUp) signUpProblem(password, confirm.takeIf { askConfirm }) else null
                setConfirmError(problem)
                if (problem == null) props.onSubmit(fullName, email, password)
            }
            if (signUp) {
                TextField {
                    label = t("auth.name", "Name")
                    inputId = "name"
                    value = fullName
                    onChange = { setFullName(it) }
                    autoComplete = "name"
                    required = true
                    autoFocus = true
                }
            }
            TextField {
                label = t("auth.email", "Email")
                inputId = "email"
                type = "email"
                value = email
                onChange = { setEmail(it) }
                autoComplete = if (signUp) "email" else "username"
                required = true
                autoFocus = !signUp
            }
            PasswordInput {
                label = t("auth.password", "Password")
                inputId = "password"
                value = password
                onChange = { setPassword(it) }
                autoComplete = if (signUp) "new-password" else "current-password"
            }
            if (askConfirm) {
                PasswordInput {
                    label = t("auth.confirm", "Confirm password")
                    inputId = "confirm-password"
                    value = confirm
                    onChange = {
                        setConfirm(it)
                        setConfirmError(null)
                    }
                    autoComplete = "new-password"
                    error = confirmError
                }
            }
            Button {
                submit = true
                variant = ButtonVariant.Primary
                size = ButtonSize.Lg
                block = true
                loading = props.busy
                disabled = email.isBlank() || password.isEmpty() || (signUp && fullName.isBlank()) || (askConfirm && confirm.isEmpty())
                testId = "auth-submit"
                +when {
                    props.onboarding -> t("auth.onboarding.submit", "Create admin account")
                    signUp -> t("auth.signup.submit", "Create account")
                    else -> t("auth.signin.submit", "Sign in")
                }
            }
        }
    }

private external interface LdapFormProps : Props {
    var busy: Boolean
    var onSubmit: (user: String, password: String) -> Unit
}

/** Directory sign-in: the LDAP user name (not an email) and password. */
private val LdapSignInForm =
    FC<LdapFormProps>("LdapSignInForm") { props ->
        val (user, setUser) = useState("")
        val (password, setPassword) = useState("")
        form {
            className = cx("auth-screens-form")
            asDynamic().noValidate = true
            asDynamic()["data-testid"] = "auth-ldap-form"
            onSubmit = { e ->
                e.preventDefault()
                props.onSubmit(user, password)
            }
            TextField {
                label = t("auth.ldap.user", "Username")
                inputId = "ldap-user"
                value = user
                onChange = { setUser(it) }
                autoComplete = "username"
                required = true
                autoFocus = true
            }
            PasswordInput {
                label = t("auth.password", "Password")
                inputId = "ldap-password"
                value = password
                onChange = { setPassword(it) }
                autoComplete = "current-password"
            }
            Button {
                submit = true
                variant = ButtonVariant.Primary
                size = ButtonSize.Lg
                block = true
                loading = props.busy
                disabled = user.isBlank() || password.isBlank()
                testId = "auth-ldap-submit"
                +t("auth.ldap.submit", "Sign in with LDAP")
            }
        }
    }

private external fun encodeURIComponent(s: String): String

package atrium.features.authscreens

import atrium.app.RouteProps
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.session.Auth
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
import web.storage.localStorage

/**
 * `/auth`: every way into Atrium the server offers (`GET /auth/methods`, see [AuthOptions]): first-run setup of the
 * administrator, email and password (sign-in, and sign-up when the admin allows it), the directory (LDAP), single
 * sign-on buttons (and the `?error=` of their round trip), and "Continue" behind an authenticating proxy. After
 * sign-in the router sends the user on to `?redirect=` (or `/`).
 */
val AuthPage =
    FC<RouteProps>("AuthPage") { props ->
        val auth = useStore(Auth)
        val options = authOptions(auth.methods)
        val location = props.location
        val redirect = safeRedirect(location.query("redirect"))
        val oauthError = location.query("error")?.takeIf { it.isNotBlank() }
        // Sign-up is a URL (`/auth?mode=signup`): linkable, and Back returns to sign-in.
        val signUp = !options.setup && options.signUp && location.query("mode") == "signup"

        val (method, setMethod) = useState { options.initialMethod(PreferredMethod.get()) }
        val (error, setError) = useState<String?>(null)
        val (showOauthError, setShowOauthError) = useState(true)
        val (busy, setBusy) = useState(false)

        useEffectOnce { Auth.refreshMethods() }
        useEffect(options.ldap, options.passwordForm) { setMethod(options.initialMethod(PreferredMethod.get())) }

        // Straight to the only provider when the admin asks for it, unless the user just signed out or something
        // went wrong (then they choose).
        val autoProvider =
            options.autoRedirect?.takeIf {
                oauthError == null && auth.notice == null && !SignedOut.recently() && !options.passwordForm && !options.ldap
            }
        useEffect(autoProvider?.id) {
            if (autoProvider != null) browser.location.assign(Server.auth.startOauthSignIn(autoProvider.id, redirect))
        }

        fun attempt(block: suspend () -> Unit) {
            if (busy) return
            setError(null)
            setShowOauthError(false)
            Auth.clearNotice()
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiProblem) {
                    setError(signInError(e))
                } finally {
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
                    auth.methods == null -> {
                        Working {
                            title = t("auth.loading.title", "Sign in")
                            message = t("auth.loading.sub", "Loading…")
                        }
                    }

                    autoProvider != null -> {
                        Working {
                            title = t("auth.landing.title", "Signing you in")
                            message = t("auth.redirect.sub", "Taking you to {name}…", "name" to autoProvider.label)
                        }
                    }

                    else -> {
                        val ldapActive = !signUp && !options.setup && method == Method.Ldap && options.ldap
                        val passwordActive = !ldapActive && (options.passwordForm || options.setup)
                        h1 {
                            className = cx("auth-screens-title")
                            +when {
                                options.setup -> t("auth.setup.title", "Set up Atrium")
                                signUp -> t("auth.signup.title", "Create an account")
                                options.nothing -> t("auth.none.title", "Sign-in is turned off")
                                else -> t("auth.signin.title", "Sign in to Atrium")
                            }
                        }
                        p {
                            className = cx("auth-screens-sub")
                            +when {
                                options.setup -> {
                                    t(
                                        "auth.setup.sub",
                                        "No accounts exist yet. The account you create now is the administrator, and sign-ups close.",
                                    )
                                }

                                signUp -> {
                                    t("auth.signup.sub", "An administrator may need to approve new accounts.")
                                }

                                options.nothing -> {
                                    t("auth.none.sub", "This server has no sign-in method turned on. Ask your administrator.")
                                }

                                ldapActive -> {
                                    t("auth.ldap.sub", "Use your {label} account.", "label" to (options.ldapLabel ?: "LDAP"))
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
                                        TabItem(Method.Ldap.name, options.ldapLabel ?: "LDAP"),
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
                            notice = auth.notice?.takeIf { error == null }
                            this.error = error ?: oauthError?.takeIf { showOauthError }?.let { oauthErrorText(it) }
                        }
                        if (options.trustedHeader && !options.setup && !signUp) {
                            TrustedHeaderPanel {
                                this.busy = busy
                                alone = !options.passwordForm && !options.ldap && options.providers.isEmpty()
                                waiting = SignedOut.recently() || auth.notice != null || error != null
                                onContinue = { attempt { Auth.signInWithTrustedHeader() } }
                            }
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
                                        label = options.ldapLabel ?: "LDAP"
                                        this.busy = busy
                                        onSubmit = { user, password -> attempt { Auth.signInWithLdap(user, password) } }
                                    }
                                }

                                passwordActive -> {
                                    PasswordForm {
                                        this.signUp = signUp || options.setup
                                        setup = options.setup
                                        confirmPassword = options.confirmPassword
                                        this.busy = busy
                                        onSubmit = { name, email, password ->
                                            attempt {
                                                when {
                                                    options.setup -> Auth.setup(name, email, password)
                                                    signUp -> Auth.signUp(name, email, password)
                                                    else -> Auth.signIn(email, password)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (options.providers.isNotEmpty() && !signUp && !options.setup) {
                            ProviderList {
                                providers = options.providers
                                divider = options.passwordForm || options.ldap || options.trustedHeader
                                returnTo = redirect
                            }
                        }
                        if (!options.setup && options.signUp) {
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

/** The sign-in method the user picked last time (when the server offers both). */
object PreferredMethod {
    private const val KEY = "atrium.auth.method"

    fun get(): Method? = Method.entries.firstOrNull { it.name == localStorage.getItem(KEY) }

    fun set(m: Method) = localStorage.setItem(KEY, m.name)
}

/**
 * The user signed out on this device and hasn't signed in since: the core's session store keeps this mark
 * (`atrium.signedOut`) so automatic ways in (the trusted header, the only provider) wait for a click (auth.md rule 11).
 */
object SignedOut {
    fun recently(): Boolean = localStorage.getItem("atrium.signedOut") != null
}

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
            div {
                role = role("alert")
                asDynamic()["data-testid"] = "auth-error"
                Notice {
                    kind = NoticeKind.Error
                    +err
                }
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

private external interface TrustedHeaderProps : Props {
    var busy: Boolean
    var alone: Boolean
    var waiting: Boolean
    var onContinue: () -> Unit
}

/**
 * Behind an authenticating proxy (rule 11): "Continue" signs in as the person the proxy names. The core tries this
 * by itself at startup, so the screen shows only after a sign-out or a failure: it waits for a click.
 */
private val TrustedHeaderPanel =
    FC<TrustedHeaderProps>("TrustedHeaderPanel") { props ->
        div {
            className = cx("auth-screens-trusted")
            asDynamic()["data-testid"] = "auth-trusted"
            if (props.alone) {
                p {
                    className = cx("auth-screens-sub")
                    +if (props.waiting) {
                        t("auth.trusted.again", "Your organisation signs you in. Continue when you're ready.")
                    } else {
                        t("auth.trusted.sub", "Your organisation signs you in automatically.")
                    }
                }
            }
            Button {
                variant = if (props.alone) ButtonVariant.Primary else ButtonVariant.Secondary
                size = ButtonSize.Lg
                block = true
                icon = IconName.Shield
                loading = props.busy
                testId = "auth-continue"
                onClick = props.onContinue
                +t("auth.trusted.continue", "Continue")
            }
        }
    }

private external interface ProviderListProps : Props {
    var providers: List<Provider>
    var divider: Boolean
    var returnTo: String?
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
                    href = Server.auth.startOauthSignIn(provider.id, props.returnTo)
                    asDynamic()["data-testid"] = "oauth-${provider.id}"
                    Icon { name = providerIcon(provider.id) }
                    +t("auth.oauth", "Continue with {name}", "name" to provider.label)
                }
            }
        }
    }

private fun providerIcon(id: String): IconName =
    when (id.lowercase()) {
        "github" -> IconName.Code
        "google", "microsoft" -> IconName.Globe
        else -> IconName.Shield
    }

private external interface PasswordFormProps : Props {
    var signUp: Boolean
    var setup: Boolean
    var confirmPassword: Boolean
    var busy: Boolean
    var onSubmit: (name: String, email: String, password: String) -> Unit
}

/** Email and password: sign in, or create an account (the first admin during setup). */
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
            asDynamic()["data-testid"] =
                when {
                    props.setup -> "auth-setup-form"
                    signUp -> "auth-signup-form"
                    else -> "auth-signin-form"
                }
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
                    props.setup -> t("auth.setup.submit", "Create admin account")
                    signUp -> t("auth.signup.submit", "Create account")
                    else -> t("auth.signin.submit", "Sign in")
                }
            }
        }
    }

private external interface LdapFormProps : Props {
    var label: String
    var busy: Boolean
    var onSubmit: (user: String, password: String) -> Unit
}

/** Directory sign-in: the directory username (not an email) and password. */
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
                disabled = user.isBlank() || password.isEmpty()
                testId = "auth-ldap-submit"
                +t("auth.ldap.submit", "Sign in with {label}", "label" to props.label)
            }
        }
    }

private external fun encodeURIComponent(s: String): String

package atrium.features.authscreens

import atrium.core.nav.safeAppPath
import atrium.core.server.ApiProblem
import atrium.core.server.AuthMethods

/** A single sign-on button: sign-in starts at `GET /auth/oauth/<id>/start`. */
data class Provider(
    val id: String,
    val label: String,
)

/** Which form the sign-in screen shows when both are offered. */
enum class Method { Password, Ldap }

/**
 * What the sign-in screen offers, derived from `GET /auth/methods` (features/auth.md rule 1; pure, unit-tested).
 *
 * - [setup]: no account exists yet; the form creates the administrator (rule 2), whatever else is on.
 * - [trustedHeader]: an authenticating proxy signs people in; the screen offers "Continue" (rule 11).
 */
data class AuthOptions(
    val setup: Boolean = false,
    val passwordForm: Boolean = false,
    val signUp: Boolean = false,
    val confirmPassword: Boolean = false,
    /** The directory's label ("Company directory"), or null when LDAP is off. */
    val ldapLabel: String? = null,
    val providers: List<Provider> = emptyList(),
    val trustedHeader: Boolean = false,
    /** Go straight to this provider (the admin asked for it and it is the only way in). */
    val autoRedirect: Provider? = null,
) {
    val ldap: Boolean get() = ldapLabel != null

    /** Both the email form and LDAP are on: the screen shows a switch between them. */
    val methodChoice: Boolean get() = passwordForm && ldap

    /** Nothing is on and setup is not required: "Sign-in is turned off". */
    val nothing: Boolean get() = !setup && !passwordForm && !ldap && providers.isEmpty() && !trustedHeader

    /** The form to start with: LDAP when it is the only form, else the user's last choice. */
    fun initialMethod(preferred: Method?): Method =
        when {
            ldap && !passwordForm -> Method.Ldap
            ldap && preferred == Method.Ldap -> Method.Ldap
            else -> Method.Password
        }
}

fun authOptions(m: AuthMethods?): AuthOptions {
    if (m == null) return AuthOptions()
    if (m.setupRequired) return AuthOptions(setup = true, passwordForm = true, confirmPassword = true)
    val providers = m.oauthProviders.map { Provider(it.id, it.label.ifBlank { providerLabel(it.id) }) }.sortedBy { it.label.lowercase() }
    return AuthOptions(
        passwordForm = m.passwordLogin,
        // The server accepts sign-ups only with password sign-in on (rule 3).
        signUp = m.signupEnabled && m.passwordLogin,
        confirmPassword = m.signupPasswordConfirmation,
        ldapLabel = m.ldap?.label?.ifBlank { "LDAP" },
        providers = providers,
        trustedHeader = m.trustedHeader,
        autoRedirect = providers.singleOrNull()?.takeIf { m.oauthAutoRedirect },
    )
}

/** A name for a provider whose label the server left empty. */
fun providerLabel(id: String): String =
    when (id.lowercase()) {
        "google" -> "Google"
        "microsoft" -> "Microsoft"
        "github" -> "GitHub"
        "oidc" -> "single sign-on"
        else -> id.replaceFirstChar { it.uppercase() }
    }

/**
 * An in-app path that is safe to send the user to after sign-in: same site (`/...` but not `//host`), not the
 * sign-in screen itself; [safeAppPath] lists the other-origin spellings it rejects. Null otherwise.
 */
fun safeRedirect(target: String?): String? {
    val t = safeAppPath(target?.trim()) ?: return null
    if (t == "/auth" || t.startsWith("/auth?") || t.startsWith("/auth/") || t.startsWith("/auth#")) return null
    return t
}

/** The message for a failed sign-in, sign-up or setup call (rules 3–6, 10, 12). */
fun signInError(e: ApiProblem): String =
    when (e.code) {
        "auth.invalid_credentials" -> {
            "Wrong email or password."
        }

        ApiProblem.RATE_LIMITED -> {
            "Too many attempts. Try again in ${retryText(e.retryAfterSeconds ?: 60)}."
        }

        ApiProblem.ACCOUNT_DEACTIVATED -> {
            "This account has been deactivated. Ask an administrator."
        }

        "auth.setup_done" -> {
            "Atrium is already set up. Sign in instead."
        }

        "users.email_taken" -> {
            "An account with this email already exists. Sign in instead."
        }

        "feature_disabled" -> {
            when (e.feature) {
                "signup" -> "Sign-ups are closed on this server."
                "password_login" -> "Email sign-in is turned off on this server."
                "trusted_header" -> "Automatic sign-in isn't available here."
                else -> e.text
            }
        }

        "auth.trusted_header_missing" -> {
            "Your organisation's proxy didn't say who you are. Try again, or ask your administrator."
        }

        "auth.ldap_email_missing" -> {
            "Your directory account has no email address. Ask your administrator."
        }

        "auth.ldap_email_taken" -> {
            "An Atrium account already uses your directory email. Ask an administrator to link them."
        }

        ApiProblem.VALIDATION_FAILED -> {
            e.errors.firstOrNull()?.let { fieldText(it.field, it.message) } ?: e.text
        }

        else -> {
            when {
                e.status == 0 -> "Can't reach the server. Check your connection and try again."
                e.status == 502 || e.status == 504 -> "The directory didn't answer. Try again in a moment."
                e.status >= 500 -> "The server couldn't sign you in (${e.status}). Try again in a moment."
                else -> e.text
            }
        }
    }

/** "45 seconds", "15 minutes". */
fun retryText(seconds: Int): String =
    when {
        seconds < 90 -> "$seconds seconds"
        else -> "${(seconds + 59) / 60} minutes"
    }

private fun fieldText(
    field: String,
    message: String,
): String =
    when (field) {
        "password", "newPassword" -> "Password: $message"
        "email" -> "Email: $message"
        "name" -> "Name: $message"
        else -> message
    }

/** The message for `/auth?error=<code>` after a single sign-on round trip (rules 16–17). */
fun oauthErrorText(code: String): String =
    when (code) {
        "oauth.state_invalid" -> {
            "That sign-in link expired or was already used. Start again."
        }

        "oauth.provider_error" -> {
            "The sign-in provider reported a problem. Try again."
        }

        "oauth.email_missing" -> {
            "The provider didn't share your email address."
        }

        "oauth.email_unverified" -> {
            "Your email address isn't verified with the provider."
        }

        "oauth.email_taken" -> {
            "An account with your email already exists. Sign in with your password, or ask an administrator to link them."
        }

        "oauth.domain_not_allowed" -> {
            "Accounts from your email domain can't sign in here."
        }

        "oauth.role_not_allowed" -> {
            "Your account isn't allowed to use Atrium. Ask your administrator."
        }

        "oauth.signup_disabled" -> {
            "There is no Atrium account for you, and new accounts are closed."
        }

        "account_deactivated" -> {
            "This account has been deactivated. Ask an administrator."
        }

        else -> {
            "Single sign-on didn't complete ($code). Try again."
        }
    }

/** Client-side checks before a form is sent: the first problem, or null. [confirm] is null when not asked. */
fun signUpProblem(
    password: String,
    confirm: String?,
): String? =
    when {
        confirm != null && confirm != password -> "The passwords don't match."
        password.codePointCount() > 256 -> "Use at most 256 characters."
        else -> null
    }

/** Unicode code points (the server's 256 limit counts these, not UTF-16 units). */
fun String.codePointCount(): Int {
    var n = 0
    var i = 0
    while (i < length) {
        i += if (this[i].isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) 2 else 1
        n++
    }
    return n
}

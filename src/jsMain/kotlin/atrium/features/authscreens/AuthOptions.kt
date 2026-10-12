package atrium.features.authscreens

import atrium.core.api.ApiError
import atrium.core.api.AppConfig
import atrium.core.api.Banner

/** An OAuth/OIDC provider button: sign-in starts at `/oauth/<id>/login`. */
data class Provider(
    val id: String,
    val label: String,
) {
    val loginUrl: String get() = "/oauth/$id/login"
}

/** Which way of signing in a form uses. */
enum class Method { Password, Ldap }

/**
 * What the sign-in screen offers on this server, derived from `/api/config` (pure; unit-tested).
 *
 * - [onboarding]: no account exists yet; the first sign-up creates the administrator.
 * - [automatic]: no form at all; the server signs the browser in by itself (an authenticating proxy sets a
 *   trusted email header, or the server runs without accounts).
 */
data class AuthOptions(
    val onboarding: Boolean = false,
    val passwordForm: Boolean = true,
    val signUp: Boolean = false,
    val confirmPassword: Boolean = false,
    val ldap: Boolean = false,
    val providers: List<Provider> = emptyList(),
    val automatic: Boolean = false,
    /** Go straight to this provider (the server asks for it and it is the only provider). */
    val autoRedirect: Provider? = null,
) {
    /** Both the email form and LDAP are on: the screen shows a switch between them. */
    val methodChoice: Boolean get() = passwordForm && ldap

    val hasAnyMethod: Boolean get() = automatic || onboarding || passwordForm || ldap || providers.isNotEmpty()

    /** The method to start with: LDAP when it is the only form, else the user's last choice. */
    fun initialMethod(preferred: Method?): Method =
        when {
            ldap && !passwordForm -> Method.Ldap
            ldap && preferred == Method.Ldap -> Method.Ldap
            else -> Method.Password
        }
}

fun authOptions(config: AppConfig?): AuthOptions {
    if (config == null) return AuthOptions()
    val f = config.features
    val automatic = f.authTrustedHeader || !f.auth
    val onboarding = config.onboarding && !automatic
    val loginForm = f.enableLoginForm
    val providers =
        config.oauth.providers
            .map { (id, name) -> Provider(id, providerLabel(id, name)) }
            .sortedBy { it.label.lowercase() }
    return AuthOptions(
        onboarding = onboarding,
        passwordForm = !automatic && (loginForm || onboarding),
        // The server accepts sign-ups only with both the sign-up switch and the login form on (or the first one).
        signUp = !automatic && (onboarding || (f.enableSignup && loginForm)),
        confirmPassword = f.enableSignupPasswordConfirmation,
        ldap = !automatic && !onboarding && f.enableLdap,
        providers = if (automatic || onboarding) emptyList() else providers,
        automatic = automatic,
        autoRedirect = providers.singleOrNull()?.takeIf { config.oauth.autoRedirect && !automatic && !onboarding },
    )
}

/** The server sends provider ids as their names unless one was configured (`"github": "github"`). */
fun providerLabel(
    id: String,
    name: String,
): String {
    if (name.isNotBlank() && name != id) return name
    return when (id.lowercase()) {
        "google" -> "Google"
        "microsoft" -> "Microsoft"
        "github" -> "GitHub"
        "feishu" -> "Feishu"
        "oidc" -> "single sign-on"
        else -> id.replaceFirstChar { it.uppercase() }
    }
}

/**
 * An in-app path that is safe to send the user to after sign-in: same site (`/...` but not `//host`), not the
 * sign-in screen itself, no backslashes (browsers read `/\host` as another origin). Null otherwise.
 */
fun safeRedirect(target: String?): String? {
    val t = target?.trim() ?: return null
    if (!t.startsWith("/") || t.startsWith("//") || '\\' in t) return null
    if (t == "/auth" || t.startsWith("/auth?") || t.startsWith("/auth/") || t.startsWith("/auth#")) return null
    return t
}

/** `name` from a `document.cookie` string (`a=1; token=xyz`), or null. */
fun cookieValue(
    cookies: String,
    name: String,
): String? =
    cookies
        .split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotEmpty() && it != "null" && it != "\"\"" }

/** `token` from a URL fragment (`#token=<jwt>&...`), or null. */
fun hashToken(hash: String): String? =
    hash
        .removePrefix("#")
        .split('&')
        .firstOrNull { it.startsWith("token=") }
        ?.removePrefix("token=")
        ?.takeIf { it.isNotEmpty() }

/** The message to show for a failed sign-in call. */
fun signInError(e: ApiError): String =
    when {
        e.status == 0 -> "Can't reach the server. Check your connection and try again."
        e.status == 429 -> "Too many attempts. Wait a few minutes, then try again."
        e.status >= 500 -> "The server couldn't sign you in (${e.status}). Try again in a moment."
        else -> e.detail
    }

/**
 * Client-side checks before a form is sent; the first problem, or null.
 * [confirm] is null when the server doesn't ask for the password twice.
 */
fun signUpProblem(
    password: String,
    confirm: String?,
): String? =
    when {
        confirm != null && confirm != password -> "The passwords don't match."
        else -> null
    }

/** A banner is hidden once dismissed; editing it (a new timestamp) brings it back. */
fun bannerKey(b: Banner): String = "${b.id}:${b.timestamp ?: 0}"

fun visibleBanners(
    banners: List<Banner>,
    dismissed: Set<String>,
): List<Banner> =
    banners.filter { b ->
        (b.content.isNotBlank() || !b.title.isNullOrBlank()) &&
            !(b.dismissible && bannerKey(b) in dismissed)
    }

/** Banner `type` (`info`, `warning`, `error`, `success`, anything else) to its look. */
enum class BannerTone { Info, Warning, Error, Success }

fun bannerTone(type: String): BannerTone =
    when (type.lowercase()) {
        "warning", "warn" -> BannerTone.Warning
        "error", "danger" -> BannerTone.Error
        "success" -> BannerTone.Success
        else -> BannerTone.Info
    }

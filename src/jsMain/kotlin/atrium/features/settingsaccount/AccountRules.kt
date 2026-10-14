package atrium.features.settingsaccount

import atrium.core.i18n.t
import atrium.core.server.ApiKey
import atrium.core.server.ApiProblem
import atrium.core.server.Session
import kotlin.js.Date

/** Field errors of the change-password form (null = fine). */
data class PasswordErrors(
    val current: String? = null,
    val next: String? = null,
    val confirm: String? = null,
) {
    val isEmpty: Boolean get() = current == null && next == null && confirm == null
}

/** Checks done before the server sees a password change (features/auth.md rule 4; the server checks the minimum). */
object PasswordRules {
    /** At most 256 Unicode code points. */
    const val MAX_CHARS = 256

    fun check(
        current: String,
        next: String,
        confirm: String,
    ): PasswordErrors =
        PasswordErrors(
            current = if (current.isEmpty()) t("settings-account.password.need-current", "Enter your current password.") else null,
            next =
                when {
                    next.isEmpty() -> t("settings-account.password.need-new", "Enter a new password.")
                    codePoints(next) > MAX_CHARS -> t("settings-account.password.too-long", "Use at most 256 characters.")
                    next == current -> t("settings-account.password.same", "Choose a password different from the current one.")
                    else -> null
                },
            confirm =
                if (next.isNotEmpty() && confirm != next) t("settings-account.password.mismatch", "The passwords don't match.") else null,
        )

    /** The server's answer to `PUT /me/password`, put on the field it is about. */
    fun fromProblem(e: ApiProblem): PasswordErrors =
        when {
            e.code == "auth.wrong_password" -> {
                PasswordErrors(current = t("settings-account.password.wrong", "That isn't your current password."))
            }

            e.fieldError("newPassword") != null -> {
                val f = e.fieldError("newPassword")!!
                PasswordErrors(
                    next =
                        if (f.code == "same_as_current") {
                            t("settings-account.password.same", "Choose a password different from the current one.")
                        } else {
                            f.message
                        },
                )
            }

            e.fieldError("currentPassword") != null -> {
                PasswordErrors(current = e.fieldError("currentPassword")!!.message)
            }

            else -> {
                PasswordErrors()
            }
        }

    private fun codePoints(s: String): Int {
        var n = 0
        var i = 0
        while (i < s.length) {
            i += if (s[i].isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) 2 else 1
            n++
        }
        return n
    }
}

/** API key rules and labels (features/auth.md rule 25). */
object ApiKeys {
    const val MAX_KEYS = 20
    const val MAX_PATHS = 20

    /** Expiry choices of the create form, in days (null = never). */
    val EXPIRY_DAYS: List<Int?> = listOf(null, 7, 30, 90, 365)

    /** The `expiresAt` for [days] from [nowMs] (RFC 3339, UTC). */
    fun expiresAt(
        days: Int?,
        nowMs: Double = Date.now(),
    ): String? = days?.let { Date(nowMs + it * 86_400_000.0).toISOString() }

    /**
     * The allowed paths typed one per line (or separated by commas): trimmed, blank lines dropped, duplicates removed.
     * Returns the list (null = every path) or the first problem.
     */
    fun parsePaths(text: String): Pair<List<String>?, String?> {
        val paths =
            text
                .split('\n', ',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        if (paths.isEmpty()) return null to null
        if (paths.size > MAX_PATHS) return null to t("settings-account.key.paths-many", "Use at most 20 paths.")
        val bad = paths.firstOrNull { !it.startsWith("/api/v1/") || it.contains("..") || it.contains(' ') }
        if (bad != null) return null to t("settings-account.key.paths-bad", "“{path}” must start with /api/v1/.", "path" to bad)
        return paths to null
    }

    /** True once [key] has expired. */
    fun expired(
        key: ApiKey,
        nowMs: Double = Date.now(),
    ): Boolean = key.expiresAt?.let { Date(it).getTime() <= nowMs } == true
}

/** Session list rules (features/auth.md rule 7–8). */
object Sessions {
    /** The current session first, then the most recently seen. */
    fun sorted(list: List<Session>): List<Session> =
        list.sortedWith(compareByDescending<Session> { it.current }.thenByDescending { Date(it.lastSeenAt).getTime() })

    /** "Password", "Single sign-on (google)", "Directory", "Proxy". */
    fun methodLabel(s: Session): String =
        when (s.method) {
            "password" -> t("settings-account.sessions.password", "Password")
            "ldap" -> t("settings-account.sessions.ldap", "Directory (LDAP)")
            "oauth" -> t("settings-account.sessions.oauth", "Single sign-on") + (s.provider?.let { " ($it)" } ?: "")
            "trusted_header" -> t("settings-account.sessions.proxy", "Organisation proxy")
            else -> s.method
        }
}

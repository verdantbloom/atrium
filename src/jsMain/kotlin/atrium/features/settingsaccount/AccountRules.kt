package atrium.features.settingsaccount

import atrium.core.i18n.t

/** Field errors of the change-password form (null = fine). */
data class PasswordErrors(
    val current: String? = null,
    val next: String? = null,
    val confirm: String? = null,
) {
    val isEmpty: Boolean get() = current == null && next == null && confirm == null
}

/** Checks done before the server sees a password change. */
object PasswordRules {
    /** The server's limit (bcrypt): the password's UTF-8 encoding must fit in 72 bytes. */
    const val MAX_BYTES = 72

    fun check(
        current: String,
        next: String,
        confirm: String,
    ): PasswordErrors =
        PasswordErrors(
            current = if (current.isEmpty()) t("settings-account.password.need-current", "Enter your current password.") else null,
            next =
                when {
                    next.isEmpty() -> {
                        t("settings-account.password.need-new", "Enter a new password.")
                    }

                    next.encodeToByteArray().size > MAX_BYTES -> {
                        t(
                            "settings-account.password.too-long",
                            "Use at most 72 bytes (about 72 letters).",
                        )
                    }

                    next == current -> {
                        t("settings-account.password.same", "Choose a password different from the current one.")
                    }

                    else -> {
                        null
                    }
                },
            confirm =
                if (next.isNotEmpty() && confirm != next) t("settings-account.password.mismatch", "The passwords don't match.") else null,
        )
}

object ApiKeys {
    /** `sk-••••••••3f9a`: the prefix and the last four characters. */
    fun mask(key: String): String {
        if (key.length <= 8) return "•".repeat(key.length)
        val prefix = key.substringBefore('-', "").takeIf { it.isNotEmpty() && it.length <= 4 }?.let { "$it-" } ?: ""
        return prefix + "•".repeat(12) + key.takeLast(4)
    }
}

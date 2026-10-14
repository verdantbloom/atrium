package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.User
import atrium.core.server.UserCreate
import atrium.core.server.UserRole
import atrium.core.server.UserSource
import atrium.core.server.UserUpdate

/** Account roles, in the order the UI lists them. */
object Roles {
    val all = listOf(UserRole.Admin, UserRole.User, UserRole.Pending)

    fun label(role: UserRole): String =
        when (role) {
            UserRole.Admin -> "Admin"
            UserRole.User -> "User"
            UserRole.Pending -> "Pending"
            else -> role.value.replaceFirstChar { it.uppercase() }
        }

    /** Plural label for the filter chips ("Admins"). */
    fun plural(role: UserRole): String =
        when (role) {
            UserRole.Admin -> "Admins"
            UserRole.User -> "Users"
            UserRole.Pending -> "Pending"
            else -> label(role)
        }
}

/** How an account came to exist (`users.source`), as a short label. */
fun sourceLabel(source: UserSource): String =
    when (source) {
        UserSource.Local -> "Local"
        UserSource.Ldap -> "LDAP"
        UserSource.Oauth -> "Single sign-on"
        UserSource.TrustedHeader -> "Trusted header"
        UserSource.Scim -> "SCIM"
        else -> source.value
    }

/** The keys the server can sort users by (`sort`, `-` for descending). */
enum class UserSortColumn(
    val param: String,
    val label: String,
    /** Dates start newest first when picked; text starts A→Z. */
    val startsDescending: Boolean,
) {
    Name("name", "Name", false),
    Email("email", "Email", false),
    Role("role", "Role", false),
    LastActive("lastActiveAt", "Last active", true),
    Created("createdAt", "Joined", true),
}

data class UserSort(
    val column: UserSortColumn = UserSortColumn.Created,
    val ascending: Boolean = false,
) {
    /** The `sort` query value: `name`, `-createdAt`. */
    val param: String get() = if (ascending) column.param else "-${column.param}"

    /** Clicking a header: the same column flips the direction, another column starts in its natural direction. */
    fun toggle(next: UserSortColumn): UserSort =
        if (next ==
            column
        ) {
            copy(ascending = !ascending)
        } else {
            UserSort(next, !next.startsDescending)
        }

    /** `aria-sort` of a header. */
    fun ariaSort(of: UserSortColumn): String =
        when {
            of != column -> "none"
            ascending -> "ascending"
            else -> "descending"
        }

    companion object {
        /** The select on phones: one entry per column and direction (value = the `sort` parameter). */
        val options: List<Pair<String, String>> =
            UserSortColumn.entries.flatMap { c ->
                val order = if (c.startsDescending) listOf(false, true) else listOf(true, false)
                order.map { asc ->
                    val way =
                        when {
                            c.startsDescending && !asc -> "newest first"
                            c.startsDescending -> "oldest first"
                            asc -> "A to Z"
                            else -> "Z to A"
                        }
                    UserSort(c, asc).param to "${c.label}, $way"
                }
            }

        /** The inverse of [param] (unknown values give the default). */
        fun parse(value: String): UserSort {
            val asc = !value.startsWith("-")
            val key = value.removePrefix("-")
            val column = UserSortColumn.entries.firstOrNull { it.param == key } ?: return UserSort()
            return UserSort(column, asc)
        }
    }
}

/** Offset paging of the users table (the documented exception to cursor paging). */
object UserPaging {
    /** Rows per page. */
    const val PAGE_SIZE = 30

    fun pageCount(total: Int): Int = if (total <= 0) 1 else (total + PAGE_SIZE - 1) / PAGE_SIZE

    /** `offset` of page [page] (1-based). */
    fun offset(page: Int): Int = (page.coerceAtLeast(1) - 1) * PAGE_SIZE

    /** "31–60 of 75" (empty for no rows). */
    fun rangeLabel(
        page: Int,
        shown: Int,
        total: Int,
    ): String {
        if (total == 0 || shown == 0) return ""
        val from = offset(page) + 1
        return "$from–${from + shown - 1} of $total"
    }

    /** `q` must have 2–200 characters; shorter searches list everyone. */
    fun query(text: String): String? = text.trim().takeIf { it.length >= 2 }?.take(200)
}

/** "Active now": a request within the last three minutes. */
fun activeNow(
    lastActiveAt: String?,
    nowMs: Double = kotlin.js.Date.now(),
): Boolean {
    val at = Format.epochSeconds(lastActiveAt)
    return at > 0 && (nowMs / 1000 - at) < 180
}

/** The language choices of the add and edit forms ("" = the browser's language). */
object Locales {
    val known: List<Pair<String, String>> =
        listOf(
            "" to "Browser language",
            "en" to "English",
            "en-GB" to "English (UK)",
            "de" to "Deutsch",
            "fr" to "Français",
            "es" to "Español",
            "it" to "Italiano",
            "nl" to "Nederlands",
            "pt-BR" to "Português (Brasil)",
            "pl" to "Polski",
            "sv" to "Svenska",
            "ja" to "日本語",
            "zh-CN" to "中文（简体）",
        )

    /** [known], plus [current] when it is something else (so editing never drops it). */
    fun options(current: String?): List<Pair<String, String>> =
        if (current.isNullOrEmpty() || known.any { it.first == current }) known else known + (current to current)
}

/** The fields the identity provider owns while a user is linked to SCIM (rule 6, `users.managed_externally`). */
val MANAGED_FIELDS = setOf("name", "email", "active")

/** Validation and request bodies of the add and edit dialogs. */
object UserForms {
    private val emailPattern = Regex("^[^@\\s]+@[^@\\s]+$")

    fun emailError(email: String): String? {
        val e = email.trim()
        return when {
            e.isEmpty() -> "Enter an email address."
            e.length !in 3..254 || !emailPattern.matches(e) -> "That doesn't look like an email address."
            else -> null
        }
    }

    fun nameError(name: String): String? =
        when {
            name.isBlank() -> "Enter a name."
            name.trim().length > 200 -> "Use at most 200 characters."
            else -> null
        }

    /** The minimum length is a server setting: the server answers a field error for a short one. */
    fun passwordError(
        password: String,
        required: Boolean,
    ): String? =
        when {
            password.isEmpty() && required -> "Enter a password."
            codePoints(password) > 256 -> "Use at most 256 characters."
            else -> null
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

    fun addErrors(
        name: String,
        email: String,
        password: String,
    ): Map<String, String> =
        buildMap {
            nameError(name)?.let { put("name", it) }
            emailError(email)?.let { put("email", it) }
            passwordError(password, required = true)?.let { put("password", it) }
        }

    fun editErrors(
        name: String,
        email: String,
        password: String,
    ): Map<String, String> =
        buildMap {
            nameError(name)?.let { put("name", it) }
            emailError(email)?.let { put("email", it) }
            passwordError(password, required = false)?.let { put("password", it) }
        }

    fun create(
        name: String,
        email: String,
        password: String,
        role: UserRole,
        locale: String,
    ): UserCreate =
        UserCreate(
            name = name.trim(),
            email = email.trim(),
            password = password,
            role = role,
            locale = locale.ifEmpty { null },
        )

    /** A `PATCH /users/{id}` body with only what changed; `clear` names fields to set to null (the locale). */
    data class Changes(
        val update: UserUpdate,
        val clear: Set<String>,
    ) {
        val isEmpty: Boolean get() = update == UserUpdate() && clear.isEmpty()
    }

    fun changes(
        original: User,
        name: String,
        email: String,
        role: UserRole,
        password: String,
        locale: String,
    ): Changes {
        val newLocale = locale.ifEmpty { null }
        val clearLocale = newLocale == null && original.locale != null
        return Changes(
            UserUpdate(
                name = name.trim().takeIf { it != original.name },
                email = email.trim().takeIf { !it.equals(original.email, ignoreCase = true) },
                role = role.takeIf { it != original.role },
                password = password.takeIf { it.isNotEmpty() },
                locale = newLocale?.takeIf { it != original.locale },
            ),
            if (clearLocale) setOf("locale") else emptySet(),
        )
    }
}

/** What the users screens say for the server's refusals (`ApiProblem.code`). */
object UserProblems {
    const val SELF_CHANGE = "users.self_change"
    const val LAST_ADMIN = "users.last_admin"
    const val MANAGED_EXTERNALLY = "users.managed_externally"
    const val EMAIL_TAKEN = "users.email_taken"

    fun text(e: ApiProblem): String =
        when (e.code) {
            SELF_CHANGE -> "You can't change your own role, active state or password here, or delete your own account."
            LAST_ADMIN -> "This is the last active admin. Make someone else an admin first."
            MANAGED_EXTERNALLY -> "Name, email and active state of this account are managed by your identity provider (SCIM)."
            EMAIL_TAKEN -> "Another account already uses this email address."
            else -> e.text
        }

    /** The form field a problem belongs to, if any. */
    fun field(e: ApiProblem): Pair<String, String>? {
        if (e.code == EMAIL_TAKEN) return "email" to text(e)
        val f = e.errors.firstOrNull { it.field in setOf("name", "email", "password", "role", "locale", "transferTo") } ?: return null
        return f.field to f.message
    }
}

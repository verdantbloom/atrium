package atrium.features.adminusersgroups

import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Account roles, in the order the UI lists them. */
object Roles {
    const val ADMIN = "admin"
    const val USER = "user"
    const val PENDING = "pending"

    val all = listOf(ADMIN, USER, PENDING)

    fun label(role: String): String =
        when (role) {
            ADMIN -> "Admin"
            USER -> "User"
            PENDING -> "Pending"
            else -> role.replaceFirstChar { it.uppercase() }
        }

    /** Plural label for filters ("Admins"). */
    fun plural(role: String): String =
        when (role) {
            ADMIN -> "Admins"
            USER -> "Users"
            PENDING -> "Pending"
            else -> label(role)
        }
}

/** The columns the server can sort users by (`order_by`). */
enum class UserSortColumn(
    val param: String,
    val label: String,
    /** Dates sort newest first when picked; text sorts A→Z. */
    val startsDescending: Boolean,
) {
    Name("name", "Name", false),
    Email("email", "Email", false),
    Role("role", "Role", false),
    LastActive("last_active_at", "Last active", true),
    Created("created_at", "Joined", true),
}

data class UserSort(
    val column: UserSortColumn = UserSortColumn.Created,
    val ascending: Boolean = false,
) {
    val direction: String get() = if (ascending) "asc" else "desc"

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
        /** The select on phones: one entry per column and direction (`name:asc`). */
        val options: List<Pair<String, String>> =
            UserSortColumn.entries.flatMap { c ->
                val (first, second) = if (c.startsDescending) false to true else true to false
                listOf(first, second).map { asc ->
                    val way =
                        when {
                            c.startsDescending && !asc -> "newest first"
                            c.startsDescending -> "oldest first"
                            asc -> "A to Z"
                            else -> "Z to A"
                        }
                    "${c.param}:${if (asc) "asc" else "desc"}" to "${c.label}, $way"
                }
            }

        fun parse(value: String): UserSort {
            val (param, dir) = value.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "desc" } }
            val column = UserSortColumn.entries.firstOrNull { it.param == param } ?: UserSortColumn.Created
            return UserSort(column, dir == "asc")
        }
    }

    fun key(): String = "${column.param}:$direction"
}

/** Paging and filtering of the users table. */
object UserPaging {
    /** Rows per page: the server's page size. */
    const val PAGE_SIZE = 30

    fun pageCount(total: Int): Int = if (total <= 0) 1 else (total + PAGE_SIZE - 1) / PAGE_SIZE

    /** Page [page] (1-based) of [rows]. */
    fun <T> slice(
        rows: List<T>,
        page: Int,
    ): List<T> {
        val from = ((page.coerceAtLeast(1) - 1) * PAGE_SIZE).coerceAtMost(rows.size)
        return rows.subList(from, (from + PAGE_SIZE).coerceAtMost(rows.size))
    }

    /** "31–60 of 75" (empty for no rows). */
    fun rangeLabel(
        page: Int,
        shown: Int,
        total: Int,
    ): String {
        if (total == 0 || shown == 0) return ""
        val from = (page - 1) * PAGE_SIZE + 1
        return "$from–${from + shown - 1} of $total"
    }

    /** Users per role from `/users/all`, in [Roles.all] order. */
    fun roleCounts(users: List<UserInfo>): Map<String, Int> {
        val counts = users.groupingBy { it.role }.eachCount()
        return Roles.all.associateWith { counts[it] ?: 0 }
    }
}

/** Validation and request bodies of the add and edit dialogs. */
object UserForms {
    private val emailPattern = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    fun emailError(email: String): String? =
        when {
            email.isBlank() -> "Enter an email address."
            !emailPattern.matches(email.trim()) -> "That doesn't look like an email address."
            else -> null
        }

    fun nameError(name: String): String? = if (name.isBlank()) "Enter a name." else null

    /** bcrypt only uses 72 bytes; the server refuses longer passwords. */
    fun passwordError(
        password: String,
        required: Boolean,
    ): String? =
        when {
            password.isEmpty() && required -> "Enter a password."
            password.isNotEmpty() && password.encodeToByteArray().size > 72 -> "Use at most 72 bytes."
            else -> null
        }

    /** Field errors of the add-user form (empty when it can be sent). */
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

    /** The update body: only what changed (an empty password keeps the current one). */
    fun changes(
        original: AdminUser,
        name: String,
        email: String,
        role: String,
        password: String,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        if (name.trim() != original.name) out["name"] = JsonPrimitive(name.trim())
        if (!email.trim().equals(original.email, ignoreCase = true)) out["email"] = JsonPrimitive(email.trim())
        if (role != original.role) out["role"] = JsonPrimitive(role)
        if (password.isNotEmpty()) out["password"] = JsonPrimitive(password)
        return JsonObject(out)
    }
}

/** The permission tree (`workspace.models`, `chat.delete`, ...): labels, reading and editing. */
object PermissionTree {
    data class Item(
        val key: String,
        val label: String,
    )

    data class Section(
        val key: String,
        val title: String,
        val description: String,
        val items: List<Item>,
    )

    private data class SectionText(
        val title: String,
        val description: String,
        val labels: Map<String, String>,
    )

    private val known: Map<String, SectionText> =
        linkedMapOf(
            "workspace" to
                SectionText(
                    "Workspace",
                    "What people can build under Workspace.",
                    mapOf(
                        "models" to "Build models",
                        "knowledge" to "Build knowledge bases",
                        "prompts" to "Write prompts",
                        "tools" to "Add tools",
                        "skills" to "Write skills",
                        "models_import" to "Import models",
                        "models_export" to "Export models",
                        "prompts_import" to "Import prompts",
                        "prompts_export" to "Export prompts",
                        "tools_import" to "Import tools",
                        "tools_export" to "Export tools",
                        "skills_import" to "Import skills",
                        "skills_export" to "Export skills",
                    ),
                ),
            "sharing" to
                SectionText(
                    "Sharing",
                    "What people can share with others, and what they can make public.",
                    mapOf(
                        "models" to "Share models",
                        "public_models" to "Make models public",
                        "knowledge" to "Share knowledge bases",
                        "public_knowledge" to "Make knowledge bases public",
                        "prompts" to "Share prompts",
                        "public_prompts" to "Make prompts public",
                        "tools" to "Share tools",
                        "public_tools" to "Make tools public",
                        "skills" to "Share skills",
                        "public_skills" to "Make skills public",
                        "notes" to "Share notes",
                        "public_notes" to "Make notes public",
                        "folders" to "Share projects",
                        "public_chats" to "Share chats with everyone",
                        "open_chats" to "Share chats by open link",
                        "public_calendars" to "Make calendars public",
                    ),
                ),
            "access_grants" to
                SectionText(
                    "Sharing with",
                    "Who people can pick when they share something.",
                    mapOf(
                        "allow_users" to "Individual people",
                        "allow_groups" to "Groups",
                    ),
                ),
            "chat" to
                SectionText(
                    "Chat",
                    "What people can do in a chat.",
                    mapOf(
                        "controls" to "Open chat controls",
                        "valves" to "Change tool and function settings",
                        "system_prompt" to "Set a system prompt",
                        "params" to "Change model parameters",
                        "file_upload" to "Upload files",
                        "web_upload" to "Attach web pages",
                        "delete" to "Delete chats",
                        "delete_message" to "Delete messages",
                        "continue_response" to "Continue a reply",
                        "regenerate_response" to "Regenerate replies",
                        "rate_response" to "Rate replies",
                        "edit" to "Edit messages",
                        "share" to "Share chats",
                        "export" to "Export chats",
                        "import" to "Import chats",
                        "stt" to "Dictate (speech to text)",
                        "tts" to "Read aloud (text to speech)",
                        "call" to "Voice calls",
                        "multiple_models" to "Ask several models at once",
                        "temporary" to "Temporary chats",
                        "temporary_enforced" to "Always use temporary chats",
                    ),
                ),
            "features" to
                SectionText(
                    "Features",
                    "Parts of Atrium people can use.",
                    mapOf(
                        "api_keys" to "API keys",
                        "notes" to "Notes",
                        "channels" to "Channels",
                        "folders" to "Projects",
                        "direct_tool_servers" to "Their own tool servers",
                        "web_search" to "Web search",
                        "image_generation" to "Image creation",
                        "code_interpreter" to "Code interpreter",
                        "memories" to "Memories",
                        "automations" to "Automations",
                        "calendar" to "Calendar",
                        "webhooks" to "Webhooks",
                    ),
                ),
            "settings" to
                SectionText(
                    "Settings",
                    "Which personal settings people can change.",
                    mapOf("interface" to "Interface settings"),
                ),
        )

    /** `public_models` → "Public models" (keys added by a newer server). */
    fun humanize(key: String): String = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /**
     * The sections and switches of [template] (the complete default tree), known sections first in their order,
     * then any the server added. Only boolean leaves become switches.
     */
    fun sections(template: JsonObject): List<Section> {
        val order = known.keys.filter { it in template } + template.keys.filter { it !in known }
        return order.mapNotNull { key ->
            val obj = template[key] as? JsonObject ?: return@mapNotNull null
            val text = known[key]
            val keys = obj.filterValues { it.isBoolean() }.keys
            val ordered =
                text
                    ?.labels
                    ?.keys
                    ?.filter { it in keys }
                    .orEmpty() + keys.filter { text?.labels?.containsKey(it) != true }
            if (ordered.isEmpty()) return@mapNotNull null
            Section(
                key = key,
                title = text?.title ?: humanize(key),
                description = text?.description ?: "",
                items = ordered.map { Item(it, text?.labels?.get(it) ?: humanize(it)) },
            )
        }
    }

    fun value(
        tree: JsonObject?,
        section: String,
        key: String,
    ): Boolean = ((tree?.get(section) as? JsonObject)?.get(key) as? JsonPrimitive)?.booleanOrNull == true

    fun set(
        tree: JsonObject,
        section: String,
        key: String,
        on: Boolean,
    ): JsonObject {
        val inner = (tree[section] as? JsonObject) ?: JsonObject(emptyMap())
        return JsonObject(tree + (section to JsonObject(inner + (key to JsonPrimitive(on)))))
    }

    /** Every switch of [section] in [template] set to [on]. */
    fun setAll(
        tree: JsonObject,
        template: JsonObject,
        section: String,
        on: Boolean,
    ): JsonObject {
        val keys = (template[section] as? JsonObject)?.filterValues { it.isBoolean() }?.keys.orEmpty()
        var out = tree
        for (k in keys) out = set(out, section, k, on)
        return out
    }

    /**
     * A group's stored permissions completed against [template]: every switch present, missing ones off (a group only
     * adds permissions, so "off" means "whatever the defaults say"). Keys the group has beyond the template are kept.
     */
    fun completeForGroup(
        group: JsonObject?,
        template: JsonObject,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(group ?: JsonObject(emptyMap()))
        for ((section, tpl) in template) {
            val tplObj = tpl as? JsonObject ?: continue
            val mine = LinkedHashMap<String, JsonElement>((group?.get(section) as? JsonObject) ?: JsonObject(emptyMap()))
            for ((k, v) in tplObj) {
                if (k !in mine) mine[k] = if (v.isBoolean()) JsonPrimitive(false) else v
            }
            out[section] = JsonObject(mine)
        }
        return JsonObject(out)
    }

    /** How many switches of [template] are on in [tree]. */
    fun countOn(
        tree: JsonObject?,
        template: JsonObject,
    ): Int = sections(template).sumOf { s -> s.items.count { value(tree, s.key, it.key) } }

    /** True when both trees have the same switch values under [template]. */
    fun sameSwitches(
        a: JsonObject?,
        b: JsonObject?,
        template: JsonObject,
    ): Boolean = sections(template).all { s -> s.items.all { value(a, s.key, it.key) == value(b, s.key, it.key) } }

    private fun JsonElement.isBoolean(): Boolean = this is JsonPrimitive && !isString && booleanOrNull != null

    /** An empty tree. */
    fun empty(): JsonObject = jsonObject()
}

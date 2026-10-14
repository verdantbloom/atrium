package atrium.features.composer

import atrium.core.server.ChatFeatures
import atrium.core.server.Model
import atrium.core.server.Prompt
import atrium.core.server.ToolCatalogEntry

// Pure composer logic (no DOM, no server calls): unit-tested in src/jsTest/kotlin/atrium/features/composer.

/** A `/` (prompts) or `#` (knowledge, files, web pages) token being typed at the caret. */
data class Trigger(
    val kind: Kind,
    /** What follows the trigger character. */
    val query: String,
    /** Index of the trigger character. */
    val start: Int,
    /** The caret (end of the token). */
    val end: Int,
) {
    enum class Kind { Prompt, Knowledge }
}

/** A switch of the composer (`features.<key>` of the send request, streaming.md §5.5). */
enum class Switch(
    val label: String,
    /** Tag shown in the docked box while it is on. */
    val short: String,
) {
    WebSearch("Search the web", "Web search"),
    CodeInterpreter("Run code", "Code"),
}

/** What the server, the user's rights and the model allow, for the composer's switches and lists. */
data class Gates(
    /** Instance feature flags (`Me.features`). */
    val features: Map<String, Boolean>,
    /** The permission check (`Auth.can`). */
    val can: (String) -> Boolean,
)

object ComposerLogic {
    /**
     * The switches to offer (web-search.md rule 1, code.md rule 1): the feature flag is on, the user holds the
     * permission, and the model has the capability.
     */
    fun switches(
        gates: Gates,
        model: Model?,
    ): List<Switch> =
        buildList {
            if (gates.features["web_search"] == true && gates.can("features.web_search") && model?.capabilities?.webSearch != false) {
                add(Switch.WebSearch)
            }
            if (gates.features["code_interpreter"] == true &&
                gates.can("features.code_interpreter") &&
                model?.capabilities?.codeInterpreter != false
            ) {
                add(Switch.CodeInterpreter)
            }
        }

    /** Whether [switch] is on: the draft's explicit value, else the model's default (`defaultFeatures`). */
    fun isOn(
        switch: Switch,
        features: ChatFeatures,
        model: Model?,
    ): Boolean =
        when (switch) {
            Switch.WebSearch -> features.webSearch ?: model?.defaultFeatures?.webSearch ?: false
            Switch.CodeInterpreter -> features.codeInterpreter ?: model?.defaultFeatures?.codeInterpreter ?: false
        }

    /** The features with [switch] set to [on]. */
    fun set(
        features: ChatFeatures,
        switch: Switch,
        on: Boolean,
    ): ChatFeatures =
        when (switch) {
            Switch.WebSearch -> features.copy(webSearch = on)
            Switch.CodeInterpreter -> features.copy(codeInterpreter = on)
        }

    /** Switches no longer offered (another model, the admin turned a feature off) are cleared from the draft. */
    fun withoutStale(
        features: ChatFeatures,
        offered: List<Switch>,
    ): ChatFeatures {
        var f = features
        if (Switch.WebSearch !in offered && f.webSearch != null) f = f.copy(webSearch = null)
        if (Switch.CodeInterpreter !in offered && f.codeInterpreter != null) f = f.copy(codeInterpreter = null)
        return f
    }

    /** Built-in tools that the "Search the web" and "Run code" switches (or other features) turn on themselves. */
    private val featureTools =
        setOf(
            "builtin:web_search",
            "builtin:fetch_url",
            "builtin:code_run",
            "builtin:image_generate",
            "builtin:image_edit",
            "builtin:memory_search",
            "builtin:memory_save",
            "builtin:memory_update",
            "builtin:memory_delete",
            "builtin:skill_load",
            "builtin:skill_read_file",
        )

    /**
     * The tools the user can turn on in the composer (`GET /tools`): built-in tools that are offered only when asked
     * for (notes, calendar, chat search, knowledge search), then tool servers (choosing servers needs `chat.tools`).
     * Entries that are not available stay listed (disabled, with the reason) except features that are off.
     */
    fun choosableTools(
        catalog: List<ToolCatalogEntry>,
        canChooseServers: Boolean,
    ): List<ToolCatalogEntry> =
        catalog.filter { e ->
            when {
                e.type == "builtin" -> e.id !in featureTools && e.unavailableReason?.value != "feature_disabled"
                else -> canChooseServers && e.toolServerId != null && e.id.removePrefix("server:").none { it == '/' }
            }
        }

    /** Why a tool can't be turned on, in plain words. */
    fun unavailableText(e: ToolCatalogEntry): String? {
        if (e.available) return null
        return when (e.unavailableReason?.value) {
            "permission_denied" -> "You don't have permission to use it."
            "capability_missing" -> "This model can't use it."
            "not_configured" -> "Not set up."
            "server_off" -> "Turned off."
            "server_not_loading" -> "Not loading right now."
            "sign_in_needed" -> "Sign in to it first (Settings › Tools)."
            "sso_token_missing" -> "Sign in again to use it."
            "personal_servers_disabled" -> "Personal tool servers are turned off."
            else -> "Not available."
        }
    }

    /**
     * The trigger token ending at [caret], if any. `/` counts only at the start of a line (so paths in a sentence
     * don't open the prompt list); `#` at the start or after whitespace. The token can't contain whitespace.
     */
    fun findTrigger(
        text: String,
        caret: Int,
    ): Trigger? {
        if (caret < 1 || caret > text.length) return null
        var start = caret
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        if (start >= caret) return null
        val token = text.substring(start, caret)
        val atLineStart = start == 0 || text[start - 1] == '\n'
        return when {
            token[0] == '/' && atLineStart && '/' !in token.drop(1) -> Trigger(Trigger.Kind.Prompt, token.drop(1), start, caret)
            token[0] == '#' && '#' !in token.drop(1) -> Trigger(Trigger.Kind.Knowledge, token.drop(1), start, caret)
            else -> null
        }
    }

    /** Replace the trigger token with [replacement]; returns the new text and the caret after the insertion. */
    fun replaceTrigger(
        text: String,
        trigger: Trigger,
        replacement: String,
    ): Pair<String, Int> {
        val before = text.substring(0, trigger.start)
        var after = text.substring(trigger.end.coerceAtMost(text.length))
        // Removing a `#token` should not leave a double space behind.
        if (replacement.isEmpty() && before.endsWith(" ") && after.startsWith(" ")) after = after.drop(1)
        return (before + replacement + after) to (before.length + replacement.length)
    }

    /** A `#` query that is a web page address (attached as a page, web-search.md "paste a link"). */
    fun webAddress(query: String): String? {
        val q = query.trim()
        if (!(q.startsWith("https://") || q.startsWith("http://"))) return null
        val host = q.substringAfter("://").substringBefore('/').substringBefore('?')
        return if (host.isNotEmpty() && ('.' in host || host.startsWith("localhost"))) q else null
    }

    /** What a key press on Enter should do. */
    enum class EnterAction { Send, Newline }

    /**
     * Enter sends and Shift+Enter adds a line, unless the user turned "send with Enter" off (`sendWithEnter`): then
     * Enter adds a line and Ctrl/⌘+Enter sends. On touch screens Enter adds a line (send with the button).
     * Ctrl/⌘+Enter always sends.
     */
    fun enterAction(
        sendWithEnter: Boolean,
        shift: Boolean,
        mod: Boolean,
        touch: Boolean,
    ): EnterAction =
        when {
            mod -> EnterAction.Send
            shift || !sendWithEnter || touch -> EnterAction.Newline
            else -> EnterAction.Send
        }

    private val placeholder = Regex("""\{\{\s*([^{}]+?)\s*\}\}""")

    /** Fill the prompt variables we know (`{{USER_NAME}}`, `{{CURRENT_DATE}}`, `{{CLIPBOARD}}`, ...); others stay. */
    fun fillPrompt(
        content: String,
        variables: Map<String, String>,
    ): String =
        placeholder.replace(content) { m ->
            val key = "{{" + m.groupValues[1].trim() + "}}"
            variables[key] ?: m.value
        }

    /** The first `{{...}}` left in [text] (an input the user should fill), as a range to select. */
    fun firstPlaceholder(text: String): IntRange? = placeholder.find(text)?.range

    /** Prompts matching [query] by command, then name (case-insensitive); command prefix matches first. */
    fun matchPrompts(
        prompts: List<Prompt>,
        query: String,
    ): List<Prompt> {
        val q = query.trim().lowercase()
        val active = prompts.filter { it.active }
        if (q.isEmpty()) return active.sortedBy { it.command.lowercase() }
        return active
            .filter { q in it.command.lowercase() || q in it.name.lowercase() }
            .sortedWith(compareBy({ !it.command.lowercase().startsWith(q) }, { it.command.lowercase() }))
    }

    /** True when every word of [query] appears in one of [fields] (case-insensitive). */
    fun matches(
        query: String,
        vararg fields: String?,
    ): Boolean {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return true
        val hay = fields.filterNotNull().joinToString(" ").lowercase()
        return words.all { it in hay }
    }

    /** The picker's lists: recently used models first (only without a query), then every match. */
    data class ModelSections(
        val recent: List<Model>,
        val all: List<Model>,
    ) {
        val flat: List<Model> get() = recent + all
    }

    fun modelSections(
        models: List<Model>,
        query: String,
        recentIds: List<String>,
        maxRecent: Int = 3,
    ): ModelSections {
        val visible = models.filter { !it.hidden && it.enabled }
        if (query.isNotBlank()) {
            return ModelSections(
                emptyList(),
                visible.filter { matches(query, it.name, it.id, it.ownedBy, it.description, it.tags.joinToString(" ")) },
            )
        }
        val recent = recentIds.mapNotNull { id -> visible.firstOrNull { it.id == id } }.take(maxRecent)
        return ModelSections(recent, visible.filter { it !in recent })
    }

    /** [id] moved to the front of the recent list (no duplicates, at most [max]). */
    fun pushRecent(
        recent: List<String>,
        id: String,
        max: Int = 6,
    ): List<String> = (listOf(id) + recent.filter { it != id }).take(max)

    /** The selection after choosing [id]: replaces it, or (adding) toggles it in a multi-model selection (1–4). */
    fun pickModel(
        current: List<String>,
        id: String,
        add: Boolean,
        max: Int = 4,
    ): List<String> =
        when {
            !add -> listOf(id)
            id in current -> if (current.size > 1) current - id else current
            current.size >= max -> current
            else -> current + id
        }

    /** Images go to the model as pictures (not read as documents). */
    fun isImage(
        contentType: String?,
        name: String,
    ): Boolean {
        val type = contentType?.lowercase().orEmpty()
        if (type.startsWith("image/")) return type != "image/svg+xml"
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
    }

    /** One file the user picked (before it is uploaded). */
    data class Candidate(
        val name: String,
        val size: Double,
    )

    /** Files that may be attached, and messages for the rest. */
    data class Checked(
        val accepted: List<Int>,
        val errors: List<String>,
    )

    /**
     * Check files against the server's limits (`GET /instance` `limits`, files.md rule 3) before uploading:
     * empty files, [maxBytes], [allowedExtensions] (empty = any), and [maxCount] files per message.
     */
    fun checkFiles(
        files: List<Candidate>,
        alreadyAttached: Int,
        maxBytes: Double?,
        maxCount: Int?,
        allowedExtensions: List<String> = emptyList(),
    ): Checked {
        val accepted = mutableListOf<Int>()
        val errors = mutableListOf<String>()
        val allowed = allowedExtensions.map { it.lowercase().removePrefix(".") }.toSet()
        for ((i, f) in files.withIndex()) {
            val ext = f.name.substringAfterLast('.', "").lowercase()
            when {
                f.size <= 0.0 -> {
                    errors += "${f.name} is empty."
                }

                maxBytes != null && maxBytes > 0 && f.size > maxBytes -> {
                    errors += "${f.name} is larger than ${formatSize(maxBytes)}."
                }

                allowed.isNotEmpty() && ext !in allowed -> {
                    errors += "${f.name}: this type of file can't be attached."
                }

                maxCount != null && maxCount > 0 && alreadyAttached + accepted.size >= maxCount -> {
                    errors += "You can attach up to $maxCount files to a message."
                    break
                }

                else -> {
                    accepted += i
                }
            }
        }
        return Checked(accepted, errors.distinct())
    }

    private fun formatSize(bytes: Double): String {
        val mb = bytes / (1024 * 1024)
        return if (mb >= 1) {
            val r = kotlin.math.round(mb * 10) / 10
            "${r.toString().removeSuffix(".0")} MB"
        } else {
            "${kotlin.math.round(bytes / 1024).toLong()} KB"
        }
    }
}

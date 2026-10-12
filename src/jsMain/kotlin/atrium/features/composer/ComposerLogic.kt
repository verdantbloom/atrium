package atrium.features.composer

import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.FileItem
import atrium.core.api.Model
import atrium.core.api.SessionUser
import atrium.core.api.bool
import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonObject

// Pure composer logic (no DOM): unit-tested in src/jsTest/kotlin/atrium/features/composer.

/** A `/` (prompts) or `#` (knowledge and files) token being typed at the caret. */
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

/** A completion feature the user can switch on in the composer (`features.<feature>` of the request). */
data class FeatureToggle(
    val feature: String,
    /** Chip and switch label. */
    val label: String,
    /** Tag shown in the box while it is on. */
    val short: String,
)

object ComposerLogic {
    const val WEB_SEARCH = "web_search"
    const val CODE_INTERPRETER = "code_interpreter"

    /** The features this composer manages (extensions manage their own, e.g. `image_generation`). */
    val managedFeatures = setOf(WEB_SEARCH, CODE_INTERPRETER)

    /**
     * The toggles to offer: the server has the feature on (`config.features.enable_*`), the user has the permission
     * (`permissions.features.*`) and the model doesn't say it can't (`capabilities.*`).
     */
    fun featureToggles(
        config: AppConfig?,
        user: SessionUser?,
        model: Model?,
    ): List<FeatureToggle> {
        val f = config?.features ?: return emptyList()
        if (user == null) return emptyList()
        return buildList {
            if (f.enableWebSearch && user.can("features", WEB_SEARCH) && capable(model, WEB_SEARCH)) {
                add(FeatureToggle(WEB_SEARCH, "Search the web", "Web search"))
            }
            if (f.enableCodeInterpreter && user.can("features", CODE_INTERPRETER) && capable(model, CODE_INTERPRETER)) {
                add(FeatureToggle(CODE_INTERPRETER, "Run code", "Code"))
            }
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

    /** What a key press on Enter should do. */
    enum class EnterAction { Send, Newline }

    /**
     * Enter sends and Shift+Enter adds a line, unless the user chose Ctrl+Enter to send (`ui.ctrlEnterToSend`): then
     * Enter adds a line and Ctrl/⌘+Enter sends. On touch screens Enter adds a line (send with the button).
     * Ctrl/⌘+Enter always sends.
     */
    fun enterAction(
        ctrlEnterToSend: Boolean,
        shift: Boolean,
        mod: Boolean,
        touch: Boolean,
    ): EnterAction =
        when {
            mod -> EnterAction.Send
            shift || ctrlEnterToSend || touch -> EnterAction.Newline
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
        prompts: List<PromptItem>,
        query: String,
    ): List<PromptItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return prompts.sortedBy { it.slug.lowercase() }
        return prompts
            .filter { q in it.slug.lowercase() || q in it.name.lowercase() }
            .sortedWith(compareBy({ !it.slug.lowercase().startsWith(q) }, { it.slug.lowercase() }))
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
        val visible = models.filter { !it.isHidden }
        if (query.isNotBlank()) {
            return ModelSections(
                emptyList(),
                visible.filter { matches(query, it.name, it.id, it.ownedBy, it.tags.joinToString(" ") { t -> t.name }) },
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

    /** The selection after choosing [id]: replaces it, or (adding) toggles it in a multi-model selection. */
    fun pickModel(
        current: List<String>,
        id: String,
        add: Boolean,
    ): List<String> =
        when {
            !add -> listOf(id)
            id in current -> if (current.size > 1) current - id else current
            else -> current + id
        }

    /** A model capability flag (`info.meta.capabilities.<name>`); missing means allowed. */
    fun capable(
        model: Model?,
        name: String,
    ): Boolean = model?.capabilities?.get(name).bool != false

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
        val size: Long,
    )

    /** Files that may be attached, and a message for the rest ([maxSizeMb] and [maxCount] come from `config.file`). */
    data class Checked(
        val accepted: List<Int>,
        val errors: List<String>,
    )

    fun checkFiles(
        files: List<Candidate>,
        alreadyAttached: Int,
        maxSizeMb: Double?,
        maxCount: Int?,
    ): Checked {
        val accepted = mutableListOf<Int>()
        val errors = mutableListOf<String>()
        for ((i, f) in files.withIndex()) {
            when {
                f.size == 0L -> {
                    errors += "${f.name} is empty."
                }

                maxSizeMb != null && maxSizeMb > 0 && f.size > maxSizeMb * 1024 * 1024 -> {
                    errors += "${f.name} is larger than ${formatMb(maxSizeMb)}."
                }

                maxCount != null && maxCount > 0 && alreadyAttached + accepted.size >= maxCount -> {
                    errors += "You can attach up to $maxCount files."
                    break
                }

                else -> {
                    accepted += i
                }
            }
        }
        return Checked(accepted, errors.distinct())
    }

    private fun formatMb(mb: Double): String = if (mb == mb.toLong().toDouble()) "${mb.toLong()} MB" else "$mb MB"

    /** The `files` entry for an uploaded document or image (user message files and completion `files`). */
    fun fileRecord(
        item: FileItem,
        image: Boolean,
    ): JsonObject {
        val name = item.meta.name ?: item.filename
        if (image) {
            return jsonObject(
                "type" to "image",
                "id" to item.id,
                "url" to "/api/v1/files/${item.id}/content",
                "name" to name,
                "content_type" to item.meta.contentType,
                "size" to item.meta.size,
            )
        }
        return jsonObject(
            "type" to "file",
            "id" to item.id,
            "url" to "/api/v1/files/${item.id}",
            "name" to name,
            "status" to "uploaded",
            "size" to item.meta.size,
            "content_type" to item.meta.contentType,
            "collection_name" to (item.meta.collectionName ?: "file-${item.id}"),
            "error" to "",
            "file" to ApiJson.encodeToJsonElement(FileItem.serializer(), item),
        )
    }

    /** The `files` entry that attaches a whole knowledge base. */
    fun knowledgeRecord(kb: KnowledgeItem): JsonObject =
        jsonObject(
            "type" to "collection",
            "id" to kb.id,
            "name" to kb.name,
            "description" to kb.description.orEmpty(),
            "status" to "processed",
        )
}

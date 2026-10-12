package atrium.features.promptstools

/** Commands and variables of saved prompts. */
object PromptLogic {
    /** Variables the composer fills in when the prompt is used (the rest are typed by the user). */
    val AUTO_VARIABLES =
        setOf(
            "CLIPBOARD",
            "USER_NAME",
            "USER_EMAIL",
            "USER_LOCATION",
            "USER_LANGUAGE",
            "CURRENT_DATE",
            "CURRENT_TIME",
            "CURRENT_DATETIME",
            "CURRENT_WEEKDAY",
            "CURRENT_TIMEZONE",
        )

    private val COMMAND_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")
    private val VARIABLE_RE = Regex("\\{\\{\\s*([^{}]+?)\\s*\\}\\}")

    const val MAX_COMMAND = 64

    /** A command suggested from the name: "Weekly report!" → `weekly-report`. */
    fun commandFrom(name: String): String =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "-")
            .trim('-')
            .take(MAX_COMMAND)
            .trimEnd('-')

    /** What the user typed, without a leading `/` and surrounding spaces. */
    fun normalizeCommand(input: String): String = input.trim().removePrefix("/").trim()

    /** Why [command] can't be saved, or null. The composer's `/` list needs one word without slashes. */
    fun commandError(command: String): String? =
        when {
            command.isEmpty() -> "Give the prompt a command."
            command.length > MAX_COMMAND -> "Keep the command under $MAX_COMMAND characters."
            !COMMAND_RE.matches(command) -> "Use letters, numbers, dots, dashes and underscores (no spaces)."
            else -> null
        }

    data class Variable(
        val name: String,
        val auto: Boolean,
    )

    /** The `{{...}}` variables in [content], in order of first use. */
    fun variables(content: String): List<Variable> =
        VARIABLE_RE
            .findAll(content)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { Variable(it, it in AUTO_VARIABLES) }
            .toList()
}

/** Comma-separated tag input. */
object TagLogic {
    fun parse(input: String): List<String> = input.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** [tags] plus the tags in [input] that aren't there yet (case-insensitive). */
    fun add(
        tags: List<String>,
        input: String,
    ): List<String> {
        val out = tags.toMutableList()
        for (t in parse(input)) if (out.none { it.equals(t, ignoreCase = true) }) out += t
        return out
    }
}

/** Skill ids: the server accepts lowercase letters, digits, `-` and `_`. */
object SkillLogic {
    private val ID_RE = Regex("^[a-z0-9_-]+$")

    /** An id suggested from the name, as the server would normalise it: "Code Review" → `code-review`. */
    fun idFrom(name: String): String =
        name
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^a-z0-9_-]"), "")
            .take(64)

    fun idError(id: String): String? =
        when {
            id.isEmpty() -> "Give the skill an id."
            !ID_RE.matches(id) -> "Use lowercase letters, numbers, dashes and underscores."
            else -> null
        }
}

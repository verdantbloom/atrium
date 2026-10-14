package atrium.features.promptstools

import atrium.core.server.AccessControl
import atrium.core.server.MyAccess
import atrium.core.server.Prompt
import atrium.core.server.PromptCreate
import atrium.core.server.PromptExport
import atrium.core.server.PromptUpdate
import atrium.core.server.ServerJson

/** Commands and variables of saved prompts (features/prompts.md rules 1 and 7). */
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

    private val COMMAND_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val VARIABLE_RE = Regex("\\{\\{\\s*([^{}]+?)\\s*\\}\\}")

    const val MAX_COMMAND = 64
    const val MAX_NAME = 200
    const val MAX_CONTENT = 100_000
    const val MAX_NOTE = 500

    /** A command suggested from the name: "Weekly report!" → `weekly-report`. */
    fun commandFrom(name: String): String =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9_.]+"), "-")
            .trim('-', '.', '_')
            .take(MAX_COMMAND)
            .trimEnd('-')

    /** As the server stores it: trimmed, then one leading `/` removed (`"/ Sum"` keeps its space and is refused). */
    fun normalizeCommand(input: String): String = input.trim().removePrefix("/")

    /** Why [command] (normalised) can't be saved, or null. */
    fun commandError(command: String): String? =
        when {
            command.isEmpty() -> "Give the prompt a command."
            command.length > MAX_COMMAND -> "Keep the command to $MAX_COMMAND characters."
            !COMMAND_RE.matches(command) -> "Start with a letter or digit; then letters, digits, dots, dashes or underscores (no spaces)."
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

    fun canWrite(p: Prompt): Boolean = p.myAccess == MyAccess.Write || p.myAccess == MyAccess.Owner

    fun isOwner(p: Prompt): Boolean = p.myAccess == MyAccess.Owner
}

/** The prompt editor's values. */
data class PromptForm(
    val name: String = "",
    val command: String = "",
    /** The command was typed (else it follows the name). */
    val commandTouched: Boolean = false,
    val content: String = "",
    val tags: List<String> = emptyList(),
    val active: Boolean = true,
    val access: AccessValue = AccessValue(),
    val note: String = "",
) {
    companion object {
        fun of(p: Prompt) =
            PromptForm(
                name = p.name,
                command = p.command,
                commandTouched = true,
                content = p.content,
                tags = p.tags,
                active = p.active,
                access = AccessLogic.fromControl(p.access),
            )
    }

    /** Problems found before sending, by field (`name`, `command`, `content`, `versionNote`). */
    fun validate(): Map<String, String> {
        val errs = LinkedHashMap<String, String>()
        if (name.isBlank()) {
            errs["name"] = "Give the prompt a name."
        } else if (name.trim().length > PromptLogic.MAX_NAME) {
            errs["name"] = "Keep the name to ${PromptLogic.MAX_NAME} characters."
        }
        PromptLogic.commandError(PromptLogic.normalizeCommand(command))?.let { errs["command"] = it }
        if (content.isBlank()) {
            errs["content"] = "Write the prompt text."
        } else if (content.length > PromptLogic.MAX_CONTENT) {
            errs["content"] = "The text is too long (at most ${PromptLogic.MAX_CONTENT} characters)."
        }
        if (note.length > PromptLogic.MAX_NOTE) errs["versionNote"] = "Keep the note to ${PromptLogic.MAX_NOTE} characters."
        return errs
    }

    /** The create body; [access] only when the user may share (else the server's default: private). */
    fun toCreate(withAccess: Boolean): PromptCreate =
        PromptCreate(
            command = PromptLogic.normalizeCommand(command),
            name = name.trim(),
            content = content,
            tags = tags.takeIf { it.isNotEmpty() },
            active = active,
            access = if (withAccess) AccessLogic.toControl(access).takeUnless { AccessLogic.same(it, AccessLogic.PRIVATE) } else null,
            versionNote = note.trim().ifEmpty { null },
        )

    /**
     * The update body against [stored]: only what changed (a change to command, name or content makes a new version;
     * the note goes with it). [withAccess]: the caller owns the prompt (only owners may send `access`). Null when
     * nothing changed.
     */
    fun toUpdate(
        stored: Prompt,
        withAccess: Boolean,
    ): PromptUpdate? {
        val cmd = PromptLogic.normalizeCommand(command).takeIf { it != stored.command }
        val nm = name.trim().takeIf { it != stored.name }
        val text = content.takeIf { it != stored.content }
        val tg = tags.takeIf { it != stored.tags }
        val act = active.takeIf { it != stored.active }
        val acc: AccessControl? = if (withAccess) AccessLogic.toControl(access).takeUnless { AccessLogic.same(it, stored.access) } else null
        val newVersion = cmd != null || nm != null || text != null
        val note = note.trim().ifEmpty { null }?.takeIf { newVersion }
        if (cmd == null && nm == null && text == null && tg == null && act == null && acc == null) return null
        return PromptUpdate(command = cmd, name = nm, content = text, tags = tg, active = act, access = acc, versionNote = note)
    }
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
        for (t in parse(input)) if (out.none { it.equals(t, ignoreCase = true) }) out += t.take(50)
        return out
    }
}

/** Reading an export file for import (`atrium.prompts.v1`). */
object PromptFiles {
    const val FORMAT = "atrium.prompts.v1"

    /** The file's content as an export, or the reason it can't be imported. */
    fun parse(text: String): Result<PromptExport> =
        runCatching {
            val export =
                try {
                    ServerJson.decodeFromString(PromptExport.serializer(), text)
                } catch (e: Throwable) {
                    throw IllegalArgumentException("This isn't a prompts export file (JSON in the format $FORMAT).")
                }
            require(export.format == FORMAT) { "This file has the format \"${export.format}\"; prompts import needs $FORMAT." }
            require(export.items.isNotEmpty()) { "The file has no prompts." }
            export
        }

    /** Commands the import renamed because the caller already used them: `standup → standup-2`. */
    fun renamed(
        sent: PromptExport,
        created: List<Prompt>,
    ): List<Pair<String, String>> =
        sent.items.zip(created).mapNotNull { (item, p) ->
            val wanted = PromptLogic.normalizeCommand(item.command)
            if (!wanted.equals(p.command, ignoreCase = false)) wanted to p.command else null
        }
}

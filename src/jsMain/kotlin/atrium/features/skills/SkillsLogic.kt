package atrium.features.skills

import atrium.core.server.AccessControl
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess

// Pure skill logic (no DOM, no requests): unit-tested in src/jsTest/kotlin/atrium/features/skills.

/** The create / edit form. */
data class SkillForm(
    val name: String = "",
    val slug: String = "",
    /** The person typed the id: it no longer follows the name. */
    val slugTouched: Boolean = false,
    val description: String = "",
    val instructions: String = "",
    /** Comma-separated. */
    val tags: String = "",
    val enabled: Boolean = true,
)

object SkillsLogic {
    const val PERM_SKILLS = "workspace.skills"
    const val PERM_IMPORT = "workspace.skills_import"
    const val PERM_EXPORT = "workspace.skills_export"
    const val PERM_SHARE = "sharing.skills"
    const val PERM_SHARE_PUBLIC = "sharing.skills_public"

    const val MAX_SLUG = 64
    const val MAX_NAME = 200
    const val MAX_DESCRIPTION = 1024

    /** Instructions limit, as UTF-8 bytes (200 KB). */
    const val MAX_INSTRUCTIONS_BYTES = 204_800

    /** Largest zip `POST /skills/import` takes (25 MB). */
    const val MAX_ZIP_BYTES = 25L * 1024 * 1024

    /** Largest resource file (10 MB). */
    const val MAX_FILE_BYTES = 10L * 1024 * 1024

    /** `SkillSlug` (the spec's pattern). */
    val SLUG = Regex("^(?!.*--)[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?$")
    private val SEGMENT = Regex("^[A-Za-z0-9._-]+$")

    fun slugError(slug: String): String? =
        when {
            slug.isEmpty() -> "Give the skill an id."
            slug.length > MAX_SLUG -> "Keep the id to $MAX_SLUG characters or fewer."
            slug.any { it.isUpperCase() } -> "Use lowercase letters only."
            !SLUG.matches(slug) -> "Use lowercase letters, digits and single hyphens; start and end with a letter or digit."
            else -> null
        }

    /** An id from a name: `Release notes` → `release-notes`. */
    fun slugFrom(name: String): String =
        name
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_SLUG)
            .trimEnd('-')

    /** The display name an import derives from a slug (rule 9): `release-notes` → `Release notes`. */
    fun nameFromSlug(slug: String): String = slug.replace('-', ' ').replaceFirstChar { it.uppercase() }

    fun utf8Bytes(text: String): Int = text.encodeToByteArray().size

    /** Comma-separated tags: trimmed, empty ones dropped, each once (ignoring case). */
    fun parseTags(text: String): List<String> =
        text
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }

    /** Problems with [form] by field (`name`, `slug`, `description`, `instructions`); empty when it can be saved. */
    fun validate(
        form: SkillForm,
        creating: Boolean,
    ): Map<String, String> {
        val errors = LinkedHashMap<String, String>()
        val name = form.name.trim()
        when {
            name.isEmpty() -> errors["name"] = "Give the skill a name."
            name.length > MAX_NAME -> errors["name"] = "Keep the name to $MAX_NAME characters or fewer."
        }
        if (creating) slugError(form.slug)?.let { errors["slug"] = it }
        val description = form.description.trim()
        when {
            description.isEmpty() -> {
                errors["description"] = "Say when a model should use this skill."
            }

            description.length > MAX_DESCRIPTION -> {
                errors["description"] =
                    "Keep the description to $MAX_DESCRIPTION characters or fewer (now ${description.length})."
            }
        }
        when {
            form.instructions.isBlank() -> errors["instructions"] = "Write the instructions."
            utf8Bytes(form.instructions) > MAX_INSTRUCTIONS_BYTES -> errors["instructions"] = "The instructions are longer than 200 KB."
        }
        return errors
    }

    /** Why [path] can't be a resource file path (rule 6), or null. */
    fun filePathError(path: String): String? {
        val segments = path.split('/')
        return when {
            path.isEmpty() -> "Enter a path, like templates/report.md."
            path.length > 255 -> "Keep the path to 255 characters or fewer."
            path.startsWith("/") -> "The path must be relative (no leading /)."
            '\\' in path -> "Use / between folders, not \\."
            segments.size > 8 -> "Use at most 8 folder levels."
            segments.any { it == "." || it == ".." } -> "The path can't contain . or .. parts."
            segments.any { !SEGMENT.matches(it) } -> "Use letters, digits, dots, hyphens and underscores between the slashes."
            segments.size == 1 && path.equals("SKILL.md", ignoreCase = true) -> "SKILL.md is the instructions: edit them above."
            else -> null
        }
    }

    /** Files of a picked folder that don't belong in the archive (system clutter, version control). */
    fun ignoredInFolder(relativePath: String): Boolean {
        val segments = relativePath.split('/')
        return segments.any { it == "__MACOSX" || it == ".git" } || segments.last() == ".DS_Store" || segments.last() == "Thumbs.db"
    }

    /** The zip name for a picked folder: its top folder (`my-skill.zip`). */
    fun zipNameFor(relativePaths: List<String>): String {
        val top = relativePaths.firstOrNull()?.substringBefore('/')?.takeIf { it.isNotBlank() } ?: "skill"
        return "$top.zip"
    }

    /** Whether a picked folder has a `SKILL.md` at its root or in its only top-level folder. */
    fun folderHasSkillFile(relativePaths: List<String>): Boolean =
        relativePaths.any { p ->
            val parts = p.split('/')
            (parts.size == 1 && parts[0].equals("SKILL.md", true)) || (parts.size == 2 && parts[1].equals("SKILL.md", true))
        }

    /** What a refused import means (`importSkill` problem codes). */
    fun importErrorText(e: ApiProblem): String =
        when {
            e.code == "skills.zip_invalid" -> e.detail?.takeIf { it.isNotBlank() } ?: "This zip isn't a skill Atrium can import."
            e.code == "skills.slug_taken" -> "Another skill already uses this id. Choose a different id below and import again."
            e.status == 413 -> "The zip is too large. The limit is ${(e.limitBytes ?: MAX_ZIP_BYTES) / (1024 * 1024)} MB."
            e.status == 415 -> "That file isn't a zip archive."
            e.status == 403 -> "You can't import skills. Ask an admin for access."
            e.code == ApiProblem.VALIDATION_FAILED -> e.errors.firstOrNull()?.message ?: e.text
            else -> e.text
        }

    /** What a refused save means (create, update, files). */
    fun saveErrorText(e: ApiProblem): String =
        when {
            e.code == "skills.slug_taken" -> "Another skill already uses this id."
            e.code == ApiProblem.VERSION_MISMATCH -> "Someone else changed this skill meanwhile. Reload it to see their changes."
            e.code == "skills.file_limit" -> "A skill can have at most 200 files."
            e.status == 413 -> "That's too large." + (e.limitBytes?.let { " The limit is ${formatLimit(it)}." } ?: "")
            e.status == 403 && e.permission == PERM_SKILLS -> "You can't create skills. Ask an admin for access."
            e.status == 403 -> "You aren't allowed to do this."
            e.status == 404 -> "This skill was deleted, or it isn't shared with you anymore."
            e.code == ApiProblem.VALIDATION_FAILED -> e.errors.firstOrNull()?.message ?: e.text
            else -> e.text
        }

    private fun formatLimit(bytes: Long): String = if (bytes >= 1024 * 1024) "${bytes / (1024 * 1024)} MB" else "${bytes / 1024} KB"

    fun canWrite(my: MyAccess): Boolean = my == MyAccess.Write || my == MyAccess.Owner

    fun isOwner(my: MyAccess): Boolean = my == MyAccess.Owner

    /** `Private`, `Everyone can use`, `Shared with 2` … */
    fun accessSummary(access: AccessControl?): String {
        if (access == null) return "Private"
        val grants = access.grants.size
        val everyone =
            when (access.everyone) {
                EveryoneAccess.Read -> "Everyone can use"
                EveryoneAccess.Write -> "Everyone can edit"
                else -> null
            }
        return when {
            everyone != null && grants > 0 -> "$everyone · shared with $grants"
            everyone != null -> everyone
            grants > 0 -> "Shared with $grants"
            else -> "Private"
        }
    }

    /** The access levels a non-admin may give to everyone (`sharing.skills_public` for anything but none). */
    fun everyoneOptions(
        canPublic: Boolean,
        current: EveryoneAccess,
    ): List<EveryoneAccess> =
        if (canPublic) EveryoneAccess.entries else listOf(EveryoneAccess.None) + listOfNotNull(current.takeIf { it != EveryoneAccess.None })
}

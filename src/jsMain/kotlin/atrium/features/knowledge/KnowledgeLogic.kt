package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.api.SessionUser
import atrium.core.api.bool
import atrium.core.api.path

/** What a person or group may do with a knowledge base. */
enum class AccessLevel { Read, Write }

/** One person or group the base is shared with. */
data class AccessEntry(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val level: AccessLevel,
)

/** The access settings as the dialog edits them: public reading plus named people and groups. */
data class AccessState(
    val public: Boolean = false,
    val entries: List<AccessEntry> = emptyList(),
) {
    val isPrivate: Boolean get() = !public && entries.isEmpty()
}

/** Which grants the current user may hand out (the server silently drops the others). */
data class SharingRights(
    val public: Boolean,
    val users: Boolean,
    val groups: Boolean,
) {
    val any: Boolean get() = public || users || groups
}

/** How the list shows a base's audience. */
sealed interface Audience {
    data object Private : Audience

    data object Everyone : Audience

    data class Shared(
        val count: Int,
    ) : Audience
}

/** A file picked for upload with the folder it goes to (`a/b`, `""` = the folder being viewed). */
data class PickedFile(
    val file: dynamic,
    val name: String,
    val dir: String,
    val size: Long,
)

object KnowledgeLogic {
    const val WILDCARD = "*"

    /** The server's wording for a missing permission (400/401/403 on knowledge routes). */
    private const val NO_PERMISSION_PREFIX = "You do not have permission"

    /** Read the server's grants: `user:*:read` is public; a principal with a `write` grant can edit. */
    fun accessOf(grants: List<AccessGrant>): AccessState {
        val public = grants.any { it.principalType == "user" && it.principalId == WILDCARD && it.permission == "read" }
        val entries = LinkedHashMap<Pair<String, String>, AccessLevel>()
        for (g in grants) {
            if (g.principalId == WILDCARD || g.principalId.isBlank()) continue
            if (g.principalType != "user" && g.principalType != "group") continue
            val key = g.principalType to g.principalId
            val level = if (g.permission == "write") AccessLevel.Write else AccessLevel.Read
            entries[key] = if (entries[key] == AccessLevel.Write) AccessLevel.Write else level
        }
        return AccessState(public, entries.map { (k, v) -> AccessEntry(k.first, k.second, v) })
    }

    /**
     * The grants to send. Editing needs `read` as well as `write` (the server only lets `read` grants open a base),
     * so a writer gets both.
     */
    fun grantsOf(state: AccessState): List<AccessGrant> =
        buildList {
            if (state.public) add(AccessGrant(principalType = "user", principalId = WILDCARD, permission = "read"))
            for (e in state.entries) {
                add(AccessGrant(principalType = e.type, principalId = e.id, permission = "read"))
                if (e.level == AccessLevel.Write) add(AccessGrant(principalType = e.type, principalId = e.id, permission = "write"))
            }
        }

    fun audienceOf(grants: List<AccessGrant>): Audience {
        val state = accessOf(grants)
        return when {
            state.public -> Audience.Everyone
            state.entries.isEmpty() -> Audience.Private
            else -> Audience.Shared(state.entries.size)
        }
    }

    /** Drop what [rights] doesn't allow, so the dialog never shows a setting the server would ignore. */
    fun allowed(
        state: AccessState,
        rights: SharingRights,
    ): AccessState =
        AccessState(
            public = state.public && rights.public,
            entries = state.entries.filter { (it.type == "user" && rights.users) || (it.type == "group" && rights.groups) },
        )

    fun setEntry(
        state: AccessState,
        entry: AccessEntry,
    ): AccessState {
        val others = state.entries.filterNot { it.type == entry.type && it.id == entry.id }
        val at = state.entries.indexOfFirst { it.type == entry.type && it.id == entry.id }
        return state.copy(entries = if (at < 0) others + entry else others.toMutableList().apply { add(at, entry) })
    }

    fun removeEntry(
        state: AccessState,
        type: String,
        id: String,
    ): AccessState = state.copy(entries = state.entries.filterNot { it.type == type && it.id == id })

    /** May create knowledge bases (`workspace.knowledge`; admins always). */
    fun canCreate(user: SessionUser?): Boolean = user != null && user.can("workspace", "knowledge")

    /** Mirrors the server's grant filter: admins anything; users per `sharing.public_knowledge` and `access_grants.*`. */
    fun sharingRights(user: SessionUser?): SharingRights {
        if (user == null) return SharingRights(public = false, users = false, groups = false)
        if (user.isAdmin) return SharingRights(public = true, users = true, groups = true)
        val p = user.permissions
        return SharingRights(
            public = p.path("sharing", "public_knowledge").bool == true,
            users = p.path("access_grants", "allow_users").bool ?: true,
            groups = p.path("access_grants", "allow_groups").bool ?: true,
        )
    }

    /** An error that means "you may not see/do this" (the server uses 400, 401 or 403 for it). */
    fun isDenied(e: ApiError): Boolean =
        e.status == 401 || e.status == 403 || (e.status == 400 && e.detail.startsWith(NO_PERMISSION_PREFIX))

    /** The server's "not found" (404, or 400 on some write routes). */
    fun isMissing(e: ApiError): Boolean = e.status == 404 || (e.status == 400 && e.detail.startsWith("We could not find"))

    /** Display text for an error: our words for the common cases, the server's detail otherwise. */
    fun message(e: ApiError): String =
        when {
            e.status == 0 -> e.detail
            isDenied(e) -> "You don't have permission to do that."
            isMissing(e) -> "It no longer exists. Reload to see the latest."
            else -> stripStatus(e.detail)
        }

    /** Processing failures arrive as `"400: <detail>"` inside the detail; drop that prefix. */
    fun stripStatus(detail: String): String = Regex("^\\d{3}: ").replace(detail, "")

    /**
     * The folder of a file picked with a directory picker or dropped as a folder, from its relative path
     * (`photos/2024/a.md` → `photos/2024`). With [dropTop] the picked folder's own name is removed (a folder sync
     * mirrors the folder's content, not the folder).
     */
    fun dirOf(
        relativePath: String,
        dropTop: Boolean = false,
    ): String {
        val parts = relativePath.split('/').filter { it.isNotEmpty() }
        val dirs = parts.dropLast(1)
        return (if (dropTop) dirs.drop(1) else dirs).joinToString("/")
    }

    /** Files nobody means to upload: dotfiles, anything inside a dot-folder (`.git/`), OS clutter. */
    fun skipped(relativePath: String): Boolean {
        val parts = relativePath.split('/').filter { it.isNotEmpty() }
        if (parts.any { it.startsWith(".") }) return true
        val name = parts.lastOrNull() ?: return true
        return name == "Thumbs.db" || name == "desktop.ini" || name.startsWith("~$")
    }

    /** `base` + `rel` as a folder path (`""` is the root). */
    fun joinPath(
        base: String,
        rel: String,
    ): String = listOf(base, rel).filter { it.isNotEmpty() }.joinToString("/")

    /** The parent path and last segment of a folder path (`a/b/c` → `a/b`, `c`). */
    fun splitLast(path: String): Pair<String, String> {
        val i = path.lastIndexOf('/')
        return if (i < 0) "" to path else path.substring(0, i) to path.substring(i + 1)
    }

    /** Every folder path a set of file folders needs, parents first (`a/b` → `a`, `a/b`). */
    fun foldersNeeded(dirs: Collection<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (d in dirs) {
            if (d.isEmpty()) continue
            val segs = d.split('/')
            for (i in segs.indices) out += segs.subList(0, i + 1).joinToString("/")
        }
        return out.sortedWith(compareBy<String> { p -> p.count { it == '/' } }.thenBy { it })
    }

    /** Lower-case hex of a digest. */
    fun hex(bytes: IntArray): String = bytes.joinToString("") { (it and 0xff).toString(16).padStart(2, '0') }

    /** A short type label for a file (`PDF`, `MD`, `TXT`), from the extension. */
    fun kindOf(name: String): String {
        val ext = name.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext.length > 5 || ext == name) "FILE" else ext.uppercase()
    }

    /** What a sync will do, as one line. */
    fun syncSummary(diff: SyncDiff): String {
        val parts =
            listOfNotNull(
                diff.added.size
                    .takeIf { it > 0 }
                    ?.let { "$it new" },
                diff.modified.size
                    .takeIf { it > 0 }
                    ?.let { "$it changed" },
                diff.deleted.size
                    .takeIf { it > 0 }
                    ?.let { "$it removed" },
                diff.unmodifiedCount.takeIf { it > 0 }?.let { "$it unchanged" },
            )
        return if (parts.isEmpty()) "The folder is empty and so is this knowledge base." else parts.joinToString(", ")
    }

    /** Nothing to upload or remove. */
    fun syncIsNoop(diff: SyncDiff): Boolean =
        diff.added.isEmpty() && diff.modified.isEmpty() && diff.deleted.isEmpty() && diff.mkdir.isEmpty() && diff.rmdir.isEmpty()

    /** "1 file" / "3 files". */
    fun files(n: Int): String = if (n == 1) "1 file" else "$n files"
}

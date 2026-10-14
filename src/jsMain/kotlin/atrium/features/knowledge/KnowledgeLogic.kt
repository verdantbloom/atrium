package atrium.features.knowledge

import atrium.core.realtime.KnowledgeFileChangedData
import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.FileError
import atrium.core.server.FileStatus
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeBaseAudience
import atrium.core.server.KnowledgeFile
import atrium.core.server.KnowledgeFolder
import atrium.core.server.KnowledgeSyncApplyResult
import atrium.core.server.KnowledgeSyncEntry
import atrium.core.server.KnowledgeSyncPlan
import atrium.core.server.MyAccess
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The folders of one base (`GET …/folders` returns all of them): the tree, the breadcrumbs ("All files" › … › folder),
 * folder paths (`a/b`, as sync and folder uploads use them) and the "Move to…" choices.
 */
class FolderTree(
    folders: List<KnowledgeFolder>,
) {
    val all: List<KnowledgeFolder> = folders
    private val byId: Map<String, KnowledgeFolder> = folders.associateBy { it.id }
    private val byParent: Map<String?, List<KnowledgeFolder>> =
        folders
            .groupBy { f -> f.parentId?.takeIf { it in byId } }
            .mapValues { (_, list) -> list.sortedWith(compareBy({ it.name.lowercase() }, { it.name })) }

    operator fun get(id: String?): KnowledgeFolder? = id?.let { byId[it] }

    /** Direct subfolders of [parentId] (null = the root), by name. */
    fun children(parentId: String?): List<KnowledgeFolder> = byParent[parentId].orEmpty()

    /** From the top-level folder down to [id] (inclusive); empty for the root or an unknown id. */
    fun breadcrumb(id: String?): List<KnowledgeFolder> {
        val out = ArrayList<KnowledgeFolder>()
        var at = get(id)
        while (at != null && out.size <= all.size) {
            out.add(0, at)
            at = get(at.parentId)
        }
        return out
    }

    /** `a/b/c` for a folder; `""` for the root. */
    fun pathOf(id: String?): String = breadcrumb(id).joinToString("/") { it.name }

    /** The folder at [path] below [from] (null = root), matching names case-insensitively per segment; `""` is [from]. */
    fun find(
        path: String,
        from: String? = null,
    ): KnowledgeFolder? {
        var at: KnowledgeFolder? = get(from)
        if (from != null && at == null) return null
        for (seg in segments(path)) {
            at = children(at?.id).firstOrNull { it.name.equals(seg, ignoreCase = true) } ?: return null
        }
        return at
    }

    /** [id] and every folder below it. */
    fun subtree(id: String): Set<String> {
        val out = LinkedHashSet<String>()
        val todo = ArrayDeque(listOf(id))
        while (todo.isNotEmpty()) {
            val next = todo.removeFirst()
            if (!out.add(next)) continue
            children(next).forEach { todo.addLast(it.id) }
        }
        return out
    }

    /** Every folder depth-first (children by name), with its depth (0 = top level): the rows of the "Move to…" list. */
    fun flatten(): List<Pair<KnowledgeFolder, Int>> {
        val out = ArrayList<Pair<KnowledgeFolder, Int>>()

        fun walk(
            parent: String?,
            depth: Int,
        ) {
            for (f in children(parent)) {
                if (out.size > all.size) return
                out += f to depth
                walk(f.id, depth + 1)
            }
        }
        walk(null, 0)
        return out
    }

    companion object {
        fun segments(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }
    }
}

/** A file the user picked or dropped, by its path inside the picked folder (`Docs/a/b.md`; just `b.md` for files). */
data class PickedPath(
    val relativePath: String,
    val sizeBytes: Long,
) {
    val name: String get() = relativePath.substringAfterLast('/')
}

/** One file to upload: its index in the picked list and the folder path it goes to (`""` = the target folder). */
data class PlannedUpload(
    val index: Int,
    val name: String,
    val folderPath: String,
)

/** A folder upload or drop: the folders to create (parents first), the uploads, and what was skipped as hidden. */
data class UploadPlan(
    val folders: List<String>,
    val uploads: List<PlannedUpload>,
    val hidden: Int,
)

/** One SHA-256-hashed local file for a sync manifest. */
data class HashedFile(
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** How the "Who can read it" choice and the grants are edited (create dialog and Access dialog). */
data class AccessDraft(
    val everyone: EveryoneAccess = EveryoneAccess.None,
    val grants: List<AccessGrant> = emptyList(),
) {
    fun toAccess(): AccessControl = AccessControl(everyone, grants.map { it.copy(principal = null) })
}

/** What the current user may grant on a knowledge base (permissions.md §3, §4.3). */
data class SharingRights(
    val public: Boolean,
    val users: Boolean,
    val groups: Boolean,
)

/** The audience as the list shows it: "Private", "Everyone", "Shared · N". */
sealed interface Audience {
    data object Private : Audience

    data object Everyone : Audience

    data class Shared(
        val count: Int,
    ) : Audience
}

/** A row's status in this base, from a `knowledge.file_changed` event or the list. */
data class FileState(
    val status: FileStatus,
    val error: FileError?,
)

/** What a `knowledge.file_changed` event does to the shown rows. */
data class FileChangeResult(
    val rows: List<KnowledgeFile>,
    /** The event names a file this view should show but does not have yet: fetch the list again. */
    val refetch: Boolean,
)

object KnowledgeLogic {
    /** Upload slots (Rule 12: at most 3 uploads at a time). */
    const val PARALLEL_UPLOADS = 3

    /** `q` needs at least 2 characters (shorter is a 400). */
    fun searchable(q: String): String? = q.trim().takeIf { it.length >= 2 }?.take(200)

    fun canWrite(kb: KnowledgeBase): Boolean = kb.myAccess == MyAccess.Write || kb.myAccess == MyAccess.Owner

    fun isOwner(kb: KnowledgeBase): Boolean = kb.myAccess == MyAccess.Owner

    fun isExternal(kb: KnowledgeBase): Boolean = kb.kind.value == "external"

    fun audienceOf(a: KnowledgeBaseAudience): Audience =
        when {
            a.everyone != EveryoneAccess.None -> Audience.Everyone
            a.grantCount == 0 -> Audience.Private
            else -> Audience.Shared(a.grantCount)
        }

    fun rights(can: (String) -> Boolean): SharingRights {
        val kind = can("sharing.knowledge")
        return SharingRights(
            public = can("sharing.knowledge_public"),
            users = kind && can("sharing.with_users"),
            groups = kind && can("sharing.with_groups"),
        )
    }

    /** Add a grant (read) or change its level; a principal appears once. */
    fun setGrant(
        draft: AccessDraft,
        grant: AccessGrant,
    ): AccessDraft {
        val at = draft.grants.indexOfFirst { it.principalType == grant.principalType && it.principalId == grant.principalId }
        val grants = draft.grants.toMutableList()
        if (at < 0) grants += grant else grants[at] = grant.copy(principal = grant.principal ?: grants[at].principal)
        return draft.copy(grants = grants)
    }

    fun removeGrant(
        draft: AccessDraft,
        type: String,
        id: String,
    ): AccessDraft = draft.copy(grants = draft.grants.filterNot { it.principalType == type && it.principalId == id })

    fun grantLevel(level: String): AccessLevel = if (level == AccessLevel.Write.value) AccessLevel.Write else AccessLevel.Read

    /** The display name of a grant's user or group (the server fills `principal`). */
    fun principalName(g: AccessGrant): String =
        (g.principal?.get("name") as? JsonPrimitive)?.contentOrNull
            ?: (g.principal?.get("email") as? JsonPrimitive)?.contentOrNull
            ?: if (g.principalType == "group") "Group" else "Person"

    /** Field errors of a 422 on `access` by grant index (`access.grants[3]`) and for `access.everyone` (key -1). */
    fun accessErrors(e: ApiProblem): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for (fe in e.errors) {
            val field = fe.field
            val msg = if (fe.code == "not_allowed") "You aren't allowed to give this access." else fe.message
            if (field == "access.everyone") {
                out[-1] = msg
            } else {
                Regex("^access\\.grants\\[(\\d+)\\]").find(field)?.let { m -> out[m.groupValues[1].toInt()] = msg }
            }
        }
        return out
    }

    // ---- Files and folders ----

    /** Hidden files are never uploaded or synced: a path segment starting with `.`, `Thumbs.db`, `desktop.ini`, `~$…`. */
    fun isHidden(relativePath: String): Boolean {
        val parts = FolderTree.segments(relativePath)
        if (parts.isEmpty()) return true
        if (parts.any { it.startsWith(".") }) return true
        val name = parts.last()
        return name == "Thumbs.db" || name == "desktop.ini" || name.startsWith("~$")
    }

    /** The folder part of a relative path (`a/b/c.md` → `a/b`); with [dropTop] the picked folder's own name goes. */
    fun dirOf(
        relativePath: String,
        dropTop: Boolean = false,
    ): String {
        val dirs = FolderTree.segments(relativePath).dropLast(1)
        return (if (dropTop) dirs.drop(1) else dirs).joinToString("/")
    }

    /** `base` + `rel` as a path (`""` is the top). */
    fun joinPath(
        base: String,
        rel: String,
    ): String = listOf(base, rel).filter { it.isNotEmpty() }.joinToString("/")

    /** Every folder path the given folder paths need, parents first (`a/b` → `a`, `a/b`). */
    fun foldersNeeded(dirs: Collection<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (d in dirs) {
            val segs = FolderTree.segments(d)
            for (i in segs.indices) out += segs.subList(0, i + 1).joinToString("/")
        }
        return out.sortedWith(compareBy<String> { p -> p.count { it == '/' } }.thenBy { it })
    }

    /** Files or a folder to upload into the open folder: hidden files skipped, the folders they need, parents first. */
    fun planUpload(files: List<PickedPath>): UploadPlan {
        val uploads = ArrayList<PlannedUpload>()
        var hidden = 0
        files.forEachIndexed { i, f ->
            if (isHidden(f.relativePath)) {
                hidden++
            } else {
                uploads += PlannedUpload(i, f.name, dirOf(f.relativePath))
            }
        }
        return UploadPlan(foldersNeeded(uploads.map { it.folderPath }.toSet()), uploads, hidden)
    }

    /**
     * The sync manifest (Rule 18): hidden files skipped, `path` relative to the synced folder (its own name dropped;
     * `""` for its top), `name`, SHA-256 and size.
     */
    fun manifest(files: List<HashedFile>): List<KnowledgeSyncEntry> =
        files
            .filterNot { isHidden(it.relativePath) }
            .map { f ->
                KnowledgeSyncEntry(
                    path = dirOf(f.relativePath, dropTop = true),
                    name = f.relativePath.substringAfterLast('/'),
                    sha256 = f.sha256,
                    sizeBytes = f.sizeBytes.toInt(),
                )
            }

    /** The review line: "Already in sync", or "N new, N changed, N removed, N unchanged" (and moved, if any). */
    fun planSummary(plan: KnowledgeSyncPlan): String {
        if (plan.inSync) return "Already in sync"
        val base = "${plan.added.size} new, ${plan.modified.size} changed, ${plan.deleted.size} removed, ${plan.unchangedCount} unchanged"
        return if (plan.moved.isEmpty()) base else "$base, ${plan.moved.size} moved"
    }

    /** The result line after applying: "N added, N updated, N removed" (uploads, then the server's counts). */
    fun applySummary(
        added: Int,
        result: KnowledgeSyncApplyResult?,
    ): String = "$added added, ${result?.staleRemoved ?: 0} updated, ${result?.deletedRemoved ?: 0} removed"

    /** The `error` of a `knowledge.file_changed` event. */
    fun errorOf(e: JsonElement?): FileError? {
        val o = e as? JsonObject ?: return null
        val code = (o["code"] as? JsonPrimitive)?.contentOrNull ?: return null
        return FileError(code, (o["message"] as? JsonPrimitive)?.contentOrNull ?: "")
    }

    /**
     * Apply a `knowledge.file_changed` event to the rows of a view. [folderScope]: the folder the view lists
     * (`""` = the root, null = every folder, as in a search). A removed file or one moved out of the folder leaves;
     * a changed row takes the new status; a file the view should show but lacks asks for a refetch.
     */
    fun applyFileChanged(
        rows: List<KnowledgeFile>,
        ev: KnowledgeFileChangedData,
        folderScope: String?,
    ): FileChangeResult {
        val at = rows.indexOfFirst { it.fileId == ev.fileId }
        val inScope = folderScope == null || (ev.folderId ?: "") == folderScope
        if (ev.removed || (at >= 0 && !inScope)) return FileChangeResult(rows.filterNot { it.fileId == ev.fileId }, false)
        if (at < 0) return FileChangeResult(rows, inScope)
        val row = rows[at]
        val status = ev.status?.let { FileStatus(it) } ?: row.status
        val error = if (status == FileStatus.Failed) errorOf(ev.error) ?: row.error else null
        val next = rows.toMutableList()
        next[at] = row.copy(status = status, error = error, folderId = ev.folderId)
        return FileChangeResult(next, false)
    }

    /** Merge the `status=active` poll into the rows: rows that were active and no longer are need a refetch. */
    fun applyActive(
        rows: List<KnowledgeFile>,
        active: List<KnowledgeFile>,
    ): FileChangeResult {
        val byId = active.associateBy { it.fileId }
        var refetch = false
        val next =
            rows.map { r ->
                val a = byId[r.fileId]
                when {
                    a != null -> {
                        r.copy(status = a.status, error = a.error)
                    }

                    isActive(r.status) -> {
                        refetch = true
                        r
                    }

                    else -> {
                        r
                    }
                }
            }
        return FileChangeResult(next, refetch)
    }

    fun isActive(s: FileStatus): Boolean = s == FileStatus.Pending || s == FileStatus.Processing

    fun statusLabel(s: FileStatus): String =
        when (s) {
            FileStatus.Pending -> "Waiting"
            FileStatus.Processing -> "Reading"
            FileStatus.Ready -> "Ready"
            FileStatus.Failed -> "Failed"
            else -> s.value
        }

    /** A short type label for a file (`PDF`, `MD`, `TXT`), from the extension. */
    fun kindOf(name: String): String {
        val ext = name.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext.length > 5 || ext == name) "FILE" else ext.uppercase()
    }

    /** "1 file" / "3 files". */
    fun files(n: Int): String = if (n == 1) "1 file" else "$n files"

    /** Lower-case hex of a digest. */
    fun hex(bytes: IntArray): String = bytes.joinToString("") { (it and 0xff).toString(16).padStart(2, '0') }

    /** The heading path of a chunk, as the citations show it ("Intro › Setup"). */
    fun location(
        page: Int?,
        headingPath: List<String>,
    ): String =
        listOfNotNull(
            page?.let { "page $it" },
            headingPath.takeIf { it.isNotEmpty() }?.joinToString(" › "),
        ).joinToString(" · ")

    /** Score as two decimals (`0.83`). */
    fun score(s: Double): String {
        val r = kotlin.math.round(s.coerceIn(0.0, 1.0) * 100).toInt()
        return "${r / 100}.${(r % 100).toString().padStart(2, '0')}"
    }

    /** Display text for a failed request: our words for the codes this feature meets, else the server's. */
    fun message(e: ApiProblem): String =
        when (e.code) {
            "knowledge.folder_name_taken" -> "A folder with that name is already here."
            "knowledge.folder_cycle" -> "A folder can't be moved into itself or one of its subfolders."
            "knowledge.folder_too_deep" -> "Folders can be at most 32 levels deep."
            "knowledge.duplicate_file" -> "Already in this knowledge base (same content)."
            "knowledge.reindex_running" -> "A reindex of this knowledge base is already running."
            "knowledge.needs_reindex" -> "This knowledge base needs reindexing before it can be searched."
            "retrieval.embedding_bypassed" -> "Search is off: an admin set retrieval to skip embedding."
            "knowledge.external" -> "External knowledge bases have no files or folders."
            "knowledge.embedding_mismatch" -> "The collection's vectors don't match the embedding model: ${e.text}"
            "knowledge.external_test_failed" -> "The test search failed: ${e.text}"
            "files.empty" -> "This file is empty."
            "files.image_too_large" -> "This image is too large."
            ApiProblem.VERSION_MISMATCH -> "Someone else changed this knowledge base. Reload to see their changes."
            ApiProblem.PERMISSION_DENIED, ApiProblem.FORBIDDEN -> "You don't have permission to do that."
            ApiProblem.NOT_FOUND -> "It no longer exists, or you no longer have access to it."
            ApiProblem.PAYLOAD_TOO_LARGE -> "This file is larger than the upload limit."
            "unsupported_media_type" -> "This kind of file isn't allowed."
            else -> e.text
        }
}

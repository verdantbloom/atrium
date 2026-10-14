package atrium.features.knowledge

import atrium.core.realtime.KnowledgeFileChangedData
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.FieldError
import atrium.core.server.FileStatus
import atrium.core.server.KnowledgeBaseAudience
import atrium.core.server.KnowledgeFile
import atrium.core.server.KnowledgeFolder
import atrium.core.server.KnowledgeSyncApplyResult
import atrium.core.server.KnowledgeSyncFileRef
import atrium.core.server.KnowledgeSyncPlan
import atrium.core.server.KnowledgeSyncPlanDeletedItem
import atrium.core.server.KnowledgeSyncPlanModifiedItem
import atrium.core.server.KnowledgeSyncPlanMovedItem
import atrium.core.server.UserRef
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val T = "2026-10-14T07:45:00.000Z"

internal fun folder(
    id: String,
    name: String,
    parent: String? = null,
    files: Int = 0,
) = KnowledgeFolder(id, "kb", name, parent, files, T, T)

internal fun kfile(
    id: String,
    name: String = "$id.md",
    folder: String? = null,
    status: FileStatus = FileStatus.Ready,
) = KnowledgeFile(id, "kb", folder, name, "text/markdown", 10, "0".repeat(64), status, null, 1, 10, null, UserRef("u", "U", null), T, T)

internal fun plan(
    inSync: Boolean = false,
    added: Int = 0,
    modified: Int = 0,
    moved: Int = 0,
    deleted: Int = 0,
    unchanged: Int = 0,
) = KnowledgeSyncPlan(
    inSync = inSync,
    added = List(added) { KnowledgeSyncFileRef("", "a$it.md") },
    modified = List(modified) { KnowledgeSyncPlanModifiedItem("", "m$it.md", "s$it") },
    moved = List(moved) { KnowledgeSyncPlanMovedItem("f$it", "", "old$it.md", "", "new$it.md") },
    deleted = List(deleted) { KnowledgeSyncPlanDeletedItem("d$it", "", "d$it.md") },
    duplicates = emptyList(),
    skipped = emptyList(),
    unchangedCount = unchanged,
    foldersToCreate = emptyList(),
    foldersToRemove = emptyList(),
    folderIdsByPath = emptyMap(),
)

class FolderTreeTest {
    private val tree =
        FolderTree(
            listOf(
                folder("b", "beta"),
                folder("a", "Alpha"),
                folder("a1", "Reports", "a"),
                folder("a2", "notes", "a"),
                folder("a1x", "2024", "a1"),
            ),
        )

    @Test
    fun childrenAreSortedByNameIgnoringCase() {
        assertEquals(listOf("Alpha", "beta"), tree.children(null).map { it.name })
        assertEquals(listOf("notes", "Reports"), tree.children("a").map { it.name })
        assertEquals(emptyList(), tree.children("b"))
    }

    @Test
    fun breadcrumbRunsFromTheTopDown() {
        assertEquals(listOf("a", "a1", "a1x"), tree.breadcrumb("a1x").map { it.id })
        assertEquals(emptyList(), tree.breadcrumb(null))
        assertEquals(emptyList(), tree.breadcrumb("unknown"))
        assertEquals("Alpha/Reports/2024", tree.pathOf("a1x"))
        assertEquals("", tree.pathOf(null))
    }

    @Test
    fun findMatchesSegmentsIgnoringCase() {
        assertEquals("a1x", tree.find("alpha/REPORTS/2024")?.id)
        assertEquals("a1", tree.find("reports", from = "a")?.id)
        assertNull(tree.find("alpha/missing"))
        assertNull(tree.find("", from = "nope"))
    }

    @Test
    fun subtreeAndFlattenForTheMoveDialog() {
        assertEquals(setOf("a", "a1", "a2", "a1x"), tree.subtree("a"))
        assertEquals(
            listOf("Alpha" to 0, "notes" to 1, "Reports" to 1, "2024" to 2, "beta" to 0),
            tree.flatten().map { (f, d) -> f.name to d },
        )
    }

    @Test
    fun aParentCycleInTheDataDoesNotLoopForever() {
        val bad = FolderTree(listOf(folder("x", "X", "y"), folder("y", "Y", "x")))
        assertTrue(bad.breadcrumb("x").size <= 3)
        assertTrue(bad.flatten().isEmpty())
    }
}

class PathRulesTest {
    @Test
    fun hiddenFilesAreSkipped() {
        assertTrue(KnowledgeLogic.isHidden("Docs/.git/config"))
        assertTrue(KnowledgeLogic.isHidden(".env"))
        assertTrue(KnowledgeLogic.isHidden("Docs/Thumbs.db"))
        assertTrue(KnowledgeLogic.isHidden("Docs/desktop.ini"))
        assertTrue(KnowledgeLogic.isHidden("Docs/~\$report.docx"))
        assertFalse(KnowledgeLogic.isHidden("Docs/a.md"))
        assertFalse(KnowledgeLogic.isHidden("Docs/notes.v2.md"))
        assertFalse(KnowledgeLogic.isHidden("Docs/my~file.md"))
    }

    @Test
    fun foldersOfAPathAndTheFoldersNeededParentsFirst() {
        assertEquals("Docs/sub", KnowledgeLogic.dirOf("Docs/sub/a.md"))
        assertEquals("sub", KnowledgeLogic.dirOf("Docs/sub/a.md", dropTop = true))
        assertEquals("", KnowledgeLogic.dirOf("Docs/a.md", dropTop = true))
        assertEquals("", KnowledgeLogic.dirOf("a.md"))
        assertEquals(listOf("a", "x", "a/b", "a/b/c"), KnowledgeLogic.foldersNeeded(listOf("a/b/c", "", "x", "a")))
    }

    @Test
    fun anUploadPlanSkipsHiddenFilesAndKeepsThePickedFolder() {
        val plan =
            KnowledgeLogic.planUpload(
                listOf(
                    PickedPath("Docs/a.md", 3),
                    PickedPath("Docs/.DS_Store", 3),
                    PickedPath("Docs/sub/deep/b.md", 3),
                    PickedPath("Docs/sub/c.md", 3),
                ),
            )
        assertEquals(1, plan.hidden)
        assertEquals(listOf("Docs", "Docs/sub", "Docs/sub/deep"), plan.folders)
        assertEquals(listOf(0 to "Docs", 2 to "Docs/sub/deep", 3 to "Docs/sub"), plan.uploads.map { it.index to it.folderPath })
        assertEquals(listOf("a.md", "b.md", "c.md"), plan.uploads.map { it.name })
    }

    @Test
    fun loosePickedFilesGoIntoTheOpenFolder() {
        val plan = KnowledgeLogic.planUpload(listOf(PickedPath("a.md", 1), PickedPath("b.md", 1)))
        assertEquals(emptyList(), plan.folders)
        assertEquals(listOf("", ""), plan.uploads.map { it.folderPath })
    }

    @Test
    fun theSyncManifestIsRelativeToTheSyncedFolder() {
        val m =
            KnowledgeLogic.manifest(
                listOf(
                    HashedFile("Handbook/intro.md", 12, "a".repeat(64)),
                    HashedFile("Handbook/policies/leave.md", 30, "b".repeat(64)),
                    HashedFile("Handbook/.git/HEAD", 5, "c".repeat(64)),
                    HashedFile("Handbook/policies/~\$lock.docx", 5, "d".repeat(64)),
                ),
            )
        assertEquals(listOf("" to "intro.md", "policies" to "leave.md"), m.map { it.path to it.name })
        assertEquals(listOf(12, 30), m.map { it.sizeBytes })
        assertEquals("b".repeat(64), m[1].sha256)
    }

    @Test
    fun hexOfADigest() {
        assertEquals("00ff10", KnowledgeLogic.hex(intArrayOf(0, 255, 16)))
    }
}

class SyncSummaryTest {
    @Test
    fun reviewLine() {
        assertEquals("Already in sync", KnowledgeLogic.planSummary(plan(inSync = true, unchanged = 3)))
        assertEquals("3 new, 1 changed, 2 removed, 4 unchanged", KnowledgeLogic.planSummary(plan(added = 3, modified = 1, deleted = 2, unchanged = 4)))
        assertEquals("0 new, 0 changed, 0 removed, 1 unchanged, 1 moved", KnowledgeLogic.planSummary(plan(moved = 1, unchanged = 1)))
    }

    @Test
    fun resultLine() {
        val r = KnowledgeSyncApplyResult(movedFiles = 1, staleRemoved = 2, deletedRemoved = 3, filesDeleted = 3, removedFolders = 0, skippedFolders = emptyList())
        assertEquals("4 added, 2 updated, 3 removed", KnowledgeLogic.applySummary(4, r))
        assertEquals("0 added, 0 updated, 0 removed", KnowledgeLogic.applySummary(0, null))
    }
}

class StatusReducerTest {
    private fun ev(
        id: String,
        status: String? = null,
        folder: String? = null,
        removed: Boolean = false,
        error: kotlinx.serialization.json.JsonElement? = null,
    ) = KnowledgeFileChangedData("kb", id, folder, status, error, removed)

    private val rows = listOf(kfile("f1", status = FileStatus.Pending), kfile("f2"))

    @Test
    fun aStatusChangeUpdatesTheRow() {
        val r = KnowledgeLogic.applyFileChanged(rows, ev("f1", "processing"), "")
        assertEquals(FileStatus.Processing, r.rows[0].status)
        assertFalse(r.refetch)
        val ready = KnowledgeLogic.applyFileChanged(r.rows, ev("f1", "ready"), "")
        assertEquals(FileStatus.Ready, ready.rows[0].status)
    }

    @Test
    fun aFailureCarriesTheFilesError() {
        val err =
            buildJsonObject {
                put("code", JsonPrimitive("files.extraction_failed"))
                put("message", JsonPrimitive("Broken PDF"))
            }
        val r = KnowledgeLogic.applyFileChanged(rows, ev("f1", "failed", error = err), "")
        assertEquals(FileStatus.Failed, r.rows[0].status)
        assertEquals("files.extraction_failed", r.rows[0].error?.code)
        assertEquals("Broken PDF", r.rows[0].error?.message)
    }

    @Test
    fun removedOrMovedAwayLeavesTheView() {
        assertEquals(listOf("f2"), KnowledgeLogic.applyFileChanged(rows, ev("f1", removed = true), "").rows.map { it.fileId })
        assertEquals(listOf("f2"), KnowledgeLogic.applyFileChanged(rows, ev("f1", "ready", folder = "other"), "").rows.map { it.fileId })
        // A search (every folder) keeps a moved file and notes its new folder.
        val moved = KnowledgeLogic.applyFileChanged(rows, ev("f1", "ready", folder = "other"), null)
        assertEquals("other", moved.rows[0].folderId)
    }

    @Test
    fun anUnknownFileInTheViewAsksForARefetch() {
        assertTrue(KnowledgeLogic.applyFileChanged(rows, ev("new", "pending"), "").refetch)
        assertFalse(KnowledgeLogic.applyFileChanged(rows, ev("new", "pending", folder = "sub"), "").refetch)
        assertTrue(KnowledgeLogic.applyFileChanged(rows, ev("new", "pending", folder = "sub"), "sub").refetch)
        assertFalse(KnowledgeLogic.applyFileChanged(rows, ev("new", removed = true), "").refetch)
    }

    @Test
    fun theActivePollMergesAndNoticesFinishedFiles() {
        val r = KnowledgeLogic.applyActive(rows, listOf(kfile("f1", status = FileStatus.Processing)))
        assertEquals(FileStatus.Processing, r.rows[0].status)
        assertFalse(r.refetch)
        val done = KnowledgeLogic.applyActive(r.rows, emptyList())
        assertTrue(done.refetch, "a row shown as active that left the active list is finished")
    }

    @Test
    fun labels() {
        assertEquals("Waiting", KnowledgeLogic.statusLabel(FileStatus.Pending))
        assertEquals("Reading", KnowledgeLogic.statusLabel(FileStatus.Processing))
        assertEquals("Ready", KnowledgeLogic.statusLabel(FileStatus.Ready))
        assertEquals("Failed", KnowledgeLogic.statusLabel(FileStatus.Failed))
        assertEquals("PDF", KnowledgeLogic.kindOf("a.pdf"))
        assertEquals("FILE", KnowledgeLogic.kindOf("README"))
        assertEquals("0.83", KnowledgeLogic.score(0.8349))
        assertEquals("1.00", KnowledgeLogic.score(1.0))
        assertEquals("0.05", KnowledgeLogic.score(0.05))
        assertEquals("page 3 · Intro › Setup", KnowledgeLogic.location(3, listOf("Intro", "Setup")))
    }
}

class AccessLogicTest {
    @Test
    fun audienceTag() {
        assertEquals(Audience.Private, KnowledgeLogic.audienceOf(KnowledgeBaseAudience(EveryoneAccess.None, 0)))
        assertEquals(Audience.Everyone, KnowledgeLogic.audienceOf(KnowledgeBaseAudience(EveryoneAccess.Read, 2)))
        assertEquals(Audience.Shared(2), KnowledgeLogic.audienceOf(KnowledgeBaseAudience(EveryoneAccess.None, 2)))
    }

    @Test
    fun sharingRightsFollowThePermissionKeys() {
        val keys = setOf("sharing.knowledge", "sharing.with_users")
        assertEquals(SharingRights(public = false, users = true, groups = false), KnowledgeLogic.rights { it in keys })
        assertEquals(SharingRights(public = true, users = false, groups = false), KnowledgeLogic.rights { it == "sharing.knowledge_public" || it == "sharing.with_users" })
        assertEquals(SharingRights(public = true, users = true, groups = true), KnowledgeLogic.rights { true })
    }

    @Test
    fun grantsAreAddedOnceAndRemoved() {
        var d = AccessDraft()
        d = KnowledgeLogic.setGrant(d, AccessGrant("user", "u1", AccessLevel.Read, buildJsonObject { put("name", JsonPrimitive("Ann")) }))
        d = KnowledgeLogic.setGrant(d, AccessGrant("group", "g1", AccessLevel.Read))
        d = KnowledgeLogic.setGrant(d, AccessGrant("user", "u1", AccessLevel.Write))
        assertEquals(listOf("u1" to AccessLevel.Write, "g1" to AccessLevel.Read), d.grants.map { it.principalId to it.level })
        assertEquals("Ann", KnowledgeLogic.principalName(d.grants[0]), "the display name survives a level change")
        assertNull(d.toAccess().grants[0].principal, "principal is read-only: not sent")
        d = KnowledgeLogic.removeGrant(d, "user", "u1")
        assertEquals(listOf("g1"), d.grants.map { it.principalId })
    }

    @Test
    fun refusedGrantsAreFoundByIndex() {
        val e =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "Some fields are not valid.",
                errors =
                    listOf(
                        FieldError("access.everyone", "not_allowed", "Not allowed."),
                        FieldError("access.grants[1]", "not_found", "No such user."),
                        FieldError("name", "length", "Too long."),
                    ),
            )
        assertEquals(mapOf(-1 to "You aren't allowed to give this access.", 1 to "No such user."), KnowledgeLogic.accessErrors(e))
    }

    @Test
    fun problemMessages() {
        fun p(
            status: Int,
            code: String,
        ) = ApiProblem(status, code, "Server title", "Server detail")
        assertEquals("A folder with that name is already here.", KnowledgeLogic.message(p(409, "knowledge.folder_name_taken")))
        assertEquals("A folder can't be moved into itself or one of its subfolders.", KnowledgeLogic.message(p(422, "knowledge.folder_cycle")))
        assertEquals("Already in this knowledge base (same content).", KnowledgeLogic.message(p(409, "knowledge.duplicate_file")))
        assertTrue(KnowledgeLogic.message(p(412, ApiProblem.VERSION_MISMATCH)).startsWith("Someone else changed"))
        assertEquals("Server detail", KnowledgeLogic.message(p(422, ApiProblem.VALIDATION_FAILED)))
        assertEquals("ab", KnowledgeLogic.searchable(" ab "))
        assertNull(KnowledgeLogic.searchable("a"))
    }
}

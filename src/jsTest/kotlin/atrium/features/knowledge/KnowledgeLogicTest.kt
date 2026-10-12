package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.SessionUser
import atrium.core.api.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnowledgeAccessTest {
    private fun grant(
        type: String,
        id: String,
        permission: String,
    ) = AccessGrant(principalType = type, principalId = id, permission = permission)

    @Test
    fun readsPublicAndPrincipalsWithTheirHighestLevel() {
        val state =
            KnowledgeLogic.accessOf(
                listOf(
                    grant("user", "*", "read"),
                    grant("group", "g1", "read"),
                    grant("group", "g1", "write"),
                    grant("user", "u1", "read"),
                    grant("user", "u2", "write"),
                ),
            )
        assertTrue(state.public)
        assertEquals(
            listOf(
                AccessEntry("group", "g1", AccessLevel.Write),
                AccessEntry("user", "u1", AccessLevel.Read),
                AccessEntry("user", "u2", AccessLevel.Write),
            ),
            state.entries,
        )
    }

    @Test
    fun ignoresJunkGrants() {
        val state = KnowledgeLogic.accessOf(listOf(grant("anyone", "*", "read"), grant("robot", "x", "read"), grant("group", "", "read")))
        assertFalse(state.public)
        assertTrue(state.isPrivate)
    }

    @Test
    fun editorsGetReadAndWriteGrants() {
        // The server only opens a base through `read` grants: a write-only grantee gets 401 on GET /{id}.
        val grants = KnowledgeLogic.grantsOf(AccessState(public = true, entries = listOf(AccessEntry("user", "u1", AccessLevel.Write), AccessEntry("group", "g", AccessLevel.Read))))
        assertEquals(
            listOf(grant("user", "*", "read"), grant("user", "u1", "read"), grant("user", "u1", "write"), grant("group", "g", "read")),
            grants,
        )
    }

    @Test
    fun grantsRoundTrip() {
        val state = AccessState(public = false, entries = listOf(AccessEntry("group", "g", AccessLevel.Write), AccessEntry("user", "u", AccessLevel.Read)))
        assertEquals(state, KnowledgeLogic.accessOf(KnowledgeLogic.grantsOf(state)))
    }

    @Test
    fun audience() {
        assertEquals(Audience.Private, KnowledgeLogic.audienceOf(emptyList()))
        assertEquals(Audience.Everyone, KnowledgeLogic.audienceOf(listOf(grant("user", "*", "read"), grant("user", "u", "read"))))
        assertEquals(Audience.Shared(2), KnowledgeLogic.audienceOf(listOf(grant("user", "u", "read"), grant("user", "u", "write"), grant("group", "g", "read"))))
    }

    @Test
    fun setEntryKeepsPositionAndRemoveDrops() {
        val s0 = AccessState(entries = listOf(AccessEntry("user", "a", AccessLevel.Read), AccessEntry("user", "b", AccessLevel.Read)))
        val s1 = KnowledgeLogic.setEntry(s0, AccessEntry("user", "a", AccessLevel.Write))
        assertEquals(listOf("a" to AccessLevel.Write, "b" to AccessLevel.Read), s1.entries.map { it.id to it.level })
        val s2 = KnowledgeLogic.setEntry(s1, AccessEntry("group", "g", AccessLevel.Read))
        assertEquals(listOf("a", "b", "g"), s2.entries.map { it.id })
        assertEquals(listOf("a", "g"), KnowledgeLogic.removeEntry(s2, "user", "b").entries.map { it.id })
    }

    @Test
    fun allowedDropsWhatTheUserCantGrant() {
        val state = AccessState(public = true, entries = listOf(AccessEntry("user", "u", AccessLevel.Read), AccessEntry("group", "g", AccessLevel.Read)))
        val out = KnowledgeLogic.allowed(state, SharingRights(public = false, users = true, groups = false))
        assertFalse(out.public)
        assertEquals(listOf("u"), out.entries.map { it.id })
    }

    private fun user(
        role: String,
        permissions: String,
    ) = SessionUser(id = "me", role = role, permissions = ApiJson.parseToJsonElement(permissions).jsonObject)

    @Test
    fun rightsFollowThePermissions() {
        val admin = user("admin", "{}")
        assertEquals(SharingRights(public = true, users = true, groups = true), KnowledgeLogic.sharingRights(admin))
        assertTrue(KnowledgeLogic.canCreate(admin))

        val plain =
            user(
                "user",
                """{"workspace":{"knowledge":false},"sharing":{"knowledge":false,"public_knowledge":false},"access_grants":{"allow_users":true,"allow_groups":false}}""",
            )
        assertEquals(SharingRights(public = false, users = true, groups = false), KnowledgeLogic.sharingRights(plain))
        assertFalse(KnowledgeLogic.canCreate(plain))

        val builder = user("user", """{"workspace":{"knowledge":true},"sharing":{"public_knowledge":true}}""")
        assertTrue(KnowledgeLogic.canCreate(builder))
        // access_grants.* default to allowed when the server leaves them out.
        assertEquals(SharingRights(public = true, users = true, groups = true), KnowledgeLogic.sharingRights(builder))
        assertFalse(KnowledgeLogic.sharingRights(null).any)
    }
}

class KnowledgeErrorsTest {
    private val noPermission = "You do not have permission to access this resource. Please contact your administrator for assistance."
    private val notFound = "We could not find what you're looking for :/"

    @Test
    fun deniedCoversTheServersThreeStatuses() {
        assertTrue(KnowledgeLogic.isDenied(ApiError(401, noPermission)))
        assertTrue(KnowledgeLogic.isDenied(ApiError(403, noPermission)))
        assertTrue(KnowledgeLogic.isDenied(ApiError(400, noPermission)))
        assertFalse(KnowledgeLogic.isDenied(ApiError(400, "External knowledge bases are read-only.")))
    }

    @Test
    fun missingCovers404And400() {
        assertTrue(KnowledgeLogic.isMissing(ApiError(404, notFound)))
        assertTrue(KnowledgeLogic.isMissing(ApiError(400, notFound)))
        assertFalse(KnowledgeLogic.isMissing(ApiError(400, "Duplicate content detected.")))
    }

    @Test
    fun messagesAreOursForCommonCasesAndStripProcessingStatus() {
        assertEquals("You don't have permission to do that.", KnowledgeLogic.message(ApiError(400, noPermission)))
        assertEquals(
            "The content provided is empty. Please ensure that there is text or data present before proceeding.",
            KnowledgeLogic.message(ApiError(400, "400: The content provided is empty. Please ensure that there is text or data present before proceeding.")),
        )
        assertEquals("Can't reach", KnowledgeLogic.message(ApiError(0, "Can't reach")))
    }
}

class KnowledgePathsTest {
    @Test
    fun dirOfRelativePaths() {
        assertEquals("", KnowledgeLogic.dirOf("a.md"))
        assertEquals("docs", KnowledgeLogic.dirOf("docs/a.md"))
        assertEquals("docs/api", KnowledgeLogic.dirOf("docs/api/a.md"))
        assertEquals("api", KnowledgeLogic.dirOf("docs/api/a.md", dropTop = true))
        assertEquals("", KnowledgeLogic.dirOf("docs/a.md", dropTop = true))
    }

    @Test
    fun skipsDotfilesAndClutter() {
        assertTrue(KnowledgeLogic.skipped(".DS_Store"))
        assertTrue(KnowledgeLogic.skipped("proj/.git/config"))
        assertTrue(KnowledgeLogic.skipped("a/Thumbs.db"))
        assertTrue(KnowledgeLogic.skipped("~\$report.docx"))
        assertFalse(KnowledgeLogic.skipped("proj/docs/readme.md"))
    }

    @Test
    fun foldersNeededParentsFirst() {
        assertEquals(listOf("a", "x", "a/b", "a/b/c"), KnowledgeLogic.foldersNeeded(listOf("a/b/c", "", "x", "a")))
        assertEquals(emptyList(), KnowledgeLogic.foldersNeeded(listOf("")))
    }

    @Test
    fun joinAndSplit() {
        assertEquals("a/b", KnowledgeLogic.joinPath("a", "b"))
        assertEquals("b", KnowledgeLogic.joinPath("", "b"))
        assertEquals("a", KnowledgeLogic.joinPath("a", ""))
        assertEquals("a/b" to "c", KnowledgeLogic.splitLast("a/b/c"))
        assertEquals("" to "c", KnowledgeLogic.splitLast("c"))
    }

    @Test
    fun hexAndKinds() {
        assertEquals("00ff10", KnowledgeLogic.hex(intArrayOf(0, 255, 16)))
        assertEquals("PDF", KnowledgeLogic.kindOf("report.pdf"))
        assertEquals("MD", KnowledgeLogic.kindOf("a.b.md"))
        assertEquals("FILE", KnowledgeLogic.kindOf("Makefile"))
        assertEquals("FILE", KnowledgeLogic.kindOf("weird.extension"))
        assertEquals("1 file", KnowledgeLogic.files(1))
        assertEquals("0 files", KnowledgeLogic.files(0))
    }
}

class KnowledgeModelsTest {
    // contract/fixtures/knowledge/list.json, "search: query, view_option, source, ordering" (one external row).
    private val searchRow =
        """
        {"items": [{"id": "e0000000-0000-0000-0000-000000000003", "user_id": "00000000-0000-0000-0000-000000000003",
          "name": "Gamma", "description": "about Alpha", "meta": {"source": "external", "read_only": true,
          "external": {"connection_id": "cc000000-0000-0000-0000-000000000001", "source": {"type": "collection",
          "name": "docs", "config": {"content_field": "payload.text"}}, "provider": "qdrant", "auth_mode": "service_account",
          "capabilities": {"retrieve": true}}}, "access_grants": [{"id": "a9000000-0000-0000-0000-000000000021",
          "resource_type": "knowledge", "resource_id": "e0000000-0000-0000-0000-000000000003", "principal_type": "user",
          "principal_id": "*", "permission": "read", "created_at": 1700000000}], "created_at": 1700004200,
          "updated_at": 1700004700, "user": {"id": "00000000-0000-0000-0000-000000000003", "name": "Other", "role": "user",
          "email": "other@example.com"}, "file_count": 0, "write_access": false}], "total": 1}
        """.trimIndent()

    @Test
    fun decodesSearchRowsWithExternalMeta() {
        val list = ApiJson.decodeFromString(KnowledgeList.serializer(), searchRow)
        assertEquals(1, list.total)
        val kb = list.items.single()
        assertEquals("Gamma", kb.name)
        assertEquals("Other", kb.user?.name)
        assertEquals(0, kb.fileCount)
        assertEquals(false, kb.writeAccess)
        assertTrue(kb.isExternal)
        assertEquals(Audience.Everyone, KnowledgeLogic.audienceOf(kb.accessGrants))
        val ext = kb.external!!
        assertEquals("qdrant", ext.provider)
        assertEquals("docs", ext.collection)
        assertEquals("payload.text", ext.contentField)
        assertEquals("cc000000-0000-0000-0000-000000000001", ext.connectionId)
    }

    @Test
    fun decodesGetWithNullMetaAndFiles() {
        // crud.json, "owner gets it".
        val kb =
            ApiJson.decodeFromString(
                KnowledgeBase.serializer(),
                """{"id": "k", "user_id": "u", "name": "User KB", "description": "x", "meta": null, "access_grants": [], "created_at": 1, "updated_at": 2, "files": null, "write_access": true}""",
            )
        assertFalse(kb.isExternal)
        assertNull(kb.external)
        assertEquals(true, kb.writeAccess)
    }

    @Test
    fun decodesAFilesPageWithDirectoriesAndBreadcrumbs() {
        // files-list.json, "directory: its files, children, breadcrumbs".
        val page =
            ApiJson.decodeFromString(
                KbFilePage.serializer(),
                """
                {"items": [{"id": "d2", "user_id": "u", "hash": null, "filename": "guide.md", "data": null,
                  "meta": {"name": "guide.md", "content_type": "text/plain", "size": 11, "data": {}}, "created_at": 1700003100,
                  "updated_at": 1700003800, "user": {"id": "u", "name": "User", "role": "user", "email": "user@example.com"}},
                  {"id": "d3", "user_id": "u", "hash": null, "filename": "ref.md", "data": null, "meta": null, "created_at": 1, "updated_at": 2, "user": null}],
                 "directories": [{"id": "ad2", "knowledge_id": "k", "parent_id": "ad1", "name": "api", "user_id": "u", "created_at": 1, "updated_at": 1}],
                 "breadcrumbs": [{"id": "ad1", "knowledge_id": "k", "parent_id": null, "name": "docs", "user_id": "u", "created_at": 1, "updated_at": 1}],
                 "total": 2}
                """.trimIndent(),
            )
        assertEquals(2, page.total)
        assertEquals("guide.md", page.items[0].name)
        assertEquals(11L, page.items[0].size)
        assertEquals("text/plain", page.items[0].contentType)
        assertEquals("ref.md", page.items[1].name)
        assertNull(page.items[1].size)
        assertEquals("ad1", page.directories.single().parentId)
        assertEquals(listOf("docs"), page.breadcrumbs.map { it.name })
    }

    @Test
    fun decodesPendingUploadStatus() {
        // files.json, "pending and processing, not yet linked, newest first".
        val pending =
            ApiJson.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(KbFile.serializer()),
                """[{"id": "p2", "user_id": "u", "hash": null, "filename": "p2.txt", "data": {"status": "processing"},
                    "meta": {"name": "p2.txt", "content_type": null, "size": null, "data": {"knowledge_id": "k", "directory_id": "x"}, "extra": 1},
                    "created_at": 1700003100, "updated_at": 1700003100}]""",
            )
        assertEquals("processing", pending.single().status)
        assertNull(pending.single().size)
    }

    @Test
    fun decodesSyncDiff() {
        // sync.json, "added, modified, deleted, mkdir, rmdir".
        val diff =
            ApiJson.decodeFromString(
                SyncDiff.serializer(),
                """{"added": [{"filename": "y.md", "path": "new/x"}, {"filename": "new.md", "path": "docs"}],
                    "modified": [{"filename": "guide.md", "path": "docs", "stale_file_id": "d2"}],
                    "deleted": [{"file_id": "d4", "filename": "gone.md"}], "mkdir": ["new", "new/x"], "rmdir": ["ad3"],
                    "unmodified_count": 2, "directory_map": {"docs/api": "ad2", "docs": "ad1", "old": "ad3"}}""",
            )
        assertEquals("d2", diff.modified.single().staleFileId)
        assertEquals("ad1", diff.directoryMap["docs"])
        assertEquals("2 new, 1 changed, 1 removed, 2 unchanged", KnowledgeLogic.syncSummary(diff))
        assertFalse(KnowledgeLogic.syncIsNoop(diff))
        assertTrue(KnowledgeLogic.syncIsNoop(SyncDiff(unmodifiedCount = 3)))
        assertEquals("3 unchanged", KnowledgeLogic.syncSummary(SyncDiff(unmodifiedCount = 3)))
    }

    @Test
    fun handoffRecordMatchesTheComposersCollectionEntry() {
        val rec = KnowledgeHandoff.record(KnowledgeBase(id = "k1", name = "Docs", description = null))
        assertEquals("collection", rec["type"].str)
        assertEquals("k1", rec["id"].str)
        assertEquals("Docs", rec["name"].str)
        assertEquals("", rec["description"].str)
    }

    @Test
    fun externalSourceConfig() {
        val src: JsonObject = externalSource(" docs ", "payload.text", "")
        assertEquals("""{"name":"docs","config":{"content_field":"payload.text"}}""", src.toString())
        assertEquals(
            """{"name":"c","config":{"content_field":"text","vector_field":"dense"}}""",
            externalSource("c", "text", "dense").toString(),
        )
    }
}

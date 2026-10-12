package atrium.features.notes

import atrium.core.api.ApiJson
import atrium.core.js.Lazy
import atrium.core.js.newDoc
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Responses from contract/fixtures/notes (crud, list, search, access) decode into the feature's models. */
class NotesModelsTest {
    @Test
    fun fullNoteFromGet() {
        val json =
            """{"id":"90000000-0000-0000-0000-000000000001","user_id":"00000000-0000-0000-0000-000000000002","title":"Read",
            "data":{},"meta":null,"is_pinned":false,"access_grants":[{"id":"a9000000-0000-0000-0000-000000000001",
            "resource_type":"note","resource_id":"90000000-0000-0000-0000-000000000001","principal_type":"user",
            "principal_id":"00000000-0000-0000-0000-000000000003","permission":"read","created_at":1700000000}],
            "created_at":1700004100000000000,"updated_at":1700004100000000000,"write_access":false}"""
        val note = ApiJson.decodeFromString(Note.serializer(), json)
        assertEquals("Read", note.title)
        assertEquals(false, note.writeAccess)
        assertEquals("00000000-0000-0000-0000-000000000002", note.ownerId)
        assertEquals(1700004100L, NotesLogic.seconds(note.updatedAt))
        assertEquals(AccessGrant("a9000000-0000-0000-0000-000000000001", "user", "00000000-0000-0000-0000-000000000003", "read"), note.accessGrants!![0])
        assertEquals("", NotesLogic.markdownOf(note.data))
    }

    @Test
    fun listRowsCarryTheOwner() {
        val json =
            """[{"id":"90000000-0000-0000-0000-000000000004","title":"No md","data":{"content":{"md":""}},"is_pinned":true,
            "updated_at":1700004300000000000,"created_at":1700004300000000000,"user":{"id":"00000000-0000-0000-0000-000000000002",
            "name":"User","role":"user","email":"user@example.com"}}]"""
        val rows = ApiJson.decodeFromString(ListSerializer(Note.serializer()), json)
        assertEquals(1, rows.size)
        assertTrue(rows[0].isPinned)
        assertEquals("User", rows[0].user?.name)
        assertEquals("00000000-0000-0000-0000-000000000002", rows[0].ownerId)
        assertNull(rows[0].writeAccess)
    }

    @Test
    fun searchResult() {
        val json =
            """{"items":[{"id":"90000000-0000-0000-0000-000000000001","user_id":"00000000-0000-0000-0000-000000000002",
            "title":"Shopping list","data":{"content":{"md":"Groceries: banana, apples"}},"meta":null,"is_pinned":false,
            "access_grants":[],"created_at":1,"updated_at":2,"user":{"id":"00000000-0000-0000-0000-000000000002","name":"User",
            "role":"user","email":"user@example.com"}}],"total":1}"""
        val result = ApiJson.decodeFromString(NoteSearchResult.serializer(), json)
        assertEquals(1, result.total)
        assertEquals("Groceries: banana, apples", NotesLogic.markdownOf(result.items[0].data))
        assertEquals(emptyList(), result.items[0].accessGrants)
    }

    @Test
    fun usersAndGroups() {
        val users =
            ApiJson.decodeFromString(
                NoteUserList.serializer(),
                """{"users":[{"status_emoji":null,"id":"u3","name":"Other","email":"other@example.com","role":"user","bio":null,
                "groups":[],"is_active":false}],"total":4}""",
            )
        assertEquals("Other", users.users[0].name)
        assertEquals(4, users.total)
        val group =
            ApiJson.decodeFromString(
                NoteGroup.serializer(),
                """{"id":"g1","user_id":"u1","name":"Team","description":"","data":null,"meta":null,"permissions":null,
                "created_at":1,"updated_at":1,"member_count":3}""",
            )
        assertEquals(3L, group.memberCount)
    }

    @Test
    fun updateBytesRoundTrip() {
        val json = JsonArray(listOf(1, 3, 233, 7, 0, 255).map { JsonPrimitive(it) })
        val bytes = CollabSession.toBytes(json)
        assertEquals(6, bytes.length.unsafeCast<Int>())
        assertEquals(json, CollabSession.bytesToJson(bytes))
        assertTrue(CollabSession.isEmptyUpdate(CollabSession.toBytes(JsonArray(listOf(JsonPrimitive(0), JsonPrimitive(0))))))
        assertTrue(CollabSession.isEmptyUpdate(CollabSession.toBytes(null)))
        assertFalse(CollabSession.isEmptyUpdate(bytes))
    }

    /** Two tabs that seed an empty shared document at the same time end up with one copy of the text, not two. */
    @OptIn(DelicateCoroutinesApi::class)
    @Test
    fun concurrentSeedsMergeIntoOneCopy() =
        GlobalScope.promise {
            val y = Lazy.yjs()
            val md = "Day one: harbour walk"

            fun seedUpdate(): dynamic {
                val d = y.newDoc()
                d.asDynamic().clientID = NotesLogic.seedClientId(md)
                d.getText(CollabSession.TEXT_NAME).insert(0, md)
                val update = y.encodeStateAsUpdate(d)
                d.destroy()
                return update
            }
            val a = y.newDoc()
            val b = y.newDoc()
            y.applyUpdate(a, seedUpdate())
            y.applyUpdate(b, seedUpdate())
            // Each tab then edits and both exchange everything.
            a.getText(CollabSession.TEXT_NAME).insert(0, "A: ")
            b.getText(CollabSession.TEXT_NAME).insert(md.length, " (B)")
            y.applyUpdate(a, y.encodeStateAsUpdate(b))
            y.applyUpdate(b, y.encodeStateAsUpdate(a))
            assertEquals("A: $md (B)", a.getText(CollabSession.TEXT_NAME).toString())
            assertEquals(a.getText(CollabSession.TEXT_NAME).toString(), b.getText(CollabSession.TEXT_NAME).toString())
            a.destroy()
            b.destroy()
        }
}

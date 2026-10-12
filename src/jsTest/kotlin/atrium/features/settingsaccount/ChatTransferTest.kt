package atrium.features.settingsaccount

import atrium.core.api.ApiJson
import atrium.core.api.bool
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Export/import files, shaped from contract/fixtures/chats-rest/export.json and import.json. */
class ChatTransferTest {
    // Two records of the recorded `GET /api/v1/chats/all` NDJSON response.
    private val alpha =
        """{"id": "c0000000-0000-0000-0000-000000000001", "user_id": "00000000-0000-0000-0000-000000000002", "title": "Alpha", "chat": {"id": "", "title": "Alpha", "models": ["mock"], "params": {}, "history": {"currentId": "m2", "messages": {"m1": {"id": "m1", "parentId": null, "childrenIds": ["m2"], "role": "user", "content": "hello there", "timestamp": 1700000000, "models": ["mock"]}, "m2": {"id": "m2", "parentId": "m1", "childrenIds": [], "role": "assistant", "content": "General Kenobi", "model": "mock", "done": true, "timestamp": 1700000003}}}, "messages": [], "tags": [], "files": [], "timestamp": 1700000000000}, "updated_at": 1700001000, "created_at": 1700001000, "share_id": null, "archived": false, "pinned": false, "meta": {}, "variables": {}, "folder_id": null, "tasks": null, "summary": null, "current_message_id": null, "context_usage": null}"""
    private val archived =
        """{"id": "c0000000-0000-0000-0000-000000000002", "user_id": "00000000-0000-0000-0000-000000000002", "title": "Archived", "chat": {"id": "", "title": "Archived", "models": ["mock"], "history": {"messages": {}, "currentId": null}, "messages": [], "tags": [], "files": [], "timestamp": 1700002000000}, "updated_at": 1700002000, "created_at": 1700002000, "share_id": null, "archived": true, "pinned": true, "meta": {"tags": ["work"]}, "variables": {}, "folder_id": "f1", "tasks": null, "summary": null, "current_message_id": null, "context_usage": null}"""

    @Test
    fun parsesTheServersNdjson() {
        val records = ChatTransfer.parseNdjson("$alpha\n\n$archived\n")
        assertEquals(listOf("Alpha", "Archived"), records.map { it["title"].str })
        assertTrue(ChatTransfer.parseNdjson("").isEmpty())
    }

    @Test
    fun exportFileIsAJsonArrayOfTheRecords() {
        val records = ChatTransfer.parseNdjson("$alpha\n$archived")
        val file = ChatTransfer.exportFile(records)
        val parsed = ApiJson.parseToJsonElement(file) as JsonArray
        assertEquals(2, parsed.size)
        assertEquals(records[0], parsed[0])
    }

    @Test
    fun exportFileName() {
        assertEquals("atrium-chats-2026-03-07.json", ChatTransfer.exportFileName(Date(2026, 2, 7, 10, 0)))
    }

    @Test
    fun importsAnExportFile() {
        val file = ChatTransfer.exportFile(ChatTransfer.parseNdjson("$alpha\n$archived"))
        val forms = ChatTransfer.importForms(file)
        assertEquals(2, forms.size)
        val a = forms[0]
        assertEquals("Alpha", a["chat"].obj!!["title"].str)
        assertEquals(JsonObject(emptyMap()), a["meta"])
        assertEquals(false, a["pinned"].bool)
        assertEquals(1700001000L, a["created_at"].long)
        assertNull(a["folder_id"], "a null folder is left out")
        assertNull(a["id"], "server-side ids are not sent back")
        val b = forms[1]
        assertEquals(true, b["archived"].bool)
        assertEquals(true, b["pinned"].bool)
        assertEquals("f1", b["folder_id"].str)
        assertEquals(listOf("work"), (b["meta"].obj!!["tags"] as JsonArray).map { it.str })
    }

    @Test
    fun importsNdjsonAndBareChats() {
        assertEquals(2, ChatTransfer.importForms("$alpha\n$archived\n").size)
        val bare = """[{"title": "Loose", "history": {"messages": {}, "currentId": null}}, {"title": "Old", "messages": []}]"""
        val forms = ChatTransfer.importForms(bare)
        assertEquals(listOf("Loose", "Old"), forms.map { it["chat"].obj!!["title"].str })
        assertEquals(JsonObject(emptyMap()), forms[0]["meta"])
        assertFalse("pinned" in forms[0])
        // a single exported record (not in an array)
        assertEquals(1, ChatTransfer.importForms(alpha).size)
    }

    @Test
    fun skipsEntriesThatArentChats() {
        val forms = ChatTransfer.importForms("""[{"chat": {"title": 5}}, {"meta": {}}, 3, $alpha]""")
        assertEquals(1, forms.size)
        assertEquals("Alpha", forms[0]["chat"].obj!!["title"].str)
    }

    @Test
    fun rejectsFilesWithoutChats() {
        assertFailsWith<ImportProblem> { ChatTransfer.importForms("   ") }
        assertFailsWith<ImportProblem> { ChatTransfer.importForms("not json at all") }
        assertFailsWith<ImportProblem> { ChatTransfer.importForms("""{"hello": "world"}""") }
        assertFailsWith<ImportProblem> { ChatTransfer.importForms("[]") }
    }

    @Test
    fun importFormsMatchTheRecordedImportRequest() {
        // contract/fixtures/chats-rest/import.json sends {"chat": {...}, "meta": {...}, "pinned": true, "folder_id": "...", "created_at": ..., "updated_at": ...}
        val record = ApiJson.parseToJsonElement(archived).jsonObject
        val form = ChatTransfer.toForm(record)!!
        assertEquals(setOf("chat", "meta", "pinned", "archived", "folder_id", "created_at", "updated_at"), form.keys)
    }
}

package atrium.features.notes

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotesLogicTest {
    @Test
    fun markdownOfReadsContentMd() {
        assertEquals("Hello **world**", NotesLogic.markdownOf(NotesLogic.contentData("Hello **world**")))
        assertEquals("", NotesLogic.markdownOf(JsonObject(emptyMap())))
        assertEquals("", NotesLogic.markdownOf(null))
        assertEquals("", NotesLogic.markdownOf(JsonObject(mapOf("content" to JsonObject(mapOf("md" to JsonArray(emptyList())))))))
    }

    @Test
    fun titlesFallBack() {
        assertEquals("Plan", NotesLogic.titleOf(" Plan "))
        assertEquals(NotesLogic.UNTITLED, NotesLogic.titleOf("   "))
        assertEquals(NotesLogic.UNTITLED, NotesLogic.titleOf(null))
    }

    @Test
    fun secondsAcceptsEveryUnit() {
        assertEquals(1700004000L, NotesLogic.seconds(1700004000000000000L))
        assertEquals(1700004000L, NotesLogic.seconds(1700004000000000L))
        assertEquals(1700004000L, NotesLogic.seconds(1700004000000L))
        assertEquals(1700004000L, NotesLogic.seconds(1700004000L))
    }

    @Test
    fun previewDropsMarkup() {
        val md = "# Shopping\n- banana\n- [x] apples\n1. pears\n\n> a **quote** with a [link](https://x.y) and `code`\n```\nignored fence\n```"
        assertEquals("Shopping banana apples pears a quote with a link and code ignored fence", NotesLogic.preview(md))
        assertEquals("", NotesLogic.preview(""))
        val long = NotesLogic.preview("word ".repeat(100), max = 20)
        assertEquals(20, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun groupsByDayKeepOrder() {
        val now = Date(2026, 9, 12, 15, 0).getTime()
        val nowSec = (now / 1000).toLong()
        val today = Note("a", updatedAt = nowSec * 1_000_000_000)
        val today2 = Note("b", updatedAt = (nowSec - 3600) * 1_000_000_000)
        val old = Note("c", updatedAt = (nowSec - 20 * 86_400) * 1_000_000_000)
        val groups = NotesLogic.groupByDay(listOf(today, today2, old), now)
        assertEquals(listOf("Today", "Previous 30 days"), groups.map { it.label })
        assertEquals(listOf("a", "b"), groups[0].notes.map { it.id })
    }

    @Test
    fun pinnedAreNotRepeated() {
        val list = listOf(Note("a"), Note("b"), Note("c"))
        assertEquals(listOf("a", "c"), NotesLogic.withoutPinned(list, listOf(Note("b"))).map { it.id })
    }

    @Test
    fun grantsToAccessAndBack() {
        val grants =
            listOf(
                AccessGrant(principalType = "user", principalId = "u3", permission = "read"),
                AccessGrant(principalType = "group", principalId = "g1", permission = "read"),
                AccessGrant(principalType = "group", principalId = "g1", permission = "write"),
                AccessGrant(principalType = "user", principalId = "*", permission = "read"),
                AccessGrant(principalType = "user", principalId = "u9", permission = "write"),
            )
        val access = NotesLogic.accessOf(grants)
        assertEquals(AccessLevel.Read, access.everyone)
        assertEquals(
            listOf(
                AccessEntry("user", "u3", AccessLevel.Read),
                AccessEntry("group", "g1", AccessLevel.Write),
                AccessEntry("user", "u9", AccessLevel.Write),
            ),
            access.entries,
        )
        val back = NotesLogic.grantsOf(access).map { "${it.principalType}:${it.principalId}:${it.permission}" }
        // "Can edit" always carries the read grant too (a write grant alone can't open a note).
        assertEquals(
            listOf("user:*:read", "user:u3:read", "group:g1:read", "group:g1:write", "user:u9:read", "user:u9:write"),
            back,
        )
    }

    @Test
    fun publicEditIsReadPlusWrite() {
        val grants = NotesLogic.grantsOf(AccessState(everyone = AccessLevel.Write))
        assertEquals(listOf("read", "write"), grants.map { it.permission })
        assertTrue(grants.all { it.principalType == "user" && it.principalId == "*" })
        assertEquals(emptyList(), NotesLogic.grantsOf(AccessState()))
    }

    @Test
    fun entriesAreAddedChangedRemoved() {
        var s = AccessState()
        s = NotesLogic.withEntry(s, AccessEntry("user", "u1", AccessLevel.Read))
        s = NotesLogic.withEntry(s, AccessEntry("group", "g1", AccessLevel.Read))
        s = NotesLogic.withEntry(s, AccessEntry("user", "u1", AccessLevel.Write))
        assertEquals(listOf(AccessEntry("user", "u1", AccessLevel.Write), AccessEntry("group", "g1", AccessLevel.Read)), s.entries)
        s = NotesLogic.withoutEntry(s, "user", "u1")
        assertEquals(listOf("g1"), s.entries.map { it.id })
    }

    @Test
    fun accessSummaries() {
        assertEquals("Private", NotesLogic.accessSummary(emptyList()))
        assertEquals(
            "Shared with 2",
            NotesLogic.accessSummary(
                listOf(
                    AccessGrant(principalType = "user", principalId = "a", permission = "read"),
                    AccessGrant(principalType = "user", principalId = "a", permission = "write"),
                    AccessGrant(principalType = "group", principalId = "g", permission = "read"),
                ),
            ),
        )
        assertEquals(
            "Everyone can edit",
            NotesLogic.accessSummary(listOf(AccessGrant(principalType = "user", principalId = "*", permission = "write"))),
        )
    }

    @Test
    fun seedClientIdIsStablePositiveAndTextBound() {
        val a = NotesLogic.seedClientId("Day one: harbour walk")
        assertEquals(a, NotesLogic.seedClientId("Day one: harbour walk"))
        assertNotEquals(a, NotesLogic.seedClientId("Day one: harbour walk!"))
        for (text in listOf("", "x", "é漢字🙂", "a".repeat(5000))) {
            val id = NotesLogic.seedClientId(text)
            assertTrue(id in 1..0x3fffffff, "id $id for ${text.take(10)}")
        }
    }

    @Test
    fun diffFindsTheSmallestChange() {
        assertNull(NotesLogic.diff("same", "same"))
        assertEquals(NotesLogic.TextChange(6, 0, "big "), NotesLogic.diff("Hello world", "Hello big world"))
        assertEquals(NotesLogic.TextChange(6, 4, ""), NotesLogic.diff("Hello big world", "Hello world"))
        assertEquals(NotesLogic.TextChange(0, 3, "xyz"), NotesLogic.diff("abc", "xyz"))
        assertEquals(NotesLogic.TextChange(2, 0, "a"), NotesLogic.diff("aa", "aaa"))
        assertEquals(NotesLogic.TextChange(0, 0, "new"), NotesLogic.diff("", "new"))
    }

    @Test
    fun externalEditsOnlyByAQuietLeaderThatCanWrite() {
        assertTrue(NotesLogic.shouldApplyExternal("new", "old", 5000.0, leader = true, canWrite = true))
        assertFalse(NotesLogic.shouldApplyExternal("same", "same", 5000.0, leader = true, canWrite = true))
        assertFalse(NotesLogic.shouldApplyExternal("new", "old", 500.0, leader = true, canWrite = true))
        assertFalse(NotesLogic.shouldApplyExternal("new", "old", 5000.0, leader = false, canWrite = true))
        assertFalse(NotesLogic.shouldApplyExternal("new", "old", 5000.0, leader = true, canWrite = false))
    }

    @Test
    fun leaderIsTheSmallestSession() {
        assertTrue(NotesLogic.isLeader("a1", listOf("b2", "a1", "c3")))
        assertFalse(NotesLogic.isLeader("b2", listOf("b2", "a1")))
        assertTrue(NotesLogic.isLeader("x", emptyList()))
        assertFalse(NotesLogic.isLeader(null, listOf("a")))
    }

    @Test
    fun colorsAreStablePerUser() {
        assertEquals(NotesLogic.colorFor("u1"), NotesLogic.colorFor("u1"))
        assertTrue(NotesLogic.colorFor("someone") in NotesLogic.cursorColors)
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("Plan a b.md", NotesLogic.fileName("Plan: a/b"))
        assertEquals("${NotesLogic.UNTITLED}.md", NotesLogic.fileName(""))
        assertEquals("note.md", NotesLogic.fileName("///"))
    }

    @Test
    fun noteFileRecordIsANoteReference() {
        val record = noteFileRecord(Note("n1", title = ""))
        assertEquals(JsonPrimitive("note"), record["type"])
        assertEquals(JsonPrimitive("n1"), record["id"])
        assertEquals(JsonPrimitive(NotesLogic.UNTITLED), record["name"])
    }
}

package atrium.features.notes

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.FieldError
import atrium.core.server.MyAccess
import atrium.core.server.NoteAssistAction
import atrium.core.server.NoteSummary
import atrium.core.server.UserRef
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotesLogicTest {
    @Test
    fun titlesAndQueries() {
        assertEquals("Untitled", NotesLogic.titleOf(""))
        assertEquals("Untitled", NotesLogic.titleOf("   "))
        assertEquals("Plan", NotesLogic.titleOf("  Plan "))
        assertFalse(NotesLogic.searchable("b"))
        assertFalse(NotesLogic.searchable(" b "))
        assertTrue(NotesLogic.searchable("bu"))
        assertTrue(NotesLogic.canWrite(MyAccess.Write) && NotesLogic.canWrite(MyAccess.Owner))
        assertFalse(NotesLogic.canWrite(MyAccess.Read))
        assertTrue(NotesLogic.isOwner(MyAccess.Owner))
        assertFalse(NotesLogic.isOwner(MyAccess.Write))
    }

    @Test
    fun accessRoundTrip() {
        val access =
            AccessControl(
                EveryoneAccess.Read,
                listOf(
                    AccessGrant("user", "u1", AccessLevel.Write),
                    AccessGrant("group", "g1", AccessLevel.Read),
                ),
            )
        val state = NotesLogic.shareOf(access)
        assertEquals(EveryoneAccess.Read, state.everyone)
        assertEquals(listOf("user:u1:write", "group:g1:read"), state.entries.map { "${it.type}:${it.id}:${it.level}" })
        assertEquals("Unknown person", state.entries[0].name, "no principal to show")
        assertEquals(access, NotesLogic.accessOf(state))
        assertEquals(ShareState(), NotesLogic.shareOf(null))
    }

    @Test
    fun shareEditing() {
        val bea = ShareEntry("user", "u1", "Bea", "bea@x", AccessLevel.Read)
        var state = NotesLogic.withEntry(ShareState(), bea)
        state = NotesLogic.withEntry(state, ShareEntry("group", "u1", "Same id, other kind", "", AccessLevel.Read))
        assertEquals(2, state.entries.size)
        state = NotesLogic.withEntry(state, bea.copy(level = AccessLevel.Write))
        assertEquals(AccessLevel.Write, state.entries.first().level, "same principal: level changed in place")
        state = NotesLogic.withoutEntry(state, "user", "u1")
        assertEquals(listOf("group"), state.entries.map { it.type })
    }

    @Test
    fun accessSummaries() {
        assertEquals("Private", NotesLogic.accessSummary(EveryoneAccess.None, 0, false))
        assertEquals("Shared with 1", NotesLogic.accessSummary(EveryoneAccess.None, 1, true))
        assertEquals("Shared with 3", NotesLogic.accessSummary(EveryoneAccess.None, 3, true))
        assertEquals("Shared", NotesLogic.accessSummary(EveryoneAccess.None, null, true), "readers don't see the grants")
        assertEquals("Everyone can read", NotesLogic.accessSummary(EveryoneAccess.Read, 2, true))
        assertEquals("Everyone can edit", NotesLogic.accessSummary(EveryoneAccess.Write, 0, true))
        assertEquals("Group · 1 member", NotesLogic.groupSub(1))
        assertEquals("Group · 4 members", NotesLogic.groupSub(4))
    }

    @Test
    fun refusedGrantsByIndex() {
        val problem =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "Some fields are not valid.",
                errors =
                    listOf(
                        FieldError("access.everyone", "not_allowed", "x"),
                        FieldError("access.grants[2]", "not_allowed", "x"),
                        FieldError("access.grants[0]", "not_found", "x"),
                        FieldError("title", "length", "too long"),
                    ),
            )
        val errors = NotesLogic.shareErrors(problem)
        assertEquals(setOf(-1, 2, 0), errors.keys)
        assertEquals("Your account can't share notes with everyone.", errors[-1])
        assertEquals("Your account can't share with them.", errors[2])
        assertEquals("This person or group no longer exists.", errors[0])
    }

    @Test
    fun saveStates() {
        fun st(
            gone: Boolean = false,
            canWrite: Boolean = true,
            joined: Boolean = true,
            http: Boolean = false,
            down: Boolean = false,
            unsaved: Boolean = false,
            failed: Boolean = false,
            offline: Boolean = false,
        ) = NotesLogic.saveState(gone, canWrite, joined, http, down, unsaved, failed, offline)
        assertEquals(SaveState.Saved, st())
        assertEquals(SaveState.Saving, st(unsaved = true))
        assertEquals(SaveState.Connecting, st(joined = false))
        assertEquals(SaveState.Offline, st(joined = false, unsaved = true), "edits made before the handshake are kept")
        assertEquals(SaveState.Offline, st(joined = false, down = true))
        assertEquals(SaveState.Saved, st(joined = false, down = true, http = true), "synced over HTTP")
        assertEquals(SaveState.Saving, st(joined = false, down = true, http = true, unsaved = true))
        assertEquals(SaveState.Offline, st(offline = true), "the browser knows it is offline")
        assertEquals(SaveState.ReadOnly, st(canWrite = false))
        assertEquals(SaveState.Connecting, st(canWrite = false, joined = false))
        assertEquals(SaveState.Failed, st(failed = true, unsaved = true))
        assertEquals(SaveState.Gone, st(gone = true, unsaved = true, offline = true))
        assertEquals("Live (read-only)", SaveState.ReadOnly.label)
    }

    @Test
    fun presence() {
        val own = 7.0
        val states =
            listOf(
                NotePeer(own, "me", "Me", "#fff"),
                NotePeer(3_000_000_000.0, "u2", "zoe", "#000"),
                NotePeer(4.0, "u2", "zoe", "#000"),
                NotePeer(5.0, "u3", "Ada", "#111"),
            )
        val peers = NotesLogic.peersOf(states, own)
        assertEquals(listOf("Ada", "zoe"), peers.map { it.name }, "own client left out, one per user, by name")
        assertEquals(listOf("zoe"), NotesLogic.leftNames(peers, peers.filter { it.userId == "u3" }))
        assertEquals(emptyList(), NotesLogic.leftNames(peers, peers))
        assertEquals(NotesLogic.colorFor("u2"), NotesLogic.colorFor("u2"))
        assertTrue(NotesLogic.colorFor("someone") in NotesLogic.cursorColors)
    }

    @Test
    fun base64() {
        val empty = byteArrayOf(0, 0)
        assertEquals("AAA=", NotesLogic.toBase64(empty))
        assertTrue(NotesLogic.isEmptyUpdate(NotesLogic.fromBase64("AAA=")))
        assertFalse(NotesLogic.isEmptyUpdate(byteArrayOf(0)))
        assertFalse(NotesLogic.isEmptyUpdate(NotesLogic.fromBase64(NotesRecorded.yjsState)))
        val bytes = byteArrayOf(-5, -1, 62, 63, 0, 127)
        assertEquals("+/8+PwB/", NotesLogic.toBase64(bytes))
        assertEquals("-_8-PwB_", NotesLogic.toBase64Url(bytes), "url-safe for the stateVector query")
        assertEquals("AQ", NotesLogic.toBase64Url(byteArrayOf(1)), "no padding")
        assertContentEquals(bytes, NotesLogic.fromBase64(NotesLogic.toBase64(bytes)))
        assertEquals("note:abc", NotesLogic.topic("abc"))
        assertEquals("c-12", NotesLogic.ref(12))
    }

    @Test
    fun assistRules() {
        assertEquals("Say what the model should do.", NotesLogic.assistProblem(AssistChoice.Custom, " ", ""))
        assertEquals("Name the language to translate into.", NotesLogic.assistProblem(AssistChoice.Translate, "", ""))
        assertNull(NotesLogic.assistProblem(AssistChoice.Translate, "", "de"))
        assertNull(NotesLogic.assistProblem(AssistChoice.Shorten, "", "de"))

        val shorten = NotesLogic.assistRequest(AssistChoice.Shorten, "", "  ", "German", null)
        assertEquals(NoteAssistAction.Shorten, shorten.action)
        assertNull(shorten.language, "language only with translate (else 422)")
        assertNull(shorten.instruction)
        assertNull(shorten.selection, "no selection: the whole note")
        assertNull(shorten.modelId, "the server chooses")
        val translate = NotesLogic.assistRequest(AssistChoice.Translate, "Hallo", "", " German ", "mock")
        assertEquals("German", translate.language)
        assertEquals("Hallo", translate.selection)
        assertEquals("mock", translate.modelId)
        assertEquals("make a list", NotesLogic.assistRequest(AssistChoice.Custom, "", " make a list ", "", null).instruction)
        assertEquals(20000, NotesLogic.assistRequest(AssistChoice.Improve, "x".repeat(25000), "", "", null).selection?.length)
    }

    @Test
    fun insertions() {
        assertEquals("S", NotesLogic.insertion("S", "", continuing = false))
        assertEquals("\n\nS", NotesLogic.insertion("S", "text", continuing = false))
        assertEquals("\nS", NotesLogic.insertion("S", "text\n", continuing = false))
        assertEquals("S", NotesLogic.insertion("S", "text\n\n", continuing = false))
        assertEquals("S", NotesLogic.insertion("S", "text", continuing = true), "continue writes on directly")
    }

    @Test
    fun files() {
        assertEquals("![dot.png](/api/v1/files/f1/content)", NotesLogic.fileMarkdown("dot.png", "f1", "image/png"))
        assertEquals("[report v2.pdf](/api/v1/files/f2/content)", NotesLogic.fileMarkdown("report [v2].pdf", "f2", "application/pdf"))
        assertEquals("Weekly sync.md", NotesLogic.fileName("Weekly sync"))
        assertEquals("Untitled.md", NotesLogic.fileName(""))
        assertEquals("a_b_c.md", NotesLogic.fileName("a/b:c"))
    }

    @Test
    fun daysAndPages() {
        val now = Date("2026-10-14T12:00:00Z").getTime()

        fun row(
            id: String,
            updated: String,
        ) = NoteSummary(
            id = id,
            title = id,
            preview = "",
            owner = UserRef("u", "U", null),
            myAccess = MyAccess.Owner,
            everyoneAccess = EveryoneAccess.None,
            shared = false,
            pinned = false,
            version = 1,
            createdAt = updated,
            updatedAt = updated,
            lastEditedBy = null,
            lastEditedAt = null,
        )
        val rows = listOf(row("a", "2026-10-14T11:00:00Z"), row("b", "2026-10-14T09:00:00Z"), row("c", "2026-09-01T09:00:00Z"))
        val groups = NotesLogic.groupByDay(rows, now)
        assertEquals(2, groups.size)
        assertEquals(listOf("a", "b"), groups[0].notes.map { it.id })
        assertEquals(listOf("c"), groups[1].notes.map { it.id })
        assertEquals(listOf("a", "b", "c"), NotesLogic.appendPage(rows.take(2), listOf(rows[1], rows[2])).map { it.id }, "no duplicates")
    }
}

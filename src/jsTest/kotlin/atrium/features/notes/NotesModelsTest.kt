package atrium.features.notes

import atrium.core.realtime.NoteChangedData
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import atrium.core.server.Note
import atrium.core.server.NoteAssistCompleted
import atrium.core.server.NoteAssistDelta
import atrium.core.server.NoteAssistStarted
import atrium.core.server.NotePage
import atrium.core.server.NoteYjsApplyResult
import atrium.core.server.ServerJson
import atrium.core.server.SseParser
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real answers of atrium-server ([NotesRecorded]) decode into the generated models the feature uses. */
class NotesModelsTest {
    @Test
    fun noteWithGrants() {
        val note = ServerJson.decodeFromString(Note.serializer(), NotesRecorded.note)
        assertEquals("Weekly sync", note.title)
        assertEquals("# Hello\n\n**World**", note.content)
        assertEquals("Hello World", note.preview)
        assertEquals(MyAccess.Owner, note.myAccess)
        assertEquals(EveryoneAccess.Read, note.everyoneAccess)
        assertTrue(note.shared)
        assertEquals(2, note.version)
        assertNull(note.lastEditedBy)
        val share = NotesLogic.shareOf(note.access)
        assertEquals(EveryoneAccess.Read, share.everyone)
        assertEquals(listOf("Bea Fixture", "Crew"), share.entries.map { it.name }, "names from the grants' principals")
        assertEquals(listOf(AccessLevel.Write, AccessLevel.Read), share.entries.map { it.level })
        assertEquals("Group · 2 members", share.entries[1].sub)
        assertEquals("Everyone can read", NotesLogic.accessSummary(note.everyoneAccess, note.access?.grants?.size, note.shared))
        assertEquals(NotesRecorded.stateVector, note.yjsStateVector)
    }

    @Test
    fun pageOfSummaries() {
        val page = ServerJson.decodeFromString(NotePage.serializer(), NotesRecorded.page)
        assertEquals(2, page.items.size)
        assertNull(page.nextCursor)
        assertEquals("Hello World", page.items[0].preview)
        assertEquals("Admin", page.items[1].lastEditedBy?.name)
    }

    @Test
    fun httpYjsAnswerAndProblem() {
        val applied = ServerJson.decodeFromString(NoteYjsApplyResult.serializer(), NotesRecorded.applied)
        assertEquals(false, applied.changed, "the same bytes again change nothing")
        assertEquals(NotesRecorded.stateVector, applied.stateVector)
        val raw = ServerJson.parseToJsonElement(NotesRecorded.badGrant) as JsonObject
        val problem =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "x",
                errors =
                    ServerJson.decodeFromJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(
                            atrium.core.server.FieldError
                                .serializer(),
                        ),
                        raw["errors"]!!,
                    ),
            )
        assertEquals(mapOf(0 to "This person or group no longer exists."), NotesLogic.shareErrors(problem))
    }

    @Test
    fun assistStream() {
        val events = SseParser().feed(NotesRecorded.assist)
        assertEquals("assist.started", events.first().event)
        assertEquals("mock", ServerJson.decodeFromString(NoteAssistStarted.serializer(), events.first().data).modelId)
        val deltas = events.filter { it.event == "assist.delta" }.map { ServerJson.decodeFromString(NoteAssistDelta.serializer(), it.data).text }
        assertEquals(listOf("Stay", " token", " stay"), deltas)
        val done = ServerJson.decodeFromString(NoteAssistCompleted.serializer(), events.last { it.event == "assist.completed" }.data)
        assertTrue(done.text.startsWith(deltas.joinToString("")), "completed text is the concatenated deltas")
        assertEquals(200, done.usage.outputTokens)
    }

    @Test
    fun noteChangedEvent() {
        val data =
            ServerJson.decodeFromString(
                NoteChangedData.serializer(),
                """{"noteId":"n","title":"Weekly sync","version":4,"updatedAt":"2026-10-13T14:05:09.120Z","lastEditedBy":{"id":"u","name":"Ada Lovelace","avatarUrl":null},"lastEditedAt":"2026-10-13T14:05:09.120Z","changes":["title"]}""",
            )
        assertEquals(listOf("title"), data.changes)
        assertEquals("Ada Lovelace", data.lastEditedBy?.name)
        assertEquals("note.changed", RealtimeEvents.NoteChanged.name)
    }
}

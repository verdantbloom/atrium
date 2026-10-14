package atrium.features.notes

import atrium.core.js.BrowserWebSocket
import atrium.core.js.Lazy
import atrium.core.js.YjsModule
import atrium.core.js.newDoc
import atrium.core.realtime.NoteChangedData
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeStatus
import atrium.core.server.Me
import atrium.core.server.RecordedResponses
import atrium.core.server.ServerJson
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.promise
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The live session against a scripted server (features/notes.md, realtime protocol): the handshake, batched updates
 * acknowledged by `yjs.saved`, relayed updates, errors, offline edits delivered by the next handshake, and the end of
 * the session. The realtime client runs for real on a fake socket; Yjs and y-protocols are the bundled ones.
 */
@OptIn(DelicateCoroutinesApi::class)
class CollabSessionTest {
    private val sent = mutableListOf<JsonObject>()
    private var socket: dynamic = null
    private val realOpen = Realtime.openSocket
    private var seq = 0

    private fun fakeSocket(): BrowserWebSocket {
        val s: dynamic = js("({ readyState: 1, protocol: 'atrium.v1' })")
        s.send = { data: String -> sent += ServerJson.parseToJsonElement(data).jsonObject }
        s.close = { _: dynamic, _: dynamic -> }
        socket = s
        return s.unsafeCast<BrowserWebSocket>()
    }

    private fun ready() =
        Realtime.onFrame(
            """{"type":"ready","connectionId":"c_${++seq}","userId":"u1","serverTime":"2026-10-14T08:00:00Z","heartbeatSeconds":25,"subscriptions":["user:u1","instance"]}""",
        )

    private fun connect() {
        Realtime.openSocket = ::fakeSocket
        Realtime.connect()
        ready()
    }

    @AfterTest
    fun reset() {
        Realtime.disconnect()
        Realtime.openSocket = realOpen
        NotesOutbox.clear()
    }

    private fun event(
        name: String,
        data: String,
    ) = Realtime.onFrame("""{"type":"event","topic":"note:n1","event":"$name","data":$data,"ts":"2026-10-14T08:00:00Z","seq":${++seq}}""")

    private fun sync(
        kind: String,
        bytes: dynamic,
    ) = event("yjs.sync", """{"noteId":"n1","kind":"$kind","payload":"${NotesLogic.toBase64(bytesOf(bytes))}"}""")

    /** Sent `yjs.sync` frames of [kind], oldest first. */
    private fun sentSync(kind: String) = sent.filter { it.str("type") == "publish" && it.str("event") == "yjs.sync" && (it["data"] as JsonObject).str("kind") == kind }

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.content

    private fun JsonObject.payload(): dynamic = uint8Of(NotesLogic.fromBase64((this["data"] as JsonObject).str("payload")!!))

    private fun JsonObject.ref(): String? = (this["data"] as JsonObject).str("ref")

    private fun session(
        y: YjsModule,
        awareness: dynamic,
        canWrite: Boolean,
        changes: MutableList<NoteChangedData> = mutableListOf(),
        onCheck: () -> Unit = {},
    ): CollabSession {
        val me = ServerJson.decodeFromString(Me.serializer(), RecordedResponses.me)
        return CollabSession("n1", canWrite, me, y, awareness, { changes += it }, onCheck)
    }

    @Test
    fun handshakeEditsErrorsOfflineAndEnd() =
        GlobalScope.promise {
            val y = Lazy.yjs()
            val aw = Lazy.codeMirror().awareness
            connect()
            val changes = mutableListOf<NoteChangedData>()
            var checks = 0
            val s = session(y, aw, canWrite = true, changes) { checks++ }
            s.start()
            assertTrue(sent.any { it.str("type") == "subscribe" && it.str("topic") == "note:n1" })
            assertEquals(SaveState.Connecting, s.state.value.save)

            // Handshake: the server's step 1, our empty answer is not sent, our step 1, the server's step 2.
            val server = y.newDoc()
            server.getText("content").insert(0, "Hello")
            sync("step1", y.encodeStateVector(server))
            assertTrue(sentSync("step2").isEmpty(), "nothing to give: no step 2")
            val ours = sentSync("step1").single().payload()
            sync("step2", y.encodeStateAsUpdate(server, ours))
            assertEquals("Hello", s.text.toString())
            assertEquals(SaveState.Saved, s.state.value.save)
            assertTrue(s.state.value.joined)
            assertTrue(sent.any { it.str("event") == "yjs.awareness" }, "our presence is announced after joining")

            // A local edit goes out batched, with a ref, until yjs.saved.
            s.replaceRange(5, 5, " world")
            assertEquals(SaveState.Saving, s.state.value.save)
            delay(CollabSession.BATCH_MS + 60L)
            val update = sentSync("update").single()
            assertEquals("c-1", update.ref())
            y.applyUpdate(server, update.payload())
            assertEquals("Hello world", server.getText("content").toString())
            event("yjs.saved", """{"noteId":"n1","ref":"c-1","seq":2}""")
            assertEquals(SaveState.Saved, s.state.value.save)

            // A relayed update is applied and never sent back.
            val before = y.encodeStateVector(server)
            server.getText("content").insert(11, "!")
            val count = sent.size
            sync("update", y.encodeStateAsUpdate(server, before))
            assertEquals("Hello world!", s.text.toString())
            assertEquals(count, sent.size)

            // Errors and events.
            event("yjs.error", """{"noteId":"n1","code":"read_only","message":"You can only read this note.","ref":"c-9"}""")
            assertEquals(1, checks, "read_only: the page refetches the note")
            s.setCanWrite(false)
            assertEquals(SaveState.ReadOnly, s.state.value.save)
            s.setCanWrite(true)
            event("yjs.error", """{"noteId":"n1","code":"document_too_large","message":"x","ref":null}""")
            assertEquals(SaveState.Failed, s.state.value.save)
            event("yjs.saved", """{"noteId":"n1","ref":"none","seq":3}""")
            assertEquals(SaveState.Saved, s.state.value.save, "a later save clears the failure")
            event("note.changed", """{"noteId":"n1","title":"T","version":3,"changes":["title"]}""")
            assertEquals(listOf("T"), changes.map { it.title })

            // The socket drops: edits stay here, and the next handshake delivers them as step 2.
            socket.onclose(js("({ code: 1006 })"))
            assertFalse(s.state.value.joined)
            s.replaceRange(0, 0, "Hi. ")
            delay(CollabSession.BATCH_MS + 60L)
            assertEquals(1, sentSync("update").size, "nothing sent while disconnected")
            assertEquals(SaveState.Offline, s.state.value.save)
            delay(1500) // the reconnect backoff (1 s ± 30 %)
            ready()
            assertEquals(RealtimeStatus.Connected, Realtime.value.status)
            sync("step1", y.encodeStateVector(server))
            val offline = sentSync("step2").single()
            assertNotNull(offline.ref())
            y.applyUpdate(server, offline.payload())
            assertEquals("Hi. Hello world!", server.getText("content").toString())
            sync("step2", y.encodeStateAsUpdate(server, sentSync("step1").last().payload()))
            assertEquals(SaveState.Saving, s.state.value.save)
            event("yjs.saved", """{"noteId":"n1","ref":"${offline.ref()}","seq":4}""")
            assertEquals(SaveState.Saved, s.state.value.save)

            // The note is deleted: gone, and nothing is kept for later.
            event("note.deleted", """{"noteId":"n1"}""")
            assertEquals(GoneReason.Deleted, s.state.value.gone)
            assertEquals(SaveState.Gone, s.state.value.save)
            s.stop()
            assertEquals(0, NotesOutbox.size)
        }

    @Test
    fun readersSendNoChanges() =
        GlobalScope.promise {
            val y = Lazy.yjs()
            val aw = Lazy.codeMirror().awareness
            connect()
            val s = session(y, aw, canWrite = false)
            s.start()
            val server = y.newDoc()
            server.getText("content").insert(0, "Read me")
            sync("step1", y.encodeStateVector(server))
            sync("step2", y.encodeStateAsUpdate(server, sentSync("step1").single().payload()))
            assertEquals("Read me", s.text.toString())
            assertEquals(SaveState.ReadOnly, s.state.value.save)
            assertTrue(sentSync("step2").isEmpty() && sentSync("update").isEmpty())
            event("note.access_revoked", """{"noteId":"n1","reason":"access_removed"}""")
            assertEquals(GoneReason.Revoked, s.state.value.gone)
            s.stop()
        }

    @Test
    fun selectionAnchorsFollowEdits() =
        GlobalScope.promise {
            val y = Lazy.yjs()
            val aw = Lazy.codeMirror().awareness
            connect()
            val s = session(y, aw, canWrite = true)
            s.start()
            s.replaceRange(0, 0, "abc def")
            s.rememberSelection(4, 7)
            val (from, to) = s.lastSelection!!
            s.replaceRange(0, 0, ">> ")
            assertEquals(7, s.indexOf(from))
            assertEquals(10, s.indexOf(to))
            s.rememberSelection(3, 3)
            assertNull(s.lastSelection, "an empty selection is none")
            s.discard()
            s.stop()
        }

    @Test
    fun anEndedTopicIsNotUnsubscribedAgain() {
        connect()
        val off = Realtime.subscribe("note:n2") {}
        Realtime.onFrame("""{"type":"unsubscribed","topic":"note:n2","reason":"deleted"}""")
        sent.clear()
        off()
        assertTrue(sent.none { it.str("type") == "unsubscribe" }, "the server already ended it")
        val again = Realtime.subscribe("note:n2") {}
        again()
        assertEquals(listOf("subscribe", "unsubscribe"), sent.map { it.str("type") }, "a new subscription is ended normally")
    }
}

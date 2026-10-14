package atrium.core.realtime

import atrium.core.server.ServerJson
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Frame handling of the realtime client, fed with frames recorded from atrium-server (realtime.md §3). */
class RealtimeTest {
    @AfterTest
    fun reset() = Realtime.disconnect()

    @Test
    fun readyEventsAndRefusals() {
        val updates = mutableListOf<ChatUpdatedData>()
        val untyped = mutableListOf<String>()
        val ended = mutableListOf<TopicEnded>()
        val offs =
            listOf(
                Realtime.on(RealtimeEvents.ChatUpdated) { data, frame ->
                    updates += data
                    assertTrue(frame.topic.startsWith("user:"))
                },
                Realtime.on("chat.updated") { untyped += it.event },
                Realtime.onTopicEnded { ended += it },
            )
        for (f in recordedFrames) Realtime.onFrame(f)
        val state = Realtime.value
        assertEquals(RealtimeStatus.Connected, state.status)
        assertTrue(state.connectionId!!.startsWith("c_"))
        assertTrue(state.topics.any { it.startsWith("user:") } && "instance" in state.topics && "admin" in state.topics)
        assertTrue(state.topics.any { it.startsWith("chat:") }, "subscribed adds the topic")
        assertEquals(
            "Renamed over HTTP",
            updates
                .single()
                .changes["title"]
                ?.jsonPrimitive
                ?.content,
        )
        assertEquals(listOf("chat.updated"), untyped)
        assertEquals(listOf("not_found"), ended.map { it.reason }, "publish_not_allowed is not a topic ending")
        offs.forEach { it() }
    }

    @Test
    fun topicHandlersAndUnsubscribedFrames() {
        val got = mutableListOf<RealtimeEvent>()
        val ended = mutableListOf<TopicEnded>()
        val off = Realtime.subscribe("note:n1") { got += it }
        val offEnded = Realtime.onTopicEnded { ended += it }
        Realtime.onFrame("""{"type":"event","topic":"note:n1","event":"note.changed","data":{"noteId":"n1","title":"T","changes":["title"]},"ts":"2026-10-13T14:05:10.004Z","seq":3}""")
        Realtime.onFrame("""{"type":"event","topic":"note:other","event":"note.changed","data":{"noteId":"x"},"seq":4}""")
        Realtime.onFrame("""{"type":"unsubscribed","topic":"note:n1","reason":"access_revoked"}""")
        assertEquals(1, got.size)
        assertEquals("T", got.single().decode(RealtimeEvents.NoteChanged).title)
        assertEquals(3, got.single().seq)
        assertEquals(TopicEnded("note:n1", "access_revoked"), ended.single())
        off()
        offEnded()
    }

    @Test
    fun runEventsOnChatTopics() {
        val seqs = mutableListOf<Int>()
        val off = Realtime.runEvents("c1") { seqs += it.seq }
        Realtime.onFrame("""{"type":"event","topic":"chat:c1","event":"message.delta","data":{"type":"message.delta","runId":"r","seq":9,"messageId":"m","partIndex":0,"text":"Hi"},"seq":1}""")
        Realtime.onFrame("""{"type":"event","topic":"chat:c1","event":"chat.messages_changed","data":{"chatId":"c1","messageIds":[]},"seq":2}""")
        assertEquals(listOf(9), seqs, "only run events are passed on, with the run's seq")
        off()
    }

    @Test
    fun lenientPayloads() {
        val d = ServerJson.decodeFromString(SessionRevokedData.serializer(), """{"userId":"u","sessionIds":["s"],"reason":"sign_out","extra":1}""")
        assertEquals(listOf("s"), d.sessionIds)
        assertEquals(BannersChangedData(), ServerJson.decodeFromString(BannersChangedData.serializer(), "{}"))
        assertEquals(
            RealtimeEvents.all.size,
            RealtimeEvents.all
                .map { it.name }
                .toSet()
                .size,
            "event names are unique",
        )
    }

    @Test
    fun backoffDoublesToThirtySecondsWithJitter() {
        assertEquals(700.0, Realtime.backoffMs(1, 0.0), 0.001)
        assertEquals(1300.0, Realtime.backoffMs(1, 1.0), 0.001)
        assertEquals(2000.0, Realtime.backoffMs(2, 0.5), 0.001)
        assertEquals(30_000.0, Realtime.backoffMs(6, 0.5), 0.001)
        assertEquals(30_000.0, Realtime.backoffMs(12, 0.5), 0.001)
    }
}

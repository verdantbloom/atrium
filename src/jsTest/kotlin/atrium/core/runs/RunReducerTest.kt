package atrium.core.runs

import atrium.core.server.FinishReason
import atrium.core.server.MessageCompletedEvent
import atrium.core.server.MessageDeltaEvent
import atrium.core.server.MessageStatus
import atrium.core.server.ReasoningPart
import atrium.core.server.RunCreatedEvent
import atrium.core.server.RunEvent
import atrium.core.server.RunInputRequest
import atrium.core.server.RunStatus
import atrium.core.server.RunWithSnapshot
import atrium.core.server.ServerJson
import atrium.core.server.SseParser
import atrium.core.server.TextPart
import atrium.core.server.ToolCallPart
import atrium.core.server.ToolCallStatus
import kotlinx.coroutines.promise
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The run reducer against streams recorded from atrium-server with the mock LLM (streaming.md §3.3). */
class RunReducerTest {
    private fun events(sse: String): List<RunEvent> = SseParser().feed(sse + "\n\n").map { ServerJson.decodeFromString(RunEvent.serializer(), it.data) }

    private fun play(sse: String): RunView {
        val all = events(sse)
        return RunReducer.applyAll(RunReducer.empty(all.first().runId), all)
    }

    /** The reply as written by the deltas, before message.completed replaced it. */
    private fun streamedOnly(sse: String): RunView {
        val all = events(sse).filter { it !is MessageCompletedEvent }
        return RunReducer.applyAll(RunReducer.empty(all.first().runId), all)
    }

    @Test
    fun recordedStreamsDecode() {
        for (sse in listOf(RecordedStreams.basic, RecordedStreams.reasoning, RecordedStreams.tools, RecordedStreams.compare, RecordedStreams.cancelled)) {
            val all = events(sse)
            assertTrue(all.isNotEmpty())
            assertEquals((1..all.size).toList(), all.map { it.seq }, "seq starts at 1 and grows by one")
            assertTrue(all.none { it is atrium.core.server.RunEventUnknown }, "every event type is known")
        }
    }

    @Test
    fun basicReply() {
        val v = play(RecordedStreams.basic)
        assertEquals(RunStatus.Completed, v.status)
        assertTrue(v.finished)
        val reply = v.messages.single()
        assertEquals(MessageStatus.Completed, reply.status)
        assertEquals(FinishReason.Stop, reply.finishReason)
        assertTrue(reply.content.isNotEmpty())
        assertEquals("Hello there", v.userMessage?.content)
        assertEquals(v.userMessage?.id, reply.parentId)
        assertNotNull(v.title)
        assertEquals(events(RecordedStreams.basic).last().seq, v.lastSeq)
    }

    @Test
    fun deltasBuildTheSameTextAsTheStoredReply() {
        val streamed = streamedOnly(RecordedStreams.basic).messages.single()
        val final = play(RecordedStreams.basic).messages.single()
        assertEquals(final.content, streamed.content)
        assertEquals(final.content, RunReducer.textOf(streamed.parts))
        assertEquals(1, streamed.parts.size)
        assertIs<TextPart>(streamed.parts[0])
        assertEquals(MessageStatus.Streaming, streamed.status)
    }

    @Test
    fun progressShowsWhileNothingElseDoesAndDisappearsAtTheFirstToken() {
        val s =
            SseParser().feed(
                """
                event: run.started
                data: {"type":"run.started","runId":"0192r","seq":1,"chatId":"0192c","messageIds":["0192m"],"models":["cold"]}

                event: message.started
                data: {"type":"message.started","runId":"0192r","seq":2,"messageId":"0192m","parentId":"0192u","model":"cold","modelName":"Cold"}

                event: message.progress
                data: {"type":"message.progress","runId":"0192r","seq":3,"messageId":"0192m","stage":"start","pct":null,"etaSeconds":null,"ahead":null}

                event: message.progress
                data: {"type":"message.progress","runId":"0192r","seq":4,"messageId":"0192m","stage":"fetch","pct":37,"etaSeconds":50,"ahead":null}

                event: message.progress
                data: {"type":"message.progress","runId":"0192r","seq":5,"messageId":"0192m","stage":"queue","pct":null,"etaSeconds":null,"ahead":2}

                event: message.progress
                data: {"type":"message.progress","runId":"0192r","seq":6,"messageId":"0192m","stage":"warmup","pct":null,"etaSeconds":null,"ahead":null}

                """.trimIndent() + "\n\n",
            ).map { ServerJson.decodeFromString(RunEvent.serializer(), it.data) }
        val v = RunReducer.applyAll(RunReducer.empty("0192r"), s)
        assertEquals(1, v.progress.size, "the latest progress of the message is kept")
        val e = v.progress["0192m"]!!
        assertEquals("warmup", e.stage)
        assertEquals(null, e.pct)
        // The intermediate stages were applied as they arrived:
        val afterFetch =
            RunReducer.apply(
                RunReducer.applyAll(RunReducer.empty("0192r"), s.take(4)),
                ServerJson.decodeFromString(
                    RunEvent.serializer(),
                    """{"type":"message.progress","runId":"0192r","seq":4,"messageId":"0192m","stage":"fetch","pct":37,"etaSeconds":50,"ahead":null}""",
                ),
            )
        assertEquals("fetch", afterFetch.progress["0192m"]!!.stage)
        assertEquals(37, afterFetch.progress["0192m"]!!.pct)
        assertEquals(50, afterFetch.progress["0192m"]!!.etaSeconds)

        // The first token clears the progress.
        val v2 =
            RunReducer.apply(
                v,
                ServerJson.decodeFromString(
                    RunEvent.serializer(),
                    """{"type":"message.delta","runId":"0192r","seq":7,"messageId":"0192m","partIndex":0,"text":"Hi"}""",
                ),
            )
        assertEquals("Hi", RunReducer.textOf(v2.replies["0192m"]?.parts ?: emptyList()))
        assertTrue(v2.progress.isEmpty(), "the first token cleared the progress")

        // The wording covers the wording spec; null pct/eta are omitted.
        fun ev(stage: String, pct: Int?, eta: Int?, ahead: Int?) =
            atrium.features.messagerender.Status.progress(
                atrium.core.server.MessageProgressEvent(runId = "0192r", seq = 1, messageId = "0192m", stage = stage, pct = pct, etaSeconds = eta, ahead = ahead),
            )
        assertEquals("Starting a GPU…", ev("start", null, null, null))
        assertEquals("Downloading the model: 37%, about 50 s", ev("fetch", 37, 50, null))
        assertEquals("Downloading the model", ev("fetch", null, null, null))
        assertEquals("Loading it onto the GPU: 80%", ev("load", 80, null, null))
        assertEquals("Almost ready…", ev("warmup", null, null, null))
        assertEquals("In line: 2 ahead of you", ev("queue", null, null, 2))
    }

    @Test
    fun reasoningThenText() {
        val streamed = streamedOnly(RecordedStreams.reasoning).messages.single()
        val final = play(RecordedStreams.reasoning).messages.single()
        val r = assertIs<ReasoningPart>(streamed.parts[0])
        assertTrue(r.text.isNotEmpty())
        assertNotNull(r.durationMs, "reasoning.completed sets the duration")
        assertIs<TextPart>(streamed.parts[1])
        assertEquals(final.parts.map { it.type }, streamed.parts.map { it.type })
        assertEquals(final.content, streamed.content, "content is the text parts only")
    }

    @Test
    fun toolCallPart() {
        val streamed = streamedOnly(RecordedStreams.tools)
        val reply = streamed.messages.single()
        val call = reply.parts.filterIsInstance<ToolCallPart>().single()
        assertEquals("fetch_url", call.name)
        assertTrue(call.status == ToolCallStatus.Succeeded || call.status == ToolCallStatus.Failed)
        assertTrue(streamed.argumentDrafts.isEmpty(), "the final tool_call.updated replaces the raw arguments")
        assertTrue(reply.statusSteps.isNotEmpty())
        val final = play(RecordedStreams.tools).messages.single()
        assertEquals(final.parts.map { it.type }, reply.parts.map { it.type })
    }

    @Test
    fun argumentDeltasAccumulateWhileRunning() {
        val all = events(RecordedStreams.tools)
        val upToArgs = all.takeWhile { it.type != "tool_call.updated" }
        val v = RunReducer.applyAll(RunReducer.empty(all.first().runId), upToArgs)
        val draft = v.argumentDrafts.values.single()
        assertTrue(draft.startsWith("{"), draft)
    }

    @Test
    fun twoModelsWriteTwoReplies() {
        val v = play(RecordedStreams.compare)
        assertEquals(2, v.messages.size)
        assertEquals(listOf("mock", "mock-reasoner"), v.messages.map { it.model })
        assertTrue(v.messages.all { it.status == MessageStatus.Completed && it.content.isNotEmpty() })
        assertEquals(
            1,
            v.messages
                .map { it.parentId }
                .toSet()
                .size,
        )
    }

    @Test
    fun resumeAfterADropEndsInTheSameState() {
        val all = events(RecordedStreams.basic)
        val first5 = RunReducer.applyAll(RunReducer.empty(all.first().runId), all.take(5))
        assertEquals(5, first5.lastSeq)
        val resumed = RunReducer.applyAll(first5, events(RecordedStreams.resumeAfter5))
        val full = play(RecordedStreams.basic)
        assertEquals(full.messages, resumed.messages)
        assertEquals(full.status, resumed.status)
        assertEquals(full.lastSeq, resumed.lastSeq)
    }

    @Test
    fun repeatedEventsAreIgnored() {
        val full = play(RecordedStreams.basic)
        val again = RunReducer.applyAll(full, events(RecordedStreams.basic))
        assertEquals(full, again)
        val dupDelta = events(RecordedStreams.basic).filterIsInstance<MessageDeltaEvent>().first()
        assertEquals(full, RunReducer.apply(full, dupDelta))
    }

    @Test
    fun lateJoinFromSnapshot() {
        val snap = ServerJson.decodeFromString(RunWithSnapshot.serializer(), RecordedStreams.runSnapshot)
        val v = RunReducer.fromSnapshot(snap)
        val full = play(RecordedStreams.basic)
        assertEquals(full.runId, v.runId)
        assertEquals(RunStatus.Completed, v.status)
        assertEquals(full.messages.single().content, v.messages.single().content)
        assertEquals(snap.lastEventId, v.lastSeq)
        assertNull(v.userMessage, "the snapshot holds the replies only")
        assertEquals(full.userMessage?.id, v.messages.single().parentId)
    }

    @Test
    fun cancelledRun() {
        val v = play(RecordedStreams.cancelled)
        assertEquals(RunStatus.Cancelled, v.status)
        val reply = v.messages.single()
        assertEquals(MessageStatus.Cancelled, reply.status)
        assertEquals(FinishReason.Cancelled, reply.finishReason)
        assertTrue(reply.content.isNotEmpty(), "partial text is kept")
    }

    @Test
    fun regenerateWritesANewSibling() {
        val first = play(RecordedStreams.basic).messages.single()
        val again = play(RecordedStreams.regenerate)
        val reply = again.messages.single()
        assertNotEquals(first.id, reply.id)
        assertEquals(first.parentId, reply.parentId)
        assertNull(again.userMessage, "regenerate has no new user message")
        assertIs<RunCreatedEvent>(events(RecordedStreams.regenerate).first())
    }

    @Test
    fun inputRequestsOpenAndResolve() {
        val base = play(RecordedStreams.basic).copy(status = RunStatus.Running)
        val request = RunInputRequest("in1", "tool_confirmation", base.replyIds.single(), "call_1", "Create a note?", JsonObject(emptyMap()), "open", "2030-01-01T00:00:00.000Z")
        val asked = RunReducer.apply(base, atrium.core.server.InputRequestedEvent(runId = base.runId, seq = base.lastSeq + 1, request = request))
        assertEquals(RunStatus.WaitingInput, asked.status)
        assertEquals(listOf(request), asked.pendingInputs)
        val answered = RunReducer.apply(asked, atrium.core.server.InputResolvedEvent(runId = base.runId, seq = base.lastSeq + 2, requestId = "in1", status = "approved"))
        assertTrue(answered.pendingInputs.isEmpty())
        assertEquals(RunStatus.Running, answered.status)
        assertFalse(answered.finished)
    }

    @Test
    fun backoff() {
        assertEquals(listOf(500L, 1000L, 2000L, 4000L, 5000L, 5000L), (1..6).map { RunStream.backoffMs(it) })
    }
}

class BrowserCodeClaimTest {
    @Test
    fun twoStreamsOfOneRunAnswerABrowserCodeRequestOnce(): kotlin.js.Promise<Unit> =
        kotlinx.coroutines.GlobalScope.promise {
            val calls = mutableListOf<String>()
            val before = Runs.browserCodeRunner
            Runs.browserCodeRunner = { r ->
                calls += r.id
                // Never answers: the test only counts who runs the code.
                kotlinx.coroutines.awaitCancellation()
            }
            try {
                val request = RunInputRequest("in-dup", "browser_code", "m1", "call_1", "", JsonObject(emptyMap()), "open", "2030-01-01T00:00:00.000Z")
                val asked = atrium.core.server.InputRequestedEvent(runId = "run-dup", seq = 1, request = request)
                // A send's stream and a page that attached the same run both see the request.
                repeat(2) {
                    val stream = RunStream(RunReducer.empty("run-dup")) { error("not opened") }
                    stream.apply(asked)
                }
                repeat(5) { kotlinx.coroutines.yield() }
                assertEquals(listOf("in-dup"), calls)
                assertFalse(Runs.claimBrowserCode("in-dup"), "already claimed")
                assertTrue(Runs.claimBrowserCode("in-other"))
            } finally {
                Runs.browserCodeRunner = before
            }
        }
}

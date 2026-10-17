package atrium.features.chatthread

import atrium.core.conversation.ConversationState
import atrium.core.conversation.Draft
import atrium.core.conversation.DraftAttachment
import atrium.core.realtime.ChatUsageUpdatedData
import atrium.core.runs.RunReducer
import atrium.core.runs.RunWarning
import atrium.core.server.ChatContext
import atrium.core.server.ContextSummarizedEvent
import atrium.core.server.FileAttachment
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.RunEvent
import atrium.core.server.ServerJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContextLogicTest {
    private val context: ChatContext = ServerJson.decodeFromString(ChatContext.serializer(), ContextFixtures.CONTEXT)

    @Test
    fun decodesTheRecordedMeasure() {
        assertEquals(4000, context.window)
        assertEquals("admin", context.windowSource.value)
        assertEquals(3000, context.budget)
        assertEquals(context.used, context.parts.system + context.parts.summary + context.parts.history + context.parts.attachments + context.parts.tools)
        assertEquals(1033, context.summary?.tokensSaved)
        assertEquals("01a1474d-509b-70c2-9b91-084095c56ba2", context.summary?.coversUpToMessageId)
    }

    @Test
    fun draftRuleOfTheSpec() {
        // ceil(length / 4) + 4 (features/context-usage.md rule 18), UTF-16 code units.
        assertEquals(0, ContextLogic.draftTokens(""))
        assertEquals(5, ContextLogic.draftTokens("a"))
        assertEquals(5, ContextLogic.draftTokens("abcd"))
        assertEquals(6, ContextLogic.draftTokens("abcde"))
        assertEquals(4, ContextLogic.draftTokens("", hasAttachments = true))
        assertEquals(1 + 4, ContextLogic.draftTokens("😀"))
        assertEquals(250 + 4, ContextLogic.draftTokens("x".repeat(1000)))
    }

    @Test
    fun attachmentEstimates() {
        val image = DraftAttachment("1", "a.png", 120_000.0, "image/png")
        val text = DraftAttachment("2", "notes.md", 4_000.0, "text/markdown")
        val big = DraftAttachment("3", "log.txt", 10_000_000.0, "text/plain")
        val pdf = DraftAttachment("4", "a.pdf", 300_000.0, "application/pdf")
        val kb = DraftAttachment("5", "Docs", attachment = KnowledgeAttachment(knowledgeBaseId = "k", name = "Docs"))
        val earlier = DraftAttachment("6", "old.txt", attachment = FileAttachment(fileId = "f", name = "old.txt", mediaType = "text/plain", sizeBytes = 400))
        val failed = DraftAttachment("7", "x.png", 10.0, "image/png", status = DraftAttachment.Status.Failed)
        assertEquals(800, ContextLogic.attachmentTokens(image))
        assertEquals(1000, ContextLogic.attachmentTokens(text))
        assertEquals(8000, ContextLogic.attachmentTokens(big))
        assertEquals(2000, ContextLogic.attachmentTokens(pdf))
        assertEquals(2000, ContextLogic.attachmentTokens(kb))
        assertEquals(100, ContextLogic.attachmentTokens(earlier))
        assertEquals(0, ContextLogic.attachmentTokens(failed))
    }

    @Test
    fun meterAddsTheDraftToTheServersMeasure() {
        val m0 = ContextLogic.meter(context, null, Draft())
        assertEquals(context.used, m0.total)
        assertEquals(107.7, m0.percent)
        val m1 = ContextLogic.meter(context, null, Draft(text = "x".repeat(400), attachments = listOf(DraftAttachment("1", "a.png", 1.0, "image/png"))))
        assertEquals(104, m1.draft)
        assertEquals(800, m1.attachments)
        assertEquals(context.used + 904, m1.total)
        assertEquals(1000, m1.reserve)
        assertFalse(m1.exact)
    }

    @Test
    fun nextReplySummarisesOrDrops() {
        val short = context.copy(used = 900, historyMessages = context.historyMessages.copy(sent = 6), nextAction = "none")
        val quiet = ContextLogic.meter(short, null, Draft(text = "hello"))
        assertFalse(quiet.willSummarize)
        assertFalse(quiet.willDrop)
        assertEquals("ok", ContextLogic.level(quiet))
        // The draft pushes it over 80 % of the budget (2,400 tokens): older messages exist, so it summarises.
        val typed = ContextLogic.meter(short, null, Draft(text = "x".repeat(6000)))
        assertTrue(typed.willSummarize)
        assertEquals("full", ContextLogic.level(typed))
        // Summaries off for the chat: past the budget the oldest messages are dropped instead.
        val off = short.copy(summaryEnabled = false)
        assertFalse(ContextLogic.meter(off, null, Draft(text = "x".repeat(6000))).willSummarize)
        assertFalse(ContextLogic.meter(off, null, Draft(text = "x".repeat(6000))).willDrop)
        assertTrue(ContextLogic.meter(off, null, Draft(text = "x".repeat(9000))).willDrop)
        // Only the last two turns: nothing to summarise, the server says drop_oldest.
        val tiny = short.copy(historyMessages = short.historyMessages.copy(sent = 4), used = 3100, nextAction = "drop_oldest")
        val m = ContextLogic.meter(tiny, null, Draft())
        assertFalse(m.willSummarize)
        assertTrue(m.willDrop)
    }

    @Test
    fun unknownWindowAndNewChats() {
        val unknown = context.copy(window = null, budget = null, remaining = null, percent = null, reserve = 0)
        val m = ContextLogic.meter(unknown, null, Draft(text = "abc"))
        assertNull(m.window)
        assertNull(m.percent)
        assertEquals("unknown", ContextLogic.level(m))
        assertFalse(m.willSummarize || m.willDrop)
        // A new chat: only the model's window and the draft (reserve min(4,096, window / 4)).
        val fresh = ContextLogic.meter(null, 262_144, Draft(text = "x".repeat(40)))
        assertEquals(4096, fresh.reserve)
        assertEquals(262_144 - 4096, fresh.budget)
        assertEquals(14, fresh.total)
        assertEquals(1000, ContextLogic.reserveFor(4000))
        assertNull(ContextLogic.meter(null, null, Draft()).percent)
    }

    @Test
    fun compactCounts() {
        assertEquals("950", ContextLogic.compact(950))
        assertEquals("1.2k", ContextLogic.compact(1234))
        assertEquals("41k", ContextLogic.compact(41_234))
        assertEquals("262k", ContextLogic.compact(262_144))
        assertEquals("1M", ContextLogic.compact(1_047_576))
        assertEquals("1.5M", ContextLogic.compact(1_500_000))
    }

    @Test
    fun summaryMarkFromTheMeasureOrTheRun() {
        val ctxState = ContextState(context = context)
        val chatState = ConversationState(chatId = context.chatId)
        val measured = summaryMark(chatState, ctxState, writing = false)
        assertEquals(SummaryMark("01a1474d-509b-70c2-9b91-084095c56ba2", 8, 1033), measured)
        // A run that just summarised wins while it writes.
        val event = ServerJson.decodeFromString(RunEvent.serializer(), ContextFixtures.SUMMARIZED)
        assertIs<ContextSummarizedEvent>(event)
        val view = RunReducer.apply(RunReducer.empty(event.runId), event)
        assertEquals(event, view.summaries[event.messageId])
        val live = chatState.copy(runs = mapOf(view.runId to view))
        assertEquals(SummaryMark(event.coversUpToMessageId, 8, 1033), summaryMark(live, ContextState(), writing = true))
        // Another chat's measure is not this one's.
        assertNull(summaryMark(ConversationState(chatId = "other"), ctxState, writing = false))
        // A measure of the leaf on screen wins: after "Clear" it has no summary, whatever the run made earlier.
        val leaf = RunReducer.placeholder(context.leafId!!, context.chatId, null, "mock")
        val cleared = ContextState(context = context.copy(summary = null))
        assertNull(summaryMark(live.copy(messages = listOf(leaf)), cleared, writing = false))
        assertEquals(SummaryMark(event.coversUpToMessageId, 8, 1033), summaryMark(live.copy(messages = listOf(leaf)), cleared, writing = true))
    }

    @Test
    fun usageEventDecodes() {
        val data =
            ServerJson.decodeFromString(
                ChatUsageUpdatedData.serializer(),
                """{"chatId":"c1","usageSummary":{"inputTokens":5120,"outputTokens":812,"reasoningTokens":0,"cachedInputTokens":0,"totalTokens":5932,"modelCalls":4,"costMicros":10450,"costComplete":true,"currency":"USD"}}""",
            )
        assertEquals(5932, data.usageSummary?.totalTokens)
        assertEquals(10450, data.usageSummary?.costMicros)
        assertNull(ServerJson.decodeFromString(ChatUsageUpdatedData.serializer(), """{"chatId":"c1"}""").usageSummary)
    }

    @Test
    fun truncationWarningsSayWhy() {
        val failed = RunWarning("context_truncated", "Summarising earlier messages failed, so the oldest messages were left out.")
        assertTrue(warningText(failed).startsWith("Summarising earlier messages failed"))
        val plain = RunWarning("context_truncated", "")
        assertTrue(warningText(plain, summariesOn = false).contains("Automatic summaries are off"))
        assertFalse(warningText(plain, summariesOn = true).contains("Automatic summaries"))
    }
}

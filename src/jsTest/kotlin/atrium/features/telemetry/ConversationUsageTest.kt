package atrium.features.telemetry

import atrium.core.format.Format
import atrium.core.runs.RunReducer
import atrium.core.server.ChatUsage
import atrium.core.server.ChatUsageReportPage
import atrium.core.server.ChatUsageSummary
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.ServerJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun summary(
    tokens: Int,
    cost: Int?,
    complete: Boolean,
    currency: String? = "USD",
) = ChatUsageSummary(tokens / 2, tokens - tokens / 2, 0, 0, tokens, 3, cost, complete, currency)

private fun message(
    id: String,
    role: MessageRole,
    content: String,
): Message = RunReducer.placeholder(id, "c", null, null).copy(role = role, content = content, status = MessageStatus.Completed)

class ConversationUsageTest {
    @Test
    fun costsAreSmallAmountsToo() {
        assertEquals("$0.042", Format.cost(42_000, "USD"))
        assertEquals("$1.24", Format.cost(1_240_000, "USD"))
        assertEquals("$0.0031", Format.cost(3_100, "USD"))
        assertEquals("$0.000", Format.cost(0, "USD"))
        assertEquals("EUR 12.30", Format.cost(12_300_000, "EUR"))
        assertEquals("$0.013", Format.cost(13_311, null))
    }

    @Test
    fun chipShowsTokensAndTheCostWhenSent() {
        assertEquals("18.4k tokens · $0.042", ConversationUsageText.chip(summary(18_400, 42_000, true)))
        assertEquals("18.4k tokens · ~$0.042", ConversationUsageText.chip(summary(18_400, 42_000, false)))
        // Costs hidden from this user (showCostToUsers off): tokens only.
        assertEquals("950 tokens", ConversationUsageText.chip(summary(950, null, false, null)))
        assertEquals("–", ConversationUsageText.cost(null, false, "USD"))
    }

    @Test
    fun decodesTheRecordedUsageAndItsSumsAgree() {
        val u = ServerJson.decodeFromString(ChatUsage.serializer(), ConversationFixtures.USAGE)
        assertTrue(u.costsVisible)
        assertEquals(u.totals.inputTokens, u.byKind.sumOf { it.inputTokens })
        assertEquals(u.totals.inputTokens, u.byMessage.sumOf { it.inputTokens })
        assertEquals(u.totals.outputTokens, u.daily.sumOf { it.outputTokens })
        assertEquals(u.totals.costMicros, u.byModel.sumOf { it.costMicros ?: 0 })
        assertNotNull(u.byKind.firstOrNull { it.kind.value == "context_summary" })
        assertEquals("Summaries of earlier messages", ConversationUsageText.kind("context_summary"))
        assertEquals("Titles, tags and follow-ups", ConversationUsageText.kind("task"))
        assertEquals("Replies", ConversationUsageText.kind("chat"))
    }

    @Test
    fun repliesAreNamedByTheirQuestion() {
        val thread =
            listOf(
                message("q1", MessageRole.User, "How should I structure a small static site for my trail notes?"),
                message("a1", MessageRole.Assistant, "…"),
            )
        assertEquals("Reply to “How should I structure a small static site for…”", ConversationUsageText.message("a1", 0, thread))
        assertEquals("Reply 3 (another branch or earlier)", ConversationUsageText.message("zz", 2, thread))
        assertTrue(ConversationUsageText.message(null, 4, thread).startsWith("The whole chat"))
    }

    @Test
    fun reportRangesAndTitles() {
        assertNull(reportRangeProblem(Ranges.days(90)))
        assertNull(reportRangeProblem(Ranges.days(92)))
        assertNotNull(reportRangeProblem(Ranges.days(93)))
        assertNotNull(reportRangeProblem(Ranges.preset(RangePreset.Year)))
        val page = ServerJson.decodeFromString(ChatUsageReportPage.serializer(), ConversationFixtures.REPORT)
        val row = page.items.single()
        assertEquals("Trail notes site", reportTitle(row, titlesShown = true))
        assertEquals("Title hidden", reportTitle(row.copy(title = null), titlesShown = false))
        assertEquals("Untitled chat", reportTitle(row.copy(title = null), titlesShown = true))
        assertEquals("Deleted chat", reportTitle(row.copy(chatDeleted = true, title = null), titlesShown = true))
    }
}

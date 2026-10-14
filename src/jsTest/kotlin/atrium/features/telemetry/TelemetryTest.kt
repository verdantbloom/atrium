package atrium.features.telemetry

import atrium.core.server.ServerJson
import atrium.core.server.UsageBreakdown
import atrium.core.server.UsageMetric
import atrium.core.server.UsageMine
import atrium.core.server.UsageTimeseries
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TelemetryTest {
    // Wednesday 2026-10-14 13:25 UTC.
    private val now = Date.parse("2026-10-14T13:25:40.000Z")

    private fun hours(r: UsageRange) = (Date.parse(r.to) - Date.parse(r.from)) / 3_600_000

    @Test
    fun presetsAreWholeBucketsEndingNow() {
        val day = Ranges.preset(RangePreset.Day, now)
        assertEquals(UsageRange("2026-10-13T14:00:00.000Z", "2026-10-14T14:00:00.000Z", "hour"), day)
        assertEquals(UsageRange("2026-10-08T00:00:00.000Z", "2026-10-15T00:00:00.000Z", "day"), Ranges.preset(RangePreset.Week, now))
        assertEquals(30.0 * 24, hours(Ranges.preset(RangePreset.Month, now)))
        assertEquals(90.0 * 24, hours(Ranges.preset(RangePreset.Quarter, now)))
        val year = Ranges.preset(RangePreset.Year, now)
        assertEquals("week", year.interval)
        // ISO weeks start on Monday: this week began on Monday 2026-10-12.
        assertEquals("2026-10-19T00:00:00.000Z", year.to)
        assertEquals(1, Date(Date.parse(year.from)).getUTCDay())
        assertEquals(53.0 * 7 * 24, hours(year))
    }

    @Test
    fun customRangesAreWholeDaysWithinTheLimit() {
        val (r, problem) = Ranges.custom("2026-10-01", "2026-10-14")
        assertNull(problem)
        assertEquals(UsageRange("2026-10-01T00:00:00.000Z", "2026-10-15T00:00:00.000Z", "day"), r)
        assertEquals("week", Ranges.custom("2026-01-01", "2026-06-30").first?.interval)
        assertNotNull(Ranges.custom("2026-10-14", "2026-10-01").second)
        assertNotNull(Ranges.custom("2024-01-01", "2026-01-01").second)
        assertNotNull(Ranges.custom("", "2026-01-01").second)
        assertEquals("2026-10-14", Ranges.dayOf(now))
    }

    @Test
    fun filtersSurviveAReload() {
        val f = UsageFilters(presetId = "7d", user = PickedFilter("u1", "Ann"), groupId = "g1", kind = "chat")
        val back = ServerJson.decodeFromString(UsageFilters.serializer(), ServerJson.encodeToString(UsageFilters.serializer(), f))
        assertEquals(f, back)
        assertEquals(RangePreset.Week, back.preset)
        assertEquals(listOf("chat"), back.kinds?.map { it.value })
        assertNull(UsageFilters().group)
        assertEquals(RangePreset.Month, UsageFilters(presetId = "later").preset)
    }

    @Test
    fun ticksAreRound() {
        assertEquals(listOf(0.0, 250.0, 500.0, 750.0, 1000.0), niceTicks(910.0))
        assertEquals(listOf(0.0, 1.0), niceTicks(0.0))
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0), niceTicks(5.0))
        val small = niceTicks(0.17)
        assertEquals(5, small.size)
        assertTrue(kotlin.math.abs(small.last() - 0.2) < 1e-9)
    }

    @Test
    fun stackedTopsAddUp() {
        val tops = stackTops(listOf(listOf(1.0, 2.0, null), listOf(3.0, null, 4.0)))
        assertEquals(listOf(listOf(1.0, 2.0, 0.0), listOf(4.0, 2.0, 4.0)), tops)
    }

    @Test
    fun coloursFollowTheEntityNotItsRank() {
        val first = assignColors(emptyMap(), listOf("gpt", "mock", OTHER_KEY))
        assertEquals(mapOf("gpt" to 0, "mock" to 1), first)
        // A filter drops gpt and adds claude: mock keeps its colour, claude takes the free slot.
        val next = assignColors(first, listOf("claude", "mock", null))
        assertEquals(1, next["mock"])
        assertEquals(0, next["claude"])
        val full = assignColors(emptyMap(), (1..9).map { "m$it" })
        assertEquals(-1, full["m9"])
        assertEquals("var(--telemetry-other)", slotColor(-1))
        assertEquals("var(--telemetry-series-3)", slotColor(2))
        // The session memory keeps a key's colour when it comes back.
        SeriesColors.slots("test", listOf("a", "b"))
        SeriesColors.slots("test", listOf("b"))
        assertEquals(mapOf("a" to 0, "b" to 1), SeriesColors.slots("test", listOf("a", "b")))
    }

    @Test
    fun numbersAndLabels() {
        assertEquals("12,345", UsageFormat.exact(12345))
        assertEquals("-1,000", UsageFormat.exact(-1000))
        assertEquals("USD 6.00", UsageFormat.cost(6_000_000, "USD"))
        assertEquals("EUR 0.0015", UsageFormat.cost(1_500, "EUR"))
        assertEquals("EUR 0.02", UsageFormat.cost(15_000, "EUR"))
        assertEquals("–", UsageFormat.cost(null, "USD"))
        assertEquals("850 ms", UsageFormat.duration(850))
        assertEquals("1.2 s", UsageFormat.duration(1234))
        assertEquals("12 s", UsageFormat.duration(12_345))
        assertEquals("25%", UsageFormat.percent(1, 4))
        assertEquals("0%", UsageFormat.percent(0, 0))
        assertEquals("USD 1.50", UsageFormat.metric(UsageMetric.Cost, 1_500_000.0, "USD"))
        assertEquals("1.2k", UsageFormat.metric(UsageMetric.Tokens, 1234.0, "USD"))
        assertEquals("1,234", UsageFormat.metric(UsageMetric.Tokens, 1234.0, "USD", exactValue = true))
        assertEquals("0.50", UsageFormat.tick(UsageMetric.Cost, 500_000.0, "USD"))
        assertEquals("Oct 14", UsageFormat.bucket("2026-10-14T00:00:00Z", "day"))
        assertEquals("09:00", UsageFormat.bucket("2026-10-14T09:00:00Z", "hour"))
        assertEquals("Week of Oct 12, 2026", UsageFormat.bucketLong("2026-10-12T00:00:00Z", "week"))
        assertEquals("Deleted user", keyLabel("u1", null, "user"))
        assertEquals("No group", keyLabel(null, null, "group"))
        assertEquals("Other", keyLabel(OTHER_KEY, null, "model"))
        assertEquals("Tool calls", keyLabel("tool_call", null, "kind"))
        assertEquals("Ann", keyLabel("u1", "Ann", "user"))
        assertTrue(additive(UsageMetric.Tokens))
        assertTrue(!additive(UsageMetric.Users) && !additive(UsageMetric.AvgDuration))
        assertEquals("records", usageView("/admin/usage/records"))
        assertEquals("activity", usageView("/admin/usage/activity/"))
        assertEquals("overview", usageView("/admin/usage"))
    }

    @Test
    fun decodesTheDashboardsAnswers() {
        val ts =
            ServerJson.decodeFromString(
                UsageTimeseries.serializer(),
                """{"from":"2026-10-08T00:00:00Z","to":"2026-10-15T00:00:00Z","interval":"day","metric":"tokens","groupBy":"model",
                "buckets":["2026-10-08T00:00:00Z","2026-10-09T00:00:00Z"],"series":[{"key":"mock","label":"mock","total":30,"points":[10,20]},
                {"key":"other","label":null,"total":5,"points":[0,5]}],"dataUntil":"2026-10-14T13:20:00Z"}""",
            )
        assertEquals(2, ts.buckets.size)
        assertEquals(listOf(10.0, 20.0), ts.series.first().points)
        val b =
            ServerJson.decodeFromString(
                UsageBreakdown.serializer(),
                """{"from":"2026-10-08T00:00:00Z","to":"2026-10-15T00:00:00Z","granularity":"day","by":"user","items":[{"key":"u1","label":null,
                "requests":3,"errors":0,"inputTokens":10,"outputTokens":20,"costMicros":null,"activeUsers":1,"avgDurationMs":null}],
                "other":null,"dataUntil":"2026-10-14T13:20:00Z"}""",
            )
        assertEquals("Deleted user", keyLabel(b.items[0].key, b.items[0].label, b.by))
        val mine =
            ServerJson.decodeFromString(
                UsageMine.serializer(),
                """{"from":"2026-10-13T00:00:00Z","to":"2026-10-15T00:00:00Z","currency":"USD","totals":{"requests":2,"inputTokens":30,
                "outputTokens":40,"reasoningTokens":0,"costMicros":null},"models":[{"modelId":"mock","requests":2,"inputTokens":30,
                "outputTokens":40,"costMicros":null}],"daily":[{"day":"2026-10-13","requests":0,"inputTokens":0,"outputTokens":0},
                {"day":"2026-10-14","requests":2,"inputTokens":30,"outputTokens":40}]}""",
            )
        val s = myUsageSeries(mine)
        assertEquals(listOf("input", "output"), s.map { it.key })
        assertEquals(listOf(0.0, 40.0), s[1].points)
        assertEquals(70.0, s.sumOf { it.total })
        assertEquals(
            "No rollup has run yet: new usage appears within about five minutes.",
            freshness("1970-01-01T00:00:00Z", null),
        )
    }
}

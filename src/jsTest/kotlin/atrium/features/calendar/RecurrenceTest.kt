package atrium.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecurrenceAgainstServerTest {
    private fun keysOf(s: RecordedSeries): List<String> {
        val rule = assertIs<RuleResult.Ok>(Rrule.parse(s.rule, s.allDay), s.name).rule
        val start =
            if (s.allDay) {
                LocalDateTime(LocalDate.parse(s.start)!!, 0, 0)
            } else {
                Zones.toLocal(Zones.parseInstant(s.start), s.zone)
            }
        val occ = Expand.occurrences(rule, start, s.zone, s.allDay, limit = 5000, before = Zones.parseInstant(s.until))
        return occ.map { if (s.allDay) it.local.date.toString() else Zones.isoUtc(it.instant) }
    }

    @Test
    fun everyRecordedSeriesExpandsLikeTheServer() {
        assertTrue(RECORDED_SERIES.size >= 20)
        for (s in RECORDED_SERIES) assertEquals(s.keys, keysOf(s), s.name)
    }

    @Test
    fun berlinWeeklyKeepsNineLocalAcrossTheOctoberChange() {
        // CAL-12: 07:00Z before 25 October 2026, 08:00Z after.
        val s = RECORDED_SERIES.first { it.name.startsWith("weekly Berlin") }
        val keys = keysOf(s)
        assertEquals("2026-10-19T07:00:00.000Z", keys[2])
        assertEquals("2026-10-26T08:00:00.000Z", keys[3])
        assertEquals(10, keys.size)
    }

    @Test
    fun mondayAndWednesdayForFourWeeksIsEight() {
        // CAL-11
        assertEquals(8, keysOf(RECORDED_SERIES.first { it.name.startsWith("Monday and Wednesday") }).size)
    }

    @Test
    fun theStartCountsEvenWhenTheRuleWouldNotPickIt() {
        val keys = keysOf(RECORDED_SERIES.first { it.name.startsWith("a start that does not match") })
        assertEquals(listOf("2026-10-19T09:00:00.000Z", "2026-10-20T09:00:00.000Z", "2026-10-27T09:00:00.000Z"), keys)
    }

    @Test
    fun aGapMovesForwardAndAnOverlapTakesTheEarlierInstant() {
        val gap = keysOf(RECORDED_SERIES.first { it.name.startsWith("daily 02:30 Berlin through both") })
        // 29 March 2026 02:30 does not exist in Berlin: 03:30 CEST = 01:30Z.
        assertEquals("2026-03-29T01:30:00.000Z", gap[2])
        val overlap = keysOf(RECORDED_SERIES.first { it.name.startsWith("daily 02:30 Berlin through the October") })
        // 25 October 2026 02:30 happens twice: the first is 02:30 CEST = 00:30Z.
        assertEquals("2026-10-25T00:30:00.000Z", overlap[2])
    }

    @Test
    fun previewStopsAtTheLimit() {
        val rule = (Rrule.parse("FREQ=DAILY") as RuleResult.Ok).rule
        val occ = Expand.occurrences(rule, LocalDateTime(LocalDate(2026, 1, 1), 9, 0), "UTC", false, limit = 5)
        assertEquals(5, occ.size)
        assertEquals(LocalDate(2026, 1, 5), occ.last().local.date)
    }

    @Test
    fun aRuleThatNeverMatchesEnds() {
        val rule = (Rrule.parse("FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30") as RuleResult.Ok).rule
        val occ = Expand.occurrences(rule, LocalDateTime(LocalDate(2026, 1, 1), 9, 0), "UTC", false, limit = 10)
        assertEquals(1, occ.size)
    }
}

class RruleTest {
    private fun bad(
        text: String,
        allDay: Boolean? = null,
    ) = assertIs<RuleResult.Bad>(Rrule.parse(text, allDay), text)

    private fun ok(
        text: String,
        allDay: Boolean? = null,
    ) = assertIs<RuleResult.Ok>(Rrule.parse(text, allDay), text).rule

    @Test
    fun refusesWhatTheServerRefuses() {
        // CAL-10
        bad("FREQ=HOURLY")
        bad("FREQ=WEEKLY;COUNT=3;UNTIL=20261231T000000Z")
        bad("FREQ=WEEKLY;BYDAY=1MO")
        bad("FREQ=DAILY;BYSETPOS=1")
        bad("FREQ=DAILY;FREQ=WEEKLY")
        bad("INTERVAL=2")
        bad("FREQ=DAILY;INTERVAL=0")
        bad("FREQ=DAILY;COUNT=1001")
        bad("FREQ=WEEKLY;BYMONTHDAY=3")
        bad("FREQ=MONTHLY;BYDAY=6MO")
        bad("FREQ=MONTHLY;BYDAY=MO,MO")
        bad("FREQ=DAILY;;COUNT=2")
        bad("FREQ=DAILY;UNTIL=20261231", allDay = false)
        bad("FREQ=DAILY;UNTIL=20261231T000000Z", allDay = true)
        bad("FREQ=DAILY;UNTIL=20260231")
    }

    @Test
    fun readsAndWritesTheSupportedParts() {
        val r = ok("RRULE:freq=monthly;interval=2;byday=2TU,-1FR;wkst=SU;count=6")
        assertEquals(Freq.MONTHLY, r.freq)
        assertEquals(2, r.interval)
        assertEquals(listOf(ByDay(Weekday.TU, 2), ByDay(Weekday.FR, -1)), r.byDay)
        assertEquals(RuleEnd.Count(6), r.end)
        assertEquals("FREQ=MONTHLY;INTERVAL=2;BYDAY=2TU,-1FR;WKST=SU;COUNT=6", r.format())
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=-1;UNTIL=20261231", ok("FREQ=MONTHLY;BYMONTHDAY=-1;UNTIL=20261231;", allDay = true).format())
    }

    @Test
    fun describesRules() {
        assertEquals("Weekly on Monday and Wednesday, 10 times", describeRule(ok("FREQ=WEEKLY;BYDAY=WE,MO;COUNT=10")))
        assertEquals("Every 2 weeks on weekdays", describeRule(ok("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TU,WE,TH,FR")))
        assertEquals("Monthly on the last Friday", describeRule(ok("FREQ=MONTHLY;BYDAY=-1FR")))
        assertEquals("Monthly on day 31", describeRule(ok("FREQ=MONTHLY;BYMONTHDAY=31")))
        assertEquals("Yearly in March and October", describeRule(ok("FREQ=YEARLY;BYMONTH=10,3")))
        assertEquals("Daily, until Thu 31 Dec 2026", describeRule(ok("FREQ=DAILY;UNTIL=20261231T225959Z"), "Europe/Berlin"))
        assertEquals("Daily, once", describeRule(ok("FREQ=DAILY;COUNT=1")))
    }
}

class RecurrenceDraftTest {
    private val monday = LocalDate(2026, 10, 19)

    @Test
    fun buildsRulesFromTheForm() {
        assertNull(RecurrenceDraft().toRule(monday, false, "UTC"))
        assertEquals("FREQ=DAILY;INTERVAL=3", RecurrenceDraft(RepeatKind.DAILY, interval = 3).toRule(monday, false, "UTC"))
        assertEquals("FREQ=WEEKLY", RecurrenceDraft(RepeatKind.WEEKLY, weekdays = setOf(Weekday.MO)).toRule(monday, false, "UTC"))
        assertEquals(
            "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=8",
            RecurrenceDraft(RepeatKind.WEEKLY, weekdays = setOf(Weekday.WE, Weekday.MO), endKind = EndKind.COUNT, count = 8).toRule(monday, false, "UTC"),
        )
        // 19 October 2026 is the third Monday; 26 October the last one.
        assertEquals("FREQ=MONTHLY;BYDAY=3MO", RecurrenceDraft(RepeatKind.MONTHLY, monthlyMode = MonthlyMode.WEEKDAY_OF_MONTH).toRule(monday, false, "UTC"))
        assertEquals(
            "FREQ=MONTHLY;BYDAY=-1MO",
            RecurrenceDraft(RepeatKind.MONTHLY, monthlyMode = MonthlyMode.WEEKDAY_OF_MONTH).toRule(LocalDate(2026, 10, 26), false, "UTC"),
        )
        // Until a date: the end of that day in the event's zone, in UTC; a date for all-day events.
        val until = RecurrenceDraft(RepeatKind.DAILY, endKind = EndKind.UNTIL, untilDate = LocalDate(2026, 12, 31))
        assertEquals("FREQ=DAILY;UNTIL=20261231T225959Z", until.toRule(monday, false, "Europe/Berlin"))
        assertEquals("FREQ=DAILY;UNTIL=20261231", until.toRule(monday, true, "Europe/Berlin"))
        assertEquals("FREQ=YEARLY;BYMONTH=3", RecurrenceDraft(RepeatKind.CUSTOM, custom = "RRULE:FREQ=YEARLY;BYMONTH=3").toRule(monday, false, "UTC"))
    }

    @Test
    fun readsRulesBackIntoTheForm() {
        val weekly = RecurrenceDraft.fromRule("FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20261231T225959Z", monday, false, "Europe/Berlin")
        assertEquals(RepeatKind.WEEKLY, weekly.kind)
        assertEquals(setOf(Weekday.MO, Weekday.WE), weekly.weekdays)
        assertEquals(EndKind.UNTIL, weekly.endKind)
        assertEquals(LocalDate(2026, 12, 31), weekly.untilDate)
        // Round trip: the form writes the same rule again.
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20261231T225959Z", weekly.toRule(monday, false, "Europe/Berlin"))
        assertEquals(MonthlyMode.WEEKDAY_OF_MONTH, RecurrenceDraft.fromRule("FREQ=MONTHLY;BYDAY=3MO", monday, false, "UTC").monthlyMode)
        // What the form can't show stays as written.
        assertEquals(RepeatKind.CUSTOM, RecurrenceDraft.fromRule("FREQ=YEARLY;BYMONTH=3,10;BYDAY=-1SU", monday, false, "UTC").kind)
        assertEquals(RepeatKind.CUSTOM, RecurrenceDraft.fromRule("FREQ=MONTHLY;BYDAY=1FR", monday, false, "UTC").kind)
        // An UNTIL the series got from "this and following" (one second before an occurrence) is kept exactly.
        val split = RecurrenceDraft.fromRule("FREQ=WEEKLY;BYDAY=MO;UNTIL=20261026T075959Z", monday, false, "Europe/Berlin")
        assertEquals(RepeatKind.CUSTOM, split.kind)
        assertEquals("FREQ=WEEKLY;BYDAY=MO;UNTIL=20261026T075959Z", split.toRule(monday, false, "Europe/Berlin"))
    }

    @Test
    fun weekOfMonth() {
        assertEquals(1, RecurrenceDraft.weekOfMonth(LocalDate(2026, 10, 5)))
        assertEquals(3, RecurrenceDraft.weekOfMonth(LocalDate(2026, 10, 19)))
        assertEquals(-1, RecurrenceDraft.weekOfMonth(LocalDate(2026, 10, 26)))
        assertEquals(-1, RecurrenceDraft.weekOfMonth(LocalDate(2026, 10, 30)))
    }
}

class CalTimeTest {
    @Test
    fun datesAndWeekdays() {
        assertEquals(0, LocalDate(1970, 1, 1).epochDay)
        assertEquals(LocalDate(2026, 10, 19), LocalDate.ofEpochDay(LocalDate(2026, 10, 19).epochDay))
        assertEquals(Weekday.MO, LocalDate(2026, 10, 19).weekday)
        assertEquals(Weekday.SU, LocalDate(2026, 10, 25).weekday)
        assertEquals(LocalDate(2026, 2, 28), LocalDate(2026, 1, 31).plusMonths(1))
        assertEquals(LocalDate(2024, 2, 29), LocalDate(2024, 1, 31).plusMonths(1))
        assertEquals(LocalDate(2026, 10, 18), LocalDate(2026, 10, 24).startOfWeek(Weekday.SU))
        assertNull(LocalDate.parse("2026-02-30"))
        assertEquals("2026-11-05", LocalDate.parse("20261105").toString())
    }

    @Test
    fun zones() {
        val berlinSummer = Zones.toInstant(LocalDateTime(LocalDate(2026, 10, 19), 9, 0), "Europe/Berlin")
        assertEquals("2026-10-19T07:00:00.000Z", Zones.isoUtc(berlinSummer))
        assertEquals("2026-10-19T09:00:00+02:00", Zones.isoWithOffset(berlinSummer, "Europe/Berlin"))
        assertEquals(60, Zones.offsetMinutes(Zones.parseInstant("2026-10-26T08:00:00Z"), "Europe/Berlin"))
        assertEquals("2026-10-26T09:00:00-04:00", Zones.isoWithOffset(Zones.parseInstant("2026-10-26T13:00:00Z"), "America/New_York"))
        assertEquals(LocalDateTime(LocalDate(2026, 10, 26), 9, 0), Zones.toLocal(Zones.parseInstant("2026-10-26T08:00:00Z"), "Europe/Berlin"))
        assertEquals("20261231T225959Z", Zones.basicUtc(Zones.toInstant(LocalDateTime(LocalDate(2026, 12, 31), 23, 59, 59), "Europe/Berlin")))
        assertTrue(Zones.isKnown("Asia/Kolkata"))
        assertTrue(!Zones.isKnown("Mars/Olympus"))
    }
}

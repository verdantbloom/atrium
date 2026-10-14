package atrium.features.automations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RruleTest {
    private val start = "2026-10-14T08:30" // a Wednesday

    @Test
    fun buildsRulesFromControls() {
        assertEquals("FREQ=DAILY", Rrule.build(RepeatRule(freq = Freq.Daily)))
        assertEquals("FREQ=HOURLY;INTERVAL=2", Rrule.build(RepeatRule(freq = Freq.Hourly, interval = 2)))
        assertEquals(
            "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR",
            Rrule.build(RepeatRule(freq = Freq.Weekly, days = listOf(Weekday.Fri, Weekday.Mon, Weekday.Wed, Weekday.Tue, Weekday.Thu))),
        )
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=6", Rrule.build(RepeatRule(freq = Freq.Monthly, monthDay = -1, end = RuleEnd.Count, count = 6)))
        assertEquals(
            "FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1",
            Rrule.build(RepeatRule(freq = Freq.Monthly, monthlyBy = MonthlyBy.Weekday, nth = 1, nthDay = Weekday.Mon)),
        )
        assertEquals(
            "FREQ=YEARLY;UNTIL=20301231T235959",
            Rrule.build(RepeatRule(freq = Freq.Yearly, end = RuleEnd.Until, until = "2030-12-31")),
        )
        // An unreadable end date is left out rather than sent broken.
        assertEquals("FREQ=DAILY", Rrule.build(RepeatRule(end = RuleEnd.Until, until = "")))
    }

    @Test
    fun readsRulesBackIntoControls() {
        val weekdays = Rrule.parse("RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", start)
        assertEquals(Weekday.workdays, weekdays?.days)
        assertEquals(RulePreset.Weekdays, Rrule.presetOf(weekdays!!))
        assertEquals(RulePreset.Weekly, Rrule.presetOf(Rrule.parse("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TU,WE,TH,FR", start)!!))

        val firstMonday = Rrule.parse("FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1", start)!!
        assertEquals(MonthlyBy.Weekday, firstMonday.monthlyBy)
        assertEquals(1, firstMonday.nth)
        assertEquals(Weekday.Mon, firstMonday.nthDay)
        // The ordinal form of the same rule.
        val lastFriday = Rrule.parse("freq=monthly;byday=-1FR", start)!!
        assertEquals(-1, lastFriday.nth)
        assertEquals(Weekday.Fri, lastFriday.nthDay)
        // A monthly rule without a day takes the start's day.
        assertEquals(14, Rrule.parse("FREQ=MONTHLY", start)?.monthDay)

        assertEquals(RuleEnd.Count, Rrule.parse("FREQ=DAILY;COUNT=3", start)?.end)
        val until = Rrule.parse("FREQ=DAILY;UNTIL=20261231T235959", start)!!
        assertEquals(RuleEnd.Until, until.end)
        assertEquals("2026-12-31", until.until)
        assertEquals("2026-12-31", Rrule.parse("FREQ=DAILY;UNTIL=20261231", start)?.until)
    }

    @Test
    fun rulesTheControlsCannotShowStayCustom() {
        assertNull(Rrule.parse("FREQ=DAILY;BYHOUR=8,18;BYMINUTE=0", start))
        assertNull(Rrule.parse("FREQ=MINUTELY", start))
        assertNull(Rrule.parse("FREQ=WEEKLY;BYDAY=XX", start))
        assertNull(Rrule.parse("FREQ=DAILY;COUNT=3;UNTIL=20261231", start))
        assertNull(Rrule.parse("FREQ=DAILY;UNTIL=20261231T120000Z", start))
        assertNull(Rrule.parse("FREQ=DAILY;FREQ=WEEKLY", start))
        assertNull(Rrule.parse("FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1", start))
        assertNull(Rrule.parse("", start))
    }

    @Test
    fun roundTripsWhatItBuilds() {
        val rules =
            listOf(
                RepeatRule(freq = Freq.Hourly, interval = 3),
                RepeatRule(freq = Freq.Weekly, interval = 2, days = listOf(Weekday.Mon, Weekday.Thu), end = RuleEnd.Count, count = 4),
                RepeatRule(freq = Freq.Monthly, monthlyBy = MonthlyBy.Weekday, nth = -1, nthDay = Weekday.Fri),
                RepeatRule(freq = Freq.Monthly, monthDay = 31, end = RuleEnd.Until, until = "2027-06-30"),
            )
        for (r in rules) assertEquals(r, Rrule.parse(Rrule.build(r), start))
    }

    @Test
    fun describesRulesInWords() {
        assertEquals("Every weekday at 08:30", Rrule.describe(RepeatRule(freq = Freq.Weekly, days = Weekday.workdays), start))
        assertEquals("Every day at 08:30", Rrule.describe(RepeatRule(freq = Freq.Daily), start))
        assertEquals("Every 2 hours from 08:30", Rrule.describe(RepeatRule(freq = Freq.Hourly, interval = 2), start))
        assertEquals(
            "Every 2 weeks on Mon, Thu at 08:30, 4 times",
            Rrule.describe(RepeatRule(freq = Freq.Weekly, interval = 2, days = listOf(Weekday.Thu, Weekday.Mon), end = RuleEnd.Count, count = 4), start),
        )
        // A weekly rule without days runs on the start's weekday.
        assertEquals("Every week on Wednesday at 08:30", Rrule.describe(RepeatRule(freq = Freq.Weekly), start))
        assertEquals(
            "Every month on the first Monday at 08:30",
            Rrule.describe(RepeatRule(freq = Freq.Monthly, monthlyBy = MonthlyBy.Weekday, nth = 1, nthDay = Weekday.Mon), start),
        )
        assertEquals("Every month on the last day at 08:30", Rrule.describe(RepeatRule(freq = Freq.Monthly, monthDay = -1), start))
        assertEquals(
            "Every year on Oct 14 at 08:30, until Dec 31, 2030",
            Rrule.describe(RepeatRule(freq = Freq.Yearly, end = RuleEnd.Until, until = "2030-12-31"), start),
        )
        assertEquals("Custom rule: FREQ=DAILY;BYHOUR=8,18", Rrule.describeText("rrule:freq=daily;byhour=8,18", start))
    }

    @Test
    fun presetsKeepTheEndAndUseTheStart() {
        val kept = RepeatRule(end = RuleEnd.Count, count = 5)
        val weekly = Rrule.forPreset(RulePreset.Weekly, start, kept)!!
        assertEquals(listOf(Weekday.Wed), weekly.days)
        assertEquals(RuleEnd.Count, weekly.end)
        assertEquals(5, weekly.count)
        assertEquals(14, Rrule.forPreset(RulePreset.Monthly, start)?.monthDay)
        assertEquals(Weekday.workdays, Rrule.forPreset(RulePreset.Weekdays, start)?.days)
        assertNull(Rrule.forPreset(RulePreset.Custom, start))
    }
}

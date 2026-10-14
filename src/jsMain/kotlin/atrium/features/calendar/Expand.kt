package atrium.features.calendar

/** One expanded occurrence: its local start in the series' zone and, for timed series, its instant. */
data class Occurrence(
    val local: LocalDateTime,
    /** Epoch ms of the start (timed), or of 00:00 of the date in the zone (all-day). */
    val instant: Double,
)

/**
 * Expands a recurrence rule the way the server does (features/calendar.md rule 6, RFC 5545 §3.3.10 with the
 * supported parts): in the series' time zone, the start is always the first occurrence and counts towards `COUNT`,
 * dates that do not exist are skipped, local times in a gap move forward, ambiguous ones take the earlier instant.
 * The editor uses it to preview the next dates of a rule; unit tests compare it with the server's answers.
 */
object Expand {
    private const val MAX_YEAR = 9998
    private const val MAX_EMPTY_PERIODS = 5000

    /**
     * Occurrences of [rule] for a series starting at [start] (local, in [zone]), in order, at most [limit], none
     * starting at or after [before] (epoch ms) when given. For [allDay] series only the date of [start] matters.
     */
    fun occurrences(
        rule: Rrule,
        start: LocalDateTime,
        zone: String,
        allDay: Boolean,
        limit: Int = 100,
        before: Double? = null,
    ): List<Occurrence> {
        val dtstart = if (allDay) LocalDateTime(start.date, 0, 0) else start
        val until = rule.end as? RuleEnd.Until
        val untilDay = if (allDay) until?.let { LocalDate.parse(it.value) } else null
        val untilAt = if (!allDay) until?.let { untilInstant(it.value) } else null
        val count = (rule.end as? RuleEnd.Count)?.count
        val out = mutableListOf<Occurrence>()

        // false: stop expanding.
        fun add(ldt: LocalDateTime): Boolean {
            val at = Zones.toInstant(ldt, zone)
            if (untilDay != null && ldt.date > untilDay) return false
            if (untilAt != null && at > untilAt) return false
            if (before != null && at >= before) return false
            out += Occurrence(ldt, at)
            return out.size < limit && (count == null || out.size < count)
        }

        if (!add(dtstart)) return out
        val startDate = dtstart.date
        val wkst = rule.wkst ?: Weekday.MO
        val weekStart = startDate.startOfWeek(wkst)
        var k = 0
        var empty = 0
        while (true) {
            val candidates = candidates(rule, k, startDate, weekStart) ?: return out
            if (candidates.isEmpty()) {
                if (++empty > MAX_EMPTY_PERIODS) return out
            } else {
                empty = 0
            }
            for (d in candidates) {
                val ldt = LocalDateTime(d, dtstart.hour, dtstart.minute, dtstart.second)
                if (ldt <= dtstart) continue
                if (!add(ldt)) return out
            }
            k++
        }
    }

    /** Candidate dates of period [k] in order, or null past the supported range. */
    private fun candidates(
        rule: Rrule,
        k: Int,
        startDate: LocalDate,
        weekStart: LocalDate,
    ): List<LocalDate>? {
        val step = k * rule.interval
        return when (rule.freq) {
            Freq.DAILY -> {
                val d = startDate.plusDays(step)
                if (d.year > MAX_YEAR) return null
                if (matchesMonth(rule, d) && matchesMonthDay(rule, d) && matchesDay(rule, d)) listOf(d) else emptyList()
            }

            Freq.WEEKLY -> {
                val start = weekStart.plusDays(step * 7)
                if (start.year > MAX_YEAR) return null
                val days =
                    if (rule.byDay.isEmpty()) {
                        listOf(start.plusDays((startDate.weekday.iso - start.weekday.iso).mod(7)))
                    } else {
                        (0..6).map { start.plusDays(it) }.filter { d -> rule.byDay.any { it.day == d.weekday } }
                    }
                days.filter { matchesMonth(rule, it) }
            }

            Freq.MONTHLY -> {
                val first = startDate.firstOfMonth().plusMonths(step)
                if (first.year > MAX_YEAR) return null
                if (rule.byMonth.isNotEmpty() && first.month !in rule.byMonth) return emptyList()
                daysInMonth(rule, first.year, first.month, startDate, inYear = false)
            }

            Freq.YEARLY -> {
                val year = startDate.year + step
                if (year > MAX_YEAR) return null
                yearly(rule, year, startDate)
            }
        }
    }

    private fun yearly(
        rule: Rrule,
        year: Int,
        startDate: LocalDate,
    ): List<LocalDate> {
        if (rule.byMonth.isNotEmpty()) return rule.byMonth.sorted().flatMap { daysInMonth(rule, year, it, startDate, inYear = false) }
        if (rule.byMonthDay.isNotEmpty()) return (1..12).flatMap { daysInMonth(rule, year, it, startDate, inYear = true) }
        if (rule.byDay.isNotEmpty()) {
            val first = LocalDate(year, 1, 1)
            val length = if (LocalDate.isLeap(year)) 366 else 365
            return (0 until length).map { first.plusDays(it) }.filter { d -> rule.byDay.any { matchesNth(d, it, inYear = true) } }
        }
        return listOfNotNull(LocalDate.of(year, startDate.month, startDate.day))
    }

    /** Dates of one month: `BYMONTHDAY` (limited by `BYDAY`), else `BYDAY`, else the start's day of month. */
    private fun daysInMonth(
        rule: Rrule,
        year: Int,
        month: Int,
        startDate: LocalDate,
        inYear: Boolean,
    ): List<LocalDate> {
        val len = LocalDate.lengthOfMonth(year, month)
        if (rule.byMonthDay.isNotEmpty()) {
            return rule.byMonthDay
                .mapNotNull { d ->
                    val day = if (d > 0) d else len + 1 + d
                    if (day in 1..len) LocalDate(year, month, day) else null
                }.distinct()
                .sorted()
                .filter { d -> rule.byDay.isEmpty() || rule.byDay.any { matchesNth(d, it, inYear) } }
        }
        if (rule.byDay.isNotEmpty()) {
            return (1..len).map { LocalDate(year, month, it) }.filter { d -> rule.byDay.any { matchesNth(d, it, inYear = false) } }
        }
        return listOfNotNull(LocalDate.of(year, month, startDate.day))
    }

    /** True when [d] is the [w] weekday (`1MO`, `-1FR`, or any `MO`) of its month, or of its year when [inYear]. */
    private fun matchesNth(
        d: LocalDate,
        w: ByDay,
        inYear: Boolean,
    ): Boolean {
        if (d.weekday != w.day) return false
        val n = w.n ?: return true
        val (index, total) =
            if (inYear) {
                val dayOfYear = d.epochDay - LocalDate(d.year, 1, 1).epochDay + 1
                val last = LocalDate(d.year, 12, 31)
                val lastSame = last.plusDays(-((last.weekday.iso - w.day.iso).mod(7)))
                val lastOfYear = lastSame.epochDay - LocalDate(d.year, 1, 1).epochDay + 1
                ((dayOfYear - 1) / 7 + 1) to ((lastOfYear - 1) / 7 + 1)
            } else {
                val last = LocalDate(d.year, d.month, LocalDate.lengthOfMonth(d.year, d.month))
                val lastSame = last.plusDays(-((last.weekday.iso - w.day.iso).mod(7)))
                ((d.day - 1) / 7 + 1) to ((lastSame.day - 1) / 7 + 1)
            }
        return if (n > 0) index == n else index == total + 1 + n
    }

    private fun matchesMonth(
        rule: Rrule,
        d: LocalDate,
    ) = rule.byMonth.isEmpty() || d.month in rule.byMonth

    private fun matchesMonthDay(
        rule: Rrule,
        d: LocalDate,
    ): Boolean {
        if (rule.byMonthDay.isEmpty()) return true
        val len = LocalDate.lengthOfMonth(d.year, d.month)
        return rule.byMonthDay.any { (if (it > 0) it else len + 1 + it) == d.day }
    }

    private fun matchesDay(
        rule: Rrule,
        d: LocalDate,
    ) = rule.byDay.isEmpty() || rule.byDay.any { it.day == d.weekday }
}

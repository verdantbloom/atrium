package atrium.features.calendar

import kotlin.js.Date
import kotlin.math.floor

/** Days of the week in ISO order (Monday = 1), with their RRULE codes. */
enum class Weekday(
    val code: String,
    val iso: Int,
) {
    MO("MO", 1),
    TU("TU", 2),
    WE("WE", 3),
    TH("TH", 4),
    FR("FR", 5),
    SA("SA", 6),
    SU("SU", 7),
    ;

    companion object {
        fun ofIso(iso: Int): Weekday = entries[(iso - 1).mod(7)]

        fun ofCode(code: String): Weekday? = entries.firstOrNull { it.code == code }
    }
}

/** A calendar date without a zone (proleptic Gregorian), as `YYYY-MM-DD` on the wire. */
data class LocalDate(
    val year: Int,
    val month: Int,
    val day: Int,
) : Comparable<LocalDate> {
    /** Days since 1970-01-01. */
    val epochDay: Int get() = daysFromCivil(year, month, day)

    val weekday: Weekday get() = Weekday.ofIso((epochDay + 3).mod(7) + 1)

    fun plusDays(n: Int): LocalDate = ofEpochDay(epochDay + n)

    /** Same day `n` months later, clamped to the month's last day. */
    fun plusMonths(n: Int): LocalDate {
        val total = year * 12 + (month - 1) + n
        val y = floor(total / 12.0).toInt()
        val m = total - y * 12 + 1
        return LocalDate(y, m, minOf(day, lengthOfMonth(y, m)))
    }

    fun firstOfMonth(): LocalDate = LocalDate(year, month, 1)

    /** The first day of this date's week, weeks starting on [start]. */
    fun startOfWeek(start: Weekday = Weekday.MO): LocalDate = plusDays(-((weekday.iso - start.iso).mod(7)))

    override fun compareTo(other: LocalDate): Int = epochDay.compareTo(other.epochDay)

    override fun toString(): String = "${pad(year, 4)}-${pad(month)}-${pad(day)}"

    /** `YYYYMMDD` (RRULE `UNTIL` of all-day events). */
    fun basic(): String = "${pad(year, 4)}${pad(month)}${pad(day)}"

    companion object {
        fun ofEpochDay(days: Int): LocalDate {
            // Howard Hinnant's civil_from_days.
            val z = days + 719468
            val era = (if (z >= 0) z else z - 146096) / 146097
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = doy - (153 * mp + 2) / 5 + 1
            val m = if (mp < 10) mp + 3 else mp - 9
            val y = yoe + era * 400 + if (m <= 2) 1 else 0
            return LocalDate(y, m, d)
        }

        /** `YYYY-MM-DD` or `YYYYMMDD`; null when it is not a real date. */
        fun parse(text: String): LocalDate? {
            val m = Regex("^(\\d{4})-?(\\d{2})-?(\\d{2})$").find(text.trim()) ?: return null
            val (y, mo, d) = m.destructured
            return of(y.toInt(), mo.toInt(), d.toInt())
        }

        fun of(
            year: Int,
            month: Int,
            day: Int,
        ): LocalDate? = if (month in 1..12 && day in 1..lengthOfMonth(year, month)) LocalDate(year, month, day) else null

        fun isLeap(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

        fun lengthOfMonth(
            year: Int,
            month: Int,
        ): Int =
            when (month) {
                2 -> if (isLeap(year)) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }

        private fun daysFromCivil(
            y0: Int,
            m: Int,
            d: Int,
        ): Int {
            val y = if (m <= 2) y0 - 1 else y0
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }
    }
}

/** A wall-clock time on a date, without a zone. */
data class LocalDateTime(
    val date: LocalDate,
    val hour: Int,
    val minute: Int,
    val second: Int = 0,
) : Comparable<LocalDateTime> {
    /** Milliseconds as if this wall time were UTC (used for arithmetic and as a sort key). */
    val asUtcMs: Double get() = date.epochDay * DAY_MS + ((hour * 60 + minute) * 60 + second) * 1000.0

    val minuteOfDay: Int get() = hour * 60 + minute

    override fun compareTo(other: LocalDateTime): Int = asUtcMs.compareTo(other.asUtcMs)

    /** `HH:MM`. */
    fun hm(): String = "${pad(hour)}:${pad(minute)}"

    override fun toString(): String = "${date}T${pad(hour)}:${pad(minute)}:${pad(second)}"

    companion object {
        fun ofUtcMs(ms: Double): LocalDateTime {
            val days = floor(ms / DAY_MS).toInt()
            val rest = ((ms - days * DAY_MS) / 1000).toInt()
            return LocalDateTime(LocalDate.ofEpochDay(days), rest / 3600, rest / 60 % 60, rest % 60)
        }
    }
}

const val DAY_MS = 86_400_000.0
const val MINUTE_MS = 60_000.0

internal fun pad(
    n: Int,
    width: Int = 2,
): String = n.toString().padStart(width, '0')

/**
 * IANA time zones through the browser's `Intl` (the same tz database rules the server applies): offsets, wall time of an
 * instant, and the instant of a wall time with the spec's rules for gaps (moved forward by the gap's length) and
 * overlaps (the earlier instant), features/calendar.md rule 6.
 */
object Zones {
    private val formatters = mutableMapOf<String, dynamic>()

    /** The browser's zone (the one the views show times in). */
    fun local(): String = js("Intl.DateTimeFormat().resolvedOptions().timeZone").unsafeCast<String?>() ?: "UTC"

    /** Every zone name the browser knows, for pickers; the server checks the name on save. */
    fun all(): List<String> {
        val names = mutableListOf<String>()
        try {
            val list: dynamic = js("(typeof Intl.supportedValuesOf === 'function') ? Intl.supportedValuesOf('timeZone') : []")
            val n = list.length as Int
            for (i in 0 until n) names += list[i] as String
        } catch (_: Throwable) {
        }
        if ("UTC" !in names) names.add(0, "UTC")
        return names
    }

    /** Whether the browser knows [zone]. */
    fun isKnown(zone: String): Boolean = zone.isNotBlank() && runCatching { formatter(zone) }.isSuccess

    private fun formatter(zone: String): dynamic =
        formatters.getOrPut(zone) {
            val options: dynamic = js("({})")
            options.timeZone = zone
            options.hourCycle = "h23"
            options.year = "numeric"
            options.month = "numeric"
            options.day = "numeric"
            options.hour = "numeric"
            options.minute = "numeric"
            options.second = "numeric"
            val ctor: dynamic = js("Intl.DateTimeFormat")
            js("new ctor('en-US', options)")
        }

    /** The wall time of [epochMs] in [zone]. */
    fun toLocal(
        epochMs: Double,
        zone: String,
    ): LocalDateTime {
        val parts: dynamic = formatter(zone).formatToParts(Date(epochMs))
        var y = 1970
        var mo = 1
        var d = 1
        var h = 0
        var mi = 0
        var s = 0
        val n = parts.length as Int
        for (i in 0 until n) {
            val p = parts[i]
            val v = (p.value as String).toIntOrNull() ?: continue
            when (p.type as String) {
                "year" -> y = v
                "month" -> mo = v
                "day" -> d = v
                "hour" -> h = v % 24
                "minute" -> mi = v
                "second" -> s = v
            }
        }
        return LocalDateTime(LocalDate(y, mo, d), h, mi, s)
    }

    /** UTC offset of [zone] at [epochMs], in minutes (Berlin in summer: 120). */
    fun offsetMinutes(
        epochMs: Double,
        zone: String,
    ): Int {
        val whole = floor(epochMs / 1000) * 1000
        return ((toLocal(whole, zone).asUtcMs - whole) / MINUTE_MS).toInt()
    }

    /** The instant of a wall time in [zone]: a time in a gap moves forward by the gap; an ambiguous one is the earlier. */
    fun toInstant(
        local: LocalDateTime,
        zone: String,
    ): Double {
        val t = local.asUtcMs
        val before = offsetMinutes(t - DAY_MS, zone)
        val after = offsetMinutes(t + DAY_MS, zone)
        val matches =
            listOf(before, after).distinct().map { t - it * MINUTE_MS }.filter { toLocal(it, zone) == local }
        if (matches.isNotEmpty()) return matches.min()
        // In a gap (spring forward): the offset before the gap puts it the gap's length later.
        return t - before * MINUTE_MS
    }

    /** RFC 3339 with the zone's offset at that instant: `2026-10-19T09:00:00+02:00`. */
    fun isoWithOffset(
        epochMs: Double,
        zone: String,
    ): String {
        val local = toLocal(epochMs, zone)
        val off = offsetMinutes(epochMs, zone)
        val sign = if (off < 0) "-" else "+"
        val a = kotlin.math.abs(off)
        return "${local}$sign${pad(a / 60)}:${pad(a % 60)}"
    }

    /** RFC 3339 in UTC with milliseconds, as the server returns instants: `2026-10-19T07:00:00.000Z`. */
    fun isoUtc(epochMs: Double): String = Date(epochMs).toISOString()

    /** `20261231T225959Z` (RRULE `UNTIL` of timed events). */
    fun basicUtc(epochMs: Double): String {
        val u = LocalDateTime.ofUtcMs(floor(epochMs / 1000) * 1000)
        return "${u.date.basic()}T${pad(u.hour)}${pad(u.minute)}${pad(u.second)}Z"
    }

    /** Parse an RFC 3339 instant (any offset); NaN when unreadable. */
    fun parseInstant(iso: String?): Double = if (iso.isNullOrBlank()) Double.NaN else Date.parse(iso)
}

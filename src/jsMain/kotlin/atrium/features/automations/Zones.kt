package atrium.features.automations

import kotlin.js.Date
import kotlin.math.floor
import kotlin.math.round

/**
 * IANA time zones through the browser's `Intl` (names and DST rules come from the browser). Local date-times are
 * `YYYY-MM-DDTHH:mm` strings without an offset, as the server's `schedule.start`; instants are RFC 3339 UTC strings.
 */
object Zones {
    private val intl: dynamic get() = js("Intl")
    private val jsDate: dynamic get() = js("Date")
    private val formats = HashMap<String, dynamic>()
    private val localPattern = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$""")
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val weekdays = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    /** The browser's own time zone (`Europe/Berlin`), or `UTC`. */
    fun browser(): String =
        try {
            (intl.DateTimeFormat().resolvedOptions().timeZone as? String)?.takeIf { it.isNotBlank() } ?: "UTC"
        } catch (_: Throwable) {
            "UTC"
        }

    /** Every zone the browser knows, sorted, always with `UTC` and [extra] (the stored zone of an automation). */
    fun all(extra: String? = null): List<String> {
        val known =
            try {
                (intl.supportedValuesOf("timeZone") as Array<String>).toList()
            } catch (_: Throwable) {
                emptyList()
            }
        return (known + listOfNotNull("UTC", browser(), extra?.takeIf { it.isNotBlank() })).distinct().sorted()
    }

    /** The browser can read [tz] as a time zone. */
    fun isKnown(tz: String): Boolean = tz.isNotBlank() && runCatching { format(tz) }.isSuccess

    private fun format(tz: String): dynamic =
        formats.getOrPut(tz) {
            val o: dynamic = js("({})")
            o.timeZone = tz
            o.hourCycle = "h23"
            o.year = "numeric"
            o.month = "2-digit"
            o.day = "2-digit"
            o.hour = "2-digit"
            o.minute = "2-digit"
            o.second = "2-digit"
            o.weekday = "short"
            o.timeZoneName = "short"
            intl.DateTimeFormat("en-US", o)
        }

    private class Parts(
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
        val second: Int,
        val weekday: String,
        val zoneName: String,
    )

    private fun parts(
        epochMs: Double,
        tz: String,
    ): Parts {
        val list = format(tz).formatToParts(Date(epochMs)).unsafeCast<Array<dynamic>>()
        val map = HashMap<String, String>()
        for (p in list) map[p.type as String] = p.value as String

        fun num(key: String) = map[key]?.toIntOrNull() ?: 0
        return Parts(
            num("year"),
            num("month"),
            num("day"),
            num("hour") % 24,
            num("minute"),
            num("second"),
            map["weekday"] ?: "",
            map["timeZoneName"] ?: tz,
        )
    }

    private fun utc(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
    ): Double = jsDate.UTC(year, month - 1, day, hour, minute, second).unsafeCast<Double>()

    /** How far [tz] is ahead of UTC at the instant, in minutes (Berlin in summer: 120; New York in winter: -300). */
    fun offsetMinutes(
        epochMs: Double,
        tz: String,
    ): Int {
        val p = parts(epochMs, tz)
        val wall = utc(p.year, p.month, p.day, p.hour, p.minute, p.second)
        return round((wall - floor(epochMs / 1000) * 1000) / 60_000).toInt()
    }

    /** The wall-clock reading of [epochMs] in [tz] as `YYYY-MM-DDTHH:mm`. */
    fun localAt(
        epochMs: Double,
        tz: String,
    ): String {
        val p = parts(epochMs, tz)
        return "${p.year.toString().padStart(4, '0')}-${two(p.month)}-${two(p.day)}T${two(p.hour)}:${two(p.minute)}"
    }

    /** [iso] (an instant) read in [tz] as `YYYY-MM-DDTHH:mm`, or "" when it can't be read. */
    fun localOf(
        iso: String,
        tz: String,
    ): String {
        val ms = Date.parse(iso)
        return if (ms.isNaN()) "" else runCatching { localAt(ms, tz) }.getOrDefault("")
    }

    /**
     * The instant of the local date-time [local] in [tz] as epoch milliseconds, the way the server reads schedules: a
     * time skipped by a DST change moves forward by the gap; a time that occurs twice is the first one. Null when
     * [local] is not `YYYY-MM-DDTHH:mm` or [tz] is unknown.
     */
    fun toEpochMs(
        local: String,
        tz: String,
    ): Double? {
        val m = localPattern.matchEntire(local) ?: return null
        val (y, mo, d, h, mi) = m.destructured
        if (mo.toInt() !in 1..12 || d.toInt() !in 1..31 || h.toInt() > 23 || mi.toInt() > 59) return null
        if (!isKnown(tz)) return null
        val naive = utc(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt())
        if (naive.isNaN()) return null
        val day = 86_400_000.0
        val before = offsetMinutes(naive - day, tz)
        val after = offsetMinutes(naive + day, tz)
        val candidates = listOf(naive - before * 60_000.0, naive - after * 60_000.0).distinct().filter { localAt(it, tz) == local }
        // Skipped by a DST change: none matches; the offset before the gap moves it forward by the gap.
        return candidates.minOrNull() ?: (naive - before * 60_000.0)
    }

    /** [toEpochMs] as an RFC 3339 UTC instant (`2026-10-15T06:30:00.000Z`). */
    fun toInstant(
        local: String,
        tz: String,
    ): String? = toEpochMs(local, tz)?.let { Date(it).toISOString() }

    /** "Thu Oct 15, 2026 · 08:30" for an instant read in [tz] ([withZone] adds the zone's short name: "EST", "GMT+2"). */
    fun describe(
        iso: String,
        tz: String,
        withZone: Boolean = false,
    ): String {
        val ms = Date.parse(iso)
        if (ms.isNaN() || !isKnown(tz)) return iso
        val p = parts(ms, tz)
        val base = "${p.weekday} ${months[(p.month - 1).coerceIn(0, 11)]} ${p.day}, ${p.year} · ${two(p.hour)}:${two(p.minute)}"
        return if (withZone) "$base ${p.zoneName}" else base
    }

    /** "Thu Oct 15, 2026 · 08:30" for a local date-time as typed (no zone involved). */
    fun describeLocal(local: String): String {
        val m = localPattern.matchEntire(local) ?: return local
        val (y, mo, d, h, mi) = m.destructured
        val wd = weekdayOf(y.toInt(), mo.toInt(), d.toInt())
        return "${weekdays[wd]} ${months[(mo.toInt() - 1).coerceIn(0, 11)]} ${d.toInt()}, $y · $h:$mi"
    }

    /** The day of the week of a calendar date: 0 = Sunday … 6 = Saturday. */
    fun weekdayOf(
        year: Int,
        month: Int,
        day: Int,
    ): Int {
        val ms = utc(year, month, day, 12, 0)
        return Date(ms).getUTCDay()
    }

    /** Today's date in [tz] at [time] (`HH:mm`), `days` later, as `YYYY-MM-DDTHH:mm`. */
    fun todayAt(
        tz: String,
        time: String,
        days: Int = 0,
        nowMs: Double = Date.now(),
    ): String {
        val zone = if (isKnown(tz)) tz else "UTC"
        val date = localAt(nowMs + days * 86_400_000.0, zone).substringBefore('T')
        return "${date}T$time"
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')
}

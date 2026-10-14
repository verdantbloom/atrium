package atrium.features.automations

/** How often a repeating schedule runs (the RRULE `FREQ`; the server refuses anything finer than hourly). */
enum class Freq(
    val api: String,
    val unit: String,
) {
    Hourly("HOURLY", "hour"),
    Daily("DAILY", "day"),
    Weekly("WEEKLY", "week"),
    Monthly("MONTHLY", "month"),
    Yearly("YEARLY", "year"),
}

/** RRULE weekday codes, Monday first. */
enum class Weekday(
    val code: String,
    val short: String,
    val long: String,
) {
    Mon("MO", "Mon", "Monday"),
    Tue("TU", "Tue", "Tuesday"),
    Wed("WE", "Wed", "Wednesday"),
    Thu("TH", "Thu", "Thursday"),
    Fri("FR", "Fri", "Friday"),
    Sat("SA", "Sat", "Saturday"),
    Sun("SU", "Sun", "Sunday"),
    ;

    companion object {
        val workdays = listOf(Mon, Tue, Wed, Thu, Fri)

        fun of(code: String): Weekday? = entries.firstOrNull { it.code == code }

        /** From `Date.getDay()` numbering (0 = Sunday). */
        fun ofJs(day: Int): Weekday = if (day == 0) Sun else entries[(day - 1).coerceIn(0, 6)]
    }
}

/** A monthly rule runs on a day of the month (the 15th, the last day) or on a weekday (the first Monday). */
enum class MonthlyBy { MonthDay, Weekday }

/** When a repeating schedule stops. */
enum class RuleEnd { Never, Count, Until }

/**
 * A recurrence the editor can show as controls. Times of day come from the schedule's start (DTSTART), so the rule
 * itself holds only the pattern. Anything else (several times a day, `BYMONTH`, ...) is a custom rule edited as text.
 */
data class RepeatRule(
    val freq: Freq = Freq.Daily,
    val interval: Int = 1,
    /** Weekly: the days it runs on (empty = the start's weekday). */
    val days: List<Weekday> = emptyList(),
    val monthlyBy: MonthlyBy = MonthlyBy.MonthDay,
    /** Monthly by day: 1–31, or -1 for the last day. */
    val monthDay: Int = 1,
    /** Monthly by weekday: 1–4, or -1 for the last one. */
    val nth: Int = 1,
    val nthDay: Weekday = Weekday.Mon,
    val end: RuleEnd = RuleEnd.Never,
    val count: Int = 10,
    /** The last day it may run, `YYYY-MM-DD` (local). */
    val until: String = "",
)

/** The presets of the "Repeats" select; [Custom] edits the rule as text. */
enum class RulePreset(
    val label: String,
) {
    Hourly("Every few hours"),
    Daily("Daily"),
    Weekdays("Every weekday (Mon–Fri)"),
    Weekly("Weekly"),
    Monthly("Monthly"),
    Yearly("Yearly"),
    Custom("Custom rule (RRULE)"),
}

/** RFC 5545 recurrence rules for automations: build, read back into a [RepeatRule], describe in words. */
object Rrule {
    private val datePattern = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")
    private val untilPattern = Regex("""^(\d{4})(\d{2})(\d{2})(T235959)?$""")
    private val ordinalDay = Regex("""^([+-]?\d)?([A-Z]{2})$""")
    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** [text] without an `RRULE:` prefix, spaces and a trailing `;`, upper case. */
    fun normalize(text: String): String =
        text
            .trim()
            .uppercase()
            .removePrefix("RRULE:")
            .replace(" ", "")
            .trimEnd(';')

    /** The RRULE value of [rule] (`FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR`). */
    fun build(rule: RepeatRule): String {
        val parts = mutableListOf("FREQ=${rule.freq.api}")
        if (rule.interval > 1) parts += "INTERVAL=${rule.interval}"
        when (rule.freq) {
            Freq.Weekly -> {
                if (rule.days.isNotEmpty()) parts += "BYDAY=" + Weekday.entries.filter { it in rule.days }.joinToString(",") { it.code }
            }

            Freq.Monthly -> {
                if (rule.monthlyBy == MonthlyBy.MonthDay) {
                    parts += "BYMONTHDAY=${rule.monthDay}"
                } else {
                    parts += "BYDAY=${rule.nthDay.code}"
                    parts += "BYSETPOS=${rule.nth}"
                }
            }

            else -> {}
        }
        when (rule.end) {
            RuleEnd.Never -> {}

            RuleEnd.Count -> {
                parts += "COUNT=${rule.count}"
            }

            RuleEnd.Until -> {
                if (datePattern.matches(rule.until)) parts += "UNTIL=${rule.until.replace("-", "")}T235959"
            }
        }
        return parts.joinToString(";")
    }

    /**
     * [text] as a [RepeatRule] the controls can show, or null when it uses something they can't (then it stays a
     * custom rule). [start] (`YYYY-MM-DDTHH:mm`) fills in what the rule leaves to DTSTART (the day of a monthly rule).
     */
    fun parse(
        text: String,
        start: String,
    ): RepeatRule? {
        val value = normalize(text)
        if (value.isEmpty()) return null
        val map = LinkedHashMap<String, String>()
        for (part in value.split(';')) {
            val key = part.substringBefore('=', "")
            val v = part.substringAfter('=', "")
            if (key.isEmpty() || v.isEmpty() || key in map) return null
            map[key] = v
        }
        val freq = Freq.entries.firstOrNull { it.api == map["FREQ"] } ?: return null
        val known = setOf("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "BYSETPOS", "COUNT", "UNTIL")
        if (map.keys.any { it !in known }) return null
        val interval = map["INTERVAL"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 1 } ?: return null } ?: 1
        var rule = RepeatRule(freq = freq, interval = interval)
        val byDay = map["BYDAY"]?.split(',')
        val byMonthDay = map["BYMONTHDAY"]
        val bySetPos = map["BYSETPOS"]
        when (freq) {
            Freq.Weekly -> {
                if (byMonthDay != null || bySetPos != null) return null
                val days = byDay?.map { Weekday.of(it) ?: return null }?.distinct() ?: emptyList()
                rule = rule.copy(days = days)
            }

            Freq.Monthly -> {
                when {
                    byMonthDay != null -> {
                        if (byDay != null || bySetPos != null) return null
                        val d = byMonthDay.toIntOrNull() ?: return null
                        if (d != -1 && d !in 1..31) return null
                        rule = rule.copy(monthlyBy = MonthlyBy.MonthDay, monthDay = d)
                    }

                    byDay != null -> {
                        if (byDay.size != 1) return null
                        val m = ordinalDay.matchEntire(byDay[0]) ?: return null
                        val day = Weekday.of(m.groupValues[2]) ?: return null
                        val prefix = m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull()
                        val pos = bySetPos?.toIntOrNull()
                        val nth =
                            when {
                                prefix != null && bySetPos == null -> prefix
                                prefix == null && pos != null -> pos
                                else -> return null
                            }
                        if (nth != -1 && nth !in 1..4) return null
                        rule = rule.copy(monthlyBy = MonthlyBy.Weekday, nth = nth, nthDay = day)
                    }

                    bySetPos != null -> {
                        return null
                    }

                    else -> {
                        rule = rule.copy(monthlyBy = MonthlyBy.MonthDay, monthDay = startDay(start) ?: return null)
                    }
                }
            }

            else -> {
                if (byDay != null || byMonthDay != null || bySetPos != null) return null
            }
        }
        val count = map["COUNT"]
        val until = map["UNTIL"]
        if (count != null && until != null) return null
        if (count != null) rule = rule.copy(end = RuleEnd.Count, count = count.toIntOrNull()?.takeIf { it >= 1 } ?: return null)
        if (until != null) {
            val m = untilPattern.matchEntire(until) ?: return null
            rule = rule.copy(end = RuleEnd.Until, until = "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}")
        }
        return rule
    }

    /** The preset that shows [rule] (`Weekdays` for weekly Monday to Friday). */
    fun presetOf(rule: RepeatRule): RulePreset =
        when (rule.freq) {
            Freq.Hourly -> RulePreset.Hourly
            Freq.Daily -> RulePreset.Daily
            Freq.Weekly -> if (rule.interval == 1 && rule.days == Weekday.workdays) RulePreset.Weekdays else RulePreset.Weekly
            Freq.Monthly -> RulePreset.Monthly
            Freq.Yearly -> RulePreset.Yearly
        }

    /** A fresh rule for [preset], keeping the end; the day comes from [start]. Null for [RulePreset.Custom]. */
    fun forPreset(
        preset: RulePreset,
        start: String,
        keep: RepeatRule = RepeatRule(),
    ): RepeatRule? {
        val base = RepeatRule(end = keep.end, count = keep.count, until = keep.until)
        val day = startDay(start)
        return when (preset) {
            RulePreset.Hourly -> base.copy(freq = Freq.Hourly, interval = if (keep.freq == Freq.Hourly) keep.interval else 2)
            RulePreset.Daily -> base.copy(freq = Freq.Daily)
            RulePreset.Weekdays -> base.copy(freq = Freq.Weekly, days = Weekday.workdays)
            RulePreset.Weekly -> base.copy(freq = Freq.Weekly, days = listOfNotNull(startWeekday(start)))
            RulePreset.Monthly -> base.copy(freq = Freq.Monthly, monthDay = day ?: 1, nthDay = startWeekday(start) ?: Weekday.Mon)
            RulePreset.Yearly -> base.copy(freq = Freq.Yearly)
            RulePreset.Custom -> null
        }
    }

    /** "Every weekday at 08:30", "Every 2 weeks on Mon, Wed at 09:00, 5 times", "Every month on the last Friday at 17:00". */
    fun describe(
        rule: RepeatRule,
        start: String,
    ): String {
        val time = start.substringAfter('T', "")
        val at = if (time.isNotEmpty()) " at $time" else ""
        val every = if (rule.interval == 1) "Every ${rule.freq.unit}" else "Every ${rule.interval} ${rule.freq.unit}s"
        val head =
            when (rule.freq) {
                Freq.Hourly -> {
                    if (time.isNotEmpty()) "$every from $time" else every
                }

                Freq.Daily -> {
                    "$every$at"
                }

                Freq.Weekly -> {
                    val days = rule.days.ifEmpty { listOfNotNull(startWeekday(start)) }
                    when {
                        rule.interval == 1 && days == Weekday.workdays -> "Every weekday$at"
                        rule.interval == 1 && days.size == 7 -> "Every day$at"
                        days.size == 1 -> "$every on ${days[0].long}$at"
                        else -> "$every on ${Weekday.entries.filter { it in days }.joinToString(", ") { it.short }}$at"
                    }
                }

                Freq.Monthly -> {
                    if (rule.monthlyBy == MonthlyBy.MonthDay) {
                        if (rule.monthDay == -1) "$every on the last day$at" else "$every on day ${rule.monthDay}$at"
                    } else {
                        "$every on the ${ordinal(rule.nth)} ${rule.nthDay.long}$at"
                    }
                }

                Freq.Yearly -> {
                    val date = datePattern.matchEntire(start.take(10))?.destructured
                    if (date != null) "$every on ${shortDate(date.toList().joinToString("-")).substringBefore(',')}$at" else "$every$at"
                }
            }
        val tail =
            when (rule.end) {
                RuleEnd.Never -> ""
                RuleEnd.Count -> if (rule.count == 1) ", once" else ", ${rule.count} times"
                RuleEnd.Until -> if (datePattern.matches(rule.until)) ", until ${shortDate(rule.until)}" else ""
            }
        return head + tail
    }

    /** [describe] for rule text, or "Custom rule: …" when the controls can't show it. */
    fun describeText(
        text: String,
        start: String,
    ): String = parse(text, start)?.let { describe(it, start) } ?: "Custom rule: ${normalize(text)}"

    /** "first", "second", "third", "fourth", "last". */
    fun ordinal(n: Int): String =
        when (n) {
            1 -> "first"
            2 -> "second"
            3 -> "third"
            4 -> "fourth"
            -1 -> "last"
            else -> "${n}th"
        }

    /** "Oct 14, 2026" for `2026-10-14`. */
    fun shortDate(date: String): String {
        val m = datePattern.matchEntire(date) ?: return date
        val (y, mo, d) = m.destructured
        return "${months[(mo.toInt() - 1).coerceIn(0, 11)]} ${d.toInt()}, $y"
    }

    /** The weekday of a `YYYY-MM-DD…` start, or null when it can't be read. */
    fun startWeekday(start: String): Weekday? {
        val m = datePattern.matchEntire(start.take(10)) ?: return null
        val (y, mo, d) = m.destructured
        return Weekday.ofJs(Zones.weekdayOf(y.toInt(), mo.toInt(), d.toInt()))
    }

    private fun startDay(start: String): Int? =
        datePattern
            .matchEntire(start.take(10))
            ?.groupValues
            ?.get(3)
            ?.toIntOrNull()
}

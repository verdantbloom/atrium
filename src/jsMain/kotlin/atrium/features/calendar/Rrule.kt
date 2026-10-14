package atrium.features.calendar

enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

/** A `BYDAY` entry: a weekday with an optional ordinal (`1MO`, `-1FR`). */
data class ByDay(
    val day: Weekday,
    val n: Int? = null,
) {
    override fun toString(): String = (n?.toString() ?: "") + day.code
}

/** Where a rule ends: never, after a date (`UNTIL`), or after a number of occurrences (`COUNT`). */
sealed interface RuleEnd {
    data object Never : RuleEnd

    data class Count(
        val count: Int,
    ) : RuleEnd

    /** [value] as on the wire: `YYYYMMDD` (all-day) or `YYYYMMDDTHHMMSSZ` (timed). */
    data class Until(
        val value: String,
    ) : RuleEnd
}

/**
 * An RFC 5545 RRULE value limited to what the server accepts (features/calendar.md rule 6): `FREQ` (daily, weekly,
 * monthly, yearly), `INTERVAL`, `COUNT` or `UNTIL`, `BYDAY`, `BYMONTHDAY`, `BYMONTH`, `WKST`.
 */
data class Rrule(
    val freq: Freq,
    val interval: Int = 1,
    val end: RuleEnd = RuleEnd.Never,
    val byDay: List<ByDay> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val wkst: Weekday? = null,
) {
    /** The value without `RRULE:`, parts in a fixed order. */
    fun format(): String =
        buildList {
            add("FREQ=${freq.name}")
            if (interval != 1) add("INTERVAL=$interval")
            if (byDay.isNotEmpty()) add("BYDAY=${byDay.joinToString(",")}")
            if (byMonthDay.isNotEmpty()) add("BYMONTHDAY=${byMonthDay.joinToString(",")}")
            if (byMonth.isNotEmpty()) add("BYMONTH=${byMonth.joinToString(",")}")
            if (wkst != null) add("WKST=${wkst.code}")
            when (end) {
                is RuleEnd.Count -> add("COUNT=${end.count}")
                is RuleEnd.Until -> add("UNTIL=${end.value}")
                RuleEnd.Never -> Unit
            }
        }.joinToString(";")

    companion object {
        private val PARTS = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "WKST")

        /**
         * Parse and check a rule the way the server does (rule 6). [allDay] decides the type `UNTIL` must have. Returns
         * the rule or the reason it would be refused (`unsupported_rrule`).
         */
        fun parse(
            text: String,
            allDay: Boolean? = null,
        ): RuleResult {
            val value = text.trim().removePrefix("RRULE:")
            if (value.isEmpty()) return RuleResult.Bad("The rule is empty.")
            if (value.length > 500) return RuleResult.Bad("The rule is longer than 500 characters.")
            val parts = mutableMapOf<String, String>()
            for (raw in value.removeSuffix(";").split(';')) {
                val eq = raw.indexOf('=')
                if (eq <= 0) return RuleResult.Bad("\"$raw\" is not NAME=value.")
                val name = raw.substring(0, eq).trim().uppercase()
                if (name !in PARTS) return RuleResult.Bad("$name is not supported.")
                if (name in parts) return RuleResult.Bad("$name appears twice.")
                val v = raw.substring(eq + 1).trim().uppercase()
                if (v.isEmpty()) return RuleResult.Bad("$name has no value.")
                parts[name] = v
            }
            val freq =
                parts["FREQ"]?.let { f -> Freq.entries.firstOrNull { it.name == f } ?: return RuleResult.Bad("FREQ=$f is not supported.") }
                    ?: return RuleResult.Bad("FREQ is required.")
            val interval =
                parts["INTERVAL"]?.let { it.toIntOrNull()?.takeIf { n -> n in 1..999 } ?: return RuleResult.Bad("INTERVAL must be 1–999.") }
                    ?: 1
            if ("COUNT" in parts && "UNTIL" in parts) return RuleResult.Bad("COUNT and UNTIL can't both be set.")
            val end =
                when {
                    "COUNT" in parts -> {
                        val c =
                            parts.getValue("COUNT").toIntOrNull()?.takeIf { it in 1..1000 }
                                ?: return RuleResult.Bad("COUNT must be 1–1000.")
                        RuleEnd.Count(c)
                    }

                    "UNTIL" in parts -> {
                        val u = parts.getValue("UNTIL")
                        val isDate = Regex("^\\d{8}$").matches(u) && LocalDate.parse(u) != null
                        val isUtc = Regex("^\\d{8}T\\d{6}Z$").matches(u) && LocalDate.parse(u.substring(0, 8)) != null
                        when {
                            !isDate && !isUtc -> return RuleResult.Bad("UNTIL=$u is not a date or a UTC date-time.")
                            allDay == true && !isDate -> return RuleResult.Bad("UNTIL must be a date for all-day events.")
                            allDay == false && !isUtc -> return RuleResult.Bad("UNTIL must be a UTC date-time (…Z) for timed events.")
                        }
                        RuleEnd.Until(u)
                    }

                    else -> {
                        RuleEnd.Never
                    }
                }
            val byDay = mutableListOf<ByDay>()
            parts["BYDAY"]?.let { list ->
                for (item in list.split(',')) {
                    val m =
                        Regex("^([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)$").find(item)
                            ?: return RuleResult.Bad("BYDAY=$item is not a weekday.")
                    val n =
                        m.groupValues[1]
                            .takeIf { it.isNotEmpty() }
                            ?.removePrefix("+")
                            ?.toInt()
                    if (n != null) {
                        if (freq != Freq.MONTHLY &&
                            freq != Freq.YEARLY
                        ) {
                            return RuleResult.Bad("BYDAY=$item: numbered weekdays need MONTHLY or YEARLY.")
                        }
                        val max = if (freq == Freq.MONTHLY) 5 else 53
                        if (n == 0 || kotlin.math.abs(n) > max) return RuleResult.Bad("BYDAY=$item is out of range.")
                    }
                    byDay += ByDay(Weekday.ofCode(m.groupValues[2])!!, n)
                }
                if (byDay.toSet().size != byDay.size) return RuleResult.Bad("BYDAY lists a day twice.")
            }
            val byMonthDay = mutableListOf<Int>()
            parts["BYMONTHDAY"]?.let { list ->
                if (freq == Freq.WEEKLY) return RuleResult.Bad("BYMONTHDAY can't be used with WEEKLY.")
                for (item in list.split(',')) {
                    val n =
                        item.removePrefix("+").toIntOrNull()?.takeIf { it in 1..31 || it in -31..-1 }
                            ?: return RuleResult.Bad("BYMONTHDAY=$item is out of range.")
                    byMonthDay += n
                }
            }
            val byMonth = mutableListOf<Int>()
            parts["BYMONTH"]?.let { list ->
                for (item in list.split(',')) {
                    byMonth +=
                        item.toIntOrNull()?.takeIf { it in 1..12 } ?: return RuleResult.Bad("BYMONTH=$item is out of range.")
                }
            }
            val wkst = parts["WKST"]?.let { Weekday.ofCode(it) ?: return RuleResult.Bad("WKST=$it is not a weekday.") }
            return RuleResult.Ok(Rrule(freq, interval, end, byDay, byMonthDay, byMonth, wkst))
        }
    }
}

sealed interface RuleResult {
    data class Ok(
        val rule: Rrule,
    ) : RuleResult

    data class Bad(
        val reason: String,
    ) : RuleResult
}

private val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
internal val MONTH_NAMES =
    listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
internal val MONTH_SHORT = MONTH_NAMES.map { it.take(3) }

fun Weekday.longName(): String = DAY_NAMES[iso - 1]

fun Weekday.shortName(): String = DAY_SHORT[iso - 1]

/** `1` → `first`, `-1` → `last`, `-2` → `second to last`. */
fun ordinalWord(n: Int): String =
    when (n) {
        1 -> "first"
        2 -> "second"
        3 -> "third"
        4 -> "fourth"
        5 -> "fifth"
        -1 -> "last"
        -2 -> "second to last"
        else -> if (n > 0) "${n}th" else "${-n}th to last"
    }

/**
 * The rule in words: `Every 2 weeks on Monday and Wednesday, 10 times`. [zone] shows a timed `UNTIL` as a local date.
 */
fun describeRule(
    rule: Rrule,
    zone: String = "UTC",
): String {
    val unit =
        when (rule.freq) {
            Freq.DAILY -> "day"
            Freq.WEEKLY -> "week"
            Freq.MONTHLY -> "month"
            Freq.YEARLY -> "year"
        }
    val head =
        if (rule.interval == 1) {
            when (rule.freq) {
                Freq.DAILY -> "Daily"
                Freq.WEEKLY -> "Weekly"
                Freq.MONTHLY -> "Monthly"
                Freq.YEARLY -> "Yearly"
            }
        } else {
            "Every ${rule.interval} ${unit}s"
        }
    val details = mutableListOf<String>()
    if (rule.byDay.isNotEmpty()) {
        val plain = rule.byDay.filter { it.n == null }.map { it.day }
        val numbered = rule.byDay.filter { it.n != null }
        val words = mutableListOf<String>()
        if (plain.isNotEmpty()) {
            words +=
                when {
                    plain.toSet() == setOf(Weekday.MO, Weekday.TU, Weekday.WE, Weekday.TH, Weekday.FR) -> "weekdays"
                    else -> joinWords(plain.sortedBy { it.iso }.map { it.longName() })
                }
        }
        numbered.forEach { words += "the ${ordinalWord(it.n!!)} ${it.day.longName()}" }
        details += "on ${joinWords(words)}"
    }
    if (rule.byMonthDay.isNotEmpty()) {
        details += "on day ${joinWords(rule.byMonthDay.map { if (it < 0) ordinalWord(it) else it.toString() })}"
    }
    if (rule.byMonth.isNotEmpty()) details += "in ${joinWords(rule.byMonth.sorted().map { MONTH_NAMES[it - 1] })}"
    val ending =
        when (val end = rule.end) {
            is RuleEnd.Count -> if (end.count == 1) "once" else "${end.count} times"
            is RuleEnd.Until -> untilDate(end.value, zone)?.let { "until ${longDate(it)}" }
            RuleEnd.Never -> null
        }
    val text = (listOf(head) + details).joinToString(" ")
    return if (ending == null) text else "$text, $ending"
}

/** The last local date an `UNTIL` value allows (a timed one read in [zone]). */
fun untilDate(
    value: String,
    zone: String,
): LocalDate? =
    if (value.length == 8) {
        LocalDate.parse(value)
    } else {
        untilInstant(value)?.let { Zones.toLocal(it, zone).date }
    }

/** The instant of a `YYYYMMDDTHHMMSSZ` value. */
fun untilInstant(value: String): Double? {
    val m = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})Z$").find(value) ?: return null
    val g = m.groupValues.drop(1).map { it.toInt() }
    val date = LocalDate.of(g[0], g[1], g[2]) ?: return null
    return LocalDateTime(date, g[3], g[4], g[5]).asUtcMs
}

fun joinWords(words: List<String>): String =
    when (words.size) {
        0 -> ""
        1 -> words[0]
        else -> words.dropLast(1).joinToString(", ") + " and " + words.last()
    }

/** `Mon 19 Oct 2026`. */
fun longDate(d: LocalDate): String = "${d.weekday.shortName()} ${d.day} ${MONTH_SHORT[d.month - 1]} ${d.year}"

/** How the repeat options of the editor are chosen. */
enum class RepeatKind { NONE, DAILY, WEEKLY, MONTHLY, YEARLY, CUSTOM }

/** Monthly rules: on the same day number, or on the same weekday of the month (`2nd Tuesday`, `last Friday`). */
enum class MonthlyMode { DAY_OF_MONTH, WEEKDAY_OF_MONTH }

enum class EndKind { NEVER, UNTIL, COUNT }

/**
 * The editor's view of a recurrence: what the form shows. [fromRule] reads an existing rule (anything the form can't
 * show becomes [RepeatKind.CUSTOM] with the raw text); [toRule] builds the value to send for an event that starts on
 * [start] (the weekday and day number defaults come from it).
 */
data class RecurrenceDraft(
    val kind: RepeatKind = RepeatKind.NONE,
    val interval: Int = 1,
    val weekdays: Set<Weekday> = emptySet(),
    val monthlyMode: MonthlyMode = MonthlyMode.DAY_OF_MONTH,
    val endKind: EndKind = EndKind.NEVER,
    /** Last day an occurrence may start on (local date). */
    val untilDate: LocalDate? = null,
    val count: Int = 10,
    /** The rule text for [RepeatKind.CUSTOM]. */
    val custom: String = "",
) {
    /**
     * The RRULE value, or null for "does not repeat". [allDay] and [zone] decide the `UNTIL` form: a date for all-day
     * events, else the end of [untilDate] in [zone] as UTC.
     */
    fun toRule(
        start: LocalDate,
        allDay: Boolean,
        zone: String,
    ): String? {
        if (kind == RepeatKind.NONE) return null
        if (kind == RepeatKind.CUSTOM) return custom.trim().removePrefix("RRULE:").ifEmpty { null }
        val end =
            when (endKind) {
                EndKind.NEVER -> {
                    RuleEnd.Never
                }

                EndKind.COUNT -> {
                    RuleEnd.Count(count)
                }

                EndKind.UNTIL -> {
                    val d = untilDate ?: start
                    if (allDay) {
                        RuleEnd.Until(d.basic())
                    } else {
                        RuleEnd.Until(Zones.basicUtc(Zones.toInstant(LocalDateTime(d, 23, 59, 59), zone)))
                    }
                }
            }
        val rule =
            when (kind) {
                RepeatKind.DAILY -> {
                    Rrule(Freq.DAILY, interval, end)
                }

                RepeatKind.WEEKLY -> {
                    val days = weekdays.ifEmpty { setOf(start.weekday) }
                    // Only the start's own weekday: the plain rule says the same.
                    if (days == setOf(start.weekday)) {
                        Rrule(Freq.WEEKLY, interval, end)
                    } else {
                        Rrule(Freq.WEEKLY, interval, end, byDay = days.sortedBy { it.iso }.map { ByDay(it) })
                    }
                }

                RepeatKind.MONTHLY -> {
                    if (monthlyMode == MonthlyMode.WEEKDAY_OF_MONTH) {
                        Rrule(Freq.MONTHLY, interval, end, byDay = listOf(ByDay(start.weekday, weekOfMonth(start))))
                    } else {
                        Rrule(Freq.MONTHLY, interval, end)
                    }
                }

                RepeatKind.YEARLY -> {
                    Rrule(Freq.YEARLY, interval, end)
                }
            }
        return rule.format()
    }

    companion object {
        /** The form state for an event's rule (null: does not repeat). */
        fun fromRule(
            text: String?,
            start: LocalDate,
            allDay: Boolean,
            zone: String,
        ): RecurrenceDraft {
            if (text.isNullOrBlank()) return RecurrenceDraft()
            val custom = RecurrenceDraft(kind = RepeatKind.CUSTOM, custom = text)
            val rule = (Rrule.parse(text, allDay) as? RuleResult.Ok)?.rule ?: return custom
            if (rule.byMonth.isNotEmpty() || rule.byMonthDay.isNotEmpty() || rule.wkst != null) return custom
            val (endKind, until, count) =
                when (val e = rule.end) {
                    RuleEnd.Never -> Triple(EndKind.NEVER, null, 10)
                    is RuleEnd.Count -> Triple(EndKind.COUNT, null, e.count)
                    is RuleEnd.Until -> Triple(EndKind.UNTIL, untilDate(e.value, zone), 10)
                }
            // A timed UNTIL the form would write differently (not 23:59:59 local) is kept as custom so it isn't changed.
            if (rule.end is RuleEnd.Until && !allDay && until != null) {
                val again = Zones.basicUtc(Zones.toInstant(LocalDateTime(until, 23, 59, 59), zone))
                if (again != rule.end.value) return custom
            }
            val base = RecurrenceDraft(interval = rule.interval, endKind = endKind, untilDate = until, count = count)
            return when (rule.freq) {
                Freq.DAILY -> {
                    if (rule.byDay.isEmpty()) base.copy(kind = RepeatKind.DAILY) else custom
                }

                Freq.WEEKLY -> {
                    if (rule.byDay.any { it.n != null }) {
                        custom
                    } else {
                        base.copy(
                            kind = RepeatKind.WEEKLY,
                            weekdays =
                                rule.byDay
                                    .map { it.day }
                                    .toSet()
                                    .ifEmpty { setOf(start.weekday) },
                        )
                    }
                }

                Freq.MONTHLY -> {
                    when {
                        rule.byDay.isEmpty() -> {
                            base.copy(kind = RepeatKind.MONTHLY)
                        }

                        rule.byDay.size == 1 && rule.byDay[0] == ByDay(start.weekday, weekOfMonth(start)) -> {
                            base.copy(kind = RepeatKind.MONTHLY, monthlyMode = MonthlyMode.WEEKDAY_OF_MONTH)
                        }

                        else -> {
                            custom
                        }
                    }
                }

                Freq.YEARLY -> {
                    if (rule.byDay.isEmpty()) base.copy(kind = RepeatKind.YEARLY) else custom
                }
            }
        }

        /** Which weekday of its month [d] is: 1–4, or -1 for the last one (the 5th, or a 4th that is also the last). */
        fun weekOfMonth(d: LocalDate): Int {
            val n = (d.day - 1) / 7 + 1
            return if (d.day + 7 > LocalDate.lengthOfMonth(d.year, d.month) && n >= 4) -1 else n
        }
    }
}

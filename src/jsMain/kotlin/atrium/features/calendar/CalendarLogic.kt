package atrium.features.calendar

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.Calendar
import atrium.core.server.CalendarEvent
import atrium.core.server.CalendarEventUpdate
import atrium.core.server.CalendarOccurrence
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The four ways to look at a range of days. */
enum class CalView(
    val id: String,
    val label: String,
    val key: String,
) {
    MONTH("month", "Month", "M"),
    WEEK("week", "Week", "W"),
    DAY("day", "Day", "D"),
    AGENDA("agenda", "Agenda", "A"),
    ;

    companion object {
        fun of(id: String?): CalView? = entries.firstOrNull { it.id == id }
    }
}

/** Days `[first, first + days)` a view shows. */
data class DayRange(
    val first: LocalDate,
    val days: Int,
) {
    val end: LocalDate get() = first.plusDays(days)

    fun dates(): List<LocalDate> = (0 until days).map { first.plusDays(it) }

    operator fun contains(d: LocalDate): Boolean = d >= first && d < end
}

/** An occurrence placed on the display zone's days. */
data class Placed(
    val occ: CalendarOccurrence,
    /** First and last (inclusive) local day it touches. */
    val firstDay: LocalDate,
    val lastDay: LocalDate,
    /** Local start and end in the display zone (all-day: 00:00 of the dates). */
    val start: LocalDateTime,
    val end: LocalDateTime,
) {
    /** Shown in the all-day row of week and day views: all-day events and timed ones that cross midnight. */
    val spanning: Boolean get() = occ.allDay || lastDay > firstDay

    /** Stable key of an occurrence: the series or event id plus its original start. */
    val key: String get() = "${occ.eventId}|${occ.occurrenceStart}"
}

/** A timed event laid out in a day column: [column] of [columns] side by side. */
data class Slot(
    val item: Placed,
    val column: Int,
    val columns: Int,
    /** Minutes from 00:00 of the day to the start and the end, clipped to the day. */
    val top: Int,
    val bottom: Int,
)

object CalendarLogic {
    const val AGENDA_DAYS = 30
    const val MAX_REMINDERS = 5
    const val MAX_REMINDER_MINUTES = 40_320

    /** The days [view] shows around [cursor]: the month's 6-week grid, its week, the day, or 30 days from the cursor. */
    fun range(
        view: CalView,
        cursor: LocalDate,
        weekStart: Weekday = Weekday.MO,
    ): DayRange =
        when (view) {
            CalView.MONTH -> DayRange(cursor.firstOfMonth().startOfWeek(weekStart), 42)
            CalView.WEEK -> DayRange(cursor.startOfWeek(weekStart), 7)
            CalView.DAY -> DayRange(cursor, 1)
            CalView.AGENDA -> DayRange(cursor, AGENDA_DAYS)
        }

    /** The cursor one page before (-1) or after (+1). */
    fun step(
        view: CalView,
        cursor: LocalDate,
        dir: Int,
    ): LocalDate =
        when (view) {
            CalView.MONTH -> cursor.plusMonths(dir)
            CalView.WEEK -> cursor.plusDays(7 * dir)
            CalView.DAY -> cursor.plusDays(dir)
            CalView.AGENDA -> cursor.plusDays(AGENDA_DAYS * dir)
        }

    /** The heading of a view: `October 2026`, `12 – 18 Oct 2026`, `Mon 19 Oct 2026`. */
    fun title(
        view: CalView,
        cursor: LocalDate,
    ): String {
        val r = range(view, cursor)
        return when (view) {
            CalView.MONTH -> "${MONTH_NAMES[cursor.month - 1]} ${cursor.year}"
            CalView.DAY -> longDate(cursor)
            CalView.WEEK, CalView.AGENDA -> spanTitle(r.first, r.end.plusDays(-1))
        }
    }

    fun spanTitle(
        a: LocalDate,
        b: LocalDate,
    ): String =
        when {
            a.year != b.year -> "${a.day} ${MONTH_SHORT[a.month - 1]} ${a.year} – ${b.day} ${MONTH_SHORT[b.month - 1]} ${b.year}"
            a.month != b.month -> "${a.day} ${MONTH_SHORT[a.month - 1]} – ${b.day} ${MONTH_SHORT[b.month - 1]} ${b.year}"
            else -> "${a.day} – ${b.day} ${MONTH_SHORT[a.month - 1]} ${b.year}"
        }

    /** The query window `[from, to)` of a day range in [zone], as RFC 3339 instants. */
    fun window(
        range: DayRange,
        zone: String,
    ): Pair<String, String> =
        Zones.isoUtc(Zones.toInstant(LocalDateTime(range.first, 0, 0), zone)) to
            Zones.isoUtc(Zones.toInstant(LocalDateTime(range.end, 0, 0), zone))

    /** Place an occurrence on the days of [zone]. */
    fun place(
        occ: CalendarOccurrence,
        zone: String,
    ): Placed? {
        if (occ.allDay) {
            val s = LocalDate.parse(occ.startDate ?: return null) ?: return null
            val e = occ.endDate?.let { LocalDate.parse(it) }?.takeIf { it > s } ?: s.plusDays(1)
            return Placed(occ, s, e.plusDays(-1), LocalDateTime(s, 0, 0), LocalDateTime(e, 0, 0))
        }
        val a = Zones.parseInstant(occ.start)
        val b = Zones.parseInstant(occ.end)
        if (a.isNaN() || b.isNaN()) return null
        val start = Zones.toLocal(a, zone)
        val end = Zones.toLocal(b, zone)
        // An event ending at 00:00 does not touch the next day.
        val last = if (end.minuteOfDay == 0 && end.second == 0 && end.date > start.date) end.date.plusDays(-1) else end.date
        return Placed(occ, start.date, maxOf(last, start.date), start, end)
    }

    /** Items touching [day], all-day and spanning ones first, then by start time and title. */
    fun onDay(
        items: List<Placed>,
        day: LocalDate,
    ): List<Placed> =
        items
            .filter { day >= it.firstDay && day <= it.lastDay }
            .sortedWith(compareBy<Placed>({ !it.spanning }, { it.start }, { it.occ.title.lowercase() }, { it.occ.eventId }))

    /** Timed (not spanning) events of [day] in side-by-side columns where they overlap. */
    fun slots(
        items: List<Placed>,
        day: LocalDate,
    ): List<Slot> {
        val timed =
            items
                .filter { !it.spanning && it.firstDay == day }
                .sortedWith(compareBy<Placed>({ it.start }, { -(it.end.asUtcMs - it.start.asUtcMs) }, { it.occ.eventId }))
        val out = mutableListOf<Slot>()
        var cluster = mutableListOf<Pair<Placed, Int>>()
        var clusterEnd = -1
        val colEnds = mutableListOf<Int>()

        fun flush() {
            val cols = (cluster.maxOfOrNull { it.second } ?: -1) + 1
            for ((p, c) in cluster) out += Slot(p, c, cols, top(p), bottom(p))
            cluster = mutableListOf()
            colEnds.clear()
        }
        for (p in timed) {
            val t = top(p)
            val b = bottom(p)
            if (cluster.isNotEmpty() && t >= clusterEnd) flush()
            var col = colEnds.indexOfFirst { it <= t }
            if (col < 0) {
                col = colEnds.size
                colEnds += b
            } else {
                colEnds[col] = b
            }
            cluster += p to col
            clusterEnd = if (cluster.size == 1) b else maxOf(clusterEnd, b)
        }
        if (cluster.isNotEmpty()) flush()
        return out
    }

    private fun top(p: Placed): Int = p.start.minuteOfDay

    /** End minute, at least 15 minutes after the start so short events stay clickable, at most the end of the day. */
    private fun bottom(p: Placed): Int {
        val end = if (p.end.date > p.start.date) 1440 else p.end.minuteOfDay
        return minOf(1440, maxOf(end, p.start.minuteOfDay + 15))
    }

    /** `09:00 – 09:30`, `All day`, `From 22:00`, `Until 02:00`, or `All day` for days inside a spanning event. */
    fun timeLabel(
        p: Placed,
        day: LocalDate? = null,
    ): String {
        if (p.occ.allDay) return "All day"
        val d = day ?: p.firstDay
        return when {
            p.firstDay == p.lastDay -> "${p.start.hm()} – ${p.end.hm()}"
            d == p.firstDay -> "From ${p.start.hm()}"
            d == p.lastDay -> "Until ${p.end.hm()}"
            else -> "All day"
        }
    }

    /** The full time text of an event or occurrence for its details: `Mon 19 Oct 2026, 09:00 – 09:30`. */
    fun whenText(
        p: Placed,
        zone: String,
    ): String {
        if (p.occ.allDay) {
            return if (p.firstDay == p.lastDay) longDate(p.firstDay) else "${longDate(p.firstDay)} – ${longDate(p.lastDay)}"
        }
        val tz = if (p.occ.timezone != zone) " (${shortZone(zone)})" else ""
        return if (p.start.date == p.end.date || p.lastDay == p.firstDay) {
            "${longDate(p.firstDay)}, ${p.start.hm()} – ${p.end.hm()}$tz"
        } else {
            "${longDate(p.start.date)} ${p.start.hm()} – ${longDate(p.end.date)} ${p.end.hm()}$tz"
        }
    }

    fun shortZone(zone: String): String = zone.substringAfterLast('/').replace('_', ' ')

    /** `10 minutes before`, `At the start`, `1 hour before`, `2 days before`, `1 week before`. */
    fun reminderLabel(minutes: Int): String {
        fun unit(
            n: Int,
            word: String,
        ) = if (n == 1) "1 $word before" else "$n ${word}s before"
        return when {
            minutes == 0 -> "At the start"
            minutes % 10080 == 0 -> unit(minutes / 10080, "week")
            minutes % 1440 == 0 -> unit(minutes / 1440, "day")
            minutes % 60 == 0 -> unit(minutes / 60, "hour")
            else -> unit(minutes, "minute")
        }
    }

    /** Reminder choices of the editor. */
    val REMINDER_PRESETS = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080)

    /** Problems with a reminder list the server would refuse (rule 10). */
    fun reminderError(list: List<Int>): String? =
        when {
            list.size > MAX_REMINDERS -> "At most $MAX_REMINDERS reminders."
            list.toSet().size != list.size -> "Each reminder can be set once."
            list.any { it !in 0..MAX_REMINDER_MINUTES } -> "Reminders can be at most four weeks before."
            else -> null
        }

    fun canWrite(access: MyAccess): Boolean = access == MyAccess.Write || access == MyAccess.Owner

    fun isOwner(c: Calendar): Boolean = c.myAccess == MyAccess.Owner

    /** The calendar list split as the page shows it: mine (default first, by name) and shared with me. */
    fun groups(list: List<Calendar>): Pair<List<Calendar>, List<Calendar>> {
        val mine = list.filter { isOwner(it) }.sortedWith(compareBy<Calendar>({ !it.isDefault }, { it.name.lowercase() }))
        val shared = list.filter { !isOwner(it) }.sortedWith(compareBy<Calendar>({ it.name.lowercase() }, { it.owner.name.lowercase() }))
        return mine to shared
    }

    /** How a calendar is shared, for its row: `Private`, `Shared`, `Everyone`. */
    fun sharingLabel(c: Calendar): String? {
        val a = c.access ?: return null
        return when {
            a.everyone != EveryoneAccess.None -> "Everyone"
            a.grants.isNotEmpty() -> "Shared"
            else -> null
        }
    }

    /** `?calendarId=` for the window query: null when every calendar shows (no filter); empty when none does. */
    fun visibleIds(
        all: List<Calendar>,
        hidden: Set<String>,
    ): List<String>? {
        if (all.none { it.id in hidden }) return null
        return all.filter { it.id !in hidden }.map { it.id }
    }

    /** The color as a CSS value, falling back to the accent for anything that isn't `#rrggbb`. */
    fun cssColor(color: String?): String = if (color != null && Regex("^#[0-9a-fA-F]{6}$").matches(color)) color else "var(--accent)"

    /** Field errors of a problem by field name (`title`, `recurrence`, `reminders.1` → `reminders`). */
    fun fieldErrors(e: ApiProblem): Map<String, String> =
        e.errors.associate { err -> err.field.substringBefore('.').substringBefore('[') to err.message }

    /** Calendar picker colors (lower case, as the server stores them). */
    val COLORS = listOf("#3b82f6", "#46c7dc", "#22c55e", "#eab308", "#f97316", "#ef4444", "#ec4899", "#a855f7", "#64748b")

    /** The display name of a grant's principal (`principal.name`), or its id. */
    fun principalName(g: AccessGrant): String =
        g.principal
            ?.get("name")
            ?.jsonPrimitive
            ?.contentOrNull ?: g.principalId

    fun principalSub(g: AccessGrant): String {
        val p: JsonObject = g.principal ?: return ""
        return p["email"]?.jsonPrimitive?.contentOrNull ?: ""
    }

    fun withGrant(
        a: AccessControl,
        g: AccessGrant,
    ): AccessControl = a.copy(grants = a.grants.filterNot { it.principalType == g.principalType && it.principalId == g.principalId } + g)

    fun withoutGrant(
        a: AccessControl,
        type: String,
        id: String,
    ): AccessControl = a.copy(grants = a.grants.filterNot { it.principalType == type && it.principalId == id })

    /** The access to send: grants without their read-only `principal`. */
    fun accessToSend(a: AccessControl): AccessControl =
        a.copy(grants = a.grants.map { AccessGrant(it.principalType, it.principalId, it.level) })

    fun privateAccess(): AccessControl = AccessControl(EveryoneAccess.None, emptyList())

    fun levelOf(value: String): AccessLevel = if (value == AccessLevel.Write.value) AccessLevel.Write else AccessLevel.Read
}

/** Which occurrences a change or a deletion of a recurring event applies to. */
enum class Scope(
    val wire: String,
) {
    THIS("this"),
    FOLLOWING("following"),
    ALL("all"),
}

/** What the event form holds, in the event's own time zone. */
data class EventForm(
    val title: String = "",
    val calendarId: String = "",
    val allDay: Boolean = false,
    val startDate: LocalDate,
    val startTime: String = "09:00",
    /** The last day (inclusive) for all-day events; the end's date for timed ones. */
    val endDate: LocalDate,
    val endTime: String = "10:00",
    val timezone: String,
    val repeat: RecurrenceDraft = RecurrenceDraft(),
    val reminders: List<Int> = emptyList(),
    val location: String = "",
    val description: String = "",
) {
    fun startLocal(): LocalDateTime? = parseTime(startTime)?.let { (h, m) -> LocalDateTime(startDate, h, m) }

    fun endLocal(): LocalDateTime? = parseTime(endTime)?.let { (h, m) -> LocalDateTime(endDate, h, m) }

    /** RFC 3339 with the zone's offset. */
    fun startIso(): String? = startLocal()?.let { Zones.isoWithOffset(Zones.toInstant(it, timezone), timezone) }

    fun endIso(): String? = endLocal()?.let { Zones.isoWithOffset(Zones.toInstant(it, timezone), timezone) }

    /** The exclusive end date sent for all-day events. */
    fun endDateExclusive(): LocalDate = endDate.plusDays(1)

    fun recurrence(): String? = repeat.toRule(startDate, allDay, timezone)

    /** What's wrong before sending (the server checks again): empty title, end not after start, bad times. */
    fun problems(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (title.isBlank()) out["title"] = "Give the event a title."
        if (title.trim().length > 500) out["title"] = "At most 500 characters."
        if (allDay) {
            if (endDate < startDate) out["end"] = "The last day can't be before the first."
        } else {
            val s = startLocal()
            val e = endLocal()
            if (s == null) out["start"] = "Enter a time like 09:30."
            if (e == null) out["end"] = "Enter a time like 10:00."
            if (s != null && e != null && Zones.toInstant(e, timezone) <= Zones.toInstant(s, timezone)) {
                out["end"] = "The end must be after the start."
            }
        }
        if (location.length > 500) out["location"] = "At most 500 characters."
        if (description.length > 20_000) out["description"] = "At most 20,000 characters."
        CalendarLogic.reminderError(reminders)?.let { out["reminders"] = it }
        val rule = recurrence()
        if (repeat.kind == RepeatKind.CUSTOM && rule == null) out["recurrence"] = "Enter a rule like FREQ=WEEKLY;BYDAY=MO."
        if (rule != null) {
            (Rrule.parse(rule, allDay) as? RuleResult.Bad)?.let { out["recurrence"] = it.reason }
            if (repeat.kind == RepeatKind.WEEKLY && repeat.interval !in 1..999) out["recurrence"] = "Repeat every 1–999 weeks."
            if (repeat.endKind == EndKind.COUNT && repeat.count !in 1..1000) out["recurrence"] = "1–1000 times."
            if (repeat.endKind == EndKind.UNTIL && (repeat.untilDate ?: startDate) < startDate) {
                out["recurrence"] = "The end date can't be before the start."
            }
        }
        return out
    }

    companion object {
        fun parseTime(text: String): Pair<Int, Int>? {
            val m = Regex("^(\\d{1,2}):(\\d{2})$").find(text.trim()) ?: return null
            val h = m.groupValues[1].toInt()
            val mi = m.groupValues[2].toInt()
            return if (h in 0..23 && mi in 0..59) h to mi else null
        }

        /** The form for an existing event, series or occurrence (times in its own zone). */
        fun of(
            e: CalendarEvent,
            rule: String?,
        ): EventForm {
            if (e.allDay) {
                val s = LocalDate.parse(e.startDate ?: "") ?: LocalDate.ofEpochDay(0)
                val end = (LocalDate.parse(e.endDate ?: "") ?: s.plusDays(1)).plusDays(-1)
                return EventForm(
                    title = e.title,
                    calendarId = e.calendarId,
                    allDay = true,
                    startDate = s,
                    endDate = maxOf(end, s),
                    timezone = e.timezone,
                    repeat = RecurrenceDraft.fromRule(rule, s, true, e.timezone),
                    reminders = e.reminders,
                    location = e.location,
                    description = e.description,
                )
            }
            val s = Zones.toLocal(Zones.parseInstant(e.start), e.timezone)
            val en = Zones.toLocal(Zones.parseInstant(e.end), e.timezone)
            return EventForm(
                title = e.title,
                calendarId = e.calendarId,
                allDay = false,
                startDate = s.date,
                startTime = s.hm(),
                endDate = en.date,
                endTime = en.hm(),
                timezone = e.timezone,
                repeat = RecurrenceDraft.fromRule(rule, s.date, false, e.timezone),
                reminders = e.reminders,
                location = e.location,
                description = e.description,
            )
        }
    }
}

/** The body and `clear` set of a change, built from what differs between the form as opened and as saved. */
data class EventChange(
    val body: CalendarEventUpdate,
    val clear: Set<String>,
) {
    val isEmpty: Boolean get() = body == CalendarEventUpdate() && clear.isEmpty()

    /** True when the change moves times or the rule (rule 8: a `scope=all` change then drops every exception). */
    val touchesTiming: Boolean
        get() =
            body.start != null || body.end != null || body.startDate != null || body.endDate != null ||
                body.allDay != null || body.timezone != null || body.recurrence != null || "recurrence" in clear

    companion object {
        /**
         * The change from [before] to [after]. For [Scope.ALL] edits opened on a later occurrence ([seriesStart] is
         * the series' own form), new times are moved by the same amount from the series' start, so editing "all"
         * from the fourth Monday doesn't move the series to that Monday.
         */
        fun diff(
            before: EventForm,
            after: EventForm,
            scope: Scope = Scope.ALL,
            seriesStart: EventForm? = null,
            includeRule: Boolean = true,
        ): EventChange {
            var title: String? = null
            var description: String? = null
            var location: String? = null
            var reminders: List<Int>? = null
            if (after.title.trim() != before.title.trim()) title = after.title.trim()
            if (after.description != before.description) description = after.description
            if (after.location != before.location) location = after.location
            if (after.reminders.sorted() != before.reminders.sorted()) reminders = after.reminders.sorted()
            val calendarId = after.calendarId.takeIf { it != before.calendarId && scope == Scope.ALL }
            val timingChanged =
                after.allDay != before.allDay || after.timezone != before.timezone || after.startDate != before.startDate ||
                    after.endDate != before.endDate ||
                    (!after.allDay && (after.startTime != before.startTime || after.endTime != before.endTime))
            var body =
                atrium.core.server.CalendarEventUpdate(
                    title = title,
                    description = description,
                    location = location,
                    reminders = reminders,
                    calendarId = calendarId,
                )
            val clear = mutableSetOf<String>()
            if (timingChanged) {
                val target = if (scope == Scope.ALL && seriesStart != null) shifted(before, after, seriesStart) else after
                body =
                    if (target.allDay) {
                        body.copy(
                            allDay = if (target.allDay != before.allDay) true else null,
                            startDate = target.startDate.toString(),
                            endDate = target.endDateExclusive().toString(),
                            timezone = target.timezone.takeIf { it != before.timezone },
                        )
                    } else {
                        body.copy(
                            allDay = if (target.allDay != before.allDay) false else null,
                            start = target.startIso(),
                            end = target.endIso(),
                            timezone = target.timezone.takeIf { it != before.timezone },
                        )
                    }
            }
            if (includeRule && scope != Scope.THIS) {
                val ruleBefore = before.recurrence()
                val ruleAfter = after.recurrence()
                if (ruleAfter != ruleBefore || (timingChanged && ruleAfter != null && after.allDay != before.allDay)) {
                    if (ruleAfter == null) clear += "recurrence" else body = body.copy(recurrence = ruleAfter)
                }
            }
            return EventChange(body, clear)
        }

        /** [after]'s times moved onto the series: same shift of the start, same length, from [series]' start. */
        private fun shifted(
            before: EventForm,
            after: EventForm,
            series: EventForm,
        ): EventForm {
            if (after.allDay) {
                val days = after.startDate.epochDay - before.startDate.epochDay
                val length = after.endDate.epochDay - after.startDate.epochDay
                val start = series.startDate.plusDays(days)
                return after.copy(startDate = start, endDate = start.plusDays(length))
            }
            val b = before.startLocal() ?: return after
            val a = after.startLocal() ?: return after
            val ae = after.endLocal() ?: return after
            val s = series.startLocal() ?: return after
            val newStart = LocalDateTime.ofUtcMs(s.asUtcMs + (a.asUtcMs - b.asUtcMs))
            val newEnd = LocalDateTime.ofUtcMs(newStart.asUtcMs + (ae.asUtcMs - a.asUtcMs))
            return after.copy(startDate = newStart.date, startTime = newStart.hm(), endDate = newEnd.date, endTime = newEnd.hm())
        }
    }
}

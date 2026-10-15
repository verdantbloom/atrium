package atrium.features.calendar

import atrium.core.i18n.t
import atrium.core.server.CalendarOccurrence
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.role
import react.ChildrenBuilder
import react.FC
import react.Key
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import web.html.ButtonType
import web.html.HTMLDivElement

/** An inline style object from CSS property pairs (`"--cal-color" to "#3b82f6"`). */
internal fun styleOf(vararg pairs: Pair<String, String>): dynamic {
    val s: dynamic = js("({})")
    for ((k, v) in pairs) s[k] = v
    return s
}

private val buttonType: ButtonType get() = "button".unsafeCast<ButtonType>()

/** `Mon 19 October 2026`. */
internal fun dayLabel(d: LocalDate): String = "${d.weekday.longName()} ${d.day} ${MONTH_NAMES[d.month - 1]} ${d.year}"

/** The full description of an event (its tooltip): title, time, place, and what kind of occurrence it is. */
private fun eventLabel(
    p: Placed,
    day: LocalDate?,
): String = (listOf(p.occ.title, CalendarLogic.timeLabel(p, day)) + eventFacts(p)).joinToString(", ")

/** Place and kind of an event, which screen readers hear after the visible text. */
private fun eventFacts(p: Placed): List<String> =
    buildList {
        if (p.occ.location.isNotBlank()) add(p.occ.location)
        if (p.occ.recurring) add(if (p.occ.modified) "changed occurrence" else "repeats")
    }

/** Text only screen readers get (part of the accessible name of the button it sits in). */
private fun ChildrenBuilder.srOnly(text: String) {
    if (text.isEmpty()) return
    span {
        className = cx("sr-only")
        +text
    }
}

/** The data attributes the tests and the views share on an event button. */
private fun eventData(
    el: dynamic,
    p: Placed,
) {
    el["data-testid"] = "calendar-event"
    el["data-event"] = p.occ.eventId
    el["data-occurrence"] = p.occ.occurrenceStart
    el["data-title"] = p.occ.title
}

external interface EventChipProps : Props {
    var item: Placed
    var day: LocalDate?
    var onOpen: (CalendarOccurrence) -> Unit
    var compact: Boolean?
}

/** One event in the month grid, the all-day row or the agenda: a button in its calendar's colour. */
val EventChip =
    FC<EventChipProps>("CalendarEventChip") { props ->
        val p = props.item
        val color = CalendarLogic.cssColor(p.occ.color)
        button {
            type = buttonType
            className =
                cx(
                    "calendar-chip",
                    "calendar-chip--filled".takeIf { p.spanning },
                    "calendar-chip--compact".takeIf { props.compact == true },
                )
            asDynamic().style = styleOf("--cal-color" to color)
            eventData(asDynamic(), p)
            title = eventLabel(p, props.day)
            onClick = { e ->
                e.stopPropagation()
                props.onOpen(p.occ)
            }
            if (!p.spanning) {
                span {
                    className = cx("calendar-chip-dot")
                    ariaHidden = true
                }
                span {
                    className = cx("calendar-chip-time")
                    +p.start.hm()
                }
                srOnly(" ")
            }
            span {
                className = cx("calendar-chip-title", "truncate")
                +p.occ.title
            }
            srOnly((listOf("") + listOf(CalendarLogic.timeLabel(p, props.day)) + eventFacts(p)).joinToString(", "))
            if (p.occ.recurring) {
                span {
                    className = cx("calendar-chip-repeat")
                    ariaHidden = true
                    Icon {
                        name = IconName.Refresh
                        size = 10
                    }
                }
            }
        }
    }

external interface MonthViewProps : Props {
    var range: DayRange
    var month: Int
    var items: List<Placed>
    var today: LocalDate
    var focus: LocalDate
    var onFocus: (LocalDate) -> Unit
    var onOpen: (CalendarOccurrence) -> Unit
    var onDay: (LocalDate) -> Unit
}

private const val MONTH_CHIPS = 3

/**
 * Six weeks around the month (`role="grid"`). One day number button takes the focus at a time; arrows move it by a day
 * or a week, Home/End to the week's ends, Page Up/Down by a month, Enter opens the day.
 */
val MonthView =
    FC<MonthViewProps>("CalendarMonthView") { props ->
        val gridRef = useRef<HTMLDivElement>(null)
        val keyNav = useRef(false)
        val focus = props.focus
        // Keep the keyboard focus on the focused day when the keys move it (also into another month's grid).
        useEffect(focus.toString(), props.range.first.toString()) {
            val root = gridRef.current.asDynamic() ?: return@useEffect
            val active = web.dom.document.activeElement
            if ((keyNav.current == true || root.contains(active) == true) && active.asDynamic()?.dataset?.date != focus.toString()) {
                root.querySelector("[data-date=\"$focus\"]")?.focus()
            }
            keyNav.current = false
        }
        div {
            ref = gridRef
            className = cx("calendar-month")
            role = role("grid")
            ariaLabel = "${MONTH_NAMES[props.month - 1]} ${props.range.first.plusDays(14).year}"
            div {
                className = cx("calendar-month-row", "calendar-month-head")
                role = role("row")
                for (w in Weekday.entries) {
                    div {
                        key = Key(w.code)
                        className = cx("calendar-month-weekday")
                        role = role("columnheader")
                        span {
                            className = cx("sr-only")
                            +w.longName()
                        }
                        span {
                            className = cx("calendar-wd-long")
                            ariaHidden = true
                            +w.shortName()
                        }
                        span {
                            className = cx("calendar-wd-short")
                            ariaHidden = true
                            +w.shortName().take(1)
                        }
                    }
                }
            }
            for (week in 0 until props.range.days / 7) {
                div {
                    key = Key("w$week")
                    className = cx("calendar-month-row")
                    role = role("row")
                    for (i in 0 until 7) {
                        val d = props.range.first.plusDays(week * 7 + i)
                        val dayItems = CalendarLogic.onDay(props.items, d)
                        val outside = d.month != props.month
                        val isToday = d == props.today
                        div {
                            key = Key(d.toString())
                            className =
                                cx(
                                    "calendar-day",
                                    "calendar-day--outside".takeIf { outside },
                                    "calendar-day--today".takeIf { isToday },
                                    "calendar-day--focus".takeIf { d == focus },
                                )
                            role = role("gridcell")
                            asDynamic()["data-day"] = d.toString()
                            button {
                                type = buttonType
                                className = cx("calendar-day-num")
                                tabIndex = if (d == focus) 0 else -1
                                asDynamic()["data-date"] = d.toString()
                                asDynamic()["data-testid"] = "calendar-day"
                                if (isToday) asDynamic()["aria-current"] = "date"
                                ariaLabel =
                                    dayLabel(d) +
                                    when (dayItems.size) {
                                        0 -> ""
                                        1 -> ", 1 event"
                                        else -> ", ${dayItems.size} events"
                                    }
                                onFocus = { if (d != focus) props.onFocus(d) }
                                onClick = { props.onDay(d) }
                                onKeyDown = { e ->
                                    val next =
                                        when (e.key) {
                                            "ArrowLeft" -> d.plusDays(-1)
                                            "ArrowRight" -> d.plusDays(1)
                                            "ArrowUp" -> d.plusDays(-7)
                                            "ArrowDown" -> d.plusDays(7)
                                            "Home" -> d.startOfWeek()
                                            "End" -> d.startOfWeek().plusDays(6)
                                            "PageUp" -> d.plusMonths(-1)
                                            "PageDown" -> d.plusMonths(1)
                                            else -> null
                                        }
                                    if (next != null) {
                                        e.preventDefault()
                                        keyNav.current = true
                                        props.onFocus(next)
                                    }
                                }
                                +d.day.toString()
                            }
                            if (dayItems.isNotEmpty()) {
                                ul {
                                    className = cx("calendar-day-events")
                                    ariaLabel = t("calendar.events-on", "Events on {day}", "day" to dayLabel(d))
                                    for (p in dayItems.take(MONTH_CHIPS)) {
                                        li {
                                            key = Key(p.key)
                                            EventChip {
                                                item = p
                                                day = d
                                                onOpen = props.onOpen
                                                compact = true
                                            }
                                        }
                                    }
                                    if (dayItems.size > MONTH_CHIPS) {
                                        li {
                                            button {
                                                type = buttonType
                                                className = cx("calendar-more")
                                                asDynamic()["data-testid"] = "calendar-more"
                                                onClick = { props.onDay(d) }
                                                +t("calendar.more", "+{n} more", "n" to (dayItems.size - MONTH_CHIPS))
                                                srOnly(t("calendar.more-on", " on {day}", "day" to dayLabel(d)))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface TimeGridViewProps : Props {
    var range: DayRange
    var items: List<Placed>
    var today: LocalDate
    var zone: String
    var onOpen: (CalendarOccurrence) -> Unit
    var onDay: (LocalDate) -> Unit

    /** A click on an empty part of a day column, at that time (rounded down to the half hour). */
    var onSlot: (LocalDate, Int) -> Unit
}

private const val HOUR_PX = 48

/** The week and day views: an all-day row, then 24 hours with timed events side by side where they overlap. */
val TimeGridView =
    FC<TimeGridViewProps>("CalendarTimeGrid") { props ->
        val scroller = useRef<HTMLDivElement>(null)
        val days = props.range.dates()
        // Start scrolled to the first event of the range or 07:00.
        useEffect(props.range.first.toString(), props.range.days) {
            val first = props.items.filter { !it.spanning && it.firstDay in props.range }.minOfOrNull { it.start.minuteOfDay }
            val minute = minOf(first ?: (7 * 60), 7 * 60)
            scroller.current?.asDynamic()?.scrollTop = (minute / 60.0 * HOUR_PX - 8).coerceAtLeast(0.0)
        }
        val now = Zones.toLocal(js("Date.now()").unsafeCast<Double>(), props.zone)
        div {
            className = cx("calendar-grid", "calendar-grid--days-${days.size}")
            asDynamic().style = styleOf("--cal-days" to days.size.toString(), "--cal-hour" to "${HOUR_PX}px")
            div {
                className = cx("calendar-grid-head")
                div { className = cx("calendar-grid-gutter") }
                for (d in days) {
                    button {
                        key = Key(d.toString())
                        type = buttonType
                        className = cx("calendar-grid-day", "calendar-grid-day--today".takeIf { d == props.today })
                        asDynamic()["data-testid"] = "calendar-grid-day"
                        asDynamic()["data-date"] = d.toString()
                        if (d == props.today) asDynamic()["aria-current"] = "date"
                        onClick = { props.onDay(d) }
                        span {
                            className = cx("calendar-grid-wd")
                            +d.weekday.shortName()
                        }
                        srOnly(" ")
                        span {
                            className = cx("calendar-grid-num")
                            +d.day.toString()
                        }
                        srOnly(" ${MONTH_NAMES[d.month - 1]} ${d.year}")
                    }
                }
            }
            div {
                className = cx("calendar-allday")
                div {
                    className = cx("calendar-grid-gutter", "calendar-allday-label")
                    +t("calendar.all-day", "All day")
                }
                for (d in days) {
                    val spanning = CalendarLogic.onDay(props.items, d).filter { it.spanning }
                    div {
                        key = Key(d.toString())
                        className = cx("calendar-allday-cell")
                        if (spanning.isNotEmpty()) {
                            ul {
                                className = cx("calendar-day-events")
                                ariaLabel = t("calendar.allday-on", "All-day events on {day}", "day" to dayLabel(d))
                                for (p in spanning) {
                                    li {
                                        key = Key(p.key)
                                        EventChip {
                                            item = p
                                            day = d
                                            onOpen = props.onOpen
                                            compact = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            div {
                ref = scroller
                className = cx("calendar-grid-scroll")
                asDynamic()["data-testid"] = "calendar-grid-scroll"
                // It scrolls through the hours: reachable with the keyboard (Tab, then the arrow keys).
                tabIndex = 0
                role = role("region")
                ariaLabel = t("calendar.hours-label", "Hours of the day")
                div {
                    className = cx("calendar-grid-body")
                    div {
                        className = cx("calendar-grid-gutter", "calendar-hours")
                        ariaHidden = true
                        for (h in 1 until 24) {
                            span {
                                key = Key("h$h")
                                className = cx("calendar-hour")
                                asDynamic().style = styleOf("top" to "${h * HOUR_PX}px")
                                +"${pad(h)}:00"
                            }
                        }
                    }
                    for (d in days) {
                        val slots = CalendarLogic.slots(props.items, d)
                        div {
                            key = Key(d.toString())
                            className = cx("calendar-col", "calendar-col--today".takeIf { d == props.today })
                            asDynamic()["data-col"] = d.toString()
                            onClick = { e ->
                                if (e.target === e.currentTarget) {
                                    val y = e.nativeEvent.asDynamic().offsetY as Double
                                    val minute = ((y / HOUR_PX * 60).toInt() / 30 * 30).coerceIn(0, 23 * 60 + 30)
                                    props.onSlot(d, minute)
                                }
                            }
                            if (slots.isNotEmpty()) {
                                ul {
                                    className = cx("calendar-col-events")
                                    ariaLabel = t("calendar.events-on", "Events on {day}", "day" to dayLabel(d))
                                    for (s in slots) {
                                        val p = s.item
                                        val height = (s.bottom - s.top) / 60.0 * HOUR_PX
                                        li {
                                            key = Key(p.key)
                                            className = cx("calendar-slot")
                                            asDynamic().style =
                                                styleOf(
                                                    "top" to "${s.top / 60.0 * HOUR_PX}px",
                                                    "height" to "${height}px",
                                                    "left" to "calc(${s.column} * 100% / ${s.columns})",
                                                    "width" to "calc(100% / ${s.columns})",
                                                )
                                            button {
                                                type = buttonType
                                                className = cx("calendar-block", "calendar-block--short".takeIf { height < 34 })
                                                asDynamic().style = styleOf("--cal-color" to CalendarLogic.cssColor(p.occ.color))
                                                eventData(asDynamic(), p)
                                                title = eventLabel(p, d)
                                                onClick = { props.onOpen(p.occ) }
                                                span {
                                                    className = cx("calendar-block-title")
                                                    +p.occ.title
                                                }
                                                srOnly(", ")
                                                span {
                                                    className = cx("calendar-block-time")
                                                    +CalendarLogic.timeLabel(p, d)
                                                }
                                                srOnly(eventFacts(p).joinToString("") { ", $it" })
                                            }
                                        }
                                    }
                                }
                            }
                            if (d == now.date) {
                                div {
                                    className = cx("calendar-now")
                                    ariaHidden = true
                                    asDynamic().style = styleOf("top" to "${now.minuteOfDay / 60.0 * HOUR_PX}px")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface AgendaViewProps : Props {
    var range: DayRange
    var items: List<Placed>
    var today: LocalDate
    var onOpen: (CalendarOccurrence) -> Unit
    var onDay: (LocalDate) -> Unit
}

/** Thirty days as a list: one section per day with events. */
val AgendaView =
    FC<AgendaViewProps>("CalendarAgenda") { props ->
        val days =
            props.range
                .dates()
                .map { it to CalendarLogic.onDay(props.items, it) }
                .filter { it.second.isNotEmpty() }
        if (days.isEmpty()) {
            EmptyState {
                icon = IconName.Calendar
                heading = 2
                title = t("calendar.agenda-empty", "Nothing planned")
                body =
                    t(
                        "calendar.agenda-empty-body",
                        "No events from {a} to {b}.",
                        "a" to longDate(props.range.first),
                        "b" to longDate(props.range.end.plusDays(-1)),
                    )
            }
            return@FC
        }
        div {
            className = cx("calendar-agenda")
            for ((d, list) in days) {
                section {
                    key = Key(d.toString())
                    className = cx("calendar-agenda-day", "calendar-agenda-day--today".takeIf { d == props.today })
                    asDynamic()["data-testid"] = "calendar-agenda-day"
                    asDynamic()["data-date"] = d.toString()
                    h2 {
                        className = cx("calendar-agenda-date")
                        button {
                            type = buttonType
                            className = cx("calendar-agenda-datebtn")
                            onClick = { props.onDay(d) }
                            span {
                                className = cx("calendar-agenda-num")
                                +d.day.toString()
                            }
                            span {
                                className = cx("calendar-agenda-wd")
                                +"${d.weekday.shortName()}, ${MONTH_SHORT[d.month - 1]} ${d.year}"
                            }
                            if (d == props.today) {
                                span {
                                    className = cx("calendar-agenda-today")
                                    +t("calendar.today", "Today")
                                }
                            }
                        }
                    }
                    ul {
                        className = cx("calendar-agenda-list")
                        for (p in list) {
                            li {
                                key = Key(p.key)
                                button {
                                    type = buttonType
                                    className = cx("calendar-agenda-row")
                                    asDynamic().style = styleOf("--cal-color" to CalendarLogic.cssColor(p.occ.color))
                                    eventData(asDynamic(), p)
                                    title = eventLabel(p, d)
                                    onClick = { props.onOpen(p.occ) }
                                    span {
                                        className = cx("calendar-agenda-time")
                                        +CalendarLogic.timeLabel(p, d)
                                    }
                                    span {
                                        className = cx("calendar-chip-dot")
                                        ariaHidden = true
                                    }
                                    srOnly(" ")
                                    span {
                                        className = cx("calendar-agenda-title", "truncate")
                                        +p.occ.title
                                    }
                                    if (p.occ.location.isNotBlank()) {
                                        srOnly(", ")
                                        span {
                                            className = cx("calendar-agenda-where", "truncate")
                                            +p.occ.location
                                        }
                                    }
                                    if (p.occ.recurring) srOnly(", " + if (p.occ.modified) "changed occurrence" else "repeats")
                                    if (p.occ.recurring) {
                                        span {
                                            className = cx("calendar-chip-repeat")
                                            ariaHidden = true
                                            Icon {
                                                name = IconName.Refresh
                                                size = 12
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

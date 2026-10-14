package atrium.features.calendar

import atrium.core.i18n.t
import atrium.core.js.MarkdownIt
import atrium.core.server.ApiProblem
import atrium.core.server.CalendarEvent
import atrium.core.server.CalendarEventSource
import atrium.core.server.CalendarOccurrence
import atrium.core.server.MyAccess
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.SafeHtml
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.sanitizeHtml
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

private val markdown by lazy { MarkdownIt(js("({ html: false, linkify: true, breaks: true })")) }

/** What the editor opens: the event, series or occurrence as loaded, and for occurrences their series. */
data class EditTarget(
    val opened: CalendarEvent,
    /** The series when [opened] is one of its occurrences or the series itself; null for one-off events. */
    val series: CalendarEvent?,
) {
    val isOccurrence: Boolean get() = opened.seriesId != null
    val recurring: Boolean get() = series?.recurrence != null
}

/** An event as an occurrence row, to place it with the same rules as the views. */
internal fun asOccurrence(
    e: CalendarEvent,
    color: String,
    access: MyAccess,
) = CalendarOccurrence(
    eventId = e.seriesId ?: e.id,
    calendarId = e.calendarId,
    occurrenceStart = e.occurrenceStart ?: e.start ?: e.startDate ?: "",
    title = e.title,
    location = e.location,
    allDay = e.allDay,
    start = e.start,
    end = e.end,
    startDate = e.startDate,
    endDate = e.endDate,
    timezone = e.timezone,
    recurring = e.recurrence != null || e.seriesId != null,
    modified = e.modified,
    reminders = e.reminders,
    source = e.source,
    color = color,
    myAccess = access,
)

external interface EventDetailsProps : Props {
    var target: CalDialog.Details
    var zone: String
    var onClose: () -> Unit
    var onEdit: (EditTarget) -> Unit

    /** The event's date, so the view can move there (a link from a reminder). */
    var onShowDate: (LocalDate) -> Unit
}

/**
 * An event's details (`GET /calendars/{id}/events/{eventId}`, with `occurrenceStart` for one occurrence of a series):
 * time in the viewer's zone (and in the event's own when they differ), repeat rule, location, calendar, reminders,
 * description (Markdown, sanitised), source. Writers get Edit and Delete (for a series: this, following or all).
 */
val EventDetails =
    FC<EventDetailsProps>("CalendarEventDetails") { props ->
        val st = useStore(CalendarStore)
        val d = props.target
        val (loaded, setLoaded) = useState<EditTarget?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (asking, setAsking) = useState(false)
        val (busy, setBusy) = useState(false)
        val cal = st.calendars?.firstOrNull { it.id == d.calendarId }

        useEffect(d) {
            setLoaded(null)
            setProblem(null)
            try {
                val base = Server.calendar.getCalendarEvent(d.calendarId, d.eventId)
                val opened =
                    if (base.recurrence != null && d.occurrenceStart != null) {
                        Server.calendar.getCalendarEvent(d.calendarId, d.eventId, occurrenceStart = d.occurrenceStart)
                    } else {
                        base
                    }
                setLoaded(EditTarget(opened, base.takeIf { it.recurrence != null }))
                val date =
                    if (opened.allDay) {
                        LocalDate.parse(
                            opened.startDate ?: "",
                        )
                    } else {
                        Zones.toLocal(Zones.parseInstant(opened.start), props.zone).date
                    }
                date?.let(props.onShowDate)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }

        val ev = loaded?.opened
        val access = cal?.myAccess ?: MyAccess.Read
        val canWrite = CalendarLogic.canWrite(access)

        fun delete(scope: Scope) {
            val target = loaded ?: return
            setBusy(true)
            AppScope.launch {
                try {
                    val seriesId = target.series?.id ?: target.opened.id
                    val occ = target.opened.occurrenceStart.takeIf { target.isOccurrence && scope != Scope.ALL }
                    Server.calendar.deleteCalendarEvent(
                        d.calendarId,
                        seriesId,
                        scope = scope.wire.takeIf { target.recurring },
                        occurrenceStart = occ,
                    )
                    Toasts.show(t("calendar.deleted", "Event deleted"), ToastKind.Ok)
                    CalendarStore.refresh()
                    props.onClose()
                } catch (e: ApiProblem) {
                    if (e.isNotFound) {
                        CalendarStore.refresh()
                        props.onClose()
                    }
                    toastError(e)
                } finally {
                    setBusy(false)
                    setAsking(false)
                }
            }
        }

        Modal {
            open = !asking
            title = ev?.title ?: t("calendar.event", "Event")
            onClose = props.onClose
            testId = "calendar-details"
            footer =
                if (ev != null && canWrite) {
                    Fragment.create {
                        Button {
                            variant = ButtonVariant.Danger
                            icon = IconName.Trash
                            testId = "calendar-details-delete"
                            onClick = { setAsking(true) }
                            +t("calendar.delete", "Delete")
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Pencil
                            testId = "calendar-details-edit"
                            onClick = { props.onEdit(loaded) }
                            +t("calendar.edit", "Edit")
                        }
                    }
                } else {
                    null
                }
            when {
                problem != null -> {
                    EmptyState {
                        icon = IconName.Calendar
                        heading = 3
                        title =
                            if (problem.isNotFound) {
                                t("calendar.event-gone", "This event isn't there anymore")
                            } else {
                                t("calendar.event-failed", "Couldn't open this event")
                            }
                        body =
                            if (problem.isNotFound) {
                                t("calendar.event-gone-body", "It was deleted or moved, or the calendar is no longer shared with you.")
                            } else {
                                problem.text
                            }
                    }
                }

                ev == null -> {
                    Skeleton { lines = 4 }
                }

                else -> {
                    val placed = CalendarLogic.place(asOccurrence(ev, cal?.color ?: "", access), props.zone)
                    div {
                        className = cx("calendar-details")
                        asDynamic().style = styleOf("--cal-color" to CalendarLogic.cssColor(cal?.color))
                        div {
                            className = cx("calendar-details-row")
                            Icon { name = IconName.Clock }
                            div {
                                span {
                                    asDynamic()["data-testid"] = "calendar-details-when"
                                    +(placed?.let { CalendarLogic.whenText(it, props.zone) } ?: "")
                                }
                                if (!ev.allDay && ev.timezone != props.zone) {
                                    val own = CalendarLogic.place(asOccurrence(ev, "", access), ev.timezone)
                                    span {
                                        className = cx("calendar-details-sub")
                                        +"${own?.start?.hm()} – ${own?.end?.hm()} ${CalendarLogic.shortZone(ev.timezone)}"
                                    }
                                }
                            }
                        }
                        loaded.series?.recurrence?.let { rule ->
                            div {
                                className = cx("calendar-details-row")
                                Icon { name = IconName.Refresh }
                                div {
                                    span {
                                        asDynamic()["data-testid"] = "calendar-details-rule"
                                        +describeRuleText(rule, loaded.series.allDay, loaded.series.timezone)
                                    }
                                    if (ev.modified) {
                                        span {
                                            className = cx("calendar-details-sub")
                                            asDynamic()["data-testid"] = "calendar-details-modified"
                                            +t("calendar.modified", "This occurrence was changed on its own")
                                        }
                                    }
                                }
                            }
                        }
                        if (ev.location.isNotBlank()) {
                            div {
                                className = cx("calendar-details-row")
                                Icon { name = IconName.Home }
                                span {
                                    asDynamic()["data-testid"] = "calendar-details-location"
                                    +ev.location
                                }
                            }
                        }
                        div {
                            className = cx("calendar-details-row")
                            span {
                                className = cx("calendar-swatch")
                                ariaHidden = true
                            }
                            span {
                                +(cal?.name ?: t("calendar.unknown-calendar", "Calendar"))
                                if (cal != null && !CalendarLogic.isOwner(cal)) {
                                    span {
                                        className = cx("calendar-details-sub")
                                        +" · ${cal.owner.name}"
                                    }
                                }
                            }
                        }
                        if (ev.reminders.isNotEmpty()) {
                            div {
                                className = cx("calendar-details-row")
                                Icon { name = IconName.Alert }
                                ul {
                                    className = cx("calendar-details-reminders")
                                    ariaLabel = t("calendar.reminders", "Reminders")
                                    for (m in ev.reminders.sorted()) {
                                        li {
                                            key = react.Key("r$m")
                                            +CalendarLogic.reminderLabel(m)
                                        }
                                    }
                                }
                            }
                        }
                        if (ev.source != CalendarEventSource.Manual) {
                            div {
                                className = cx("calendar-details-row", "calendar-details-sub")
                                Icon { name = if (ev.source == CalendarEventSource.Ai) IconName.Spark else IconName.Upload }
                                span {
                                    +when (ev.source) {
                                        CalendarEventSource.Ai -> t("calendar.source-ai", "Added by a model in a chat")
                                        CalendarEventSource.IcsImport -> t("calendar.source-ics", "Imported from an iCalendar file")
                                        else -> ev.source.value
                                    }
                                }
                            }
                        }
                        if (ev.description.isNotBlank()) {
                            SafeHtml {
                                html = sanitizeHtml(markdown.render(ev.description))
                                extraClass = "calendar-details-desc"
                            }
                        }
                    }
                }
            }
        }

        val l = loaded
        if (asking && l != null) {
            if (l.recurring) {
                ScopeDialog {
                    open = true
                    title = t("calendar.delete-recurring", "Delete a repeating event")
                    confirmLabel = t("calendar.delete", "Delete")
                    danger = true
                    scopes = if (l.isOccurrence) Scope.entries else listOf(Scope.ALL)
                    this.busy = busy
                    onConfirm = ::delete
                    onCancel = { setAsking(false) }
                }
            } else {
                ConfirmDialog {
                    open = true
                    title = t("calendar.delete-title", "Delete \"{title}\"?", "title" to l.opened.title)
                    message = t("calendar.delete-body", "The event is removed from the calendar for everyone who can see it.")
                    confirmLabel = t("calendar.delete", "Delete")
                    danger = true
                    this.busy = busy
                    onConfirm = { delete(Scope.ALL) }
                    onCancel = { setAsking(false) }
                }
            }
        }
    }

/** A rule in words, or the rule itself when it can't be read. */
internal fun describeRuleText(
    rule: String,
    allDay: Boolean,
    zone: String,
): String =
    when (val r = Rrule.parse(rule, allDay)) {
        is RuleResult.Ok -> describeRule(r.rule, zone)
        is RuleResult.Bad -> rule
    }

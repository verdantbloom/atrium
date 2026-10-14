package atrium.features.calendar

import atrium.app.RouteProps
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.CalendarOccurrence
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.cx
import react.FC
import react.dom.html.ReactHTML.aside
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.header
import react.dom.html.ReactHTML.span
import react.useState

/** What the page has open on top of the view. */
sealed interface CalDialog {
    /** An event's details: [occurrenceStart] for one occurrence of a series (null: the event or the whole series). */
    data class Details(
        val calendarId: String,
        val eventId: String,
        val occurrenceStart: String?,
        val recurring: Boolean?,
    ) : CalDialog

    /** The event form: a new event (from [newAt]) or an existing one ([edit]). */
    data class Editor(
        val newAt: NewAt? = null,
        val edit: EditTarget? = null,
    ) : CalDialog
}

/** Where a new event starts: a day, and a time unless it is all-day. */
data class NewAt(
    val date: LocalDate,
    val minute: Int? = null,
    val allDay: Boolean = false,
)

/** The page's URL: `/calendar?view=week&date=2026-10-19` (plus the links of reminders and shares). */
private fun calendarUrl(
    view: CalView,
    date: LocalDate,
): String = "/calendar?view=${view.id}&date=$date"

/**
 * `/calendar`: the views, the calendar list, and the dialogs. View and date live in the URL (`?view=&date=`), so
 * reloads and links keep them; `?calendar=&event=&occurrence=` (reminder notifications) opens an event and `?calendar=`
 * alone (share notifications) shows that calendar; `?new=1` (the "New event" command) opens the form.
 */
val CalendarPage =
    FC<RouteProps>("CalendarPage") { props ->
        val auth = useStore(Auth)
        // The route's feature guard answers 404 when the instance has no calendar; the permission is checked here
        // (rule 1) so the page can say what is missing.
        if (auth.me != null && !Auth.can("features.calendar")) {
            div {
                className = cx("calendar-page", "calendar-unavailable")
                asDynamic()["data-testid"] = "calendar-unavailable"
                EmptyState {
                    icon = IconName.Calendar
                    heading = 1
                    title = t("calendar.unavailable", "The calendar isn't available on your account")
                    body = t("calendar.unavailable-body", "Ask an admin if you need it.")
                }
            }
            return@FC
        }
        CalendarScreen {
            params = props.params
            location = props.location
        }
    }

private val CalendarScreen =
    FC<RouteProps>("CalendarScreen") { props ->
        val st = useStore(CalendarStore)
        val loc = props.location
        val zone = Zones.local()
        val today = Zones.toLocal(js("Date.now()").unsafeCast<Double>(), zone).date
        val view = CalView.of(loc.query("view")) ?: CalendarStore.savedView() ?: CalView.MONTH
        val cursor = loc.query("date")?.let { LocalDate.parse(it) } ?: today
        val range = CalendarLogic.range(view, cursor)
        val (dialog, setDialog) = useState<CalDialog?>(null)
        val (focusDate, setFocusDate) = useState(cursor)
        val (listOpen, setListOpen) = useState(false)

        fun go(
            v: CalView,
            d: LocalDate,
        ) {
            if (v != view) CalendarStore.saveView(v)
            setFocusDate(d)
            Nav.go(calendarUrl(v, d), replace = true)
        }

        fun newEvent(at: NewAt = NewAt(if (focusDate in range) focusDate else cursor)) {
            setDialog(CalDialog.Editor(newAt = at))
        }

        fun openOccurrence(o: CalendarOccurrence) {
            setDialog(CalDialog.Details(o.calendarId, o.eventId, o.occurrenceStart.takeIf { o.recurring }, o.recurring))
        }

        // The calendar list (and with it the default calendar, rule 2).
        useSyncEffect(Unit) {
            if (CalendarStore.value.calendars == null) CalendarStore.reloadCalendars()
            null
        }

        // The visible window: fetched when the view, the date, the zone or the visible calendars change.
        useSyncEffect(view, cursor.toString(), zone, st.calendars != null, st.hidden) {
            CalendarStore.show(range, zone)
            null
        }

        // Links from notifications: an event (reminders) or a calendar (shares); `?new=1` from the command.
        useSyncEffect(loc.search, st.calendars != null) {
            if (st.calendars == null) return@useSyncEffect null
            val cal = loc.query("calendar")
            val event = loc.query("event")
            if (cal != null) CalendarStore.reveal(cal)
            when {
                cal != null && event != null -> setDialog(CalDialog.Details(cal, event, loc.query("occurrence"), null))
                loc.query("new") == "1" -> newEvent(NewAt(cursor))
                else -> return@useSyncEffect null
            }
            Nav.go(calendarUrl(view, cursor), replace = true)
            null
        }

        // Live: each listed calendar's topic; refetch on changes and after reconnecting (events are not replayed).
        val ids =
            st.calendars
                .orEmpty()
                .map { it.id }
                .sorted()
        useSyncEffect(ids.joinToString(",")) {
            val offs =
                ids.map { id ->
                    Realtime.subscribe("calendar:$id") { e ->
                        when (e.event) {
                            RealtimeEvents.CalendarEventChanged.name -> {
                                CalendarStore.refreshSoon()
                            }

                            RealtimeEvents.CalendarChanged.name -> {
                                CalendarStore.reloadCalendars()
                                CalendarStore.refreshSoon()
                            }
                        }
                    }
                }
            val offReconnect =
                Realtime.onReconnect {
                    CalendarStore.reloadCalendars()
                    CalendarStore.refreshSoon()
                }
            val offEnded =
                Realtime.onTopicEnded { ended ->
                    if (ended.topic.startsWith("calendar:")) {
                        CalendarStore.reloadCalendars()
                        CalendarStore.refreshSoon()
                    }
                }
            return@useSyncEffect {
                offs.forEach { it() }
                offReconnect()
                offEnded()
            }
        }

        // Page keys (CalendarFeature.shortcuts).
        CalendarKeys.handler = { action ->
            when (action) {
                "today" -> go(view, today)
                "next" -> go(view, CalendarLogic.step(view, cursor, 1))
                "prev" -> go(view, CalendarLogic.step(view, cursor, -1))
                "new" -> newEvent()
                else -> CalView.of(action)?.let { go(it, if (focusDate in range) focusDate else cursor) }
            }
        }
        useSyncEffect(Unit) { { CalendarKeys.handler = null } }

        val placed = st.occurrences.mapNotNull { CalendarLogic.place(it, zone) }

        div {
            className = cx("calendar-page")
            asDynamic()["data-testid"] = "calendar-page"
            header {
                className = cx("calendar-head")
                h1 {
                    className = cx("calendar-title")
                    span {
                        className = cx("sr-only")
                        +t("calendar.title-prefix", "Calendar: ")
                    }
                    span {
                        asDynamic()["data-testid"] = "calendar-range"
                        +CalendarLogic.title(view, cursor)
                    }
                }
                div {
                    className = cx("calendar-nav")
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        testId = "calendar-today"
                        onClick = { go(view, today) }
                        +t("calendar.today", "Today")
                    }
                    IconButton {
                        icon = IconName.Left
                        label = t("calendar.prev", "Previous {unit}", "unit" to unitOf(view))
                        size = ButtonSize.Sm
                        testId = "calendar-prev"
                        onClick = { go(view, CalendarLogic.step(view, cursor, -1)) }
                    }
                    IconButton {
                        icon = IconName.Right
                        label = t("calendar.next", "Next {unit}", "unit" to unitOf(view))
                        size = ButtonSize.Sm
                        testId = "calendar-next"
                        onClick = { go(view, CalendarLogic.step(view, cursor, 1)) }
                    }
                    if (st.loading) {
                        span {
                            className = cx("calendar-loading")
                            Spinner {
                                small = true
                                label = t("calendar.loading", "Loading events")
                            }
                        }
                    }
                }
                div {
                    className = cx("calendar-tools")
                    Tabs {
                        items = CalView.entries.map { TabItem(it.id, it.label) }
                        selected = view.id
                        onSelect = { id -> CalView.of(id)?.let { go(it, cursor) } }
                        ariaLabel = t("calendar.views", "View")
                        idPrefix = "calendar-view"
                        extraClass = "calendar-views"
                    }
                    IconButton {
                        icon = IconName.Panel
                        label = t("calendar.calendars", "Calendars")
                        size = ButtonSize.Sm
                        extraClass = "calendar-list-toggle"
                        testId = "calendar-list-toggle"
                        hasPopup = true
                        onClick = { setListOpen(true) }
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        icon = IconName.Plus
                        testId = "calendar-new-event"
                        ariaLabel = t("calendar.new-event", "New event")
                        disabled = st.calendars?.none { CalendarLogic.canWrite(it.myAccess) } ?: true
                        onClick = { newEvent() }
                        span {
                            className = cx("calendar-new-text")
                            +t("calendar.new-event", "New event")
                        }
                    }
                }
            }
            div {
                className = cx("calendar-body")
                aside {
                    className = cx("calendar-side")
                    ariaLabel = t("calendar.calendars", "Calendars")
                    CalendarList { onDone = {} }
                }
                div {
                    className = cx("calendar-main", "calendar-main--${view.id}")
                    id = atrium.core.ui.id("calendar-view-panel-${view.id}")
                    role = atrium.core.ui.role("tabpanel")
                    asDynamic()["aria-labelledby"] = "calendar-view-tab-${view.id}"
                    asDynamic()["data-testid"] = "calendar-view"
                    asDynamic()["data-view"] = view.id
                    asDynamic()["data-loads"] = st.loads.toString()
                    st.calendarsError?.let { e ->
                        LoadFailed {
                            message = t("calendar.list-failed", "Couldn't load your calendars: {reason}", "reason" to e.text)
                            onRetry = { CalendarStore.reloadCalendars() }
                        }
                    }
                    st.error?.let { e ->
                        LoadFailed {
                            message = t("calendar.events-failed", "Couldn't load events: {reason}", "reason" to e.text)
                            onRetry = { CalendarStore.refresh() }
                        }
                    }
                    if (st.truncated) {
                        Notice {
                            kind = NoticeKind.Warn
                            +t(
                                "calendar.truncated",
                                "There are more events here than can be shown at once. Pick a shorter view to see them all.",
                            )
                        }
                    }
                    if (st.calendars == null && st.calendarsError == null) {
                        Skeleton { lines = 6 }
                    } else {
                        when (view) {
                            CalView.MONTH -> {
                                MonthView {
                                    this.range = range
                                    month = cursor.month
                                    this.items = placed
                                    this.today = today
                                    focus = if (focusDate in range) focusDate else cursor
                                    onFocus = { d ->
                                        setFocusDate(d)
                                        if (d !in range || d.month != cursor.month) go(view, d)
                                    }
                                    onOpen = ::openOccurrence
                                    onDay = { d -> go(CalView.DAY, d) }
                                }
                            }

                            CalView.WEEK, CalView.DAY -> {
                                TimeGridView {
                                    this.range = range
                                    this.items = placed
                                    this.today = today
                                    this.zone = zone
                                    onOpen = ::openOccurrence
                                    onDay = { d -> go(CalView.DAY, d) }
                                    onSlot = { d, minute ->
                                        if (st.calendars?.any { CalendarLogic.canWrite(it.myAccess) } == true) newEvent(NewAt(d, minute))
                                    }
                                }
                            }

                            CalView.AGENDA -> {
                                AgendaView {
                                    this.range = range
                                    this.items = placed
                                    this.today = today
                                    onOpen = ::openOccurrence
                                    onDay = { d -> go(CalView.DAY, d) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Phones: the calendar list in a sheet.
        Modal {
            open = listOpen
            title = t("calendar.calendars", "Calendars")
            onClose = { setListOpen(false) }
            sheet = true
            testId = "calendar-list-sheet"
            CalendarList { onDone = { setListOpen(false) } }
        }

        when (val d = dialog) {
            is CalDialog.Details -> {
                EventDetails {
                    target = d
                    this.zone = zone
                    onClose = { setDialog(null) }
                    onEdit = { edit -> setDialog(CalDialog.Editor(edit = edit)) }
                    onShowDate = { date -> if (date !in range) go(view, date) }
                }
            }

            is CalDialog.Editor -> {
                EventEditor {
                    newAt = d.newAt
                    edit = d.edit
                    this.zone = zone
                    onClose = { setDialog(null) }
                    onSaved = { date -> if (date != null && date !in range) go(view, date) }
                }
            }

            null -> {}
        }
    }

private fun unitOf(view: CalView): String =
    when (view) {
        CalView.MONTH -> "month"
        CalView.WEEK -> "week"
        CalView.DAY -> "day"
        CalView.AGENDA -> "30 days"
    }

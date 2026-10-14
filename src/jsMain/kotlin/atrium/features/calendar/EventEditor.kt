package atrium.features.calendar

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.CalendarEventCreate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.ariaPressed
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Key
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useMemo
import react.useState
import web.html.ButtonType
import web.html.InputType

external interface ScopeDialogProps : Props {
    var open: Boolean
    var title: String
    var confirmLabel: String
    var danger: Boolean?
    var scopes: List<Scope>
    var busy: Boolean?
    var onConfirm: (Scope) -> Unit
    var onCancel: () -> Unit
}

/** "This event / This and following events / All events" for a change or deletion of a repeating event. */
val ScopeDialog =
    FC<ScopeDialogProps>("CalendarScopeDialog") { props ->
        val (scope, setScope) = useState(props.scopes.first())
        Modal {
            open = props.open
            title = props.title
            onClose = props.onCancel
            testId = "calendar-scope"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onCancel
                        +t("calendar.cancel", "Cancel")
                    }
                    Button {
                        variant = if (props.danger == true) ButtonVariant.Danger else ButtonVariant.Primary
                        loading = props.busy
                        testId = "calendar-scope-confirm"
                        onClick = { props.onConfirm(scope) }
                        +props.confirmLabel
                    }
                }
            fieldset {
                className = cx("calendar-scope")
                legend {
                    className = cx("sr-only")
                    +t("calendar.scope-legend", "Apply to")
                }
                for (s in props.scopes) {
                    label {
                        key = Key(s.wire)
                        className = cx("calendar-scope-option")
                        input {
                            type = "radio".unsafeCast<InputType>()
                            name = "calendar-scope"
                            value = s.wire
                            checked = s == scope
                            asDynamic()["data-testid"] = "calendar-scope-${s.wire}"
                            onChange = { setScope(s) }
                        }
                        span {
                            +when (s) {
                                Scope.THIS -> t("calendar.scope-this", "This event")
                                Scope.FOLLOWING -> t("calendar.scope-following", "This and following events")
                                Scope.ALL -> t("calendar.scope-all", "All events")
                            }
                        }
                    }
                }
            }
        }
    }

external interface EventEditorProps : Props {
    var newAt: NewAt?
    var edit: EditTarget?
    var zone: String
    var onClose: () -> Unit

    /** After a save: the date to show (the event's new start). */
    var onSaved: (LocalDate?) -> Unit
}

private val buttonType: ButtonType get() = "button".unsafeCast<ButtonType>()

/**
 * The event form: title, calendar, all day, start and end in a time zone, repeat (daily, weekly on chosen days, monthly
 * by day or weekday, yearly, or a custom rule; ending never, on a date or after a number of times, with a preview of
 * the next dates), reminders, location and description. Creating sends `POST /calendars/{id}/events`; editing sends
 * only what changed with `PATCH` and, for a repeating event opened on one occurrence, asks which occurrences to change.
 */
val EventEditor =
    FC<EventEditorProps>("CalendarEventEditor") { props ->
        val st = useStore(CalendarStore)
        val writable = st.calendars.orEmpty().filter { CalendarLogic.canWrite(it.myAccess) }
        val edit = props.edit
        val initial =
            useMemo(edit, props.newAt) {
                if (edit != null) {
                    EventForm.of(edit.opened, edit.series?.recurrence ?: edit.opened.recurrence)
                } else {
                    val at = props.newAt ?: NewAt(Zones.toLocal(js("Date.now()").unsafeCast<Double>(), props.zone).date)
                    val defaultCal = writable.firstOrNull { it.isDefault } ?: writable.firstOrNull()
                    val startMinute = at.minute ?: (9 * 60)
                    val endMinute = minOf(startMinute + 60, 23 * 60 + 59)
                    EventForm(
                        calendarId = defaultCal?.id ?: "",
                        allDay = at.allDay,
                        startDate = at.date,
                        startTime = "${pad(startMinute / 60)}:${pad(startMinute % 60)}",
                        endDate = at.date,
                        endTime = "${pad(endMinute / 60)}:${pad(endMinute % 60)}",
                        timezone = props.zone,
                    )
                }
            }
        val seriesForm = useMemo(edit) { edit?.series?.let { EventForm.of(it, it.recurrence) } }
        val (form, setForm) = useState(initial)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (saving, setSaving) = useState(false)
        val (askScope, setAskScope) = useState(false)
        val zones = useMemo(Unit) { Zones.all() }

        // Functional updates: several edits can land before the next render.
        fun change(f: (EventForm) -> EventForm) {
            setForm { f(it) }
        }

        fun fail(e: ApiProblem) {
            when {
                e.code == ApiProblem.VALIDATION_FAILED -> {
                    val byField = CalendarLogic.fieldErrors(e)
                    val mapped =
                        byField.mapKeys { (k, _) ->
                            when (k) {
                                "startDate" -> "start"
                                "endDate" -> "end"
                                else -> k
                            }
                        }
                    setErrors(mapped)
                    if (mapped.keys.none { it in FORM_FIELDS }) toastError(e)
                }

                e.code == ApiProblem.VERSION_MISMATCH -> {
                    Toasts.show(
                        t("calendar.stale", "This event was changed somewhere else meanwhile. Open it again to see the changes."),
                        ToastKind.Info,
                    )
                    CalendarStore.refresh()
                    props.onClose()
                }

                e.isNotFound -> {
                    toastError(e)
                    CalendarStore.refresh()
                    props.onClose()
                }

                else -> {
                    toastError(e)
                }
            }
        }

        fun create() {
            val f = form
            setSaving(true)
            AppScope.launch {
                try {
                    val body =
                        if (f.allDay) {
                            CalendarEventCreate(
                                title = f.title.trim(),
                                allDay = true,
                                startDate = f.startDate.toString(),
                                endDate = f.endDateExclusive().toString(),
                                timezone = f.timezone,
                                description = f.description.takeIf { it.isNotEmpty() },
                                location = f.location.takeIf { it.isNotEmpty() },
                                recurrence = f.recurrence(),
                                reminders = f.reminders.sorted().takeIf { it.isNotEmpty() },
                            )
                        } else {
                            CalendarEventCreate(
                                title = f.title.trim(),
                                start = f.startIso(),
                                end = f.endIso(),
                                timezone = f.timezone,
                                description = f.description.takeIf { it.isNotEmpty() },
                                location = f.location.takeIf { it.isNotEmpty() },
                                recurrence = f.recurrence(),
                                reminders = f.reminders.sorted().takeIf { it.isNotEmpty() },
                            )
                        }
                    Server.calendar.createCalendarEvent(f.calendarId, body)
                    CalendarStore.reveal(f.calendarId)
                    CalendarStore.refresh()
                    Toasts.show(t("calendar.created", "Event added"), ToastKind.Ok)
                    props.onSaved(f.startDate)
                    props.onClose()
                } catch (e: ApiProblem) {
                    fail(e)
                } finally {
                    setSaving(false)
                }
            }
        }

        fun update(scope: Scope) {
            val target = edit ?: return
            val ch = EventChange.diff(initial, form, scope, seriesForm)
            if (ch.isEmpty) {
                props.onClose()
                return
            }
            setSaving(true)
            AppScope.launch {
                try {
                    val seriesId = target.series?.id ?: target.opened.id
                    Server.calendar.updateCalendarEvent(
                        target.opened.calendarId,
                        seriesId,
                        ch.body,
                        clear = ch.clear,
                        scope = scope.wire.takeIf { target.recurring },
                        occurrenceStart = target.opened.occurrenceStart.takeIf { target.isOccurrence && scope != Scope.ALL },
                        ifMatch = (target.series ?: target.opened).version,
                    )
                    CalendarStore.refresh()
                    Toasts.show(t("calendar.saved", "Event saved"), ToastKind.Ok)
                    props.onSaved(form.startDate)
                    props.onClose()
                } catch (e: ApiProblem) {
                    fail(e)
                } finally {
                    setSaving(false)
                    setAskScope(false)
                }
            }
        }

        fun save() {
            val problems = form.problems()
            setErrors(problems)
            if (problems.isNotEmpty()) return
            when {
                edit == null -> create()
                edit.isOccurrence && edit.recurring -> setAskScope(true)
                else -> update(Scope.ALL)
            }
        }

        // Which scopes a change from one occurrence may use: no rule or calendar change for "this", no move for "following".
        val scopes =
            run {
                val ruleChanged = form.recurrence() != initial.recurrence()
                val moved = form.calendarId != initial.calendarId
                buildList {
                    if (!ruleChanged && !moved) add(Scope.THIS)
                    if (!moved) add(Scope.FOLLOWING)
                    add(Scope.ALL)
                }
            }

        val calendarOptions =
            writable.map { SelectOption(it.id, if (CalendarLogic.isOwner(it)) it.name else "${it.name} (${it.owner.name})") }
        val zoneOptions =
            (
                if (form.timezone in
                    zones
                ) {
                    zones
                } else {
                    listOf(form.timezone) + zones
                }
            ).map { SelectOption(it, it.replace('_', ' ')) }

        Modal {
            open = !askScope
            title = if (edit == null) t("calendar.new-event", "New event") else t("calendar.edit-event", "Edit event")
            onClose = props.onClose
            wide = true
            testId = "calendar-editor"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("calendar.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "calendar-editor-save"
                        onClick = ::save
                        +t("calendar.save", "Save")
                    }
                }
            if (writable.isEmpty()) {
                Notice {
                    kind = NoticeKind.Warn
                    +t("calendar.no-writable", "You can only read the calendars you have. Create a calendar first.")
                }
            }
            div {
                className = cx("calendar-form")
                TextField {
                    label = t("calendar.f-title", "Title")
                    value = form.title
                    autoFocus = true
                    inputId = "calendar-ev-title"
                    error = errors["title"]
                    onChange = { v -> change { it.copy(title = v) } }
                }
                div {
                    className = cx("calendar-form-row")
                    SelectField {
                        label = t("calendar.f-calendar", "Calendar")
                        value = form.calendarId
                        options = calendarOptions
                        inputId = "calendar-ev-calendar"
                        error = errors["calendarId"]
                        onChange = { v -> change { it.copy(calendarId = v) } }
                    }
                    div {
                        className = cx("calendar-form-toggle")
                        Toggle {
                            label = t("calendar.f-all-day", "All day")
                            checked = form.allDay
                            onChange = { v -> change { it.copy(allDay = v) } }
                        }
                    }
                }
                div {
                    className = cx("calendar-form-row", "calendar-form-times")
                    TextField {
                        label = if (form.allDay) t("calendar.f-first-day", "First day") else t("calendar.f-start", "Starts")
                        type = "date"
                        value = form.startDate.toString()
                        inputId = "calendar-ev-start-date"
                        error = errors["start"].takeIf { form.allDay }
                        onChange = { v ->
                            LocalDate.parse(v)?.let { d ->
                                // Moving the start moves the end with it (same length).
                                change { f -> f.copy(startDate = d, endDate = f.endDate.plusDays(d.epochDay - f.startDate.epochDay)) }
                            }
                        }
                    }
                    if (!form.allDay) {
                        TextField {
                            label = t("calendar.f-start-time", "Start time")
                            type = "time"
                            value = form.startTime
                            inputId = "calendar-ev-start-time"
                            error = errors["start"]
                            onChange = { v -> change { it.copy(startTime = v) } }
                        }
                    }
                    TextField {
                        label = if (form.allDay) t("calendar.f-last-day", "Last day") else t("calendar.f-end", "Ends")
                        type = "date"
                        value = form.endDate.toString()
                        inputId = "calendar-ev-end-date"
                        error = errors["end"].takeIf { form.allDay }
                        onChange = { v -> LocalDate.parse(v)?.let { d -> change { it.copy(endDate = d) } } }
                    }
                    if (!form.allDay) {
                        TextField {
                            label = t("calendar.f-end-time", "End time")
                            type = "time"
                            value = form.endTime
                            inputId = "calendar-ev-end-time"
                            error = errors["end"]
                            onChange = { v -> change { it.copy(endTime = v) } }
                        }
                    }
                }
                if (!form.allDay) {
                    SelectField {
                        label = t("calendar.f-zone", "Time zone")
                        value = form.timezone
                        options = zoneOptions
                        inputId = "calendar-ev-zone"
                        error = errors["timezone"]
                        onChange = { v -> change { it.copy(timezone = v) } }
                    }
                }
                RepeatEditor {
                    this.form = form
                    error = errors["recurrence"]
                    onChange = { edit -> change { it.copy(repeat = edit(it.repeat)) } }
                }
                ReminderEditor {
                    reminders = form.reminders
                    error = errors["reminders"]
                    onChange = { edit -> change { it.copy(reminders = edit(it.reminders)) } }
                }
                TextField {
                    label = t("calendar.f-location", "Location")
                    value = form.location
                    inputId = "calendar-ev-location"
                    error = errors["location"]
                    onChange = { v -> change { it.copy(location = v) } }
                }
                TextArea {
                    label = t("calendar.f-description", "Description")
                    value = form.description
                    rows = 3
                    inputId = "calendar-ev-description"
                    hint = t("calendar.f-description-hint", "Markdown")
                    error = errors["description"]
                    onChange = { v -> change { it.copy(description = v) } }
                }
            }
        }

        if (askScope) {
            ScopeDialog {
                open = true
                title = t("calendar.save-recurring", "Change a repeating event")
                confirmLabel = t("calendar.save", "Save")
                this.scopes = scopes
                busy = saving
                onConfirm = ::update
                onCancel = { setAskScope(false) }
            }
        }
    }

private val FORM_FIELDS = setOf("title", "calendarId", "start", "end", "timezone", "recurrence", "reminders", "location", "description")

external interface RepeatEditorProps : Props {
    var form: EventForm
    var error: String?

    /** A change of the draft, applied to the current one. */
    var onChange: ((RecurrenceDraft) -> RecurrenceDraft) -> Unit
}

/** The repeat part of the form, with the rule in words and the next dates it gives. */
val RepeatEditor =
    FC<RepeatEditorProps>("CalendarRepeatEditor") { props ->
        val f = props.form
        val r = f.repeat
        val start = f.startDate
        val unit =
            when (r.kind) {
                RepeatKind.DAILY -> "day"
                RepeatKind.WEEKLY -> "week"
                RepeatKind.MONTHLY -> "month"
                RepeatKind.YEARLY -> "year"
                else -> ""
            }
        fieldset {
            className = cx("calendar-repeat")
            asDynamic()["data-testid"] = "calendar-repeat"
            legend {
                className = cx("ui-field-label")
                +t("calendar.f-repeat", "Repeat")
            }
            SelectField {
                label = t("calendar.f-repeat", "Repeat")
                hideLabel = true
                value = r.kind.name
                inputId = "calendar-ev-repeat"
                options =
                    listOf(
                        SelectOption(RepeatKind.NONE.name, t("calendar.r-none", "Does not repeat")),
                        SelectOption(RepeatKind.DAILY.name, t("calendar.r-daily", "Daily")),
                        SelectOption(RepeatKind.WEEKLY.name, t("calendar.r-weekly", "Weekly")),
                        SelectOption(RepeatKind.MONTHLY.name, t("calendar.r-monthly", "Monthly")),
                        SelectOption(RepeatKind.YEARLY.name, t("calendar.r-yearly", "Yearly")),
                        SelectOption(RepeatKind.CUSTOM.name, t("calendar.r-custom", "Custom rule (RRULE)")),
                    )
                onChange = { v ->
                    val kind = RepeatKind.valueOf(v)
                    val current = f.recurrence()
                    props.onChange { d ->
                        d.copy(
                            kind = kind,
                            weekdays = if (kind == RepeatKind.WEEKLY && d.weekdays.isEmpty()) setOf(start.weekday) else d.weekdays,
                            custom = if (kind == RepeatKind.CUSTOM && d.custom.isBlank()) current ?: "FREQ=WEEKLY" else d.custom,
                        )
                    }
                }
            }
            if (r.kind == RepeatKind.CUSTOM) {
                TextField {
                    label = t("calendar.f-rule", "Rule")
                    value = r.custom
                    inputId = "calendar-ev-rule"
                    hint =
                        t(
                            "calendar.f-rule-hint",
                            "FREQ (DAILY, WEEKLY, MONTHLY, YEARLY), INTERVAL, COUNT or UNTIL, BYDAY, BYMONTHDAY, BYMONTH, WKST",
                        )
                    onChange = { v -> props.onChange { d -> d.copy(custom = v) } }
                }
            } else if (r.kind != RepeatKind.NONE) {
                div {
                    className = cx("calendar-form-row")
                    TextField {
                        label = t("calendar.f-every", "Every ({unit}s)", "unit" to unit)
                        type = "number"
                        value = r.interval.toString()
                        inputId = "calendar-ev-interval"
                        onChange = { v -> props.onChange { d -> d.copy(interval = v.toIntOrNull()?.coerceIn(1, 999) ?: 1) } }
                    }
                    if (r.kind == RepeatKind.MONTHLY) {
                        val n = RecurrenceDraft.weekOfMonth(start)
                        SelectField {
                            label = t("calendar.f-on", "On")
                            value = r.monthlyMode.name
                            inputId = "calendar-ev-monthly"
                            options =
                                listOf(
                                    SelectOption(MonthlyMode.DAY_OF_MONTH.name, t("calendar.r-day-n", "Day {n}", "n" to start.day)),
                                    SelectOption(
                                        MonthlyMode.WEEKDAY_OF_MONTH.name,
                                        t("calendar.r-nth", "The {nth} {day}", "nth" to ordinalWord(n), "day" to start.weekday.longName()),
                                    ),
                                )
                            onChange = { v -> props.onChange { d -> d.copy(monthlyMode = MonthlyMode.valueOf(v)) } }
                        }
                    }
                }
                if (r.kind == RepeatKind.WEEKLY) {
                    div {
                        className = cx("calendar-weekdays")
                        role = role("group")
                        ariaLabel = t("calendar.f-weekdays", "On these days")
                        for (w in Weekday.entries) {
                            val on = w in r.weekdays
                            button {
                                key = Key(w.code)
                                type = buttonType
                                className = cx("calendar-weekday", "calendar-weekday--on".takeIf { on })
                                ariaPressed = ariaPressed(on)
                                asDynamic()["data-testid"] = "calendar-weekday-${w.code}"
                                onClick = {
                                    props.onChange { d ->
                                        val next = if (w in d.weekdays) d.weekdays - w else d.weekdays + w
                                        d.copy(weekdays = next.ifEmpty { setOf(start.weekday) })
                                    }
                                }
                                span {
                                    ariaHidden = true
                                    +w.shortName().take(2)
                                }
                                span {
                                    className = cx("sr-only")
                                    +w.longName()
                                }
                            }
                        }
                    }
                }
                div {
                    className = cx("calendar-form-row")
                    SelectField {
                        label = t("calendar.f-ends", "Ends")
                        value = r.endKind.name
                        inputId = "calendar-ev-ends"
                        options =
                            listOf(
                                SelectOption(EndKind.NEVER.name, t("calendar.e-never", "Never")),
                                SelectOption(EndKind.UNTIL.name, t("calendar.e-until", "On a date")),
                                SelectOption(EndKind.COUNT.name, t("calendar.e-count", "After a number of times")),
                            )
                        onChange = { v ->
                            val kind = EndKind.valueOf(v)
                            props.onChange { d -> d.copy(endKind = kind, untilDate = d.untilDate ?: start.plusMonths(3)) }
                        }
                    }
                    when (r.endKind) {
                        EndKind.UNTIL -> {
                            TextField {
                                label = t("calendar.f-until", "Last date")
                                type = "date"
                                value = (r.untilDate ?: start).toString()
                                inputId = "calendar-ev-until"
                                onChange = { v -> LocalDate.parse(v)?.let { day -> props.onChange { d -> d.copy(untilDate = day) } } }
                            }
                        }

                        EndKind.COUNT -> {
                            TextField {
                                label = t("calendar.f-count", "Times")
                                type = "number"
                                value = r.count.toString()
                                inputId = "calendar-ev-count"
                                onChange = { v -> props.onChange { d -> d.copy(count = v.toIntOrNull()?.coerceIn(1, 1000) ?: 1) } }
                            }
                        }

                        EndKind.NEVER -> {}
                    }
                }
            }
            props.error?.let {
                span {
                    className = cx("ui-field-error")
                    asDynamic()["data-testid"] = "calendar-repeat-error"
                    +it
                }
            }
            RulePreview { form = f }
        }
    }

external interface RulePreviewProps : Props {
    var form: EventForm
}

/** The rule in words and its next dates, expanded here the way the server will (unit-tested against it). */
private val RulePreview =
    FC<RulePreviewProps>("CalendarRulePreview") { props ->
        val f = props.form
        val text = f.recurrence() ?: return@FC
        val rule = (Rrule.parse(text, f.allDay) as? RuleResult.Ok)?.rule ?: return@FC
        val start = if (f.allDay) LocalDateTime(f.startDate, 0, 0) else f.startLocal() ?: return@FC
        val next = Expand.occurrences(rule, start, f.timezone, f.allDay, limit = 5)
        p {
            className = cx("calendar-rule-preview")
            asDynamic()["data-testid"] = "calendar-rule-preview"
            span {
                className = cx("calendar-rule-words")
                +describeRule(rule, f.timezone)
            }
            if (next.isNotEmpty()) {
                span {
                    className = cx("calendar-rule-next")
                    +t(
                        "calendar.r-next",
                        "Next: {dates}",
                        "dates" to
                            next.joinToString(
                                ", ",
                            ) { "${it.local.date.weekday.shortName()} ${it.local.date.day} ${MONTH_SHORT[it.local.date.month - 1]}" },
                    )
                }
            }
        }
    }

external interface ReminderEditorProps : Props {
    var reminders: List<Int>
    var error: String?

    /** A change of the list, applied to the current one. */
    var onChange: ((List<Int>) -> List<Int>) -> Unit
}

/** Up to five reminders, minutes before the start (rule 10). */
val ReminderEditor =
    FC<ReminderEditorProps>("CalendarReminderEditor") { props ->
        val list = props.reminders.sorted()
        val left = CalendarLogic.REMINDER_PRESETS.filter { it !in list }
        div {
            className = cx("calendar-reminders")
            if (list.isNotEmpty()) {
                ul {
                    className = cx("calendar-reminder-list")
                    ariaLabel = t("calendar.reminders", "Reminders")
                    for (m in list) {
                        li {
                            key = Key("r$m")
                            Chip {
                                label = CalendarLogic.reminderLabel(m)
                                small = true
                                testId = "calendar-reminder"
                                onRemove = { props.onChange { it - m } }
                            }
                        }
                    }
                }
            }
            if (list.size < CalendarLogic.MAX_REMINDERS) {
                SelectField {
                    label = t("calendar.f-add-reminder", "Add a reminder")
                    value = ""
                    inputId = "calendar-ev-reminder"
                    error = props.error
                    options =
                        listOf(SelectOption("", t("calendar.f-choose", "Choose…"))) +
                        left.map { SelectOption(it.toString(), CalendarLogic.reminderLabel(it)) }
                    onChange = { v -> v.toIntOrNull()?.let { m -> props.onChange { (it - m + m).sorted() } } }
                }
            } else {
                props.error?.let {
                    span {
                        className = cx("ui-field-error")
                        +it
                    }
                }
            }
        }
    }

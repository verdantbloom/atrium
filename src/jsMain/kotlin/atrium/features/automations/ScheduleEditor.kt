package atrium.features.automations

import atrium.core.server.ApiProblem
import atrium.core.server.AutomationSchedulePreviewRequest
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextField
import atrium.core.ui.ariaPressed
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.ButtonType

external interface ScheduleEditorProps : Props {
    var form: AutomationForm
    var onChange: ((AutomationForm) -> AutomationForm) -> Unit
    var errors: Map<String, String>
}

/** What the preview shows: the next runs, or why the server refused the schedule. */
private data class PreviewState(
    val key: String = "",
    val loading: Boolean = false,
    val occurrences: List<String> = emptyList(),
    val minIntervalMinutes: Int? = null,
    val errors: Map<String, String> = emptyMap(),
    val failed: String? = null,
)

/**
 * The schedule part of the editor: once at a date and time, or repeating by a rule (presets with their controls, or
 * a custom RRULE), the first run, the time zone, and a live preview of the next runs from the server.
 */
val ScheduleEditor =
    FC<ScheduleEditorProps>("AutomationsScheduleEditor") { props ->
        val f = props.form
        val errors = props.errors
        val zones = useMemo(f.timezone) { Zones.all(f.timezone) }
        val browserZone = useMemo { Zones.browser() }

        fun change(transform: (AutomationForm) -> AutomationForm) = props.onChange(transform)

        div {
            className = cx("automations-schedule")
            div {
                className = cx("automations-grid")
                SelectField {
                    label = "Runs"
                    inputId = "automation-kind"
                    value = f.kind.name
                    options = listOf(SelectOption(ScheduleKind.Repeat.name, "Repeatedly"), SelectOption(ScheduleKind.Once.name, "Once"))
                    onChange = { v -> change { it.copy(kind = ScheduleKind.valueOf(v)) } }
                }
                SelectField {
                    label = "Time zone"
                    inputId = "automation-timezone"
                    value = f.timezone
                    error = errors["timezone"]
                    hint = if (f.timezone != browserZone) "Your browser is on $browserZone." else null
                    options = zones.map { SelectOption(it, it.replace('_', ' ')) }
                    onChange = { v -> change { it.copy(timezone = v) } }
                }
            }
            if (f.kind == ScheduleKind.Once) {
                div {
                    className = cx("automations-grid")
                    TextField {
                        label = "Date and time"
                        type = "datetime-local"
                        inputId = "automation-at"
                        value = f.onceAt
                        error = errors["at"]
                        hint = "In ${f.timezone.replace('_', ' ')}."
                        onChange = { v -> change { it.copy(onceAt = v.take(16)) } }
                    }
                }
            } else {
                repeatControls(f, errors, ::change)
            }
            SchedulePreview {
                form = f
                fieldErrors = errors
            }
        }
    }

private fun react.ChildrenBuilder.repeatControls(
    f: AutomationForm,
    errors: Map<String, String>,
    change: ((AutomationForm) -> AutomationForm) -> Unit,
) {
    val r = f.rule
    div {
        className = cx("automations-grid")
        SelectField {
            label = "Repeats"
            inputId = "automation-preset"
            value = f.preset.name
            options = RulePreset.entries.map { SelectOption(it.name, it.label) }
            onChange = { v -> change { it.withPreset(RulePreset.valueOf(v)) } }
        }
        TextField {
            label = "First run"
            type = "datetime-local"
            inputId = "automation-start"
            value = f.start
            error = errors["start"]
            hint = if (f.custom || f.rule.freq != Freq.Hourly) "Also sets the time of day." else "Runs count from this time."
            onChange = { v -> change { s -> s.copy(start = v.take(16)) } }
        }
    }
    if (f.custom) {
        TextField {
            label = "Rule (RRULE)"
            inputId = "automation-rule"
            value = f.ruleText
            error = errors["rule"]
            autoComplete = "off"
            placeholder = "FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1"
            hint = "An RFC 5545 rule. Hourly or slower; times of day can come from BYHOUR and BYMINUTE, else from the first run."
            onChange = { v -> change { it.withRuleText(v) } }
        }
        return
    }
    div {
        className = cx("automations-grid")
        if (f.preset != RulePreset.Weekdays) {
            TextField {
                label = "Every (${r.freq.unit}s)"
                type = "number"
                inputId = "automation-interval"
                value = r.interval.toString()
                error = errors["interval"]
                onChange = { v -> change { it.withRule(it.rule.copy(interval = v.toIntOrNull() ?: 0)) } }
            }
        }
        if (r.freq == Freq.Monthly) {
            SelectField {
                label = "On"
                inputId = "automation-monthly-by"
                value = r.monthlyBy.name
                options =
                    listOf(
                        SelectOption(MonthlyBy.MonthDay.name, "A day of the month"),
                        SelectOption(MonthlyBy.Weekday.name, "A weekday of the month"),
                    )
                onChange = { v -> change { it.withRule(it.rule.copy(monthlyBy = MonthlyBy.valueOf(v))) } }
            }
            if (r.monthlyBy == MonthlyBy.MonthDay) {
                SelectField {
                    label = "Day"
                    inputId = "automation-month-day"
                    value = r.monthDay.toString()
                    options = (1..31).map { SelectOption(it.toString(), it.toString()) } + SelectOption("-1", "Last day")
                    hint = if (r.monthDay in 29..31) "Months without this day are skipped." else null
                    onChange = { v -> change { it.withRule(it.rule.copy(monthDay = v.toInt())) } }
                }
            } else {
                SelectField {
                    label = "Which"
                    inputId = "automation-nth"
                    value = r.nth.toString()
                    options =
                        listOf(1, 2, 3, 4, -1).map {
                            SelectOption(
                                it.toString(),
                                Rrule.ordinal(it).replaceFirstChar { c ->
                                    c.uppercase()
                                },
                            )
                        }
                    onChange = { v -> change { it.withRule(it.rule.copy(nth = v.toInt())) } }
                }
                SelectField {
                    label = "Weekday"
                    inputId = "automation-nth-day"
                    value = r.nthDay.name
                    options = Weekday.entries.map { SelectOption(it.name, it.long) }
                    onChange = { v -> change { it.withRule(it.rule.copy(nthDay = Weekday.valueOf(v))) } }
                }
            }
        }
    }
    if (r.freq == Freq.Weekly && f.preset != RulePreset.Weekdays) {
        div {
            className = cx("automations-days")
            role = role("group")
            ariaLabel = "Days of the week"
            asDynamic()["data-testid"] = "automation-days"
            for (d in Weekday.entries) {
                val on = d in r.days
                button {
                    key = react.Key(d.code)
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("automations-day")
                    ariaPressed = ariaPressed(on)
                    ariaLabel = d.long
                    asDynamic()["data-day"] = d.code
                    onClick = { change { it.withRule(it.rule.copy(days = if (on) it.rule.days - d else it.rule.days + d)) } }
                    +d.short
                }
            }
        }
        errors["days"]?.let {
            span {
                className = cx("ui-field-error")
                +it
            }
        }
    }
    div {
        className = cx("automations-grid")
        SelectField {
            label = "Ends"
            inputId = "automation-end"
            value = r.end.name
            options =
                listOf(
                    SelectOption(RuleEnd.Never.name, "Never"),
                    SelectOption(RuleEnd.Count.name, "After a number of runs"),
                    SelectOption(RuleEnd.Until.name, "On a date"),
                )
            onChange = { v ->
                change { s ->
                    val end = RuleEnd.valueOf(v)
                    val until = s.rule.until.ifEmpty { if (end == RuleEnd.Until) s.start.take(10) else "" }
                    s.withRule(s.rule.copy(end = end, until = until))
                }
            }
        }
        when (r.end) {
            RuleEnd.Count -> {
                TextField {
                    label = "Number of runs"
                    type = "number"
                    inputId = "automation-count"
                    value = r.count.toString()
                    error = errors["count"]
                    onChange = { v -> change { it.withRule(it.rule.copy(count = v.toIntOrNull() ?: 0)) } }
                }
            }

            RuleEnd.Until -> {
                TextField {
                    label = "Last day"
                    type = "date"
                    inputId = "automation-until"
                    value = r.until
                    error = errors["until"]
                    onChange = { v -> change { it.withRule(it.rule.copy(until = v)) } }
                }
            }

            RuleEnd.Never -> {}
        }
    }
    errors["rule"]?.let {
        span {
            className = cx("ui-field-error")
            +it
        }
    }
}

private external interface SchedulePreviewProps : Props {
    var form: AutomationForm
    var fieldErrors: Map<String, String>
}

/**
 * The next runs as the server computes them (`POST /automations/schedule-preview`), a moment after the schedule
 * stops changing. Requests are never cut off (a stale answer is dropped instead).
 */
private val SchedulePreview =
    FC<SchedulePreviewProps>("AutomationsSchedulePreview") { props ->
        val f = props.form
        val (state, setState) = useState(PreviewState())
        val latest = useRef(0)
        val schedule = f.schedule()
        val local = f.validate().filterKeys { it in setOf("at", "start", "rule", "interval", "days", "count", "until", "timezone") }
        val previewKey = if (schedule == null || local.isNotEmpty()) "" else "${f.timezone}|$schedule"
        val summary =
            when {
                f.kind == ScheduleKind.Once -> {
                    if (AutomationForm.LOCAL.matches(
                            f.onceAt,
                        )
                    ) {
                        "Once, ${Zones.describeLocal(f.onceAt)}"
                    } else {
                        "Once"
                    }
                }

                f.custom -> {
                    Rrule.describeText(f.ruleText, f.start)
                }

                else -> {
                    Rrule.describe(f.rule, f.start)
                }
            }

        useEffect(previewKey) {
            if (previewKey.isEmpty()) {
                setState(PreviewState())
                return@useEffect
            }
            setState { it.copy(loading = true) }
            delay(350)
            val seq = (latest.current ?: 0) + 1
            latest.current = seq
            val body = AutomationSchedulePreviewRequest(schedule = schedule!!, timezone = f.timezone, count = AutomationLimits.PREVIEW)
            AppScope.launch {
                val next =
                    try {
                        val p = Server.automations.previewAutomationSchedule(body)
                        PreviewState(key = previewKey, occurrences = p.occurrences, minIntervalMinutes = p.minIntervalMinutes)
                    } catch (e: ApiProblem) {
                        val fields = AutomationForm.serverErrors(e)
                        if (fields.isNotEmpty()) {
                            PreviewState(key = previewKey, errors = fields)
                        } else {
                            PreviewState(key = previewKey, failed = AutomationLogic.problemText(e, "preview schedules"))
                        }
                    }
                if (latest.current == seq) setState(next)
            }
        }

        div {
            className = cx("automations-preview")
            asDynamic()["data-testid"] = "automation-preview"
            p {
                className = cx("automations-preview-summary")
                asDynamic()["data-testid"] = "automation-schedule-summary"
                +summary
                +" · "
                +f.timezone.replace('_', ' ')
            }
            div {
                ariaLive = "polite".unsafeCast<react.dom.aria.AriaLive>()
                when {
                    previewKey.isEmpty() -> {
                        p {
                            className = cx("automations-hint")
                            +"Complete the schedule to see its next runs."
                        }
                    }

                    state.loading || state.key != previewKey -> {
                        div {
                            className = cx("automations-preview-loading")
                            Spinner {
                                small = true
                                label = "Checking the schedule"
                            }
                            span { +"Checking the schedule…" }
                        }
                    }

                    state.failed != null -> {
                        p {
                            className = cx("ui-field-error")
                            +"Couldn't check the schedule: ${state.failed}"
                        }
                    }

                    state.errors.isNotEmpty() -> {
                        div {
                            className = cx("automations-preview-errors")
                            asDynamic()["data-testid"] = "automation-preview-error"
                            for ((field, message) in state.errors) {
                                p {
                                    key = react.Key(field)
                                    className = cx("ui-field-error")
                                    +message
                                }
                            }
                        }
                    }

                    state.occurrences.isEmpty() -> {
                        p {
                            className = cx("automations-hint")
                            +"This schedule has no run after now."
                        }
                    }

                    else -> {
                        span {
                            className = cx("automations-preview-label")
                            id = atrium.core.ui.id("automation-preview-label")
                            +"Next runs"
                        }
                        ol {
                            className = cx("automations-preview-list")
                            ariaLabelledBy = atrium.core.ui.id("automation-preview-label")
                            val browser = Zones.browser()
                            for (o in state.occurrences) {
                                li {
                                    key = react.Key(o)
                                    span { +Zones.describe(o, f.timezone, withZone = true) }
                                    if (browser != f.timezone) {
                                        span {
                                            className = cx("automations-preview-local")
                                            +"your time: ${Zones.describe(o, browser)}"
                                        }
                                    }
                                }
                            }
                        }
                        state.minIntervalMinutes?.let {
                            p {
                                className = cx("automations-hint")
                                +"Repeating runs must be at least $it minutes apart."
                            }
                        }
                    }
                }
            }
        }
    }

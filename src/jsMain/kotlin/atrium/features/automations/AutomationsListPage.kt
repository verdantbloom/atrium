package atrium.features.automations

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationUpdate
import atrium.core.server.Pager
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

/** The list's `enabled` filter. */
private enum class EnabledFilter(
    val api: Boolean?,
    val label: String,
) {
    Any(null, "On and off"),
    On(true, "On only"),
    Off(false, "Off and paused"),
}

/** The list's `sort`. */
private enum class AutomationSort(
    val api: String,
    val label: String,
) {
    Next("nextRunAt", "Next to run"),
    Name("name", "Name"),
    Created("-createdAt", "Newest"),
}

private const val PAGE_SIZE = 30

/** `/automations`: the caller's automations; search, filter, sort; turn on or off, run now, edit, delete. */
val AutomationsListPage =
    FC<RouteProps>("AutomationsListPage") {
        useStore(atrium.core.session.Auth).me ?: return@FC
        val (typed, setTyped) = useState("")
        val (query, setQuery) = useState("")
        val (enabled, setEnabled) = useState(EnabledFilter.Any)
        val (sort, setSort) = useState(AutomationSort.Next)
        val (reloadKey, setReloadKey) = useState(0)
        val (deleting, setDeleting) = useState<Automation?>(null)
        val (busy, setBusy) = useState(false)
        val (running, setRunning) = useState<Set<String>>(emptySet())

        // `q` needs 2–200 characters; it is sent a moment after typing stops.
        useEffect(typed) {
            val q = typed.trim()
            if (q.isNotEmpty()) delay(250)
            setQuery(if (q.length >= 2) q.take(200) else "")
        }

        val pager =
            useMemo(query, enabled, sort, reloadKey) {
                Pager(
                    { cursor ->
                        Server.automations.listAutomations(
                            cursor = cursor,
                            limit = PAGE_SIZE,
                            q = query.ifEmpty { null },
                            enabled = enabled.api,
                            sort = sort.api,
                        )
                    },
                    key = { it.id },
                )
            }
        useEffect(pager) { pager.reload() }
        val list = useStore(pager)

        // Live: created, changed, paused or deleted here, in another tab or by the scheduler. Events are hints: reload.
        useSyncEffect(Unit) {
            var timer: Int? = null
            val bump = {
                timer?.let { atrium.core.js.clearTimeout(it) }
                timer = atrium.core.js.setTimeout({ setReloadKey { it + 1 } }, 300)
            }
            val off1 = Realtime.on(RealtimeEvents.AutomationChanged) { _, _ -> bump() }
            val off2 = Realtime.onReconnect { bump() }
            return@useSyncEffect {
                off1()
                off2()
                timer?.let { atrium.core.js.clearTimeout(it) }
            }
        }

        fun replace(a: Automation) = pager.edit { items -> items.map { if (it.id == a.id) a else it } }

        fun toggle(a: Automation) {
            val on = !a.enabled
            replace(a.copy(enabled = on))
            AppScope.launch {
                try {
                    replace(Server.automations.updateAutomation(a.id, AutomationUpdate(enabled = on), ifMatch = a.version))
                    Toasts.show(if (on) "${a.name} is on" else "${a.name} is off", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    replace(a)
                    if (e.code == ApiProblem.VERSION_MISMATCH || e.isNotFound) setReloadKey { it + 1 }
                    Toasts.show(
                        if (e.code == ApiProblem.VERSION_MISMATCH) {
                            "${a.name} changed meanwhile. The list shows the latest version now."
                        } else {
                            AutomationLogic.problemText(e, "change automations")
                        },
                        ToastKind.Error,
                    )
                }
            }
        }

        fun runNow(a: Automation) {
            if (a.id in running) return
            setRunning { it + a.id }
            AppScope.launch {
                try {
                    Server.automations.runAutomation(a.id)
                    Toasts.show("${a.name} is running. Its page shows the result.", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    Toasts.show(AutomationLogic.problemText(e, "run automations"), ToastKind.Error)
                } finally {
                    setRunning { it - a.id }
                }
            }
        }

        val filtered = query.isNotEmpty() || enabled != EnabledFilter.Any

        div {
            className = cx("ui-page", "automations-page")
            asDynamic()["data-testid"] = "automations-page"
            div {
                className = cx("ui-page-head", "automations-head")
                div {
                    className = cx("automations-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +"Automations"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Prompts that run on a schedule as you. Each reply lands in a chat you can open."
                    }
                }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "automations-new"
                    onClick = { Nav.go("/automations/new") }
                    +"New automation"
                }
            }
            div {
                className = cx("automations-toolbar")
                div {
                    className = cx("automations-search")
                    TextField {
                        label = "Search automations"
                        hideLabel = true
                        type = "search"
                        value = typed
                        placeholder = "Search by name"
                        inputId = "automations-search"
                        autoComplete = "off"
                        hint = if (typed.trim().length == 1) "Type at least 2 characters to search." else null
                        onChange = { setTyped(it) }
                    }
                }
                div {
                    className = cx("automations-filter")
                    SelectField {
                        label = "On or off"
                        hideLabel = true
                        inputId = "automations-enabled"
                        value = enabled.name
                        options = EnabledFilter.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setEnabled(EnabledFilter.valueOf(it)) }
                    }
                }
                div {
                    className = cx("automations-filter")
                    SelectField {
                        label = "Sort"
                        hideLabel = true
                        inputId = "automations-sort"
                        value = sort.name
                        options = AutomationSort.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setSort(AutomationSort.valueOf(it)) }
                    }
                }
            }
            when {
                list.error != null && list.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load automations: ${AutomationLogic.problemText(list.error, "list automations")}"
                        onRetry = { pager.reload() }
                    }
                }

                !list.loaded -> {
                    Skeleton { lines = 5 }
                }

                list.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Clock
                        heading = 2
                        title = if (filtered) "No automations match" else "No automations yet"
                        body =
                            if (filtered) {
                                "Try other words or clear the filters."
                            } else {
                                "Schedule a prompt: a briefing every weekday morning, a weekly summary, a reminder next Friday. " +
                                    "Atrium runs it with your rights and posts the reply to a chat."
                            }
                        if (!filtered) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                onClick = { Nav.go("/automations/new") }
                                +"New automation"
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("automations-list")
                        ariaLabel = "Automations"
                        for (a in list.items) {
                            automationRow(
                                a,
                                a.id in running,
                                onToggle = { toggle(it) },
                                onRun = { runNow(it) },
                                onDelete = { setDeleting(it) },
                            )
                        }
                    }
                    list.error?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +"Couldn't load more: ${AutomationLogic.problemText(it, "list automations")}"
                        }
                    }
                    if (list.hasMore) {
                        div {
                            className = cx("automations-actions")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = list.loading
                                testId = "automations-more"
                                onClick = { pager.loadMore() }
                                +"Show more"
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = "Delete automation?"
            message = "“${deleting?.name}” and its run history will be deleted. A run in progress is cancelled. Chats it created stay."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val a = deleting
                if (a != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.automations.deleteAutomation(a.id)
                            pager.edit { items -> items.filterNot { it.id == a.id } }
                            Toasts.show("Deleted ${a.name}", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            Toasts.show(AutomationLogic.problemText(e, "delete automations"), ToastKind.Error)
                            setReloadKey { it + 1 }
                        } finally {
                            setDeleting(null)
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

/** One automation in the list. */
private fun ChildrenBuilder.automationRow(
    a: Automation,
    starting: Boolean,
    onToggle: (Automation) -> Unit,
    onRun: (Automation) -> Unit,
    onDelete: (Automation) -> Unit,
) {
    val state = AutomationLogic.state(a)
    li {
        key = react.Key(a.id)
        className = cx("automations-row", "automations-row--off".takeIf { !a.enabled })
        asDynamic()["data-testid"] = "automation-row"
        asDynamic()["data-name"] = a.name
        div {
            className = cx("automations-row-main")
            Link {
                to = "/automations/${a.id}"
                className = cx("automations-row-title")
                span {
                    className = cx("automations-row-name")
                    +a.name
                }
                Tag {
                    tone = state.tone
                    +state.label
                }
            }
            p {
                className = cx("automations-row-schedule")
                +AutomationLogic.scheduleText(a.schedule, a.timezone)
            }
            div {
                className = cx("automations-row-meta")
                span {
                    asDynamic()["data-testid"] = "automation-next"
                    +(
                        AutomationLogic.nextRunText(a) +
                            (a.nextRunAt?.let { " (${AutomationLogic.until(it)})" } ?: "")
                    )
                }
                a.lastRunStatus?.let {
                    span {
                        +"last run ${AutomationLogic.runStatusLabel(it).lowercase()}"
                        a.lastRunAt?.let { at -> +" ${Format.age(Format.epochSeconds(at))}" }
                    }
                }
                span { +a.timezone.replace('_', ' ') }
            }
        }
        div {
            className = cx("automations-row-actions")
            Toggle {
                label = "Turn ${a.name} on or off"
                hideLabel = true
                checked = a.enabled
                onChange = { onToggle(a) }
            }
            IconButton {
                icon = IconName.Spark
                label = if (starting) "Starting ${a.name}…" else "Run ${a.name} now"
                testId = "automation-run"
                disabled = starting
                onClick = { onRun(a) }
            }
            IconButton {
                icon = IconName.Pencil
                label = "Edit ${a.name}"
                testId = "automation-edit"
                onClick = { Nav.go("/automations/${a.id}/edit") }
            }
            IconButton {
                icon = IconName.Trash
                label = "Delete ${a.name}"
                testId = "automation-delete"
                onClick = { onDelete(a) }
            }
        }
    }
}

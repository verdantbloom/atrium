package atrium.features.automations

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationRun
import atrium.core.server.AutomationRunStatus
import atrium.core.server.AutomationTargetMode
import atrium.core.server.AutomationUpdate
import atrium.core.server.Pager
import atrium.core.server.Server
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.time
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

/** The run history's `status` filter. */
private enum class RunFilter(
    val api: List<AutomationRunStatus>?,
    val label: String,
) {
    All(null, "All runs"),
    Succeeded(listOf(AutomationRunStatus.Succeeded), "Succeeded"),
    Failed(listOf(AutomationRunStatus.Failed), "Failed"),
    Skipped(listOf(AutomationRunStatus.Skipped), "Skipped"),
    Cancelled(listOf(AutomationRunStatus.Cancelled), "Cancelled"),
    Active(listOf(AutomationRunStatus.Queued, AutomationRunStatus.Running), "Queued or running"),
}

private const val RUN_PAGE = 20

/**
 * `/automations/:id`: what the automation does and when, its state (on, off, paused and why), run now, edit,
 * delete, and the run history with links to the chats, errors and warnings. Live through `automation.changed` and
 * `automation.run_changed`.
 */
val AutomationDetailPage =
    FC<RouteProps>("AutomationDetailPage") { props ->
        val automationId = props.params["id"] ?: return@FC
        val models = useStore(ModelCatalog)
        val (automation, setAutomation) = useState<Automation?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (deleted, setDeleted) = useState(false)
        val (version, setVersion) = useState(0)
        val (filter, setFilter) = useState(RunFilter.All)
        val (starting, setStarting) = useState(false)
        val (cancelling, setCancelling) = useState<Set<String>>(emptySet())
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (busy, setBusy) = useState(false)
        val (projectName, setProjectName) = useState<String?>(null)

        useEffect(automationId, version) {
            try {
                setAutomation(Server.automations.getAutomation(automationId))
                setLoadError(null)
            } catch (e: ApiProblem) {
                if (e.isNotFound && automation != null) setDeleted(true) else setLoadError(e)
            }
        }

        val pager =
            useMemo(automationId, filter) {
                Pager({ cursor ->
                    Server.automations.listAutomationRuns(
                        automationId,
                        cursor = cursor,
                        limit = RUN_PAGE,
                        status = filter.api,
                    )
                }, key = {
                    it.id
                })
            }
        // The runs once the automation itself is there (a deleted or foreign one answers 404 once, not twice).
        val loaded = automation != null
        useEffect(pager, loaded) { if (loaded) pager.reload() }
        val runs = useStore(pager)

        val projectId = automation?.target?.projectId
        useEffect(projectId) {
            setProjectName(null)
            if (projectId == null || !Rights.projects(atrium.core.session.Auth.me)) return@useEffect
            try {
                setProjectName(Server.projects.getProject(projectId).name)
            } catch (_: ApiProblem) {
                setProjectName(null)
            }
        }

        // Live: the automation and its runs change by themselves (scheduler, runs finishing, another tab).
        useSyncEffect(automationId, pager) {
            var timer: Int? = null
            val bump = {
                timer?.let { atrium.core.js.clearTimeout(it) }
                timer =
                    atrium.core.js.setTimeout({
                        setVersion { it + 1 }
                        pager.reload()
                    }, 250)
            }
            val off1 =
                Realtime.on(RealtimeEvents.AutomationChanged) { data, _ ->
                    if (data.automationId == automationId) {
                        if (data.action == "deleted") setDeleted(true) else bump()
                    }
                }
            val off2 = Realtime.on(RealtimeEvents.AutomationRunChanged) { data, _ -> if (data.automationId == automationId) bump() }
            val off3 = Realtime.onReconnect { bump() }
            return@useSyncEffect {
                off1()
                off2()
                off3()
                timer?.let { atrium.core.js.clearTimeout(it) }
            }
        }

        if (deleted) {
            div {
                className = cx("ui-page", "automations-page")
                BackLink {
                    to = "/automations"
                    label = "Automations"
                }
                EmptyState {
                    icon = IconName.Clock
                    heading = 1
                    title = "This automation was deleted"
                    body = "It was deleted, maybe in another tab. The chats it created are still in your chat list."
                }
            }
            return@FC
        }
        if (loadError != null) {
            div {
                className = cx("ui-page", "automations-page")
                BackLink {
                    to = "/automations"
                    label = "Automations"
                }
                if (loadError.isNotFound) {
                    EmptyState {
                        icon = IconName.Clock
                        heading = 1
                        title = "Automation not found"
                        body = "It was deleted, or it isn't yours. Automations are personal: only their owner sees them."
                    }
                } else {
                    LoadFailed {
                        message = "Couldn't open this automation: ${AutomationLogic.problemText(loadError, "open automations")}"
                        onRetry = { setVersion { it + 1 } }
                    }
                }
            }
            return@FC
        }
        val a = automation
        if (a == null) {
            div {
                className = cx("ui-page", "automations-page")
                Skeleton { lines = 8 }
            }
            return@FC
        }

        val state = AutomationLogic.state(a)
        val active = runs.items.firstOrNull { AutomationLogic.isActive(it.status) }

        fun toggle(on: Boolean) {
            setAutomation(a.copy(enabled = on))
            AppScope.launch {
                try {
                    setAutomation(Server.automations.updateAutomation(a.id, AutomationUpdate(enabled = on), ifMatch = a.version))
                    Toasts.show(if (on) "${a.name} is on" else "${a.name} is off", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    setAutomation(a)
                    setVersion { it + 1 }
                    Toasts.show(
                        if (e.code ==
                            ApiProblem.VERSION_MISMATCH
                        ) {
                            "It changed meanwhile; this page shows the latest version now."
                        } else {
                            AutomationLogic.problemText(e, "change automations")
                        },
                        ToastKind.Error,
                    )
                }
            }
        }

        fun runNow() {
            if (starting) return
            setStarting(true)
            AppScope.launch {
                try {
                    val run = Server.automations.runAutomation(a.id)
                    if (filter == RunFilter.All ||
                        filter == RunFilter.Active
                    ) {
                        pager.edit { items -> listOf(run) + items.filterNot { it.id == run.id } }
                    }
                    Toasts.show("Run started", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    Toasts.show(AutomationLogic.problemText(e, "run automations"), ToastKind.Error)
                    pager.reload()
                } finally {
                    setStarting(false)
                }
            }
        }

        fun cancel(run: AutomationRun) {
            if (run.id in cancelling) return
            setCancelling { it + run.id }
            AppScope.launch {
                try {
                    val after = Server.automations.cancelAutomationRun(a.id, run.id)
                    pager.edit { items -> items.map { if (it.id == after.id) after else it } }
                    Toasts.show(
                        if (after.status ==
                            AutomationRunStatus.Cancelled
                        ) {
                            "Run cancelled"
                        } else {
                            "Cancelling the run…"
                        },
                        ToastKind.Info,
                    )
                } catch (e: ApiProblem) {
                    Toasts.show(AutomationLogic.problemText(e, "cancel runs"), ToastKind.Error)
                    pager.reload()
                } finally {
                    setCancelling { it - run.id }
                }
            }
        }

        div {
            className = cx("ui-page", "automations-page", "automations-detail")
            asDynamic()["data-testid"] = "automation-detail"
            BackLink {
                to = "/automations"
                label = "Automations"
            }
            div {
                className = cx("ui-page-head", "automations-head")
                div {
                    className = cx("automations-heading")
                    div {
                        className = cx("automations-title-row")
                        h1 {
                            className = cx("ui-page-title")
                            +a.name
                        }
                        span {
                            asDynamic()["data-testid"] = "automation-state"
                            Tag {
                                tone = state.tone
                                +state.label
                            }
                        }
                    }
                    p {
                        className = cx("ui-page-sub")
                        asDynamic()["data-testid"] = "automation-schedule"
                        +"${AutomationLogic.scheduleText(a.schedule, a.timezone)} · ${a.timezone.replace('_', ' ')}"
                    }
                    p {
                        className = cx("automations-next")
                        asDynamic()["data-testid"] = "automation-next"
                        +(AutomationLogic.nextRunText(a) + (a.nextRunAt?.let { " (${AutomationLogic.until(it)})" } ?: ""))
                    }
                }
                div {
                    className = cx("automations-actions")
                    Toggle {
                        label = if (a.enabled) "On" else "Off"
                        checked = a.enabled
                        onChange = { toggle(it) }
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        icon = IconName.Spark
                        testId = "automation-run-now"
                        loading = starting
                        disabled = active != null
                        onClick = { runNow() }
                        +(if (active != null) "Running…" else "Run now")
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Pencil
                        testId = "automation-edit"
                        onClick = { Nav.go("/automations/${a.id}/edit") }
                        +"Edit"
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        testId = "automation-delete"
                        onClick = { setConfirmDelete(true) }
                        +"Delete"
                    }
                }
            }
            state.detail?.let { text ->
                div {
                    className = cx("automations-banner")
                    asDynamic()["data-testid"] = "automation-paused"
                    Notice {
                        kind = if (a.pausedReason != null) NoticeKind.Warn else NoticeKind.Info
                        +text
                    }
                }
            }
            div {
                className = cx("ui-card", "automations-card")
                dl {
                    className = cx("automations-facts")
                    fact("Model") { +(models.models.firstOrNull { it.id == a.modelId }?.name ?: a.modelId) }
                    fact("Delivery") {
                        if (a.target.mode == AutomationTargetMode.SameChat) {
                            +"The same chat every run"
                            a.target.chatId?.let { chat ->
                                +" · "
                                Link {
                                    to = "/c/$chat"
                                    +"Open the chat"
                                }
                            }
                        } else {
                            +"A new chat for each run"
                        }
                        if (a.target.projectId != null) +" · in ${projectName ?: "a project"}"
                    }
                    fact("Notifications") {
                        +(
                            listOfNotNull(
                                "when a run fails".takeIf { a.notify.onFailure != false },
                                "when a run succeeds".takeIf { a.notify.onSuccess == true },
                            ).joinToString(" and ").ifEmpty { "none (pausing is always notified)" }.replaceFirstChar { it.uppercase() }
                        )
                    }
                    val extras =
                        listOfNotNull(
                            "web search".takeIf { a.features.webSearch == true },
                            "image generation".takeIf { a.features.imageGeneration == true },
                            "code interpreter".takeIf { a.features.codeInterpreter == true },
                            a.toolIds.size
                                .takeIf { it > 0 }
                                ?.let { if (it == 1) "1 tool server" else "$it tool servers" },
                            a.knowledgeIds.size
                                .takeIf { it > 0 }
                                ?.let { if (it == 1) "1 knowledge base" else "$it knowledge bases" },
                        )
                    fact("Uses") { +(extras.joinToString(", ").ifEmpty { "The model only" }.replaceFirstChar { it.uppercase() }) }
                    if (a.consecutiveFailures > 0) {
                        fact("Failed in a row") { +a.consecutiveFailures.toString() }
                    }
                }
                h2 {
                    className = cx("automations-section-title")
                    +"Prompt"
                }
                pre {
                    className = cx("automations-prompt")
                    asDynamic()["data-testid"] = "automation-prompt"
                    +a.prompt
                }
            }
            div {
                className = cx("automations-runs-head")
                h2 {
                    className = cx("automations-section-title")
                    id = atrium.core.ui.id("automation-runs-title")
                    +"Run history"
                }
                div {
                    className = cx("automations-filter")
                    SelectField {
                        label = "Show runs"
                        hideLabel = true
                        inputId = "automation-runs-filter"
                        value = filter.name
                        options = RunFilter.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setFilter(RunFilter.valueOf(it)) }
                    }
                }
            }
            when {
                runs.error != null && runs.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load the runs: ${AutomationLogic.problemText(runs.error, "list runs")}"
                        onRetry = { pager.reload() }
                    }
                }

                !runs.loaded -> {
                    Skeleton { lines = 3 }
                }

                runs.items.isEmpty() -> {
                    p {
                        className = cx("automations-hint", "automations-runs-empty")
                        asDynamic()["data-testid"] = "automation-runs-empty"
                        +(if (filter == RunFilter.All) "No runs yet. Use Run now to try it." else "No runs with this status.")
                    }
                }

                else -> {
                    ul {
                        className = cx("automations-runs")
                        ariaLabelledBy = atrium.core.ui.id("automation-runs-title")
                        for (r in runs.items) runRow(a, r, r.id in cancelling) { cancel(it) }
                    }
                    if (runs.hasMore) {
                        div {
                            className = cx("automations-actions")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = runs.loading
                                testId = "automation-runs-more"
                                onClick = { pager.loadMore() }
                                +"Show more"
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = "Delete automation?"
            message = "“${a.name}” and its run history will be deleted. A run in progress is cancelled. Chats it created stay."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.automations.deleteAutomation(a.id)
                            Toasts.show("Deleted ${a.name}", ToastKind.Ok)
                            Nav.go("/automations", replace = true)
                        } catch (e: ApiProblem) {
                            Toasts.show(AutomationLogic.problemText(e, "delete automations"), ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setConfirmDelete(false)
                        }
                    }
                }
            }
        }
    }

private fun ChildrenBuilder.fact(
    term: String,
    value: ChildrenBuilder.() -> Unit,
) {
    div {
        className = cx("automations-fact")
        dt { +term }
        dd { value() }
    }
}

/** One run: status, trigger, when, how long, tokens, the chat, errors and warnings; cancel while it is active. */
private fun ChildrenBuilder.runRow(
    a: Automation,
    r: AutomationRun,
    cancelling: Boolean,
    onCancel: (AutomationRun) -> Unit,
) {
    li {
        key = react.Key(r.id)
        className = cx("automations-run")
        asDynamic()["data-testid"] = "automation-run-row"
        asDynamic()["data-status"] = r.status.value
        div {
            className = cx("automations-run-main")
            div {
                className = cx("automations-run-top")
                Tag {
                    tone = AutomationLogic.runStatusTone(r.status)
                    +AutomationLogic.runStatusLabel(r.status)
                }
                val at = AutomationLogic.runTime(r)
                time {
                    className = cx("automations-run-time")
                    dateTime = at
                    title = Zones.describe(at, a.timezone, withZone = true)
                    +Format.dateTime(Format.epochSeconds(at))
                }
                span {
                    className = cx("automations-run-trigger")
                    +AutomationLogic.triggerLabel(r.trigger)
                }
            }
            val meta = listOfNotNull(AutomationLogic.duration(r), AutomationLogic.usage(r))
            if (meta.isNotEmpty()) {
                p {
                    className = cx("automations-run-meta")
                    +meta.joinToString(" · ")
                }
            }
            r.error?.let { err ->
                p {
                    className = cx("automations-run-error")
                    asDynamic()["data-testid"] = "automation-run-error"
                    +AutomationLogic.problemText(err)
                    span {
                        className = cx("automations-run-code")
                        +" (${err.code})"
                    }
                }
            }
            if (r.warnings.isNotEmpty()) {
                ul {
                    className = cx("automations-run-warnings")
                    ariaLabel = "Warnings"
                    for ((i, w) in r.warnings.withIndex()) {
                        li {
                            key = react.Key("$i")
                            Tag {
                                tone = TagTone.Warn
                                +"Left out"
                            }
                            +" ${AutomationLogic.problemText(w)}"
                        }
                    }
                }
            }
        }
        div {
            className = cx("automations-run-actions")
            r.chatId?.let { chat ->
                Link {
                    to = "/c/$chat"
                    className = cx("automations-run-chat")
                    testId = "automation-run-chat"
                    +(if (AutomationLogic.isActive(r.status)) "Watch in chat" else "Open chat")
                }
            }
            if (AutomationLogic.isActive(r.status)) {
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    icon = IconName.Stop
                    testId = "automation-run-cancel"
                    loading = cancelling
                    onClick = { onCancel(r) }
                    +"Cancel"
                }
            }
        }
    }
}

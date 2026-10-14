package atrium.features.automations

import atrium.app.RouteProps
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationTargetMode
import atrium.core.server.Paging
import atrium.core.server.Project
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** `/automations/new`. */
val NewAutomationPage =
    FC<RouteProps>("NewAutomationPage") {
        AutomationEditor { automationId = null }
    }

/** `/automations/:id/edit`. */
val EditAutomationPage =
    FC<RouteProps>("EditAutomationPage") { props ->
        AutomationEditor {
            key = react.Key(props.params["id"] ?: "")
            automationId = props.params["id"]
        }
    }

private external interface AutomationEditorProps : Props {
    var automationId: String?
}

/** What the pickers offer: tool servers, knowledge bases and (with projects) the caller's own projects. */
private data class Choices(
    val tools: List<PickItem> = emptyList(),
    val knowledge: List<PickItem> = emptyList(),
    val projects: List<Project> = emptyList(),
    val loaded: Boolean = false,
)

/** The stored automation in a `412` answer (`current`), if it can be read. */
private fun currentOf(e: ApiProblem): Automation? =
    e.current?.let { runCatching { ServerJson.decodeFromJsonElement(Automation.serializer(), it) }.getOrNull() }

/**
 * Create or edit an automation: name and prompt (with the variables the server fills in), model, capabilities, tool
 * servers and knowledge bases, the schedule with its live preview, and delivery (which chat, which project,
 * notifications). Saving checks locally first; the server's field problems land on the fields.
 */
private val AutomationEditor =
    FC<AutomationEditorProps>("AutomationEditor") { props ->
        val me = useStore(Auth).me ?: return@FC
        val catalog = useStore(ModelCatalog)
        val automationId = props.automationId
        val (automation, setAutomation) = useState<Automation?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (f, setF) = useState<AutomationForm?>(null)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (conflict, setConflict) = useState<Automation?>(null)
        val (saving, setSaving) = useState(false)
        val (choices, setChoices) = useState(Choices())

        useEffect(automationId) {
            if (automationId == null) return@useEffect
            try {
                val a = Server.automations.getAutomation(automationId)
                setAutomation(a)
                setF(AutomationForm.of(a))
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        // A new automation starts on the first chat model the catalogue offers.
        useEffect(automationId, catalog.loaded) {
            if (automationId != null || !catalog.loaded) return@useEffect
            setF {
                it
                    ?: AutomationForm.blank(
                        Zones.browser(),
                        ModelCatalog.defaultIds().firstOrNull() ?: catalog.models.firstOrNull()?.id ?: "",
                    )
            }
        }
        useEffect(Unit) {
            val tools =
                try {
                    Paging.all { c -> Server.tools.listToolServers(cursor = c, limit = 200) }.map {
                        PickItem(it.id, it.name, listOfNotNull(it.description, "off".takeIf { _ -> !it.enabled }).joinToString(" · "))
                    }
                } catch (_: ApiProblem) {
                    emptyList()
                }
            val knowledge =
                try {
                    Paging
                        .all { c ->
                            Server.knowledge.listKnowledgeBases(cursor = c, limit = 200)
                        }.map { PickItem(it.id, it.name, it.description) }
                } catch (_: ApiProblem) {
                    emptyList()
                }
            val projects =
                if (Rights.projects(me)) {
                    try {
                        Server.projects
                            .listProjects()
                            .items
                            .filter { it.owner.id == me.id }
                    } catch (_: ApiProblem) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            setChoices(Choices(tools, knowledge, projects, loaded = true))
        }

        val back = if (automationId == null) "/automations" else "/automations/$automationId"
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
                    LoadFailed { message = "Couldn't open this automation: ${AutomationLogic.problemText(loadError, "open automations")}" }
                }
            }
            return@FC
        }
        if (f == null) {
            div {
                className = cx("ui-page", "automations-page")
                Skeleton { lines = 10 }
            }
            return@FC
        }

        fun change(transform: (AutomationForm) -> AutomationForm) = setF { it?.let(transform) }

        fun adopt(a: Automation) {
            setAutomation(a)
            setF(AutomationForm.of(a))
            setConflict(null)
            setErrors(emptyMap())
            setFormError(null)
        }

        fun onProblem(e: ApiProblem) {
            val fields = AutomationForm.serverErrors(e)
            when {
                e.code == ApiProblem.VERSION_MISMATCH -> {
                    setConflict(currentOf(e) ?: automation)
                    setFormError(null)
                }

                e.code == ApiProblem.VALIDATION_FAILED && fields.isNotEmpty() -> {
                    setErrors(fields)
                    setFormError("Check the highlighted fields.")
                }

                e.code == "automations.limit_reached" -> {
                    setFormError(
                        (e.detail?.takeIf { it.isNotBlank() } ?: "You have as many automations as allowed.") +
                            " Delete one you no longer need, or ask an administrator to raise the limit.",
                    )
                }

                else -> {
                    setFormError(AutomationLogic.problemText(e, if (automation == null) "create automations" else "change automations"))
                }
            }
        }

        fun save() {
            if (saving) return
            val errs = f.validate()
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            AppScope.launch {
                setSaving(true)
                try {
                    val a = automation
                    if (a == null) {
                        val body = f.toCreate() ?: return@launch
                        try {
                            val created = Server.automations.createAutomation(body)
                            Toasts.show("Created ${created.name}", ToastKind.Ok)
                            Nav.go("/automations/${created.id}", replace = true)
                        } catch (e: ApiProblem) {
                            onProblem(e)
                        }
                    } else {
                        val change = f.toUpdate(a)
                        if (change == null) {
                            Toasts.show("Nothing to save", ToastKind.Info)
                            Nav.go("/automations/${a.id}")
                            return@launch
                        }
                        try {
                            val saved = Server.automations.updateAutomation(a.id, change.first, clear = change.second, ifMatch = a.version)
                            adopt(saved)
                            Toasts.show("Saved", ToastKind.Ok)
                            Nav.go("/automations/${saved.id}")
                        } catch (e: ApiProblem) {
                            onProblem(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        val modelOptions =
            catalog.models.map { SelectOption(it.id, it.name) }.let { opts ->
                if (f.modelId.isNotEmpty() && opts.none { it.value == f.modelId }) {
                    opts + SelectOption(f.modelId, "${f.modelId} (not available)")
                } else if (f.modelId.isEmpty()) {
                    listOf(SelectOption("", "Choose a model")) + opts
                } else {
                    opts
                }
            }

        div {
            className = cx("ui-page", "automations-page", "automations-editor")
            asDynamic()["data-testid"] = "automation-editor"
            BackLink {
                to = back
                label = automation?.name ?: "Automations"
            }
            div {
                className = cx("ui-page-head", "automations-head")
                div {
                    className = cx("automations-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +(automation?.let { "Edit ${it.name}" } ?: "New automation")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Runs as you, with your rights at the time of each run. "
                        +"Nobody is there to answer questions, so ask for a complete answer."
                    }
                }
            }
            if (conflict != null) {
                div {
                    className = cx("automations-banner")
                    asDynamic()["data-testid"] = "automation-conflict"
                    Notice {
                        kind = NoticeKind.Warn
                        +"This automation was changed elsewhere while you were editing (now version ${conflict.version}). "
                        +"Load that version to continue; your unsaved changes here will be replaced."
                    }
                    div {
                        className = cx("automations-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Refresh
                            testId = "automation-reload"
                            onClick = {
                                AppScope.launch {
                                    try {
                                        adopt(Server.automations.getAutomation(conflict.id))
                                    } catch (e: ApiProblem) {
                                        setFormError(AutomationLogic.problemText(e, "open automations"))
                                    }
                                }
                            }
                            +"Load the latest version"
                        }
                    }
                }
            }
            form {
                className = cx("automations-form")
                noValidate = true
                ariaLabel = automation?.let { "Edit ${it.name}" } ?: "New automation"
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                section {
                    className = cx("automations-section")
                    ariaLabelledBy = atrium.core.ui.id("automation-sec-prompt")
                    h2 {
                        id = atrium.core.ui.id("automation-sec-prompt")
                        className = cx("automations-section-title")
                        +"What it asks"
                    }
                    TextField {
                        label = "Name"
                        inputId = "automation-name"
                        value = f.name
                        error = errors["name"]
                        autoFocus = automation == null
                        placeholder = "Morning briefing"
                        onChange = { v -> change { it.copy(name = v) } }
                    }
                    TextArea {
                        label = "Prompt"
                        inputId = "automation-prompt"
                        value = f.prompt
                        rows = 7
                        error = errors["prompt"]
                        placeholder = "Today is {{CURRENT_WEEKDAY}}, {{CURRENT_DATE}}. Summarise what changed since {{LAST_RUN_AT}}."
                        hint = "${f.prompt.length} / 20,000 characters. Variables are filled in when it runs:"
                        onChange = { v -> change { it.copy(prompt = v) } }
                    }
                    ul {
                        className = cx("automations-vars")
                        ariaLabel = "Insert a variable"
                        for ((token, meaning) in AutomationLogic.variables) {
                            li {
                                key = react.Key(token)
                                Chip {
                                    label = token
                                    small = true
                                    testId = "automation-var"
                                    onClick = {
                                        change { s ->
                                            val sep =
                                                if (s.prompt.isEmpty() || s.prompt.endsWith(" ") ||
                                                    s.prompt.endsWith("\n")
                                                ) {
                                                    ""
                                                } else {
                                                    " "
                                                }
                                            s.copy(prompt = s.prompt + sep + token)
                                        }
                                    }
                                }
                                span {
                                    className = cx("sr-only")
                                    +meaning
                                }
                            }
                        }
                    }
                }
                section {
                    className = cx("automations-section")
                    ariaLabelledBy = atrium.core.ui.id("automation-sec-model")
                    h2 {
                        id = atrium.core.ui.id("automation-sec-model")
                        className = cx("automations-section-title")
                        +"Model and tools"
                    }
                    div {
                        className = cx("automations-grid")
                        SelectField {
                            label = "Model"
                            inputId = "automation-model"
                            value = f.modelId
                            error = errors["modelId"]
                            options = modelOptions
                            hint = if (catalog.models.isEmpty() && catalog.loaded) "No chat models are available to you." else null
                            onChange = { v -> change { it.copy(modelId = v) } }
                        }
                    }
                    featureToggles(f, me, errors["features"], ::change)
                    if (!choices.loaded) {
                        Skeleton { lines = 2 }
                    } else {
                        div {
                            className = cx("automations-grid")
                            PickList {
                                label = "Tool servers"
                                items = choices.tools
                                selected = f.toolIds
                                max = AutomationLimits.TOOLS
                                testId = "automation-tools"
                                emptyText = "No tool servers are available to you."
                                hint = "Tools the model may call. Up to ${AutomationLimits.TOOLS}."
                                error = errors["tools"]
                                onChange = { v -> change { it.copy(toolIds = v) } }
                            }
                            PickList {
                                label = "Knowledge"
                                items = choices.knowledge
                                selected = f.knowledgeIds
                                max = AutomationLimits.KNOWLEDGE
                                testId = "automation-knowledge"
                                emptyText = "No knowledge bases are available to you."
                                hint = "Searched on each run. Up to ${AutomationLimits.KNOWLEDGE}."
                                error = errors["knowledge"]
                                onChange = { v -> change { it.copy(knowledgeIds = v) } }
                            }
                        }
                    }
                }
                section {
                    className = cx("automations-section")
                    ariaLabelledBy = atrium.core.ui.id("automation-sec-schedule")
                    h2 {
                        id = atrium.core.ui.id("automation-sec-schedule")
                        className = cx("automations-section-title")
                        +"When it runs"
                    }
                    ScheduleEditor {
                        form = f
                        onChange = { t -> change(t) }
                        this.errors = errors
                    }
                }
                section {
                    className = cx("automations-section")
                    ariaLabelledBy = atrium.core.ui.id("automation-sec-delivery")
                    h2 {
                        id = atrium.core.ui.id("automation-sec-delivery")
                        className = cx("automations-section-title")
                        +"Where replies go"
                    }
                    div {
                        className = cx("automations-grid")
                        SelectField {
                            label = "Chat"
                            inputId = "automation-target"
                            value = f.targetMode.value
                            error = errors["target"]
                            options =
                                listOf(
                                    SelectOption(AutomationTargetMode.NewChatEachRun.value, "A new chat for each run"),
                                    SelectOption(AutomationTargetMode.SameChat.value, "The same chat every run"),
                                )
                            hint =
                                if (f.targetMode == AutomationTargetMode.SameChat) {
                                    "The first run creates the chat; later runs add to it."
                                } else {
                                    "Each chat is titled with the name and the date."
                                }
                            onChange = { v -> change { it.copy(targetMode = AutomationTargetMode(v)) } }
                        }
                        if (choices.projects.isNotEmpty() || f.projectId.isNotEmpty()) {
                            val known = choices.projects.map { it.id }.toSet()
                            SelectField {
                                label = "Project"
                                inputId = "automation-project"
                                value = f.projectId
                                error = errors["projectId"]
                                options =
                                    listOf(SelectOption("", "No project")) +
                                    choices.projects.map { SelectOption(it.id, "  ".repeat((it.depth - 1).coerceAtLeast(0)) + it.name) } +
                                    listOfNotNull(
                                        f.projectId.takeIf { it.isNotEmpty() && it !in known }?.let {
                                            SelectOption(
                                                it,
                                                "A project you can't see",
                                            )
                                        },
                                    )
                                hint = "New chats are put in this project and use its instructions."
                                onChange = { v -> change { it.copy(projectId = v) } }
                            }
                        }
                    }
                    div {
                        className = cx("automations-toggles")
                        asDynamic()["data-testid"] = "automation-notify"
                        Toggle {
                            label = "Notify me when a run fails"
                            checked = f.notifyFailure
                            onChange = { v -> change { it.copy(notifyFailure = v) } }
                        }
                        Toggle {
                            label = "Notify me when a run succeeds"
                            checked = f.notifySuccess
                            onChange = { v -> change { it.copy(notifySuccess = v) } }
                        }
                    }
                    p {
                        className = cx("automations-hint")
                        +"After several failed runs in a row it is paused, and you are always told, whatever these switches say."
                    }
                    if (automation == null) {
                        div {
                            className = cx("automations-toggles")
                            Toggle {
                                label = "Turn it on now"
                                checked = f.enabled
                                onChange = { v -> change { it.copy(enabled = v) } }
                            }
                        }
                    }
                }
                formError?.let {
                    div {
                        className = cx("automations-banner")
                        asDynamic()["data-testid"] = "automation-form-error"
                        role = atrium.core.ui.role("alert")
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                }
                div {
                    className = cx("automations-actions", "automations-form-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        testId = "automation-save"
                        +(if (automation == null) "Create automation" else "Save changes")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = { Nav.go(back) }
                        +"Cancel"
                    }
                }
            }
        }
    }

/** Web search, image generation and code interpreter: offered when the instance and the caller's rights allow them (or already on). */
private fun ChildrenBuilder.featureToggles(
    f: AutomationForm,
    me: atrium.core.server.Me,
    error: String?,
    change: ((AutomationForm) -> AutomationForm) -> Unit,
) {
    val web = Rights.webSearch(me) || f.webSearch
    val img = Rights.imageGeneration(me) || f.imageGeneration
    val code = Rights.codeInterpreter(me) || f.codeInterpreter
    if (!web && !img && !code) return
    div {
        className = cx("automations-toggles")
        asDynamic()["data-testid"] = "automation-features"
        if (web) {
            Toggle {
                label = "Web search"
                checked = f.webSearch
                onChange = { v -> change { it.copy(webSearch = v) } }
            }
        }
        if (img) {
            Toggle {
                label = "Image generation"
                checked = f.imageGeneration
                onChange = { v -> change { it.copy(imageGeneration = v) } }
            }
        }
        if (code) {
            Toggle {
                label = "Code interpreter"
                checked = f.codeInterpreter
                onChange = { v -> change { it.copy(codeInterpreter = v) } }
            }
        }
    }
    error?.let {
        span {
            className = cx("ui-field-error")
            +it
        }
    }
}

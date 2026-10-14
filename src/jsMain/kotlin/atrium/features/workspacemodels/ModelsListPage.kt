package atrium.features.workspacemodels

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.Model
import atrium.core.server.ModelUnavailableReason
import atrium.core.server.ModelUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuEntry
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Modal
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** The list's filters survive a visit to the editor; reset on sign-out. */
object ModelListFilters : Store<ModelFilters>(ModelFilters())

/** What a clone or an import changed or left out, shown in a dialog. */
data class Outcome(
    val title: String,
    val intro: String,
    val lines: List<String>,
)

/** `/workspace/models`: the custom models the user can see, with search, tags, filters and row actions. */
val ModelsListPage =
    FC<RouteProps>("WorkspaceModelsListPage") {
        val me = useStore(Auth).me
        val perms = ModelPerms.current()
        val filters = useStore(ModelListFilters)
        val catalog = useStore(ModelCatalog)
        val (rows, setRows) = useState<List<Model>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (version, setVersion) = useState(0)
        val (tags, setTags) = useState<List<String>>(emptyList())
        val (loadingMore, setLoadingMore) = useState(false)
        val (deleting, setDeleting) = useState<Model?>(null)
        val (busy, setBusy) = useState(false)
        val (importing, setImporting) = useState(false)
        val (exporting, setExporting) = useState(false)
        val (outcome, setOutcome) = useState<Outcome?>(null)
        val fileInput = useRef<HTMLInputElement>(null)
        // How many rows a refresh reloads (a realtime change keeps what was loaded); a filter change starts over.
        val refreshCount = useRef(0)
        val lastFilters = useRef(filters)

        useEffect(filters, version) {
            val sameFilters = lastFilters.current == filters
            lastFilters.current = filters
            if (!sameFilters && filters.q.isNotBlank()) delay(250)
            val limit =
                if (sameFilters) {
                    (refreshCount.current ?: 0).coerceIn(
                        WorkspaceModelsApi.PAGE_SIZE,
                        1000,
                    )
                } else {
                    WorkspaceModelsApi.PAGE_SIZE
                }
            try {
                val page = WorkspaceModelsApi.page(filters, null, limit)
                setRows(page.items)
                refreshCount.current = page.items.size
                setCursor(page.nextCursor)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }
        useEffect(version) {
            try {
                val all =
                    Server.models
                        .listModelTags()
                        .items
                        .map { it.name }
                setTags(all)
            } catch (_: ApiProblem) {
                setTags(emptyList())
            }
        }
        // Live: another tab, device or person changed models; events are hints, so reload what is shown.
        useSyncEffect(Unit) {
            var timer: Int? = null
            val bump = {
                timer?.let { atrium.core.js.clearTimeout(it) }
                timer = atrium.core.js.setTimeout({ setVersion { it + 1 } }, 300)
            }
            val off1 = Realtime.on(RealtimeEvents.ModelsChanged) { _, _ -> bump() }
            val off2 = Realtime.onReconnect { bump() }
            return@useSyncEffect {
                off1()
                off2()
                timer?.let { atrium.core.js.clearTimeout(it) }
            }
        }

        fun reload() = setVersion { it + 1 }

        fun replaced(m: Model) {
            setRows { list -> list?.map { if (it.id == m.id) m else it } }
            refreshPicker()
        }

        fun failed(e: Throwable) {
            if (e is ApiProblem) {
                toast(problemText(e), ToastKind.Error)
                if (e.status == 404 || e.status == 412) reload()
            } else {
                toast(e.message ?: t("workspace-models.failed", "Something went wrong."), ToastKind.Error)
            }
        }

        fun loadMore() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = WorkspaceModelsApi.page(filters, c)
                    setRows { prev ->
                        val seen = prev.orEmpty().map { it.id }.toSet()
                        val merged = prev.orEmpty() + next.items.filter { it.id !in seen }
                        refreshCount.current = merged.size
                        merged
                    }
                    setCursor(next.nextCursor)
                } catch (e: ApiProblem) {
                    failed(e)
                }
                setLoadingMore(false)
            }
        }

        fun patch(
            m: Model,
            body: ModelUpdate,
            done: String,
        ) {
            AppScope.launch {
                try {
                    replaced(Server.models.updateModel(m.id, body, ifMatch = m.version))
                    toast(done, ToastKind.Ok)
                } catch (e: ApiProblem) {
                    failed(e)
                }
            }
        }

        val actions =
            RowActions(
                toggle = { m ->
                    patch(
                        m,
                        ModelUpdate(enabled = !m.enabled),
                        if (m.enabled) {
                            t(
                                "workspace-models.turned-off",
                                "Model turned off",
                            )
                        } else {
                            t("workspace-models.turned-on", "Model turned on")
                        },
                    )
                },
                hide = { m ->
                    patch(
                        m,
                        ModelUpdate(hidden = !m.hidden),
                        if (m.hidden) {
                            t("workspace-models.shown", "Shown in the model picker")
                        } else {
                            t("workspace-models.hidden-done", "Hidden from the model picker")
                        },
                    )
                },
                clone = { m ->
                    AppScope.launch {
                        try {
                            val copy = Server.models.cloneModel(m.id)
                            toast(t("workspace-models.cloned", "Copied as “{name}”", "name" to copy.name), ToastKind.Ok)
                            if (copy.warnings.isNotEmpty()) {
                                setOutcome(
                                    Outcome(
                                        t("workspace-models.clone-warnings", "Copied, with changes"),
                                        t(
                                            "workspace-models.clone-warnings-intro",
                                            "“{name}” was copied as “{copy}”. You can't read some of its attachments, so they were left out:",
                                            "name" to m.name,
                                            "copy" to copy.id,
                                        ),
                                        copy.warnings.map { it.message },
                                    ),
                                )
                            }
                            reload()
                            refreshPicker()
                        } catch (e: ApiProblem) {
                            failed(e)
                        }
                    }
                },
                export = { m ->
                    AppScope.launch {
                        try {
                            downloadModels(listOf(m.id))
                            toast(t("workspace-models.exported-one", "Model exported"), ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            failed(e)
                        }
                    }
                },
                delete = { m -> setDeleting(m) },
            )

        fun importFile(file: dynamic) {
            setImporting(true)
            AppScope.launch {
                try {
                    val export = parseImportFile(readFileText(file))
                    val result = Server.models.importModels(export)
                    val n = result.items.size
                    toast(t("workspace-models.imported", "Imported {n}", "n" to plural(n, "model", "models")), ToastKind.Ok)
                    if (result.warnings.isNotEmpty()) {
                        setOutcome(
                            Outcome(
                                t("workspace-models.import-warnings", "Imported, with changes"),
                                t(
                                    "workspace-models.import-warnings-intro",
                                    "{n} imported. Some were changed on the way:",
                                    "n" to plural(n, "model", "models"),
                                ),
                                result.warnings.map { w ->
                                    val name = export.items.getOrNull(w.index)?.name ?: "#${w.index + 1}"
                                    "$name: ${w.message}"
                                },
                            ),
                        )
                    }
                    reload()
                    refreshPicker()
                } catch (e: ImportProblem) {
                    toast(e.message ?: "", ToastKind.Error)
                } catch (e: ApiProblem) {
                    toast(
                        if (e.status == 422 &&
                            e.errors.isNotEmpty()
                        ) {
                            e.errors.joinToString(" ") { "${it.field}: ${it.message}" }
                        } else {
                            problemText(e)
                        },
                        ToastKind.Error,
                    )
                }
                setImporting(false)
            }
        }

        div {
            className = cx("ui-page", "workspace-models-page")
            asDynamic()["data-testid"] = "workspace-models-page"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("workspace-models-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("workspace-models.title", "Models")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "workspace-models.sub",
                            "Assistants built on a base model, with their own instructions, knowledge, tools and voice.",
                        )
                    }
                }
                span { className = cx("spacer") }
                div {
                    className = cx("workspace-models-head-actions")
                    if (perms.import) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Upload
                            loading = importing
                            testId = "workspace-models-import"
                            onClick = { fileInput.current?.click() }
                            +t("workspace-models.import", "Import")
                        }
                    }
                    if (perms.export) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Download
                            loading = exporting
                            testId = "workspace-models-export"
                            onClick = {
                                setExporting(true)
                                AppScope.launch {
                                    try {
                                        val n = downloadModels()
                                        toast(
                                            t("workspace-models.exported", "Exported {n}", "n" to plural(n, "model", "models")),
                                            ToastKind.Ok,
                                        )
                                    } catch (e: ApiProblem) {
                                        failed(e)
                                    }
                                    setExporting(false)
                                }
                            }
                            +t("workspace-models.export", "Export mine")
                        }
                    }
                    if (perms.create) {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "workspace-models-new"
                            onClick = { Nav.go("/workspace/models/new") }
                            +t("workspace-models.new", "New model")
                        }
                    }
                }
                input {
                    ref = fileInput
                    type = "file".unsafeCast<InputType>()
                    accept = "application/json,.json"
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "workspace-models-import-file"
                    onChange = { e ->
                        val f =
                            e.target
                                .asDynamic()
                                .files
                                ?.item(0)
                        e.target.value = ""
                        if (f != null) importFile(f)
                    }
                }
            }
            div {
                className = cx("workspace-models-tools")
                div {
                    className = cx("workspace-models-search")
                    TextField {
                        label = t("workspace-models.search", "Search models")
                        hideLabel = true
                        type = "search"
                        placeholder = t("workspace-models.search-placeholder", "Search by name, ID, tag, base model or owner…")
                        value = filters.q
                        onChange = { v -> ModelListFilters.update { it.copy(q = v) } }
                        autoComplete = "off"
                        inputId = "workspace-models-search"
                        hint = if (filters.q.trim().length == 1) t("workspace-models.search-short", "Type at least 2 characters.") else null
                    }
                }
                SelectField {
                    label = t("workspace-models.show", "Show")
                    hideLabel = true
                    inputId = "workspace-models-ownership"
                    value = filters.ownership.name
                    options = ModelOwnership.entries.map { SelectOption(it.name, it.label) }
                    onChange = { v -> ModelListFilters.update { it.copy(ownership = ModelOwnership.valueOf(v)) } }
                }
                SelectField {
                    label = t("workspace-models.sort", "Sort by")
                    hideLabel = true
                    inputId = "workspace-models-sort"
                    value = filters.sort.name
                    options = ModelSort.entries.map { SelectOption(it.name, it.label) }
                    onChange = { v -> ModelListFilters.update { it.copy(sort = ModelSort.valueOf(v)) } }
                }
            }
            if (tags.isNotEmpty()) {
                div {
                    className = cx("workspace-models-tags")
                    role = atrium.core.ui.role("group")
                    ariaLabel = t("workspace-models.filter-tags", "Filter by tag")
                    Chip {
                        label = t("workspace-models.all-tags", "All tags")
                        small = true
                        pressed = filters.tag == null
                        onClick = { ModelListFilters.update { it.copy(tag = null) } }
                    }
                    for (name in tags) {
                        Chip {
                            key = react.Key(name)
                            label = name
                            icon = IconName.Tag
                            small = true
                            pressed = filters.tag.equals(name, ignoreCase = true)
                            testId = "workspace-models-tag"
                            onClick =
                                { ModelListFilters.update { f -> f.copy(tag = if (f.tag.equals(name, ignoreCase = true)) null else name) } }
                        }
                    }
                }
            }
            when {
                error != null && rows == null -> {
                    LoadFailed {
                        message = t("workspace-models.load-failed", "Couldn't load models: {error}", "error" to problemText(error))
                        onRetry = { reload() }
                    }
                }

                rows == null -> {
                    Skeleton { lines = 6 }
                }

                rows.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Bot
                        heading = 2
                        title =
                            if (filters.filtered) {
                                t("workspace-models.no-match", "No models match")
                            } else {
                                t("workspace-models.empty", "No models yet")
                            }
                        body =
                            when {
                                filters.filtered -> {
                                    t("workspace-models.no-match-body", "Try another search, tag or filter.")
                                }

                                !perms.create -> {
                                    t("workspace-models.empty-shared", "Models people share with you show up here.")
                                }

                                else -> {
                                    t(
                                        "workspace-models.empty-body",
                                        "Give a base model a name, instructions and tools, and it shows up in the chat's model picker.",
                                    )
                                }
                            }
                        if (!filters.filtered && perms.create) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                onClick = { Nav.go("/workspace/models/new") }
                                +t("workspace-models.new", "New model")
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("workspace-models-list")
                        asDynamic()["data-testid"] = "workspace-models-list"
                        ariaLabel = t("workspace-models.title", "Models")
                        for (m in rows) {
                            ModelRow {
                                key = react.Key(m.id)
                                model = m
                                meId = me?.id
                                canCreate = perms.create
                                canExport = perms.export
                                inChat = catalog.models.any { it.id == m.id }
                                this.actions = actions
                            }
                        }
                    }
                    if (cursor != null) {
                        div {
                            className = cx("workspace-models-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                testId = "workspace-models-more"
                                onClick = { loadMore() }
                                +t("workspace-models.more", "Show more")
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = t("workspace-models.delete-title", "Delete model?")
            message =
                t(
                    "workspace-models.delete-body",
                    "“{name}” will be deleted for everyone it is shared with. Chats that used it keep their messages.",
                    "name" to (deleting?.name ?: ""),
                )
            confirmLabel = t("workspace-models.delete", "Delete")
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val target = deleting
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.models.deleteModel(target.id)
                            toast(t("workspace-models.deleted", "Model deleted"), ToastKind.Ok)
                            setRows { list -> list?.filterNot { it.id == target.id } }
                            setDeleting(null)
                            refreshPicker()
                        } catch (e: ApiProblem) {
                            setDeleting(null)
                            failed(e)
                        }
                        setBusy(false)
                    }
                }
            }
        }

        OutcomeDialog {
            this.outcome = outcome
            onClose = { setOutcome(null) }
        }
    }

private external interface OutcomeProps : Props {
    var outcome: Outcome?
    var onClose: () -> Unit
}

private val OutcomeDialog =
    FC<OutcomeProps>("WorkspaceModelsOutcome") { props ->
        val o = props.outcome
        Modal {
            open = o != null
            title = o?.title.orEmpty()
            onClose = props.onClose
            testId = "workspace-models-outcome"
            footer =
                Button.create {
                    variant = ButtonVariant.Primary
                    testId = "workspace-models-outcome-ok"
                    onClick = props.onClose
                    +t("workspace-models.ok", "OK")
                }
            if (o != null) {
                p {
                    className = cx("workspace-models-outcome-intro")
                    +o.intro
                }
                ul {
                    className = cx("workspace-models-outcome-list")
                    for ((i, line) in o.lines.withIndex()) {
                        li {
                            key = react.Key("l$i")
                            +line
                        }
                    }
                }
            }
        }
    }

class RowActions(
    val toggle: (Model) -> Unit,
    val hide: (Model) -> Unit,
    val clone: (Model) -> Unit,
    val export: (Model) -> Unit,
    val delete: (Model) -> Unit,
)

private external interface ModelRowProps : Props {
    var model: Model
    var meId: String?
    var canCreate: Boolean
    var canExport: Boolean
    var inChat: Boolean
    var actions: RowActions
}

/** Why a model can't be used now, in words. */
fun unavailableText(reason: ModelUnavailableReason?): String =
    when (reason) {
        ModelUnavailableReason.BaseModelDisabled -> "Base model turned off"
        ModelUnavailableReason.NotOffered -> "Not offered"
        else -> "Base model unavailable"
    }

private val ModelRow =
    FC<ModelRowProps>("WorkspaceModelsRow") { props ->
        val m = props.model
        val writable = m.canWrite()
        val owner = m.owner?.takeIf { it.id != props.meId }
        val everyone = m.access?.everyone
        li {
            className = cx("workspace-models-row", "workspace-models-row--off".takeIf { !m.enabled || !m.available })
            asDynamic()["data-testid"] = "workspace-models-row"
            asDynamic()["data-model-id"] = m.id
            ModelAvatar { src = m.iconUrl }
            div {
                className = cx("workspace-models-row-main")
                div {
                    className = cx("workspace-models-row-title")
                    Link {
                        to = editorPath(m.id)
                        className = cx("workspace-models-row-name", "truncate")
                        testId = "workspace-models-row-link"
                        +m.name
                    }
                    if (!m.enabled) {
                        Tag {
                            tone = TagTone.Warn
                            +t("workspace-models.off", "Off")
                        }
                    } else if (!m.available) {
                        Tag {
                            tone = TagTone.Warn
                            +unavailableText(m.unavailableReason)
                        }
                    }
                    if (m.hidden) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.EyeOff
                            +t("workspace-models.hidden-tag", "Hidden")
                        }
                    }
                    if (everyone != null && everyone != EveryoneAccess.None) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Globe
                            +t("workspace-models.public", "Everyone")
                        }
                    } else if (m.access?.grants?.isNotEmpty() == true) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Users
                            +t("workspace-models.shared", "Shared")
                        }
                    }
                    if (!writable) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Lock
                            +t("workspace-models.read-only-tag", "Read only")
                        }
                    }
                }
                div {
                    className = cx("workspace-models-row-meta")
                    span {
                        className = cx("workspace-models-row-id", "truncate")
                        +m.id
                    }
                    m.baseModelId?.let {
                        span {
                            className = cx("truncate")
                            +t("workspace-models.on-base", "on {base}", "base" to it)
                        }
                    }
                    owner?.let {
                        span {
                            className = cx("truncate")
                            +t("workspace-models.by", "by {name}", "name" to it.name)
                        }
                    }
                    val updated = Format.epochSeconds(m.updatedAt)
                    span {
                        className = cx("workspace-models-row-age")
                        title = Format.dateTime(updated)
                        +t("workspace-models.updated", "updated {age}", "age" to Format.age(updated))
                    }
                }
                m.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    p {
                        className = cx("workspace-models-row-desc")
                        +it
                    }
                }
                if (m.tags.isNotEmpty()) {
                    div {
                        className = cx("workspace-models-row-tags")
                        for (name in m.tags) {
                            Tag {
                                key = react.Key(name)
                                tone = TagTone.Muted
                                +name
                            }
                        }
                    }
                }
            }
            div {
                className = cx("workspace-models-row-actions")
                MenuButton {
                    label = t("workspace-models.actions", "Actions for {name}", "name" to m.name)
                    testId = "workspace-models-row-menu"
                    items = rowMenu(m, writable, props)
                }
            }
        }
    }

private fun rowMenu(
    m: Model,
    writable: Boolean,
    props: ModelRowProps,
): List<MenuEntry> =
    buildList {
        add(
            MenuItem(
                if (writable) t("workspace-models.edit", "Edit") else t("workspace-models.view", "View"),
                { Nav.go(editorPath(m.id)) },
                if (writable) IconName.Pencil else IconName.Eye,
                testId = "workspace-models-action-edit",
            ),
        )
        if (props.inChat) {
            add(
                MenuItem(
                    t("workspace-models.chat", "Chat with it"),
                    { chatWith(m.id) },
                    IconName.Prompt,
                    testId = "workspace-models-action-chat",
                ),
            )
        }
        if (props.canCreate && writable) {
            add(
                MenuItem(
                    t("workspace-models.clone", "Clone"),
                    { props.actions.clone(m) },
                    IconName.Copy,
                    testId = "workspace-models-action-clone",
                ),
            )
        }
        if (writable && props.canExport) {
            add(
                MenuItem(t("workspace-models.export-one", "Export"), {
                    props.actions.export(m)
                }, IconName.Download, testId = "workspace-models-action-export"),
            )
        }
        if (writable) {
            add(MenuSeparator)
            add(
                MenuItem(
                    if (m.hidden) {
                        t(
                            "workspace-models.show-in-picker",
                            "Show in model picker",
                        )
                    } else {
                        t("workspace-models.hide-in-picker", "Hide from model picker")
                    },
                    { props.actions.hide(m) },
                    if (m.hidden) IconName.Eye else IconName.EyeOff,
                    testId = "workspace-models-action-hide",
                ),
            )
            add(
                MenuItem(
                    if (m.enabled) t("workspace-models.turn-off", "Turn off") else t("workspace-models.turn-on", "Turn on"),
                    { props.actions.toggle(m) },
                    if (m.enabled) IconName.Stop else IconName.Check,
                    testId = "workspace-models-action-toggle",
                ),
            )
        }
        if (m.isOwnerLevel()) {
            add(MenuSeparator)
            add(
                MenuItem(
                    t("workspace-models.delete", "Delete"),
                    { props.actions.delete(m) },
                    IconName.Trash,
                    danger = true,
                    testId = "workspace-models-action-delete",
                ),
            )
        }
    }

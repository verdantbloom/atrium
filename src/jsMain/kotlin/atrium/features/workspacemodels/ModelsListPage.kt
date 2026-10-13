package atrium.features.workspacemodels

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.api.bool
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.config.Models
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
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
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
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

/** `/workspace/models`: the custom models the user can see, with search, tags, filters and row actions. */
val ModelsListPage =
    FC<RouteProps>("WorkspaceModelsListPage") {
        val user = useStore(Session).user
        val perms = ModelPerms.of(user)
        val (query, setQuery) = useState("")
        val (view, setView) = useState(ModelView.All)
        val (order, setOrder) = useState(ModelOrder.Updated)
        val (tag, setTag) = useState<String?>(null)
        val (tags, setTags) = useState<List<String>>(emptyList())
        val (rows, setRows) = useState<List<WorkspaceModel>?>(null)
        val (total, setTotal) = useState(0)
        val (page, setPage) = useState(1)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (version, setVersion) = useState(0)
        val (deleting, setDeleting) = useState<WorkspaceModel?>(null)
        val (busy, setBusy) = useState(false)
        val (importing, setImporting) = useState(false)
        val fileInput = useRef<HTMLInputElement>(null)

        useEffect(query, view, order, tag, version) {
            if (query.isNotBlank()) delay(250)
            try {
                val first = WorkspaceModelsApi.list(query, view, tag, order, 1)
                setRows(first.items)
                setTotal(first.total)
                setPage(1)
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
                setRows(emptyList())
                setTotal(0)
            }
        }
        useEffect(version) {
            try {
                val all = WorkspaceModelsApi.tags()
                setTags(all)
                if (tag != null && tags.isNotEmpty() && all.none { it == tag }) setTag(null)
            } catch (_: ApiError) {
                setTags(emptyList())
            }
        }

        fun reload() = setVersion { it + 1 }

        fun replaced(m: WorkspaceModel) {
            setRows { list -> list?.map { if (it.id == m.id) m.copy(user = it.user, writeAccess = it.writeAccess) else it } }
            refreshPicker()
        }

        fun loadMore() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = WorkspaceModelsApi.list(query, view, tag, order, page + 1)
                    setRows { prev -> mergeRows(prev.orEmpty(), next.items) }
                    setTotal(next.total)
                    setPage(page + 1)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        fun runAction(
            done: String,
            block: suspend () -> Unit,
        ) {
            AppScope.launch {
                try {
                    block()
                    toast(done, ToastKind.Ok)
                } catch (e: Throwable) {
                    toast(errorText(e), ToastKind.Error)
                }
            }
        }

        val actions =
            RowActions(
                toggle = { m ->
                    runAction(
                        if (m.isActive) {
                            t(
                                "workspace-models.turned-off",
                                "Model turned off",
                            )
                        } else {
                            t("workspace-models.turned-on", "Model turned on")
                        },
                    ) {
                        replaced(WorkspaceModelsApi.toggle(m.id))
                    }
                },
                hide = { m, hidden ->
                    runAction(
                        if (hidden) {
                            t(
                                "workspace-models.hidden",
                                "Hidden from the model picker",
                            )
                        } else {
                            t("workspace-models.shown", "Shown in the model picker")
                        },
                    ) {
                        val full = WorkspaceModelsApi.get(m.id)
                        replaced(WorkspaceModelsApi.update(hiddenForm(full, hidden)))
                    }
                },
                export = { m ->
                    runAction(t("workspace-models.exported-one", "Model exported")) { downloadModels(listOf(m.id)) }
                },
                delete = { m -> setDeleting(m) },
            )

        fun importFile(file: dynamic) {
            setImporting(true)
            AppScope.launch {
                try {
                    val models = parseImport(readFileText(file))
                    WorkspaceModelsApi.import(models)
                    toast(t("workspace-models.imported", "Imported {n}", "n" to plural(models.size, "model", "models")), ToastKind.Ok)
                    reload()
                    refreshPicker()
                } catch (e: Throwable) {
                    toast(errorText(e), ToastKind.Error)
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
                        +t("workspace-models.sub", "Assistants built on a base model, with their own instructions, knowledge and tools.")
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
                    if (perms.export && total > 0) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Download
                            testId = "workspace-models-export"
                            onClick = {
                                AppScope.launch {
                                    try {
                                        val n = downloadModels()
                                        toast(
                                            t("workspace-models.exported", "Exported {n}", "n" to plural(n, "model", "models")),
                                            ToastKind.Ok,
                                        )
                                    } catch (e: Throwable) {
                                        toast(errorText(e), ToastKind.Error)
                                    }
                                }
                            }
                            +t("workspace-models.export", "Export")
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
            if (!perms.create) {
                Notice {
                    kind = NoticeKind.Info
                    +t(
                        "workspace-models.read-only",
                        "You can use the models shared with you. To build your own, ask an admin for access to workspace models.",
                    )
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
                        placeholder = t("workspace-models.search-placeholder", "Search by name, ID, base model or owner…")
                        value = query
                        onChange = { setQuery(it) }
                        autoComplete = "off"
                        inputId = "workspace-models-search"
                    }
                }
                SelectField {
                    label = t("workspace-models.show", "Show")
                    hideLabel = true
                    value = view.name
                    options = ModelView.entries.map { SelectOption(it.name, it.label) }
                    onChange = { v -> setView(ModelView.valueOf(v)) }
                }
                SelectField {
                    label = t("workspace-models.sort", "Sort by")
                    hideLabel = true
                    value = order.name
                    options = ModelOrder.entries.map { SelectOption(it.name, it.label) }
                    onChange = { v -> setOrder(ModelOrder.valueOf(v)) }
                }
            }
            if (tags.isNotEmpty()) {
                div {
                    className = cx("workspace-models-tags")
                    role = atrium.core.ui.role("group")
                    ariaLabel = t("workspace-models.filter-tags", "Filter by tag")
                    Chip {
                        label = t("workspace-models.all-tags", "All")
                        small = true
                        pressed = tag == null
                        onClick = { setTag(null) }
                    }
                    for (name in tags) {
                        Chip {
                            key = react.Key(name)
                            label = name
                            icon = IconName.Tag
                            small = true
                            pressed = tag == name
                            testId = "workspace-models-tag"
                            onClick = { setTag(if (tag == name) null else name) }
                        }
                    }
                }
            }
            when {
                error != null -> {
                    LoadFailed {
                        message = t("workspace-models.load-failed", "Couldn't load models: {error}", "error" to error)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                rows == null -> {
                    Skeleton { lines = 6 }
                }

                rows.isEmpty() -> {
                    val filtered = query.isNotBlank() || tag != null || view != ModelView.All
                    EmptyState {
                        icon = IconName.Bot
                        title =
                            if (filtered) {
                                t("workspace-models.no-match", "No models match")
                            } else {
                                t("workspace-models.empty", "No models yet")
                            }
                        body =
                            when {
                                filtered -> {
                                    t("workspace-models.no-match-body", "Try another search, tag or filter.")
                                }

                                perms.create -> {
                                    t(
                                        "workspace-models.empty-body",
                                        "Give a base model a name, instructions and tools, and it shows up in the chat's model picker.",
                                    )
                                }

                                else -> {
                                    t("workspace-models.empty-body-user", "Nobody has shared a model with you yet.")
                                }
                            }
                        if (!filtered && perms.create) {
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
                    div {
                        className = cx("workspace-models-count")
                        asDynamic()["data-testid"] = "workspace-models-count"
                        +plural(total, "model", "models")
                    }
                    ul {
                        className = cx("workspace-models-list")
                        asDynamic()["data-testid"] = "workspace-models-list"
                        for (m in rows) {
                            ModelRow {
                                key = react.Key(m.id)
                                model = m
                                me = user?.id
                                canCreate = perms.create
                                canExport = perms.export
                                this.actions = actions
                            }
                        }
                    }
                    if (rows.size < total) {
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
                            WorkspaceModelsApi.delete(target.id)
                            toast(t("workspace-models.deleted", "Model deleted"), ToastKind.Ok)
                            setDeleting(null)
                            reload()
                            refreshPicker()
                        } catch (e: Throwable) {
                            toast(errorText(e), ToastKind.Error)
                        }
                        setBusy(false)
                    }
                }
            }
        }
    }

/** Rows of a further page appended, without duplicates (a row can move between pages while loading). */
fun mergeRows(
    current: List<WorkspaceModel>,
    next: List<WorkspaceModel>,
): List<WorkspaceModel> {
    val seen = current.map { it.id }.toSet()
    return current + next.filter { it.id !in seen }
}

class RowActions(
    val toggle: (WorkspaceModel) -> Unit,
    val hide: (WorkspaceModel, Boolean) -> Unit,
    val export: (WorkspaceModel) -> Unit,
    val delete: (WorkspaceModel) -> Unit,
)

private external interface ModelRowProps : Props {
    var model: WorkspaceModel
    var me: String?
    var canCreate: Boolean
    var canExport: Boolean
    var actions: RowActions
}

private val ModelRow =
    FC<ModelRowProps>("WorkspaceModelsRow") { props ->
        val m = props.model
        // Re-render when the picker list changes (a model becomes usable in chat).
        useStore(Models)
        val writable = m.writeAccess == true
        val hidden = m.meta?.get("hidden").bool == true
        val description =
            m.meta
                ?.get("description")
                .str
                ?.trim()
                .orEmpty()
        val tagList = tagNames(m.meta?.get("tags"))
        val owner = m.user?.takeIf { it.id != props.me }
        li {
            className = cx("workspace-models-row", "workspace-models-row--off".takeIf { !m.isActive })
            asDynamic()["data-testid"] = "workspace-models-row"
            asDynamic()["data-model-id"] = m.id
            ModelAvatar {
                modelId = m.id
                version = m.updatedAt
            }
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
                    if (!m.isActive) {
                        Tag {
                            tone = TagTone.Warn
                            +t("workspace-models.off", "Off")
                        }
                    }
                    if (hidden) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.EyeOff
                            +t("workspace-models.hidden-tag", "Hidden")
                        }
                    }
                    if (isPublic(m.accessGrants)) {
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Globe
                            +t("workspace-models.public", "Everyone")
                        }
                    } else if (m.accessGrants.isNotEmpty()) {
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
                    m.updatedAt?.let {
                        span {
                            className = cx("workspace-models-row-age")
                            title = Format.dateTime(it)
                            +t("workspace-models.updated", "updated {age}", "age" to Format.age(it))
                        }
                    }
                }
                if (description.isNotEmpty()) {
                    p {
                        className = cx("workspace-models-row-desc")
                        +description
                    }
                }
                if (tagList.isNotEmpty()) {
                    div {
                        className = cx("workspace-models-row-tags")
                        for (name in tagList) {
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
                    items = rowMenu(m, writable, hidden, props)
                }
            }
        }
    }

private fun rowMenu(
    m: WorkspaceModel,
    writable: Boolean,
    hidden: Boolean,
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
        if (usableInChat(m.id)) {
            add(
                MenuItem(
                    t("workspace-models.chat", "Chat with it"),
                    { chatWith(m.id) },
                    IconName.Prompt,
                    testId = "workspace-models-action-chat",
                ),
            )
        }
        if (props.canCreate) {
            add(
                MenuItem(
                    t("workspace-models.clone", "Clone"),
                    { Nav.go("/workspace/models/new?clone=" + encodeURIComponent(m.id)) },
                    IconName.Copy,
                    testId = "workspace-models-action-clone",
                ),
            )
        }
        if (writable) {
            add(MenuSeparator)
            add(
                MenuItem(
                    if (hidden) {
                        t(
                            "workspace-models.show-in-picker",
                            "Show in model picker",
                        )
                    } else {
                        t("workspace-models.hide-in-picker", "Hide from model picker")
                    },
                    { props.actions.hide(m, !hidden) },
                    if (hidden) IconName.Eye else IconName.EyeOff,
                    testId = "workspace-models-action-hide",
                ),
            )
            add(
                MenuItem(
                    if (m.isActive) t("workspace-models.turn-off", "Turn off") else t("workspace-models.turn-on", "Turn on"),
                    { props.actions.toggle(m) },
                    IconName.Stop.takeIf { m.isActive } ?: IconName.Check,
                    testId = "workspace-models-action-toggle",
                ),
            )
            if (props.canExport) {
                add(
                    MenuItem(t("workspace-models.export-one", "Export"), {
                        props.actions.export(m)
                    }, IconName.Download, testId = "workspace-models-action-export"),
                )
            }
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

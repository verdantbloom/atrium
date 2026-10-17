package atrium.features.sidebar

import atrium.app.Shortcuts
import atrium.app.SidebarSlots
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.ChatCreate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Kbd
import atrium.core.ui.ListRow
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.Props
import react.create
import react.dom.events.DragEvent
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.mark
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.HTMLElement
import web.html.InputType

/** The sidebar's chats panel (the `SidebarSlots` seam). */
object SidebarPanels : SidebarSlots {
    override val chatsPanel: FC<Props> = ChatsPanel
}

/** Re-render every [ms] so ages ("5m") and time groups stay current. */
private fun useTick(ms: Long) {
    val (_, setTick) = useState(0)
    useEffect(Unit) {
        while (true) {
            delay(ms)
            setTick { it + 1 }
        }
    }
}

private val ChatsPanel =
    FC<Props>("SidebarChatsPanel") {
        val s = useStore(SidebarStore)
        val query = useStoreSelect(SidebarSearch) { it.query }
        val path = useStoreSelect(Nav) { it.path }
        useTick(60_000)
        div {
            className = cx("sidebar")
            asDynamic()["data-testid"] = "sidebar-panel"
            SearchBox()
            when {
                query.isNotBlank() -> {
                    SearchResults()
                }

                !s.loaded -> {
                    div {
                        className = cx("sidebar-loading")
                        Skeleton { lines = 6 }
                    }
                }

                s.error != null && s.chats.items.isEmpty() && s.pinned.items.isEmpty() -> {
                    div {
                        className = cx("sidebar-error")
                        Notice {
                            kind = NoticeKind.Error
                            +t("sidebar.load-failed", "Couldn't load your chats: {error}", "error" to s.error)
                        }
                        Button {
                            size = ButtonSize.Sm
                            variant = ButtonVariant.Ghost
                            icon = IconName.Refresh
                            onClick = { SidebarStore.reload() }
                            +t("sidebar.retry", "Try again")
                        }
                    }
                }

                else -> {
                    PinnedSection()
                    if (s.projectsEnabled) ProjectsSection()
                    ChatsSection()
                    ListRow {
                        label = t("sidebar.archived", "Archived")
                        icon = IconName.Archive
                        href = "/archived"
                        meta = s.archivedCount.takeIf { it > 0 }?.toString()
                        active = path == "/archived"
                        testId = "sidebar-archived"
                        extraClass = "sidebar-archived"
                    }
                }
            }
        }
    }

private val SearchBox =
    FC<Props>("SidebarSearchBox") {
        val query = useStoreSelect(SidebarSearch) { it.query }
        div {
            className = cx("sidebar-search")
            Icon { name = IconName.Search }
            label {
                htmlFor = atrium.core.ui.id("sidebar-search")
                className = cx("sr-only")
                +t("sidebar.search", "Search chats")
            }
            input {
                id = atrium.core.ui.id("sidebar-search")
                type = "search".unsafeCast<InputType>()
                placeholder = t("sidebar.search-placeholder", "Search chats…")
                value = query
                asDynamic().autoComplete = "off"
                asDynamic()["data-testid"] = "sidebar-search"
                onChange = { e -> SidebarSearch.setQuery(e.target.value) }
                onKeyDown = { e ->
                    if (e.key == "Escape" && query.isNotEmpty()) {
                        e.preventDefault()
                        e.stopPropagation()
                        SidebarSearch.setQuery("")
                    }
                }
            }
            if (query.isNotEmpty()) {
                IconButton {
                    icon = IconName.Close
                    label = t("sidebar.clear-search", "Clear search")
                    size = ButtonSize.Sm
                    testId = "sidebar-search-clear"
                    onClick = { SidebarSearch.setQuery("") }
                }
            }
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("sidebar-search-palette")
                title = t("sidebar.open-palette", "Search chats and features")
                asDynamic()["data-testid"] = "sidebar-open-palette"
                onClick = { SearchPalette.open() }
                Kbd { keys = Shortcuts.caps(PALETTE_KEYS) }
                span {
                    className = cx("sr-only")
                    +t("sidebar.open-palette", "Search chats and features")
                }
            }
        }
    }

/** A section heading in the mockup's style (teal caps), with optional buttons. */
private fun ChildrenBuilder.heading(
    icon: IconName,
    text: String,
    headingId: String,
    extra: ChildrenBuilder.() -> Unit = {},
) {
    div {
        className = cx("ui-section-label", "sidebar-label")
        Icon { name = icon }
        span {
            id = atrium.core.ui.id(headingId)
            +text
        }
        span { className = cx("spacer") }
        extra()
    }
}

private val PinnedSection =
    FC<Props>("SidebarPinned") {
        val list = useStoreSelect(SidebarStore) { it.pinned }
        val pinned = list.items
        section {
            className = cx("sidebar-section")
            asDynamic()["aria-labelledby"] = "sidebar-h-pinned"
            asDynamic()["data-testid"] = "sidebar-pinned"
            heading(IconName.Pin, t("sidebar.pinned", "Pinned"), "sidebar-h-pinned")
            if (pinned.isEmpty()) {
                p {
                    className = cx("sidebar-hint")
                    +t("sidebar.pinned-empty", "Shift-click a chat to pin it")
                }
            } else {
                ul {
                    className = cx("sidebar-list")
                    for (c in pinned) {
                        ChatRow {
                            key = react.Key(c.id)
                            chat = c
                            this.list = "pinned"
                            depth = 0
                        }
                    }
                }
                if (list.hasMore) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("sidebar-more", "sidebar-indent")
                        disabled = list.loading
                        onClick = { SidebarStore.loadMorePinned() }
                        +t("sidebar.show-more", "Show more")
                    }
                }
            }
        }
    }

/** Drop handlers: [accept] decides per drag item; [drop] runs on drop. */
private fun dropTarget(
    setOver: (Boolean) -> Unit,
    accept: (DragItem) -> Boolean,
    drop: (DragItem) -> Unit,
): Triple<(DragEvent<HTMLElement>) -> Unit, (DragEvent<HTMLElement>) -> Unit, (DragEvent<HTMLElement>) -> Unit> =
    Triple(
        { e ->
            val d = Drag.current
            if (d != null && accept(d)) {
                e.preventDefault()
                e.asDynamic().dataTransfer.dropEffect = "move"
                setOver(true)
            }
        },
        { e ->
            if (e.currentTarget.asDynamic().contains(e.asDynamic().relatedTarget) != true) setOver(false)
        },
        { e ->
            val d = Drag.current
            setOver(false)
            if (d != null && accept(d)) {
                e.preventDefault()
                Drag.current = null
                drop(d)
            }
        },
    )

/** Start a chat inside a project: an empty chat created there, then opened (the first message goes to it). */
internal fun newChatIn(projectId: String) {
    val models = ModelCatalog.defaultIds()
    if (models.isEmpty()) {
        toast(t("sidebar.no-models", "No models available to start a chat."), ToastKind.Error)
        return
    }
    AppScope.launch {
        try {
            val chat = Server.chats.createChat(ChatCreate(models = models.take(1), projectId = projectId))
            Nav.go("/c/${chat.id}")
        } catch (e: ApiProblem) {
            toast(friendly(e), ToastKind.Error)
        }
    }
}

private val ProjectsSection =
    FC<Props>("SidebarProjects") {
        val projects = useStoreSelect(SidebarStore) { it.projects }
        val (creating, setCreating) = useState(false)
        val (over, setOver) = useState(false)
        val requested = useStore(NewProjectRequest)
        useEffect(requested) {
            if (requested) {
                setCreating(true)
                NewProjectRequest.set(false)
            }
        }
        val tree = SidebarLogic.tree(projects)
        val (onOver, onLeave, onDrop) =
            dropTarget(
                { setOver(it) },
                accept = { it is DragItem.Project && SidebarLogic.canNest(projects, it.id, null) },
                drop = { if (it is DragItem.Project) SidebarStore.moveProject(it.id, null) },
            )
        section {
            className = cx("sidebar-section")
            asDynamic()["aria-labelledby"] = "sidebar-h-projects"
            asDynamic()["data-testid"] = "sidebar-projects"
            div {
                className = cx("sidebar-drop", "sidebar-drop--over".takeIf { over })
                asDynamic()["data-testid"] = "sidebar-projects-drop"
                onDragOver = onOver
                onDragLeave = onLeave
                this.onDrop = onDrop
                heading(IconName.Folder, t("sidebar.projects", "Projects"), "sidebar-h-projects") {
                    IconButton {
                        icon = IconName.Plus
                        label = t("sidebar.new-project", "New project")
                        size = ButtonSize.Sm
                        testId = "sidebar-new-project"
                        onClick = { setCreating(true) }
                    }
                }
            }
            if (creating) {
                NameField {
                    label = t("sidebar.project-name", "Project name")
                    placeholder = t("sidebar.project-name", "Project name")
                    testId = "sidebar-project-name"
                    onSubmit = { name -> SidebarStore.createProject(name, null) }
                    onDone = { setCreating(false) }
                }
            }
            if (tree.isEmpty() && !creating) {
                p {
                    className = cx("sidebar-hint")
                    +t("sidebar.projects-empty", "Group related chats into projects")
                }
            }
            ul {
                className = cx("sidebar-list")
                for (node in tree) {
                    ProjectItem {
                        key = react.Key(node.project.id)
                        this.node = node
                    }
                }
            }
        }
    }

external interface ProjectItemProps : Props {
    var node: ProjectNode
}

/** A project: open/close, its subprojects and chats; a drop target for chats and projects; an actions menu. */
private val ProjectItem: FC<ProjectItemProps> =
    FC("SidebarProject") { props ->
        val node = props.node
        val p = node.project
        val projects = useStoreSelect(SidebarStore) { it.projects }
        val chats = useStoreSelect(SidebarStore) { it.projectChats[p.id] }
        val sort = useStoreSelect(SidebarStore) { it.sort }
        val (renaming, setRenaming) = useState(false)
        val (adding, setAdding) = useState(false)
        val (moving, setMoving) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (settings, setSettings) = useState(false)
        val (over, setOver) = useState(false)
        val open = p.expanded
        val (onOver, onLeave, onDrop) =
            dropTarget(
                { setOver(it) },
                accept = { d ->
                    when (d) {
                        is DragItem.Chat -> d.from != p.id
                        is DragItem.Project -> SidebarLogic.canNest(projects, d.id, p.id)
                    }
                },
                drop = { d ->
                    when (d) {
                        is DragItem.Chat -> SidebarStore.moveChat(d.chat, p.id)
                        is DragItem.Project -> SidebarStore.moveProject(d.id, p.id)
                    }
                },
            )
        li {
            className = cx("sidebar-folder")
            asDynamic()["data-open"] = open.toString()
            asDynamic()["data-testid"] = "sidebar-folder"
            asDynamic()["data-folder-name"] = p.name
            asDynamic()["data-project-id"] = p.id
            div {
                className = cx("sidebar-folder-head", "sidebar-drop--over".takeIf { over })
                asDynamic().style = depthStyle(node.depth)
                onDragOver = onOver
                onDragLeave = onLeave
                this.onDrop = onDrop
                if (renaming) {
                    NameField {
                        label = t("sidebar.project-name", "Project name")
                        initial = p.name
                        testId = "sidebar-project-name"
                        onSubmit = { name -> SidebarStore.renameProject(p.id, name) }
                        onDone = { setRenaming(false) }
                    }
                } else {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("sidebar-folder-toggle")
                        ariaExpanded = open
                        asDynamic()["data-testid"] = "sidebar-folder-toggle"
                        asDynamic().draggable = true
                        onClick = { SidebarStore.toggleProject(p.id) }
                        onDragStart = { e ->
                            Drag.current = DragItem.Project(p.id)
                            val dt = e.asDynamic().dataTransfer
                            dt.effectAllowed = "move"
                            dt.setData("text/plain", p.name)
                        }
                        onDragEnd = { Drag.current = null }
                        Icon {
                            name = IconName.Down
                            extraClass = "sidebar-chev"
                        }
                        Icon { name = IconName.Folder }
                        span {
                            className = cx("sidebar-folder-name")
                            +p.name
                        }
                        if (!p.instructions.isNullOrBlank() || p.knowledge.isNotEmpty()) {
                            span {
                                className = cx("sidebar-folder-flag")
                                title = t("sidebar.project-has-settings", "Has instructions or knowledge")
                                Icon { name = IconName.Spark }
                                span {
                                    className = cx("sr-only")
                                    +t("sidebar.project-has-settings", "Has instructions or knowledge")
                                }
                            }
                        }
                        if (p.chatCount > 0) {
                            span {
                                className = cx("sidebar-meta")
                                asDynamic()["data-testid"] = "sidebar-folder-count"
                                +"${p.chatCount}"
                                span {
                                    className = cx("sr-only")
                                    +" chats"
                                }
                            }
                        }
                    }
                    span {
                        className = cx("sidebar-row-actions")
                        MenuButton {
                            label = t("sidebar.project-actions", "Actions for project {name}", "name" to p.name)
                            size = ButtonSize.Sm
                            testId = "sidebar-folder-menu"
                            items =
                                buildList {
                                    add(
                                        MenuItem(
                                            t("sidebar.new-chat-here", "New chat here"),
                                            { newChatIn(p.id) },
                                            IconName.Plus,
                                            testId = "sidebar-action-new-chat",
                                        ),
                                    )
                                    if (SidebarLogic.canAddUnder(projects, p.id)) {
                                        add(
                                            MenuItem(
                                                t("sidebar.new-subproject", "New subproject"),
                                                {
                                                    SidebarStore.setExpanded(p.id, true)
                                                    setAdding(true)
                                                },
                                                IconName.Folder,
                                                testId = "sidebar-action-subproject",
                                            ),
                                        )
                                    }
                                    add(
                                        MenuItem(
                                            t("sidebar.project-settings-item", "Instructions and files…"),
                                            { setSettings(true) },
                                            IconName.Sliders,
                                            testId = "sidebar-action-settings",
                                        ),
                                    )
                                    add(
                                        MenuItem(
                                            t("sidebar.rename", "Rename"),
                                            { setRenaming(true) },
                                            IconName.Pencil,
                                            testId = "sidebar-action-rename",
                                        ),
                                    )
                                    add(
                                        MenuItem(
                                            t("sidebar.move-project", "Move to…"),
                                            { setMoving(true) },
                                            IconName.Folder,
                                            testId = "sidebar-action-move",
                                        ),
                                    )
                                    add(MenuSeparator)
                                    add(
                                        MenuItem(
                                            t("sidebar.delete", "Delete"),
                                            { setDeleting(true) },
                                            IconName.Trash,
                                            danger = true,
                                            testId = "sidebar-action-delete",
                                        ),
                                    )
                                }
                        }
                    }
                }
            }
            if (open) {
                div {
                    className = cx("sidebar-folder-body")
                    if (adding) {
                        div {
                            asDynamic().style = depthStyle(node.depth + 1)
                            className = cx("sidebar-indent")
                            NameField {
                                label = t("sidebar.subproject-name", "Subproject name")
                                placeholder = t("sidebar.subproject-name", "Subproject name")
                                testId = "sidebar-project-name"
                                onSubmit = { name -> SidebarStore.createProject(name, p.id) }
                                onDone = { setAdding(false) }
                            }
                        }
                    }
                    if (node.children.isNotEmpty()) {
                        ul {
                            className = cx("sidebar-list")
                            for (child in node.children) {
                                ProjectItem {
                                    key = react.Key(child.project.id)
                                    this.node = child
                                }
                            }
                        }
                    }
                    ProjectChatsList {
                        projectId = p.id
                        this.chats = chats
                        depth = node.depth + 1
                        empty = node.children.isEmpty()
                        this.sort = sort
                    }
                }
            }
        }
        if (moving) {
            val inside = SidebarLogic.subtree(projects, p.id)
            PickProjectDialog {
                title = t("sidebar.move-project-title", "Move project “{name}”", "name" to p.name)
                options =
                    listOf(PickOption(null, t("sidebar.top-level", "Top level"), current = p.parentId == null)) +
                    projects
                        .filter { it.id !in inside && (it.id == p.parentId || SidebarLogic.canNest(projects, p.id, it.id)) }
                        .map { PickOption(it.id, SidebarLogic.path(projects, it.id), current = it.id == p.parentId) }
                        .sortedBy { it.label.lowercase() }
                onPick = { id ->
                    setMoving(false)
                    SidebarStore.moveProject(p.id, id)
                }
                onClose = { setMoving(false) }
            }
        }
        if (deleting) {
            DeleteProjectDialog {
                name = p.name
                onConfirm = { withChats ->
                    setDeleting(false)
                    SidebarStore.deleteProject(p.id, withChats)
                }
                onCancel = { setDeleting(false) }
            }
        }
        if (settings) {
            ProjectDialog {
                projectId = p.id
                onClose = { setSettings(false) }
            }
        }
    }

external interface ProjectChatsListProps : Props {
    var projectId: String
    var chats: ChatList?
    var depth: Int
    var empty: Boolean
    var sort: ChatSort
}

private val ProjectChatsList =
    FC<ProjectChatsListProps>("SidebarProjectChats") { props ->
        val fc = props.chats
        when {
            fc == null || (fc.loading && fc.items.isEmpty()) -> {
                div {
                    className = cx("sidebar-indent")
                    asDynamic().style = depthStyle(props.depth)
                    Skeleton { lines = 2 }
                }
            }

            fc.error != null && fc.items.isEmpty() -> {
                p {
                    className = cx("sidebar-hint", "sidebar-indent")
                    asDynamic().style = depthStyle(props.depth)
                    +fc.error
                }
            }

            fc.items.isEmpty() -> {
                if (props.empty) {
                    p {
                        className = cx("sidebar-hint", "sidebar-indent")
                        asDynamic().style = depthStyle(props.depth)
                        +t("sidebar.project-empty", "No chats yet. Drag one here.")
                    }
                }
            }

            else -> {
                for ((gi, g) in SidebarLogic.group(fc.items, props.sort).withIndex()) {
                    if (g.label.isNotEmpty() && g.label != "Today") {
                        div {
                            key = react.Key("b$gi-" + g.label)
                            className = cx("sidebar-bucket")
                            asDynamic().style = depthStyle(props.depth)
                            +g.label
                        }
                    }
                    ul {
                        key = react.Key("l$gi-" + g.label)
                        className = cx("sidebar-list")
                        ariaLabel = g.label.ifEmpty { null }
                        for (c in g.chats) {
                            ChatRow {
                                key = react.Key(c.id)
                                chat = c
                                list = props.projectId
                                depth = props.depth
                            }
                        }
                    }
                }
                if (fc.hasMore) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("sidebar-more", "sidebar-indent")
                        asDynamic().style = depthStyle(props.depth)
                        disabled = fc.loading
                        onClick = { SidebarStore.loadMoreInProject(props.projectId) }
                        +t("sidebar.show-more", "Show more")
                    }
                }
            }
        }
    }

external interface DeleteProjectProps : Props {
    var name: String
    var onConfirm: (Boolean) -> Unit
    var onCancel: () -> Unit
}

private val DeleteProjectDialog =
    FC<DeleteProjectProps>("SidebarDeleteProject") { props ->
        val (withChats, setWithChats) = useState(false)
        val canDeleteChats = Auth.can("chat.delete")
        Modal {
            open = true
            title = t("sidebar.delete-project-title", "Delete project?")
            onClose = props.onCancel
            testId = "sidebar-delete-project"
            footer =
                react.Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onCancel
                        +t("sidebar.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Danger
                        testId = "confirm-dialog-confirm"
                        onClick = { props.onConfirm(withChats && canDeleteChats) }
                        +t("sidebar.delete-project", "Delete project")
                    }
                }
            p {
                +t(
                    "sidebar.delete-project-body",
                    "“{name}” and its subprojects will be deleted. Their chats move out to your chat list unless you delete them too.",
                    "name" to props.name,
                )
            }
            if (canDeleteChats) {
                Toggle {
                    label = t("sidebar.delete-project-chats", "Also delete the chats")
                    checked = withChats
                    onChange = { setWithChats(it) }
                }
            }
        }
    }

/** The Chats section's menu: sort, tags, import and export. */
private val ChatsMenu =
    FC<Props>("SidebarChatsMenu") {
        val sort = useStoreSelect(SidebarStore) { it.sort }
        val (dialog, setDialog) = useState<String?>(null)
        MenuButton {
            label = t("sidebar.chats-options", "Chat list options")
            icon = IconName.Sort
            size = ButtonSize.Sm
            testId = "sidebar-sort"
            items =
                buildList {
                    add(MenuGroup(t("sidebar.sort-by", "Sort by")))
                    ChatSort.entries.forEach { o ->
                        add(MenuItem(o.label, { SidebarStore.setSort(o) }, checked = o == sort, testId = "sidebar-sort-${o.id}"))
                    }
                    add(MenuSeparator)
                    add(
                        MenuItem(
                            t("sidebar.manage-tags-item", "Tags…"),
                            { setDialog("tags") },
                            IconName.Tag,
                            testId = "sidebar-manage-tags-open",
                        ),
                    )
                    if (Auth.can("chat.import")) {
                        add(
                            MenuItem(
                                t("sidebar.import", "Import chats…"),
                                { setDialog("import") },
                                IconName.Upload,
                                testId = "sidebar-import-open",
                            ),
                        )
                    }
                    if (Auth.can("chat.export")) {
                        add(
                            MenuItem(
                                t("sidebar.export-all", "Export all chats"),
                                { exportAll() },
                                IconName.Download,
                                testId = "sidebar-export-all",
                            ),
                        )
                    }
                }
        }
        when (dialog) {
            "tags" -> ManageTagsDialog { onClose = { setDialog(null) } }
            "import" -> ImportDialog { onClose = { setDialog(null) } }
        }
    }

/** Download every chat as JSON Lines. */
internal fun exportAll() {
    AppScope.launch {
        try {
            SidebarApi.downloadAll()
            toast(t("sidebar.exported", "Export downloaded"), ToastKind.Ok)
        } catch (e: ApiProblem) {
            toast(friendly(e), ToastKind.Error)
        }
    }
}

private val ChatsSection =
    FC<Props>("SidebarChats") {
        val s = useStore(SidebarStore)
        val (over, setOver) = useState(false)
        val (onOver, onLeave, onDrop) =
            dropTarget(
                { setOver(it) },
                accept = { it is DragItem.Chat && it.from != null },
                drop = { if (it is DragItem.Chat) SidebarStore.moveChat(it.chat, null) },
            )
        section {
            className = cx("sidebar-section", "sidebar-drop", "sidebar-drop--over".takeIf { over })
            asDynamic()["aria-labelledby"] = "sidebar-h-chats"
            asDynamic()["data-testid"] = "sidebar-chats"
            onDragOver = onOver
            onDragLeave = onLeave
            this.onDrop = onDrop
            heading(IconName.Prompt, t("sidebar.chats", "Chats"), "sidebar-h-chats") {
                ChatsMenu()
            }
            val groups = SidebarLogic.group(s.chats.items, s.sort)
            if (groups.isEmpty()) {
                p {
                    className = cx("sidebar-hint")
                    +(
                        if (s.pinned.items.isEmpty() && s.projects.isEmpty()) {
                            t("sidebar.empty", "No chats yet. Start one and it shows up here.")
                        } else {
                            t("sidebar.empty-rest", "No other chats")
                        }
                    )
                }
            }
            for ((gi, g) in groups.withIndex()) {
                if (g.label.isNotEmpty()) {
                    div {
                        key = react.Key("b$gi-" + g.label)
                        className = cx("sidebar-bucket")
                        +g.label
                    }
                }
                ul {
                    key = react.Key("l$gi-" + g.label)
                    className = cx("sidebar-list")
                    ariaLabel = g.label.ifEmpty { null }
                    for (c in g.chats) {
                        ChatRow {
                            key = react.Key(c.id)
                            chat = c
                            list = "chats"
                            depth = 0
                        }
                    }
                }
            }
            if (s.chats.hasMore) {
                Sentinel {
                    token = s.chats.items.size
                    onVisible = { SidebarStore.loadMore() }
                }
                div {
                    className = cx("sidebar-loading-more")
                    if (s.chats.loading) Spinner { small = true }
                }
            }
        }
    }

/** A search snippet with its matches marked. */
external interface SnippetProps : Props {
    var text: String
    var highlights: List<atrium.core.server.ChatSearchSnippetHighlightsItem>
}

val Snippet =
    FC<SnippetProps>("SidebarSnippet") { props ->
        span {
            className = cx("sidebar-snippet")
            for ((i, run) in SidebarLogic.snippetRuns(props.text, props.highlights).withIndex()) {
                if (run.match) {
                    mark {
                        key = react.Key("m$i")
                        +run.text
                    }
                } else {
                    span {
                        key = react.Key("t$i")
                        +run.text
                    }
                }
            }
        }
    }

/** Inline search results (titles and messages) while the search box has text. */
private val SearchResults =
    FC<Props>("SidebarSearchResults") {
        val r = useStore(SidebarSearch)
        val location = useStore(Nav)
        section {
            className = cx("sidebar-section")
            asDynamic()["aria-labelledby"] = "sidebar-h-results"
            asDynamic()["data-testid"] = "sidebar-results"
            heading(IconName.Search, t("sidebar.results", "Results"), "sidebar-h-results") {
                if (r.loading) Spinner { small = true }
                if (!r.results.isNullOrEmpty()) {
                    button {
                        type = "button".unsafeCast<web.html.ButtonType>()
                        className = cx("sidebar-sort-cost")
                        ariaPressed = atrium.core.ui.ariaPressed(r.byCost)
                        asDynamic()["data-testid"] = "sidebar-results-by-cost"
                        title = t("sidebar.by-cost-hint", "Most expensive first (then most tokens)")
                        onClick = { SidebarSearch.setByCost(!r.byCost) }
                        +t("sidebar.by-cost", "By cost")
                    }
                }
            }
            val results = r.results?.let { if (r.byCost) SidebarLogic.byCost(it) else it }
            when {
                r.tooShort -> {
                    p {
                        className = cx("sidebar-hint")
                        role = atrium.core.ui.role("status")
                        +t("sidebar.search-short", "Type at least 2 characters.")
                    }
                }

                r.error != null -> {
                    p {
                        className = cx("sidebar-hint")
                        role = atrium.core.ui.role("alert")
                        +r.error
                    }
                }

                results == null -> {
                    div {
                        className = cx("sidebar-loading")
                        Skeleton { lines = 3 }
                    }
                }

                results.isEmpty() -> {
                    p {
                        className = cx("sidebar-hint")
                        role = atrium.core.ui.role("status")
                        +t("sidebar.no-results", "No chats match “{q}”", "q" to r.query.trim())
                    }
                }

                else -> {
                    ul {
                        className = cx("sidebar-list")
                        for (c in results) {
                            val href = "/c/${c.id}"
                            val snippet = c.snippet
                            li {
                                key = react.Key(c.id)
                                className = cx("sidebar-row", "sidebar-result", "sidebar-row--current".takeIf { location.path == href })
                                asDynamic()["data-testid"] = "sidebar-result"
                                asDynamic()["data-chat-id"] = c.id
                                a {
                                    this.href = href
                                    className = cx("sidebar-result-link")
                                    if (location.path == href) asDynamic()["aria-current"] = "page"
                                    onClick = { e ->
                                        if (!e.ctrlKey && !e.metaKey && !e.altKey && !e.shiftKey && e.asDynamic().button == 0) {
                                            e.preventDefault()
                                            Nav.go(href)
                                        }
                                    }
                                    span {
                                        className = cx("sidebar-result-head")
                                        if (c.archived) Icon { name = IconName.Archive }
                                        span {
                                            className = cx("sidebar-chat-title")
                                            +SidebarLogic.titleOf(c.title)
                                        }
                                        span {
                                            className = cx("sidebar-meta")
                                            +Format.age(Format.epochSeconds(c.updatedAt))
                                        }
                                    }
                                    if (snippet != null && snippet.messageId != null) {
                                        Snippet {
                                            text = snippet.text
                                            highlights = snippet.highlights
                                        }
                                    }
                                    if (c.tags.isNotEmpty()) {
                                        span {
                                            className = cx("sidebar-result-tags")
                                            for (tag in c.tags.take(4)) {
                                                span {
                                                    key = react.Key(tag)
                                                    className = cx("sidebar-tag")
                                                    +tag
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (r.hasMore) {
                        Sentinel {
                            token = results.size
                            onVisible = { SidebarSearch.loadMore() }
                        }
                    }
                }
            }
        }
    }

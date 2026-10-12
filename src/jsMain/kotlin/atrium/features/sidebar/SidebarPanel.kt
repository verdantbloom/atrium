package atrium.features.sidebar

import atrium.app.Shortcuts
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.seams.SidebarSlots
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
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import react.ChildrenBuilder
import react.FC
import react.Props
import react.create
import react.dom.events.DragEvent
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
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

                s.error != null && s.chats.isEmpty() && s.pinned.isEmpty() -> {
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
                    if (s.foldersEnabled) ProjectsSection()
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
        val pinned = useStoreSelect(SidebarStore) { it.pinned }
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
                            folderId = null
                            this.pinned = true
                            depth = 0
                        }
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

private val ProjectsSection =
    FC<Props>("SidebarProjects") {
        val folders = useStoreSelect(SidebarStore) { it.folders }
        val (creating, setCreating) = useState(false)
        val (over, setOver) = useState(false)
        val requested = useStore(NewProjectRequest)
        useEffect(requested) {
            if (requested) {
                setCreating(true)
                NewProjectRequest.set(false)
            }
        }
        val tree = SidebarLogic.tree(folders)
        val (onOver, onLeave, onDrop) =
            dropTarget(
                { setOver(it) },
                accept = { it is DragItem.Folder && SidebarLogic.canNest(folders, it.id, null) },
                drop = { if (it is DragItem.Folder) SidebarStore.moveFolder(it.id, null) },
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
                    onSubmit = { name -> SidebarStore.createFolder(name, null) }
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
                    FolderItem {
                        key = react.Key(node.folder.id)
                        this.node = node
                    }
                }
            }
        }
    }

external interface FolderItemProps : Props {
    var node: FolderNode
}

/** A project: open/close, its subprojects and chats; a drop target for chats and projects; an actions menu. */
private val FolderItem: FC<FolderItemProps> =
    FC("SidebarFolder") { props ->
        val node = props.node
        val f = node.folder
        val folders = useStoreSelect(SidebarStore) { it.folders }
        val chats = useStoreSelect(SidebarStore) { it.folderChats[f.id] }
        val sort = useStoreSelect(SidebarStore) { it.sort }
        val (renaming, setRenaming) = useState(false)
        val (adding, setAdding) = useState(false)
        val (moving, setMoving) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (over, setOver) = useState(false)
        val open = f.isExpanded
        val (onOver, onLeave, onDrop) =
            dropTarget(
                { setOver(it) },
                accept = { d ->
                    when (d) {
                        is DragItem.Chat -> d.from != f.id
                        is DragItem.Folder -> SidebarLogic.canNest(folders, d.id, f.id)
                    }
                },
                drop = { d ->
                    when (d) {
                        is DragItem.Chat -> SidebarStore.moveChat(d.chat, f.id)
                        is DragItem.Folder -> SidebarStore.moveFolder(d.id, f.id)
                    }
                },
            )
        li {
            className = cx("sidebar-folder")
            asDynamic()["data-open"] = open.toString()
            asDynamic()["data-testid"] = "sidebar-folder"
            asDynamic()["data-folder-name"] = f.name
            div {
                className = cx("sidebar-folder-head", "sidebar-drop--over".takeIf { over })
                asDynamic().style = depthStyle(node.depth)
                onDragOver = onOver
                onDragLeave = onLeave
                this.onDrop = onDrop
                if (renaming) {
                    NameField {
                        label = t("sidebar.project-name", "Project name")
                        initial = f.name
                        testId = "sidebar-project-name"
                        onSubmit = { name -> SidebarStore.renameFolder(f.id, name) }
                        onDone = { setRenaming(false) }
                    }
                } else {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("sidebar-folder-toggle")
                        ariaExpanded = open
                        asDynamic()["data-testid"] = "sidebar-folder-toggle"
                        asDynamic().draggable = true
                        onClick = { SidebarStore.toggleFolder(f.id) }
                        onDragStart = { e ->
                            Drag.current = DragItem.Folder(f.id)
                            val dt = e.asDynamic().dataTransfer
                            dt.effectAllowed = "move"
                            dt.setData("text/plain", f.name)
                        }
                        onDragEnd = { Drag.current = null }
                        Icon {
                            name = IconName.Down
                            extraClass = "sidebar-chev"
                        }
                        Icon { name = IconName.Folder }
                        span {
                            className = cx("sidebar-folder-name")
                            +f.name
                        }
                        if (chats != null && !chats.loading) {
                            span {
                                className = cx("sidebar-meta")
                                +"${chats.chats.size}${if (chats.hasMore) "+" else ""}"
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
                            label = t("sidebar.project-actions", "Actions for project {name}", "name" to f.name)
                            size = ButtonSize.Sm
                            testId = "sidebar-folder-menu"
                            items =
                                listOf(
                                    MenuItem(
                                        t("sidebar.new-subproject", "New subproject"),
                                        {
                                            SidebarStore.setExpanded(f.id, true)
                                            setAdding(true)
                                        },
                                        IconName.Plus,
                                        testId = "sidebar-action-subproject",
                                    ),
                                    MenuItem(
                                        t("sidebar.rename", "Rename"),
                                        { setRenaming(true) },
                                        IconName.Pencil,
                                        testId = "sidebar-action-rename",
                                    ),
                                    MenuItem(
                                        t("sidebar.move-project", "Move to…"),
                                        { setMoving(true) },
                                        IconName.Folder,
                                        testId = "sidebar-action-move",
                                    ),
                                    MenuSeparator,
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
                                onSubmit = { name -> SidebarStore.createFolder(name, f.id) }
                                onDone = { setAdding(false) }
                            }
                        }
                    }
                    if (node.children.isNotEmpty()) {
                        ul {
                            className = cx("sidebar-list")
                            for (child in node.children) {
                                FolderItem {
                                    key = react.Key(child.folder.id)
                                    this.node = child
                                }
                            }
                        }
                    }
                    FolderChatsList {
                        folderId = f.id
                        this.chats = chats
                        depth = node.depth + 1
                        empty = node.children.isEmpty()
                        this.sort = sort
                    }
                }
            }
        }
        if (moving) {
            val inside = SidebarLogic.subtree(folders, f.id)
            PickProjectDialog {
                title = t("sidebar.move-project-title", "Move project “{name}”", "name" to f.name)
                options =
                    listOf(PickOption(null, t("sidebar.top-level", "Top level"), current = f.parentId == null)) +
                    folders
                        .filter { it.id !in inside }
                        .map { PickOption(it.id, SidebarLogic.path(folders, it.id), current = it.id == f.parentId) }
                        .sortedBy { it.label.lowercase() }
                onPick = { id ->
                    setMoving(false)
                    SidebarStore.moveFolder(f.id, id)
                }
                onClose = { setMoving(false) }
            }
        }
        if (deleting) {
            DeleteProjectDialog {
                name = f.name
                onConfirm = { withChats ->
                    setDeleting(false)
                    SidebarStore.deleteFolder(f.id, withChats)
                }
                onCancel = { setDeleting(false) }
            }
        }
    }

external interface FolderChatsListProps : Props {
    var folderId: String
    var chats: FolderChats?
    var depth: Int
    var empty: Boolean
    var sort: ChatSort
}

private val FolderChatsList =
    FC<FolderChatsListProps>("SidebarFolderChats") { props ->
        val fc = props.chats
        when {
            fc == null || (fc.loading && fc.chats.isEmpty()) -> {
                div {
                    className = cx("sidebar-indent")
                    asDynamic().style = depthStyle(props.depth)
                    Skeleton { lines = 2 }
                }
            }

            fc.error != null && fc.chats.isEmpty() -> {
                p {
                    className = cx("sidebar-hint", "sidebar-indent")
                    asDynamic().style = depthStyle(props.depth)
                    +fc.error
                }
            }

            fc.chats.isEmpty() -> {
                if (props.empty) {
                    p {
                        className = cx("sidebar-hint", "sidebar-indent")
                        asDynamic().style = depthStyle(props.depth)
                        +t("sidebar.project-empty", "No chats yet. Drag one here.")
                    }
                }
            }

            else -> {
                for ((gi, g) in SidebarLogic.group(fc.chats, props.sort).withIndex()) {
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
                                folderId = props.folderId
                                pinned = false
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
                        onClick = { SidebarStore.loadMoreInFolder(props.folderId) }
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
                        onClick = { props.onConfirm(withChats) }
                        +t("sidebar.delete-project", "Delete project")
                    }
                }
            p {
                +t(
                    "sidebar.delete-project-body",
                    "“{name}” and its subprojects will be deleted. Their chats move out of the project unless you delete them too.",
                    "name" to props.name,
                )
            }
            Toggle {
                label = t("sidebar.delete-project-chats", "Also delete the chats")
                checked = withChats
                onChange = { setWithChats(it) }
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
                MenuButton {
                    label = t("sidebar.sort", "Sort chats")
                    icon = IconName.Sort
                    size = ButtonSize.Sm
                    testId = "sidebar-sort"
                    items =
                        listOf(MenuGroup(t("sidebar.sort-by", "Sort by"))) +
                        ChatSort.entries.map { o ->
                            MenuItem(o.label, { SidebarStore.setSort(o) }, checked = o == s.sort, testId = "sidebar-sort-${o.id}")
                        }
                }
            }
            val groups = SidebarLogic.group(s.chats, s.sort)
            if (groups.isEmpty()) {
                p {
                    className = cx("sidebar-hint")
                    +(
                        if (s.pinned.isEmpty() && s.folders.isEmpty()) {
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
                            folderId = null
                            pinned = false
                            depth = 0
                        }
                    }
                }
            }
            if (s.hasMore) {
                Sentinel {
                    token = s.chats.size
                    onVisible = { SidebarStore.loadMore() }
                }
                div {
                    className = cx("sidebar-loading-more")
                    if (s.loadingMore) Spinner { small = true }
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
            }
            val results = r.results
            when {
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
                            li {
                                key = react.Key(c.id)
                                className = cx("sidebar-row")
                                ListRow {
                                    label = c.title.ifBlank { t("sidebar.untitled", "New chat") }
                                    sub = c.snippet?.takeIf { it.isNotBlank() }
                                    meta =
                                        atrium.core.format.Format
                                            .age(c.updatedAt)
                                    href = "/c/${c.id}"
                                    active = location.path == "/c/${c.id}"
                                    testId = "sidebar-result"
                                    icon = if (c.archived) IconName.Archive else null
                                    title = c.title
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

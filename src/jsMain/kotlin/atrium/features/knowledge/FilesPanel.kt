package atrium.features.knowledge

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.FileStatus
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeFile
import atrium.core.server.KnowledgeFileUpdate
import atrium.core.server.KnowledgeFilesRemove
import atrium.core.server.KnowledgeFolder
import atrium.core.server.KnowledgeFolderCreate
import atrium.core.server.KnowledgeFolderUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuEntry
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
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
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.nav
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLInputElement
import web.html.InputType
import web.html.button
import web.html.checkbox
import web.html.file

external interface FilesPanelProps : Props {
    var kb: KnowledgeBase
    var writable: Boolean

    /** The folder being viewed (`?folder=`), null = the root. */
    var folderId: String?
}

/** File sorts (`sort` of `GET …/files`). */
private val FILE_SORTS =
    listOf(SelectOption("name", "Name"), SelectOption("-updatedAt", "Last updated"), SelectOption("-createdAt", "Newest"))

private const val FILE_PAGE = 100

/** What a dialog of the panel works on. */
private sealed interface Editing {
    data object NewFolder : Editing

    data class RenameFolder(
        val folder: KnowledgeFolder,
    ) : Editing

    data class MoveFolder(
        val folder: KnowledgeFolder,
    ) : Editing

    data class DeleteFolder(
        val folder: KnowledgeFolder,
    ) : Editing

    data class RenameFile(
        val file: KnowledgeFile,
    ) : Editing

    data class MoveFile(
        val file: KnowledgeFile,
    ) : Editing

    data class RemoveFiles(
        val files: List<KnowledgeFile>,
    ) : Editing

    data class ViewFile(
        val file: KnowledgeFile,
    ) : Editing
}

/**
 * A base's files: folders and breadcrumbs, uploads (files, folders, drag and drop) with progress, the processing status
 * of each file live over realtime (`knowledge.file_changed` on `knowledge:<id>`; `status=active` polled every 2 s only
 * while uploads run), search across folders, and file and folder actions.
 */
val FilesPanel =
    FC<FilesPanelProps>("KnowledgeFilesPanel") { props ->
        val kb = props.kb
        val writable = props.writable
        val folderId = props.folderId
        val uploads = useStoreSelect(KnowledgeUploads) { list -> list.filter { it.kbId == kb.id } }
        val landed = useStore(KnowledgeUploads.landed)
        val inFlight = uploads.count { it.state != UploadState.Failed }
        val (query, setQuery) = useState("")
        val (sort, setSort) = useState("name")
        val (tree, setTree) = useState<FolderTree?>(null)
        val (foldersVersion, setFoldersVersion) = useState(0)
        val (rows, setRows) = useState<List<KnowledgeFile>?>(null)
        val (total, setTotal) = useState(0)
        val (cursor, setCursor) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (filesVersion, setFilesVersion) = useState(0)
        val (selected, setSelected) = useState<Set<String>>(emptySet())
        val (dragging, setDragging) = useState(false)
        val (editing, setEditing) = useState<Editing?>(null)
        val (busy, setBusy) = useState(false)
        val (activeCount, setActiveCount) = useState(0)
        val rowsRef = useRef<List<KnowledgeFile>>(null)
        rowsRef.current = rows
        val fileInput = useRef<HTMLInputElement>(null)
        val folderInput = useRef<HTMLInputElement>(null)
        val (pickerKey, setPickerKey) = useState(0)
        val q = KnowledgeLogic.searchable(query)
        val searching = q != null
        val missingFolder = tree != null && folderId != null && tree[folderId] == null

        /** The folder the list shows (`""` = root) or null while searching every folder. */
        val scope: String? = if (searching) null else (folderId ?: "")

        fun refetchFiles() = setFilesVersion { it + 1 }

        fun refetchFolders() = setFoldersVersion { it + 1 }

        useEffect(pickerKey, writable) {
            folderInput.current?.asDynamic()?.webkitdirectory = true
        }

        useEffect(kb.id, foldersVersion) {
            if (foldersVersion > 0) delay(150)
            try {
                setTree(FolderTree(Server.knowledge.listKnowledgeFolders(kb.id).items))
            } catch (e: ApiProblem) {
                setError(KnowledgeLogic.message(e))
            }
        }

        useEffect(kb.id, folderId, q, sort, filesVersion, landed, tree == null, missingFolder) {
            if (tree == null || missingFolder) return@useEffect
            if (q != null) {
                delay(250)
            } else if (filesVersion > 0 || landed > 0) {
                delay(150)
            }
            try {
                val page =
                    Server.knowledge.listKnowledgeFiles(
                        kb.id,
                        limit = FILE_PAGE,
                        q = q,
                        folderId = if (searching) null else (folderId ?: "root"),
                        sort = sort,
                    )
                setRows(page.items)
                setTotal(page.total)
                setCursor(page.nextCursor)
                setError(null)
                setSelected { s -> s.filter { id -> page.items.any { it.fileId == id } }.toSet() }
            } catch (e: ApiProblem) {
                setError(KnowledgeLogic.message(e))
                setRows(emptyList())
            }
        }

        // Live status: file changes, folder and file-set changes; a reconnect refetches (events are not replayed).
        useSyncEffect(kb.id, scope) {
            val offs =
                listOf(
                    Realtime.subscribe("knowledge:${kb.id}") { e ->
                        when (e.event) {
                            RealtimeEvents.KnowledgeFileChanged.name -> {
                                val ev = e.decode(RealtimeEvents.KnowledgeFileChanged)
                                val current = rowsRef.current
                                if (current != null) {
                                    val r = KnowledgeLogic.applyFileChanged(current, ev, scope)
                                    setRows(r.rows)
                                    if (r.refetch) refetchFiles()
                                }
                            }

                            RealtimeEvents.KnowledgeChanged.name -> {
                                val change = e.decode(RealtimeEvents.KnowledgeChanged).change
                                if (change == "folders" || change == "files") refetchFolders()
                                if (change == "files" || change == "reindex") refetchFiles()
                            }
                        }
                    },
                    Realtime.onReconnect {
                        refetchFolders()
                        refetchFiles()
                    },
                )
            ({ offs.forEach { it() } })
        }

        // While uploads run: poll the active files every 2 s (Rule 17) and merge their status.
        useEffect(kb.id, inFlight > 0) {
            if (inFlight == 0) return@useEffect
            while (true) {
                try {
                    val active = Server.knowledge.listKnowledgeFiles(kb.id, limit = FILE_PAGE, status = "active")
                    setActiveCount(active.total)
                    val current = rowsRef.current
                    if (current != null) {
                        val r = KnowledgeLogic.applyActive(current, active.items)
                        setRows(r.rows)
                        if (r.refetch) refetchFiles()
                    }
                } catch (_: ApiProblem) {
                    // The next poll (or a realtime event) catches up.
                }
                delay(2000)
            }
        }
        useEffect(inFlight) {
            if (inFlight == 0) setActiveCount(0)
        }

        fun loadMore() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next =
                        Server.knowledge.listKnowledgeFiles(
                            kb.id,
                            cursor = c,
                            limit = FILE_PAGE,
                            q = q,
                            folderId = if (searching) null else (folderId ?: "root"),
                            sort = sort,
                        )
                    setRows { old -> (old.orEmpty() + next.items).distinctBy { it.fileId } }
                    setCursor(next.nextCursor)
                    setTotal(next.total)
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        fun addLocal(files: List<LocalFile>) {
            if (files.isEmpty()) return
            val plan = KnowledgeLogic.planUpload(files.map { it.picked() })
            if (plan.uploads.isEmpty()) {
                toast(t("knowledge.nothing-to-add", "Nothing to add: hidden files are skipped."), ToastKind.Info)
                return
            }
            AppScope.launch {
                try {
                    val resolver = FolderResolver(kb.id, folderId, tree?.all.orEmpty())
                    val ids = resolver.resolveAll(plan.folders)
                    if (resolver.made > 0) refetchFolders()
                    KnowledgeUploads.enqueue(
                        kb.id,
                        plan.uploads.map { u -> UploadRequest(files[u.index].blob, u.name, ids[u.folderPath] ?: folderId) },
                    )
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
            }
        }

        fun openFolder(id: String?) {
            setQuery("")
            setSelected(emptySet())
            Nav.go("/workspace/knowledge/${kb.id}" + (id?.let { "?folder=$it" } ?: ""))
        }

        fun reindexFile(f: KnowledgeFile) {
            AppScope.launch {
                try {
                    val updated = Server.knowledge.reindexKnowledgeFile(kb.id, f.fileId)
                    setRows { old -> old?.map { if (it.fileId == updated.fileId) updated else it } }
                    toast(t("knowledge.file-reindexing", "Reading “{name}” again", "name" to f.name), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
            }
        }

        fun removeFiles(list: List<KnowledgeFile>) {
            setBusy(true)
            AppScope.launch {
                try {
                    if (list.size == 1) {
                        Server.knowledge.removeKnowledgeFile(kb.id, list[0].fileId)
                        toast(t("knowledge.file-removed", "Removed “{name}”", "name" to list[0].name), ToastKind.Ok)
                    } else {
                        val r = Server.knowledge.removeKnowledgeFiles(kb.id, KnowledgeFilesRemove(list.map { it.fileId }))
                        toast(t("knowledge.files-removed", "Removed {n}", "n" to KnowledgeLogic.files(r.removed)), ToastKind.Ok)
                    }
                    val ids = list.map { it.fileId }.toSet()
                    setRows { old -> old?.filterNot { it.fileId in ids } }
                    setSelected(emptySet())
                    setEditing(null)
                    refetchFiles()
                    refetchFolders()
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setBusy(false)
            }
        }

        val shownRows = rows.orEmpty()
        val folders = if (searching || tree == null) emptyList() else tree.children(folderId)
        val crumbs = tree?.breadcrumb(folderId).orEmpty()
        val selectedRows = shownRows.filter { it.fileId in selected }

        section {
            className = cx("knowledge-files", "knowledge-files--drop".takeIf { dragging })
            asDynamic()["aria-label"] = t("knowledge.files", "Files")
            asDynamic()["data-testid"] = "knowledge-files"
            if (writable) {
                onDragEnter = { e ->
                    if (FilePicking.dragHasFiles(e)) {
                        e.preventDefault()
                        setDragging(true)
                    }
                }
                onDragOver = { e ->
                    if (FilePicking.dragHasFiles(e)) {
                        e.preventDefault()
                        e.asDynamic().dataTransfer.dropEffect = "copy"
                    }
                }
                onDragLeave = { e ->
                    val to = e.asDynamic().relatedTarget
                    if (to == null || e.currentTarget.asDynamic().contains(to) != true) setDragging(false)
                }
                onDrop = { e ->
                    if (FilePicking.dragHasFiles(e)) {
                        e.preventDefault()
                        setDragging(false)
                        val entries = FilePicking.entriesOf(e.asDynamic().dataTransfer)
                        AppScope.launch {
                            try {
                                addLocal(FilePicking.walk(entries))
                            } catch (_: Throwable) {
                                toast(t("knowledge.drop-failed", "Couldn't read what was dropped."), ToastKind.Error)
                            }
                        }
                    }
                }
            }
            div {
                className = cx("knowledge-files-bar")
                div {
                    className = cx("knowledge-search")
                    TextField {
                        label = t("knowledge.search-files", "Search files")
                        hideLabel = true
                        type = "search"
                        placeholder = t("knowledge.search-files-placeholder", "Search names and text…")
                        value = query
                        onChange = { setQuery(it) }
                        autoComplete = "off"
                        inputId = "knowledge-files-search"
                    }
                }
                SelectField {
                    label = t("knowledge.sort-files", "Sort files by")
                    hideLabel = true
                    value = sort
                    inputId = "knowledge-files-sort"
                    options = FILE_SORTS
                    onChange = { setSort(it) }
                }
                if (writable) {
                    div {
                        className = cx("knowledge-files-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Upload
                            testId = "knowledge-add-files"
                            onClick = { fileInput.current?.asDynamic()?.click() }
                            +t("knowledge.add-files", "Add files")
                        }
                        MenuButton {
                            label = t("knowledge.more-add", "More ways to add")
                            icon = IconName.Plus
                            size = ButtonSize.Sm
                            testId = "knowledge-add-menu"
                            items =
                                listOf(
                                    MenuItem(
                                        t("knowledge.upload-folder", "Upload a folder…"),
                                        { folderInput.current?.asDynamic()?.click() },
                                        IconName.Upload,
                                        testId = "knowledge-add-folder",
                                    ),
                                    MenuItem(
                                        t("knowledge.new-folder", "New folder"),
                                        { setEditing(Editing.NewFolder) },
                                        IconName.Folder,
                                        testId = "knowledge-new-folder",
                                    ),
                                )
                        }
                    }
                }
            }
            nav {
                className = cx("knowledge-crumbs")
                asDynamic()["aria-label"] = t("knowledge.folder-path", "Folder path")
                asDynamic()["data-testid"] = "knowledge-crumbs"
                if (searching) {
                    span {
                        className = cx("knowledge-crumb-here")
                        +t("knowledge.results", "Results in every folder")
                    }
                } else {
                    if (folderId == null) {
                        span {
                            className = cx("knowledge-crumb-here")
                            asDynamic()["aria-current"] = "page"
                            +t("knowledge.all-files", "All files")
                        }
                    } else {
                        Link {
                            to = "/workspace/knowledge/${kb.id}"
                            className = cx("knowledge-crumb")
                            testId = "knowledge-crumb-root"
                            +t("knowledge.all-files", "All files")
                        }
                    }
                    crumbs.forEachIndexed { i, b ->
                        span {
                            key = react.Key("sep-${b.id}")
                            className = cx("knowledge-crumb-sep")
                            ariaHidden = true
                            +"›"
                        }
                        if (i == crumbs.lastIndex) {
                            span {
                                key = react.Key(b.id)
                                className = cx("knowledge-crumb-here")
                                asDynamic()["aria-current"] = "page"
                                +b.name
                            }
                        } else {
                            Link {
                                key = react.Key(b.id)
                                to = "/workspace/knowledge/${kb.id}?folder=${b.id}"
                                className = cx("knowledge-crumb")
                                +b.name
                            }
                        }
                    }
                }
                span { className = cx("spacer") }
                if (rows != null) {
                    span {
                        className = cx("knowledge-files-count")
                        asDynamic()["data-testid"] = "knowledge-files-count"
                        +when {
                            searching -> {
                                if (total ==
                                    1
                                ) {
                                    t("knowledge.one-match", "1 match")
                                } else {
                                    t("knowledge.n-matches", "{n} matches", "n" to total)
                                }
                            }

                            else -> {
                                KnowledgeLogic.files(total)
                            }
                        }
                    }
                }
            }
            if (activeCount > 0) {
                div {
                    className = cx("knowledge-active")
                    asDynamic()["data-testid"] = "knowledge-active"
                    asDynamic()["aria-live"] = "polite"
                    Spinner { small = true }
                    span { +t("knowledge.active", "{n} being read", "n" to KnowledgeLogic.files(activeCount)) }
                }
            }
            if (uploads.isNotEmpty()) {
                ul {
                    className = cx("knowledge-uploads")
                    asDynamic()["aria-label"] = t("knowledge.in-progress", "Uploads")
                    asDynamic()["aria-live"] = "polite"
                    asDynamic()["data-testid"] = "knowledge-uploads"
                    for (u in uploads) {
                        li {
                            key = react.Key(u.key)
                            UploadRow {
                                item = u
                                folderPath = tree?.pathOf(u.folderId).orEmpty()
                            }
                        }
                    }
                }
            }
            if (selectedRows.isNotEmpty() && writable) {
                div {
                    className = cx("knowledge-selection")
                    asDynamic()["data-testid"] = "knowledge-selection"
                    span { +t("knowledge.n-selected", "{n} selected", "n" to selectedRows.size) }
                    Button {
                        variant = ButtonVariant.Danger
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        testId = "knowledge-remove-selected"
                        onClick = { setEditing(Editing.RemoveFiles(selectedRows)) }
                        +t("knowledge.remove", "Remove")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        onClick = { setSelected(emptySet()) }
                        +t("knowledge.clear-selection", "Clear selection")
                    }
                }
            }
            when {
                missingFolder -> {
                    EmptyState {
                        icon = IconName.Folder
                        title = t("knowledge.folder-missing", "This folder no longer exists")
                        Button {
                            variant = ButtonVariant.Secondary
                            onClick = { openFolder(null) }
                            +t("knowledge.all-files", "All files")
                        }
                    }
                }

                error != null && rows.isNullOrEmpty() -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("knowledge.files-failed", "Couldn't load the files: {error}", "error" to error)
                    }
                }

                rows == null -> {
                    Skeleton { lines = 5 }
                }

                folders.isEmpty() && shownRows.isEmpty() -> {
                    if (uploads.isEmpty()) {
                        EmptyState {
                            icon =
                                if (searching) {
                                    IconName.Search
                                } else if (folderId != null) {
                                    IconName.Folder
                                } else {
                                    IconName.Book
                                }
                            title =
                                when {
                                    searching -> t("knowledge.files-no-match", "No file matches “{q}”", "q" to q)
                                    folderId != null -> t("knowledge.folder-empty", "This folder is empty")
                                    else -> t("knowledge.files-empty", "No files yet")
                                }
                            body =
                                if (writable && !searching) {
                                    t(
                                        "knowledge.files-empty-body",
                                        "Add documents (PDF, Word, Markdown, text and more), or drop files and folders here.",
                                    )
                                } else {
                                    null
                                }
                            if (writable && !searching) {
                                Button {
                                    variant = ButtonVariant.Primary
                                    icon = IconName.Upload
                                    testId = "knowledge-empty-add"
                                    onClick = { fileInput.current?.asDynamic()?.click() }
                                    +t("knowledge.add-files", "Add files")
                                }
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("knowledge-list")
                        asDynamic()["data-testid"] = "knowledge-file-list"
                        for (d in folders) {
                            li {
                                key = react.Key("d-${d.id}")
                                div {
                                    className = cx("knowledge-row", "knowledge-row--dir")
                                    asDynamic()["data-testid"] = "knowledge-dir"
                                    asDynamic()["data-name"] = d.name
                                    button {
                                        type = ButtonType.button
                                        className = cx("knowledge-row-main")
                                        onClick = { openFolder(d.id) }
                                        Icon { name = IconName.Folder }
                                        span {
                                            className = cx("knowledge-row-name", "truncate")
                                            +d.name
                                        }
                                    }
                                    span {
                                        className = cx("knowledge-row-meta")
                                        val subs = tree?.children(d.id)?.size ?: 0
                                        +listOfNotNull(
                                            KnowledgeLogic.files(d.fileCount),
                                            subs.takeIf { it > 0 }?.let { if (it == 1) "1 folder" else "$it folders" },
                                        ).joinToString(" · ")
                                    }
                                    if (writable) {
                                        MenuButton {
                                            label = t("knowledge.folder-actions", "Actions for {name}", "name" to d.name)
                                            size = ButtonSize.Sm
                                            testId = "knowledge-dir-menu"
                                            items =
                                                listOf(
                                                    MenuItem(
                                                        t("knowledge.rename", "Rename"),
                                                        { setEditing(Editing.RenameFolder(d)) },
                                                        IconName.Pencil,
                                                        testId = "knowledge-dir-rename",
                                                    ),
                                                    MenuItem(
                                                        t("knowledge.move", "Move to…"),
                                                        { setEditing(Editing.MoveFolder(d)) },
                                                        IconName.Folder,
                                                        testId = "knowledge-dir-move",
                                                    ),
                                                    MenuSeparator,
                                                    MenuItem(
                                                        t("knowledge.delete", "Delete"),
                                                        { setEditing(Editing.DeleteFolder(d)) },
                                                        IconName.Trash,
                                                        danger = true,
                                                        testId = "knowledge-dir-delete",
                                                    ),
                                                )
                                        }
                                    }
                                }
                            }
                        }
                        for (f in shownRows) {
                            li {
                                key = react.Key("f-${f.fileId}")
                                FileRow {
                                    file = f
                                    this.writable = writable
                                    checked = f.fileId in selected
                                    folderPath = if (searching) tree?.pathOf(f.folderId) else null
                                    onCheck = { on -> setSelected { s -> if (on) s + f.fileId else s - f.fileId } }
                                    onAction = { action ->
                                        when (action) {
                                            "view" -> setEditing(Editing.ViewFile(f))
                                            "rename" -> setEditing(Editing.RenameFile(f))
                                            "move" -> setEditing(Editing.MoveFile(f))
                                            "reindex" -> reindexFile(f)
                                            "remove" -> setEditing(Editing.RemoveFiles(listOf(f)))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (cursor != null) {
                        div {
                            className = cx("knowledge-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                testId = "knowledge-files-more"
                                onClick = { loadMore() }
                                +t("knowledge.more-files", "Show more files")
                            }
                        }
                    }
                }
            }
            if (dragging) {
                div {
                    className = cx("knowledge-drop")
                    ariaHidden = true
                    Icon { name = IconName.Upload }
                    span { +t("knowledge.drop", "Drop files or folders to add them") }
                }
            }
            if (writable) {
                input {
                    key = react.Key("files-$pickerKey")
                    ref = fileInput
                    type = InputType.file
                    multiple = true
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "knowledge-file-input"
                    onChange = { e ->
                        val picked = FilePicking.fromInput(e.target)
                        setPickerKey { it + 1 }
                        addLocal(picked)
                    }
                }
                input {
                    key = react.Key("folder-$pickerKey")
                    ref = folderInput
                    type = InputType.file
                    multiple = true
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "knowledge-folder-input"
                    onChange = { e ->
                        val picked = FilePicking.fromInput(e.target)
                        setPickerKey { it + 1 }
                        addLocal(picked)
                    }
                }
            }
        }

        val ed = editing
        NameDialog {
            open = ed == Editing.NewFolder || ed is Editing.RenameFolder || ed is Editing.RenameFile
            title =
                when (ed) {
                    is Editing.RenameFolder -> t("knowledge.rename-folder", "Rename folder")
                    is Editing.RenameFile -> t("knowledge.rename-file", "Rename file")
                    else -> t("knowledge.new-folder", "New folder")
                }
            label =
                if (ed is Editing.RenameFile) {
                    t(
                        "knowledge.display-name",
                        "Name in this knowledge base",
                    )
                } else {
                    t("knowledge.folder-name", "Folder name")
                }
            initial =
                when (ed) {
                    is Editing.RenameFolder -> ed.folder.name
                    is Editing.RenameFile -> ed.file.name
                    else -> ""
                }
            confirm = if (ed == Editing.NewFolder) t("knowledge.create", "Create") else t("knowledge.save", "Save")
            onClose = { setEditing(null) }
            onSubmit = { name ->
                try {
                    when (ed) {
                        is Editing.RenameFolder -> {
                            if (name !=
                                ed.folder.name
                            ) {
                                Server.knowledge.updateKnowledgeFolder(kb.id, ed.folder.id, KnowledgeFolderUpdate(name = name))
                            }
                            refetchFolders()
                        }

                        is Editing.RenameFile -> {
                            val updated = Server.knowledge.updateKnowledgeFile(kb.id, ed.file.fileId, KnowledgeFileUpdate(name = name))
                            setRows { old -> old?.map { if (it.fileId == updated.fileId) updated else it } }
                        }

                        else -> {
                            Server.knowledge.createKnowledgeFolder(kb.id, KnowledgeFolderCreate(name = name, parentId = folderId))
                            refetchFolders()
                        }
                    }
                    setEditing(null)
                    null
                } catch (e: ApiProblem) {
                    (e.fieldError("name") ?: e.errors.firstOrNull())?.message?.takeIf { e.code == ApiProblem.VALIDATION_FAILED }
                        ?: KnowledgeLogic.message(e)
                }
            }
        }
        MoveDialog {
            kbId = kb.id
            open = ed is Editing.MoveFile || ed is Editing.MoveFolder
            what = (ed as? Editing.MoveFile)?.file?.name ?: (ed as? Editing.MoveFolder)?.folder?.name ?: ""
            movingFolder = (ed as? Editing.MoveFolder)?.folder
            currentFolder = (ed as? Editing.MoveFile)?.file?.folderId ?: (ed as? Editing.MoveFolder)?.folder?.parentId
            onClose = { setEditing(null) }
            onMove = { target ->
                try {
                    when (ed) {
                        is Editing.MoveFile -> {
                            Server.knowledge.updateKnowledgeFile(
                                kb.id,
                                ed.file.fileId,
                                KnowledgeFileUpdate(folderId = target),
                                clear = if (target == null) setOf("folderId") else emptySet(),
                            )
                            toast(t("knowledge.moved", "Moved “{name}”", "name" to ed.file.name), ToastKind.Ok)
                            refetchFiles()
                        }

                        is Editing.MoveFolder -> {
                            Server.knowledge.updateKnowledgeFolder(
                                kb.id,
                                ed.folder.id,
                                KnowledgeFolderUpdate(parentId = target),
                                clear = if (target == null) setOf("parentId") else emptySet(),
                            )
                            toast(t("knowledge.moved", "Moved “{name}”", "name" to ed.folder.name), ToastKind.Ok)
                        }

                        else -> {}
                    }
                    refetchFolders()
                    setEditing(null)
                    null
                } catch (e: ApiProblem) {
                    KnowledgeLogic.message(e)
                }
            }
        }
        DeleteFolderDialog {
            folder = (ed as? Editing.DeleteFolder)?.folder
            onClose = { setEditing(null) }
            onDelete = { mode ->
                val d = (ed as? Editing.DeleteFolder)?.folder
                if (d == null) {
                    null
                } else {
                    try {
                        Server.knowledge.deleteKnowledgeFolder(kb.id, d.id, mode)
                        setEditing(null)
                        toast(t("knowledge.folder-deleted", "Deleted “{name}”", "name" to d.name), ToastKind.Ok)
                        refetchFolders()
                        refetchFiles()
                        null
                    } catch (e: ApiProblem) {
                        KnowledgeLogic.message(e)
                    }
                }
            }
        }
        val removing = (ed as? Editing.RemoveFiles)?.files.orEmpty()
        ConfirmDialog {
            open = ed is Editing.RemoveFiles
            title =
                if (removing.size == 1) {
                    t("knowledge.remove-title", "Remove “{name}”?", "name" to removing[0].name)
                } else {
                    t("knowledge.remove-n-title", "Remove {n}?", "n" to KnowledgeLogic.files(removing.size))
                }
            message = t("knowledge.remove-body", "It's taken out of this base, and deleted if nothing else uses it.")
            confirmLabel = t("knowledge.remove", "Remove")
            danger = true
            this.busy = busy
            onConfirm = { removeFiles(removing) }
            onCancel = { setEditing(null) }
        }
        FileViewer {
            file = (ed as? Editing.ViewFile)?.file
            onClose = { setEditing(null) }
        }
    }

private external interface FileRowProps : Props {
    var file: KnowledgeFile
    var writable: Boolean
    var checked: Boolean

    /** The file's folder, shown in search results. */
    var folderPath: String?
    var onCheck: (Boolean) -> Unit
    var onAction: (String) -> Unit
}

/** One file: selection, type, name, status in this base (live), size, and its actions. */
private val FileRow =
    FC<FileRowProps>("KnowledgeFileRow") { props ->
        val f = props.file
        div {
            className = cx("knowledge-row", "knowledge-row--failed".takeIf { f.status == FileStatus.Failed })
            asDynamic()["data-testid"] = "knowledge-file"
            asDynamic()["data-name"] = f.name
            asDynamic()["data-status"] = f.status.value
            if (props.writable) {
                input {
                    type = InputType.checkbox
                    className = cx("knowledge-check")
                    checked = props.checked
                    ariaLabel = t("knowledge.select", "Select {name}", "name" to f.name)
                    asDynamic()["data-testid"] = "knowledge-file-check"
                    onChange = { e -> props.onCheck(e.target.checked) }
                }
            }
            button {
                type = ButtonType.button
                className = cx("knowledge-row-main")
                title = t("knowledge.view-text", "View text")
                onClick = { props.onAction("view") }
                span {
                    className = cx("knowledge-kind")
                    ariaHidden = true
                    +KnowledgeLogic.kindOf(f.name)
                }
                span {
                    className = cx("knowledge-row-text")
                    span {
                        className = cx("knowledge-row-name", "truncate")
                        +f.name
                    }
                    val sub =
                        listOfNotNull(
                            props.folderPath?.let { it.ifEmpty { t("knowledge.all-files", "All files") } },
                            f.error?.message?.takeIf { f.status == FileStatus.Failed && it.isNotBlank() },
                            t("knowledge.no-text-short", "No text found").takeIf { f.status == FileStatus.Ready && f.textLength == 0 },
                        )
                    if (sub.isNotEmpty()) {
                        span {
                            className = cx("knowledge-row-sub", "truncate")
                            asDynamic()["data-testid"] = "knowledge-file-sub"
                            +sub.joinToString(" · ")
                        }
                    }
                }
            }
            StatusTag { status = f.status.value }
            span {
                className = cx("knowledge-row-meta")
                +listOf(Format.bytes(f.sizeBytes.toLong()), Format.age(Format.epochSeconds(f.updatedAt))).joinToString(" · ")
            }
            MenuButton {
                label = t("knowledge.file-actions", "Actions for {name}", "name" to f.name)
                size = ButtonSize.Sm
                testId = "knowledge-file-menu"
                items =
                    buildList<MenuEntry> {
                        add(
                            MenuItem(
                                t("knowledge.view-text", "View text"),
                                { props.onAction("view") },
                                IconName.Eye,
                                testId = "knowledge-file-view",
                            ),
                        )
                        if (props.writable) {
                            add(
                                MenuItem(
                                    t("knowledge.rename", "Rename"),
                                    { props.onAction("rename") },
                                    IconName.Pencil,
                                    testId = "knowledge-file-rename",
                                ),
                            )
                            add(
                                MenuItem(
                                    t("knowledge.move", "Move to…"),
                                    { props.onAction("move") },
                                    IconName.Folder,
                                    testId = "knowledge-file-move",
                                ),
                            )
                            add(
                                MenuItem(
                                    t("knowledge.reindex-file", "Read again"),
                                    { props.onAction("reindex") },
                                    IconName.Refresh,
                                    testId = "knowledge-file-reindex",
                                ),
                            )
                            add(MenuSeparator)
                            add(
                                MenuItem(t("knowledge.remove", "Remove"), {
                                    props.onAction("remove")
                                }, IconName.Trash, danger = true, testId = "knowledge-file-remove"),
                            )
                        }
                    }
            }
        }
    }

external interface StatusTagProps : Props {
    /** A [FileStatus] value. */
    var status: String
}

/** Waiting / Reading / Ready / Failed. */
val StatusTag =
    FC<StatusTagProps>("KnowledgeStatusTag") { props ->
        val s = FileStatus(props.status)
        span {
            className = cx("knowledge-status")
            asDynamic()["data-testid"] = "knowledge-file-status"
            Tag {
                tone =
                    when (s) {
                        FileStatus.Ready -> TagTone.Ok
                        FileStatus.Failed -> TagTone.Danger
                        else -> TagTone.Muted
                    }
                icon =
                    when (s) {
                        FileStatus.Ready -> IconName.Check
                        FileStatus.Failed -> IconName.Alert
                        else -> IconName.Clock
                    }
                +KnowledgeLogic.statusLabel(s)
            }
        }
    }

private external interface UploadRowProps : Props {
    var item: UploadItem
    var folderPath: String
}

/** One upload: waiting, progress, or the failure (a duplicate, a limit) with Try again / Dismiss. */
private val UploadRow =
    FC<UploadRowProps>("KnowledgeUploadRow") { props ->
        val u = props.item
        val failed = u.state == UploadState.Failed
        div {
            className = cx("knowledge-row", "knowledge-upload", "knowledge-upload--failed".takeIf { failed })
            asDynamic()["data-testid"] = "knowledge-upload"
            asDynamic()["data-state"] = u.state.name.lowercase()
            asDynamic()["data-name"] = u.name
            if (failed) Icon { name = IconName.Alert } else Spinner { small = true }
            span {
                className = cx("knowledge-row-text")
                span {
                    className = cx("knowledge-row-name", "truncate")
                    +(if (props.folderPath.isEmpty()) u.name else "${props.folderPath}/${u.name}")
                }
                span {
                    className = cx("knowledge-row-sub")
                    asDynamic()["data-testid"] = "knowledge-upload-state"
                    +when (u.state) {
                        UploadState.Queued -> {
                            t("knowledge.queued", "Waiting to upload…")
                        }

                        UploadState.Uploading -> {
                            u.progress?.let { t("knowledge.uploading", "Uploading {p}%", "p" to (it * 100).toInt()) }
                                ?: t("knowledge.uploading-n", "Uploading…")
                        }

                        UploadState.Failed -> {
                            u.error ?: t("knowledge.failed", "Couldn't add this file.")
                        }
                    }
                }
            }
            if (u.state == UploadState.Uploading) {
                span {
                    className = cx("knowledge-progress")
                    ariaHidden = true
                    span {
                        className = cx("knowledge-progress-bar")
                        asDynamic().style = js("({})")
                        asDynamic().style.width = "${((u.progress ?: 0.0) * 100).toInt()}%"
                    }
                }
            }
            if (failed) {
                span {
                    className = cx("knowledge-upload-actions")
                    if (u.errorCode != "knowledge.duplicate_file") {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            testId = "knowledge-upload-retry"
                            onClick = { KnowledgeUploads.retry(u.key) }
                            +t("knowledge.retry", "Try again")
                        }
                    }
                    IconButton {
                        icon = IconName.Close
                        label = t("knowledge.dismiss", "Dismiss {name}", "name" to u.name)
                        size = ButtonSize.Sm
                        testId = "knowledge-upload-dismiss"
                        onClick = { KnowledgeUploads.dismiss(u.key) }
                    }
                }
            }
        }
    }

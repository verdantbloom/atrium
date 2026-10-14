package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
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
import web.html.file

external interface FilesPanelProps : Props {
    var kb: KnowledgeBase
    var writable: Boolean

    /** The folder being viewed (`?dir=`), null = the root. */
    var dirId: String?
}

/** Queue local files (possibly from a folder) under [baseDirId], creating the folders they came from. */
suspend fun uploadLocal(
    kbId: String,
    baseDirId: String?,
    files: List<LocalFile>,
): Int {
    val wanted = files.filterNot { KnowledgeLogic.skipped(it.relativePath) }
    if (wanted.isEmpty()) return 0
    val resolver = FolderResolver(kbId, baseDirId)
    val byDir = wanted.groupBy { KnowledgeLogic.dirOf(it.relativePath) }
    for (path in KnowledgeLogic.foldersNeeded(byDir.keys)) resolver.resolve(path)
    if (byDir.keys.any { it.isNotEmpty() }) KnowledgeChanges.bump()
    for ((dir, list) in byDir) {
        KnowledgeUploads.enqueue(kbId, resolver.resolve(dir), list.map { PickedFile(it.file, it.name, dir, it.size) })
    }
    return wanted.size
}

/** A base's files: folders and breadcrumbs, uploads with their status, search, and file and folder actions. */
val FilesPanel =
    FC<FilesPanelProps>("KnowledgeFilesPanel") { props ->
        val kb = props.kb
        val writable = props.writable
        val dirId = props.dirId
        val changes = useStore(KnowledgeChanges)
        val uploads = useStoreSelect(KnowledgeUploads) { list -> list.filter { it.kbId == kb.id } }
        val (query, setQuery) = useState("")
        val (sort, setSort) = useState(KbSort.Name)
        val (page, setPage) = useState<KbFilePage?>(null)
        val (items, setItems) = useState<List<KbFile>>(emptyList())
        val (pageNo, setPageNo) = useState(1)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (version, setVersion) = useState(0)
        val (serverPending, setServerPending) = useState<List<KbFile>>(emptyList())
        val (dragging, setDragging) = useState(false)
        val (newFolder, setNewFolder) = useState(false)
        val (renaming, setRenaming) = useState<KbDirectory?>(null)
        val (deletingDir, setDeletingDir) = useState<KbDirectory?>(null)
        val (removing, setRemoving) = useState<KbFile?>(null)
        val (removeBusy, setRemoveBusy) = useState(false)
        val (viewing, setViewing) = useState<KbFile?>(null)
        val (moving, setMoving) = useState<KbFile?>(null)
        val fileInput = useRef<HTMLInputElement>(null)
        val folderInput = useRef<HTMLInputElement>(null)

        // The hidden pickers are remounted after each pick (a fresh element), so picking again always fires `change`.
        val (pickerKey, setPickerKey) = useState(0)
        val searching = query.isNotBlank()

        fun reload() = setVersion(version + 1)

        useEffect(pickerKey, writable) {
            folderInput.current?.asDynamic()?.webkitdirectory = true
        }

        useEffect(kb.id, dirId, query, sort, version, changes) {
            if (searching) delay(250)
            try {
                val p = KnowledgeApi.files(kb.id, if (searching) null else (dirId ?: ""), query, sort, 1)
                setPage(p)
                setItems(p.items)
                setPageNo(1)
                setError(null)
            } catch (e: ApiError) {
                setError(KnowledgeLogic.message(e))
                setPage(KbFilePage())
                setItems(emptyList())
            }
        }

        // Files still being processed for this base (also those uploaded from another tab, or before a reload).
        useEffect(kb.id, changes, uploads.size) {
            var seen = emptySet<String>()
            while (true) {
                val pending =
                    try {
                        KnowledgeApi.pending(kb.id)
                    } catch (_: ApiError) {
                        emptyList()
                    }
                setServerPending(pending)
                val ids = pending.map { it.id }.toSet()
                if ((seen - ids).isNotEmpty()) setVersion { it + 1 }
                seen = ids
                if (ids.isEmpty()) break
                delay(2000)
            }
        }

        fun loadMore() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = KnowledgeApi.files(kb.id, if (searching) null else (dirId ?: ""), query, sort, pageNo + 1)
                    setItems { old -> (old + next.items).distinctBy { it.id } }
                    setPageNo(pageNo + 1)
                } catch (e: ApiError) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        fun addLocal(files: List<LocalFile>) {
            if (files.isEmpty()) return
            AppScope.launch {
                try {
                    val n = uploadLocal(kb.id, dirId, files)
                    if (n == 0) toast(t("knowledge.nothing-to-add", "Nothing to add: hidden files are skipped."), ToastKind.Info)
                } catch (e: ApiError) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
            }
        }

        fun openDir(id: String?) {
            setQuery("")
            Nav.go("/workspace/knowledge/${kb.id}" + (id?.let { "?dir=$it" } ?: ""))
        }

        fun removeFile(f: KbFile) {
            setRemoveBusy(true)
            AppScope.launch {
                try {
                    KnowledgeApi.removeFile(kb.id, f.id)
                    toast(t("knowledge.file-removed", "Removed “{name}”", "name" to f.name), ToastKind.Ok)
                    setItems { list -> list.filterNot { it.id == f.id } }
                    reload()
                } catch (e: ApiError) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setRemoveBusy(false)
                setRemoving(null)
            }
        }

        val p = page
        val dirs = if (searching) emptyList() else p?.directories.orEmpty()
        val crumbs = p?.breadcrumbs.orEmpty()
        val localIds = uploads.mapNotNull { it.fileId }.toSet()
        val otherPending = serverPending.filter { it.id !in localIds && items.none { f -> f.id == it.id } }
        val total = p?.total ?: 0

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
                            } catch (err: Throwable) {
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
                    value = sort.id
                    options =
                        listOf(
                            SelectOption(KbSort.Name.id, "Name A–Z"),
                            SelectOption(KbSort.Updated.id, "Last updated"),
                            SelectOption(KbSort.Created.id, "Newest first"),
                        )
                    onChange = { setSort(KbSort.parse(it)) }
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
                            this.items =
                                listOf(
                                    MenuItem(t("knowledge.upload-folder", "Upload a folder…"), {
                                        folderInput.current?.asDynamic()?.click()
                                    }, IconName.Upload, testId = "knowledge-add-folder"),
                                    MenuItem(
                                        t("knowledge.new-folder", "New folder"),
                                        { setNewFolder(true) },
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
                    val atRoot = dirId == null
                    if (atRoot) {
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
                            +"/"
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
                                to = "/workspace/knowledge/${kb.id}?dir=${b.id}"
                                className = cx("knowledge-crumb")
                                +b.name
                            }
                        }
                    }
                }
                span { className = cx("spacer") }
                if (p != null) {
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

                            dirs.isNotEmpty() -> {
                                t("knowledge.files-here", "{files} here", "files" to KnowledgeLogic.files(total))
                            }

                            else -> {
                                KnowledgeLogic.files(total)
                            }
                        }
                    }
                }
            }
            if (uploads.isNotEmpty() || otherPending.isNotEmpty()) {
                ul {
                    className = cx("knowledge-uploads")
                    asDynamic()["aria-label"] = t("knowledge.in-progress", "Uploads")
                    asDynamic()["aria-live"] = "polite"
                    asDynamic()["data-testid"] = "knowledge-uploads"
                    for (u in uploads) {
                        li {
                            key = react.Key(u.key)
                            UploadRow { item = u }
                        }
                    }
                    for (f in otherPending) {
                        li {
                            key = react.Key(f.id)
                            div {
                                className = cx("knowledge-row", "knowledge-upload")
                                asDynamic()["data-testid"] = "knowledge-upload"
                                Spinner { small = true }
                                span {
                                    className = cx("knowledge-row-name", "truncate")
                                    +f.name
                                }
                                span {
                                    className = cx("knowledge-upload-state")
                                    +t("knowledge.processing", "Reading the text…")
                                }
                            }
                        }
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("knowledge.files-failed", "Couldn't load the files: {error}", "error" to error)
                    }
                }

                p == null -> {
                    Skeleton { lines = 5 }
                }

                dirs.isEmpty() && items.isEmpty() -> {
                    if (uploads.isEmpty() && otherPending.isEmpty()) {
                        EmptyState {
                            icon =
                                if (searching) {
                                    IconName.Search
                                } else if (dirId != null) {
                                    IconName.Folder
                                } else {
                                    IconName.Book
                                }
                            title =
                                when {
                                    searching -> t("knowledge.files-no-match", "No file matches “{q}”", "q" to query.trim())
                                    dirId != null -> t("knowledge.folder-empty", "This folder is empty")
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
                        for (d in dirs) {
                            li {
                                key = react.Key("d-${d.id}")
                                div {
                                    className = cx("knowledge-row", "knowledge-row--dir")
                                    asDynamic()["data-testid"] = "knowledge-dir"
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("knowledge-row-main")
                                        onClick = { openDir(d.id) }
                                        Icon { name = IconName.Folder }
                                        span {
                                            className = cx("knowledge-row-name", "truncate")
                                            +d.name
                                        }
                                    }
                                    if (writable) {
                                        MenuButton {
                                            label = t("knowledge.folder-actions", "Actions for {name}", "name" to d.name)
                                            size = ButtonSize.Sm
                                            testId = "knowledge-dir-menu"
                                            this.items =
                                                listOf(
                                                    MenuItem(
                                                        t("knowledge.rename", "Rename"),
                                                        { setRenaming(d) },
                                                        IconName.Pencil,
                                                        testId = "knowledge-dir-rename",
                                                    ),
                                                    MenuItem(
                                                        t("knowledge.delete", "Delete"),
                                                        { setDeletingDir(d) },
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
                        for (f in items) {
                            li {
                                key = react.Key("f-${f.id}")
                                div {
                                    className = cx("knowledge-row")
                                    asDynamic()["data-testid"] = "knowledge-file"
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("knowledge-row-main")
                                        title = t("knowledge.view-text", "View text")
                                        onClick = { setViewing(f) }
                                        span {
                                            className = cx("knowledge-kind")
                                            ariaHidden = true
                                            +KnowledgeLogic.kindOf(f.name)
                                        }
                                        span {
                                            className = cx("knowledge-row-name", "truncate")
                                            +f.name
                                        }
                                    }
                                    span {
                                        className = cx("knowledge-row-meta")
                                        +listOfNotNull(f.size?.let { Format.bytes(it) }, Format.age(f.updatedAt)).joinToString(" · ")
                                    }
                                    MenuButton {
                                        label = t("knowledge.file-actions", "Actions for {name}", "name" to f.name)
                                        size = ButtonSize.Sm
                                        testId = "knowledge-file-menu"
                                        this.items =
                                            buildList {
                                                add(
                                                    MenuItem(
                                                        t("knowledge.view-text", "View text"),
                                                        { setViewing(f) },
                                                        IconName.Eye,
                                                        testId = "knowledge-file-view",
                                                    ),
                                                )
                                                if (writable) {
                                                    add(
                                                        MenuItem(
                                                            t("knowledge.move", "Move to…"),
                                                            { setMoving(f) },
                                                            IconName.Folder,
                                                            testId = "knowledge-file-move",
                                                        ),
                                                    )
                                                    add(MenuSeparator)
                                                    add(
                                                        MenuItem(
                                                            t("knowledge.remove", "Remove"),
                                                            { setRemoving(f) },
                                                            IconName.Trash,
                                                            danger = true,
                                                            testId = "knowledge-file-remove",
                                                        ),
                                                    )
                                                }
                                            }
                                    }
                                }
                            }
                        }
                    }
                    if (items.size < total) {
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

        NameDialog {
            open = newFolder
            title = t("knowledge.new-folder", "New folder")
            label = t("knowledge.folder-name", "Folder name")
            initial = ""
            confirm = t("knowledge.create", "Create")
            onClose = { setNewFolder(false) }
            onSubmit = { name ->
                // The server only refuses duplicates below the root; check this level for all.
                if (page?.directories.orEmpty().any { it.name == name }) {
                    t("knowledge.folder-exists", "A folder with that name is already here.")
                } else {
                    try {
                        KnowledgeApi.createDir(kb.id, name, dirId)
                        setNewFolder(false)
                        reload()
                        null
                    } catch (e: ApiError) {
                        KnowledgeLogic.message(e).takeUnless { e.status == 400 && !KnowledgeLogic.isDenied(e) }
                            ?: t("knowledge.folder-exists", "A folder with that name is already here.")
                    }
                }
            }
        }
        NameDialog {
            open = renaming != null
            title = t("knowledge.rename-folder", "Rename folder")
            label = t("knowledge.folder-name", "Folder name")
            initial = renaming?.name ?: ""
            confirm = t("knowledge.save", "Save")
            onClose = { setRenaming(null) }
            onSubmit = { name ->
                val d = renaming
                if (d == null || d.name == name) {
                    setRenaming(null)
                    null
                } else if (page?.directories.orEmpty().any { it.name == name && it.id != d.id }) {
                    t("knowledge.folder-exists", "A folder with that name is already here.")
                } else {
                    try {
                        KnowledgeApi.renameDir(kb.id, d.id, name)
                        setRenaming(null)
                        reload()
                        null
                    } catch (e: ApiError) {
                        KnowledgeLogic.message(e).takeUnless { e.status == 400 && !KnowledgeLogic.isDenied(e) }
                            ?: t("knowledge.folder-exists", "A folder with that name is already here.")
                    }
                }
            }
        }
        DeleteFolderDialog {
            dir = deletingDir
            onClose = { setDeletingDir(null) }
            onDelete = { moveFiles ->
                val d = deletingDir
                if (d == null) {
                    null
                } else {
                    try {
                        KnowledgeApi.deleteDir(kb.id, d.id, moveFiles)
                        setDeletingDir(null)
                        toast(t("knowledge.folder-deleted", "Deleted “{name}”", "name" to d.name), ToastKind.Ok)
                        reload()
                        null
                    } catch (e: ApiError) {
                        KnowledgeLogic.message(e)
                    }
                }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("knowledge.remove-title", "Remove “{name}”?", "name" to (removing?.name ?: ""))
            message = t("knowledge.remove-body", "It's taken out of this knowledge base, and deleted if nothing else uses it.")
            confirmLabel = t("knowledge.remove", "Remove")
            danger = true
            busy = removeBusy
            onConfirm = { removing?.let { removeFile(it) } }
            onCancel = { setRemoving(null) }
        }
        FileViewer {
            file = viewing
            onClose = { setViewing(null) }
        }
        MoveDialog {
            kbId = kb.id
            file = moving
            fromDir = if (searching) "?" else dirId
            onClose = { setMoving(null) }
            onMoved = {
                val f = moving
                setMoving(null)
                if (f != null) toast(t("knowledge.moved", "Moved “{name}”", "name" to f.name), ToastKind.Ok)
                reload()
            }
        }
    }

private external interface UploadRowProps : Props {
    var item: UploadItem
}

/** One upload: progress, "reading", or the failure with Try again / Dismiss. */
private val UploadRow =
    FC<UploadRowProps>("KnowledgeUploadRow") { props ->
        val u = props.item
        div {
            className = cx("knowledge-row", "knowledge-upload", "knowledge-upload--failed".takeIf { u.state == UploadState.Failed })
            asDynamic()["data-testid"] = "knowledge-upload"
            asDynamic()["data-state"] = u.state.name.lowercase()
            if (u.state == UploadState.Failed) {
                Icon { name = IconName.Alert }
            } else {
                Spinner { small = true }
            }
            span {
                className = cx("knowledge-upload-text")
                span {
                    className = cx("knowledge-row-name", "truncate")
                    +u.name
                }
                span {
                    className = cx("knowledge-upload-state")
                    +when (u.state) {
                        UploadState.Queued -> t("knowledge.queued", "Waiting…")
                        UploadState.Uploading -> t("knowledge.uploading", "Uploading {p}%", "p" to (u.progress * 100).toInt())
                        UploadState.Processing -> t("knowledge.processing", "Reading the text…")
                        UploadState.Failed -> u.error ?: t("knowledge.failed", "Couldn't add this file.")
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
                        asDynamic().style.width = "${(u.progress * 100).toInt()}%"
                    }
                }
            }
            if (u.state == UploadState.Failed) {
                span {
                    className = cx("knowledge-upload-actions")
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        testId = "knowledge-upload-retry"
                        onClick = { KnowledgeUploads.retry(u.key) }
                        +t("knowledge.retry", "Try again")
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

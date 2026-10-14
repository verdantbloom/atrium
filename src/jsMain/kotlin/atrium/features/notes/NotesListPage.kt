package atrium.features.notes

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Downloads
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.server.ApiProblem
import atrium.core.server.NoteCreate
import atrium.core.server.NoteSummary
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Placement
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Page size of the list. */
private const val PAGE_SIZE = 50

/** Pins per user are capped at 100 (rule 17): one request shows them all. */
private const val PIN_LIMIT = 100

/** The loaded list: rows and the cursor of the next page. */
private data class NotesRows(
    val notes: List<NoteSummary>,
    val nextCursor: String?,
)

/** `/notes`: pinned notes, then every note by when it was last edited; search, mine/shared, sort, and row actions. */
val NotesListPage =
    FC<RouteProps>("NotesListPage") {
        val auth = useStore(Auth)
        val signal = useStore(NotesSignal)
        val (query, setQuery) = useState("")
        val (scope, setScope) = useState(NoteScope.All)
        val (sort, setSort) = useState(NoteSort.Updated)
        val (pinned, setPinned) = useState<List<NoteSummary>>(emptyList())
        val (rows, setRows) = useState<NotesRows?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (loadingMore, setLoadingMore) = useState(false)
        val (creating, setCreating) = useState(false)
        val (renaming, setRenaming) = useState<Pair<String, String>?>(null)
        val (deleting, setDeleting) = useState<NoteSummary?>(null)
        val (busy, setBusy) = useState(false)
        val q = query.trim().takeIf { NotesLogic.searchable(it) }
        val filtered = q != null || scope != NoteScope.All
        val available = auth.me == null || notesAvailable()

        useEffect(q, scope, sort, signal, reload, available) {
            if (!available) return@useEffect
            if (q != null) delay(250)
            try {
                if (filtered) {
                    val page = Server.notes.listNotes(limit = PAGE_SIZE, q = q, ownership = scope.value, sort = sort.value)
                    setPinned(emptyList())
                    setRows(NotesRows(page.items, page.nextCursor))
                } else {
                    val pins = Server.notes.listNotes(limit = PIN_LIMIT, pinned = true, sort = sort.value)
                    val page = Server.notes.listNotes(limit = PAGE_SIZE, pinned = false, sort = sort.value)
                    setPinned(pins.items)
                    setRows(NotesRows(page.items, page.nextCursor))
                }
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }

        // Notes change in other tabs and on other devices (there is no list event): refresh on focus and reconnect.
        useEffect(Unit) {
            val handler: (dynamic) -> Unit = { NotesSignal.bump() }
            browser.addEventListener("focus", handler)
            val off = Realtime.onReconnect { NotesSignal.bump() }
            try {
                awaitCancellation()
            } finally {
                browser.removeEventListener("focus", handler)
                off()
            }
        }

        if (!available || notesOff(error)) {
            NotesUnavailable {}
            return@FC
        }

        fun loadMore() {
            val current = rows ?: return
            val cursor = current.nextCursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val page =
                        Server.notes.listNotes(
                            cursor = cursor,
                            limit = PAGE_SIZE,
                            q = q,
                            ownership = if (filtered) scope.value else null,
                            pinned = if (filtered) null else false,
                            sort = sort.value,
                        )
                    setRows(NotesRows(NotesLogic.appendPage(current.notes, page.items), page.nextCursor))
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        fun create() {
            setCreating(true)
            AppScope.launch {
                try {
                    val note = Server.notes.createNote(NoteCreate())
                    NotesSignal.bump()
                    Nav.go("/notes/${note.id}")
                } catch (e: ApiProblem) {
                    toastError(e)
                    setCreating(false)
                }
            }
        }

        fun togglePin(note: NoteSummary) {
            AppScope.launch {
                try {
                    if (note.pinned) Server.notes.unpinNote(note.id) else Server.notes.pinNote(note.id)
                    NotesSignal.bump()
                } catch (e: ApiProblem) {
                    if (e.code == "notes.too_many_pins") {
                        Toasts.show(t("notes.too-many-pins", "You can pin up to 100 notes. Unpin one first."), ToastKind.Error)
                    } else {
                        toastError(e)
                    }
                }
            }
        }

        fun download(note: NoteSummary) {
            AppScope.launch {
                try {
                    val file = Server.notes.exportNote(note.id)
                    Downloads.blob(file.fileName ?: NotesLogic.fileName(note.title), file.blob())
                } catch (e: ApiProblem) {
                    toastError(e)
                }
            }
        }

        val actions =
            NoteActions(
                onPin = ::togglePin,
                onRename = { setRenaming(it.id to it.title) },
                onDownload = ::download,
                onDelete = { setDeleting(it) },
            )

        div {
            className = cx("ui-page", "notes-page")
            asDynamic()["data-testid"] = "notes-page"
            div {
                className = cx("ui-page-head", "notes-head")
                div {
                    className = cx("notes-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("notes.title", "Notes")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t("notes.sub", "Write things down, share them, and edit together in real time.")
                    }
                }
                Button {
                    variant = ButtonVariant.Primary
                    icon = IconName.Plus
                    loading = creating
                    testId = "notes-new"
                    onClick = ::create
                    +t("notes.new", "New note")
                }
            }
            div {
                className = cx("notes-tools")
                div {
                    className = cx("notes-search")
                    TextField {
                        label = t("notes.search", "Search notes")
                        value = query
                        onChange = { setQuery(it) }
                        placeholder = t("notes.search-placeholder", "Search titles and text")
                        type = "search"
                        inputId = "notes-search"
                        hideLabel = true
                        hint =
                            if (query.isNotBlank() && q == null) {
                                t("notes.search-short", "Type at least 2 characters to search.")
                            } else {
                                null
                            }
                    }
                }
                div {
                    className = cx("notes-scopes")
                    role = role("group")
                    ariaLabel = t("notes.show", "Show")
                    for (s in NoteScope.entries) {
                        Chip {
                            label = s.label
                            pressed = scope == s
                            small = true
                            testId = "notes-scope-${s.name.lowercase()}"
                            onClick = { setScope(s) }
                        }
                    }
                }
                div {
                    className = cx("notes-sort")
                    SelectField {
                        label = t("notes.sort", "Sort by")
                        value = sort.name
                        options = NoteSort.entries.map { SelectOption(it.name, it.label) }
                        inputId = "notes-sort"
                        hideLabel = true
                        onChange = { setSort(NoteSort.valueOf(it)) }
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("notes.load-failed", "Couldn't load your notes: {detail}", "detail" to error.text)
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setReload(reload + 1) }
                        +t("notes.retry", "Try again")
                    }
                }

                rows == null -> {
                    div {
                        className = cx("notes-loading")
                        Skeleton { lines = 5 }
                    }
                }

                rows.notes.isEmpty() && pinned.isEmpty() -> {
                    EmptyState {
                        icon = if (filtered) IconName.Search else IconName.Note
                        title =
                            when {
                                q != null -> t("notes.no-match", "No notes match \"{q}\"", "q" to q)
                                scope == NoteScope.Shared -> t("notes.none-shared", "Nobody has shared a note with you yet")
                                scope == NoteScope.Mine -> t("notes.none-mine", "You haven't written any notes yet")
                                else -> t("notes.empty", "No notes yet")
                            }
                        body =
                            if (filtered) {
                                null
                            } else {
                                t("notes.empty-body", "Notes are Markdown documents you can share and edit with others at the same time.")
                            }
                        if (!filtered) {
                            Button {
                                variant = ButtonVariant.Secondary
                                icon = IconName.Plus
                                testId = "notes-empty-new"
                                onClick = ::create
                                +t("notes.write-first", "Write your first note")
                            }
                        }
                    }
                }

                else -> {
                    if (pinned.isNotEmpty()) {
                        NoteSection {
                            label = t("notes.pinned", "Pinned")
                            icon = IconName.Pin
                            notes = pinned
                            this.actions = actions
                            testId = "notes-pinned"
                        }
                    }
                    if (filtered || sort != NoteSort.Updated) {
                        if (rows.notes.isNotEmpty()) {
                            NoteSection {
                                label =
                                    when {
                                        q != null -> t("notes.results", "Results")
                                        filtered -> scope.label
                                        else -> t("notes.all", "All notes")
                                    }
                                notes = rows.notes
                                this.actions = actions
                                testId = if (filtered) "notes-results" else "notes-recent"
                            }
                        }
                    } else {
                        for (group in NotesLogic.groupByDay(rows.notes)) {
                            NoteSection {
                                key = react.Key(group.label)
                                label = group.label
                                notes = group.notes
                                this.actions = actions
                                testId = "notes-recent"
                            }
                        }
                    }
                    if (rows.nextCursor != null) {
                        div {
                            className = cx("notes-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                testId = "notes-more"
                                onClick = ::loadMore
                                +t("notes.more", "Show more")
                            }
                        }
                    }
                }
            }
        }

        RenameDialog {
            target = renaming
            onClose = { setRenaming(null) }
            onRenamed = { _, _ -> }
        }
        ConfirmDialog {
            open = deleting != null
            title = t("notes.delete-title", "Delete note?")
            message =
                t(
                    "notes.delete-message",
                    "\"{title}\" will be deleted for everyone it is shared with. This can't be undone.",
                    "title" to NotesLogic.titleOf(deleting?.title),
                )
            confirmLabel = t("notes.delete", "Delete")
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val target = deleting
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.notes.deleteNote(target.id)
                            setRows { r -> r?.copy(notes = r.notes.filterNot { it.id == target.id }) }
                            setPinned { list -> list.filterNot { it.id == target.id } }
                            setDeleting(null)
                            Toasts.show(t("notes.deleted", "Note deleted"), ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toastError(e)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

/** Row actions shared by every section. */
class NoteActions(
    val onPin: (NoteSummary) -> Unit,
    val onRename: (NoteSummary) -> Unit,
    val onDownload: (NoteSummary) -> Unit,
    val onDelete: (NoteSummary) -> Unit,
)

private external interface NoteSectionProps : Props {
    var label: String
    var icon: IconName?
    var notes: List<NoteSummary>
    var actions: NoteActions
    var testId: String
}

private val NoteSection =
    FC<NoteSectionProps>("NoteSection") { props ->
        section {
            className = cx("notes-section")
            asDynamic()["data-testid"] = props.testId
            h2 {
                className = cx("ui-section-label")
                props.icon?.let { Icon { name = it } }
                +props.label
            }
            ul {
                className = cx("notes-list")
                ariaLabel = props.label
                for (n in props.notes) {
                    NoteRow {
                        key = react.Key(n.id)
                        note = n
                        actions = props.actions
                    }
                }
            }
        }
    }

private external interface NoteRowProps : Props {
    var note: NoteSummary
    var actions: NoteActions
}

private val NoteRow =
    FC<NoteRowProps>("NoteRow") { props ->
        val note = props.note
        val mine = NotesLogic.isOwner(note.myAccess)
        val writable = NotesLogic.canWrite(note.myAccess)
        val title = NotesLogic.titleOf(note.title)
        li {
            className = cx("notes-row")
            asDynamic()["data-testid"] = "notes-row"
            asDynamic()["data-note-id"] = note.id
            Link {
                to = "/notes/${note.id}"
                className = cx("notes-row-link")
                span {
                    className = cx("notes-row-title")
                    span {
                        className = cx("truncate")
                        +title
                    }
                    if (note.pinned) {
                        Icon {
                            name = IconName.Pin
                            size = 13
                            label = t("notes.pinned-one", "Pinned")
                            extraClass = "notes-row-pin"
                        }
                    }
                    if (note.shared) {
                        Icon {
                            name = IconName.Users
                            size = 13
                            label = NotesLogic.accessSummary(note.everyoneAccess, null, true)
                            extraClass = "notes-row-shared"
                        }
                    }
                }
                span {
                    className = cx("notes-row-preview")
                    +note.preview.ifEmpty { t("notes.no-text", "No text yet") }
                }
                span {
                    className = cx("notes-row-meta")
                    +Format.age(Format.epochSeconds(note.updatedAt))
                    if (!mine) {
                        +" · "
                        +t("notes.by", "by {name}", "name" to note.owner.name)
                    }
                    if (!writable) {
                        +" · "
                        +t("notes.read-only", "Read only")
                    }
                }
            }
            div {
                className = cx("notes-row-actions")
                MenuButton {
                    label = t("notes.actions-for", "Actions for {title}", "title" to title)
                    icon = IconName.More
                    size = ButtonSize.Sm
                    placement = Placement.BottomEnd
                    testId = "notes-row-menu"
                    items =
                        listOfNotNull(
                            MenuItem(
                                if (note.pinned) t("notes.unpin", "Unpin") else t("notes.pin", "Pin"),
                                { props.actions.onPin(note) },
                                IconName.Pin,
                                testId = "notes-row-pin-toggle",
                            ),
                            if (writable) {
                                MenuItem(
                                    t("notes.rename", "Rename"),
                                    { props.actions.onRename(note) },
                                    IconName.Pencil,
                                    testId = "notes-row-rename",
                                )
                            } else {
                                null
                            },
                            MenuItem(
                                t("notes.download", "Download as Markdown"),
                                { props.actions.onDownload(note) },
                                IconName.Download,
                                testId = "notes-row-download",
                            ),
                            if (mine) MenuSeparator else null,
                            if (mine) {
                                MenuItem(
                                    t("notes.delete", "Delete"),
                                    { props.actions.onDelete(note) },
                                    IconName.Trash,
                                    danger = true,
                                    testId = "notes-row-delete",
                                )
                            } else {
                                null
                            },
                        )
                }
            }
        }
    }

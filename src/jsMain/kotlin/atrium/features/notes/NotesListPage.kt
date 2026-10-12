package atrium.features.notes

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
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
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Placement
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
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

/** The loaded list: rows, the page reached and whether the server may have more. */
private data class NotesPage(
    val notes: List<Note>,
    val page: Int,
    val more: Boolean,
    val total: Int? = null,
)

/** `/notes`: pinned notes, then every note by when it was last edited; search, a mine/shared filter, and actions. */
val NotesListPage =
    FC<RouteProps>("NotesListPage") {
        val signal = useStore(NotesSignal)
        val (query, setQuery) = useState("")
        val (scope, setScope) = useState(NoteScope.All)
        val (pinned, setPinned) = useState<List<Note>>(emptyList())
        val (data, setData) = useState<NotesPage?>(null)
        val (error, setError) = useState<ApiError?>(null)
        val (reload, setReload) = useState(0)
        val (loadingMore, setLoadingMore) = useState(false)
        val (creating, setCreating) = useState(false)
        val (renaming, setRenaming) = useState<Note?>(null)
        val (deleting, setDeleting) = useState<Note?>(null)
        val (busy, setBusy) = useState(false)
        val filtered = query.isNotBlank() || scope != NoteScope.All
        // 401/403 here means notes are turned off for this account: nothing to create or search.
        val unavailable = error?.status == 401 || error?.status == 403

        useEffect(query, scope, signal, reload) {
            if (query.isNotBlank()) delay(250)
            try {
                if (filtered) {
                    val result = NotesApi.search(query, scope)
                    setData(NotesPage(result.items, 1, result.items.size < result.total, result.total))
                } else {
                    val pins = NotesApi.pinned()
                    val list = NotesApi.list(1)
                    setPinned(pins)
                    setData(NotesPage(list, 1, list.size >= NotesApi.PAGE_SIZE))
                }
                setError(null)
            } catch (e: ApiError) {
                setError(e)
            }
        }

        // Notes change in other tabs and on other devices: refresh when the window comes back into focus.
        useEffect {
            val handler: (dynamic) -> Unit = { NotesSignal.bump() }
            atrium.core.js.browser
                .addEventListener("focus", handler)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                atrium.core.js.browser
                    .removeEventListener("focus", handler)
            }
        }

        fun loadMore() {
            val current = data ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = current.page + 1
                    if (filtered) {
                        val result = NotesApi.search(query, scope, next)
                        val all = current.notes + result.items
                        setData(NotesPage(all, next, all.size < result.total && result.items.isNotEmpty(), result.total))
                    } else {
                        val list = NotesApi.list(next)
                        setData(NotesPage(current.notes + list, next, list.size >= NotesApi.PAGE_SIZE))
                    }
                } catch (e: ApiError) {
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
                    val note = NotesApi.create(NotesLogic.UNTITLED)
                    Nav.go("/notes/${note.id}")
                } catch (e: ApiError) {
                    toastError(e)
                    setCreating(false)
                }
            }
        }

        fun replace(note: Note) {
            setData { d -> d?.copy(notes = d.notes.map { if (it.id == note.id) merge(it, note) else it }) }
            setPinned { list ->
                when {
                    !note.isPinned -> list.filterNot { it.id == note.id }
                    list.any { it.id == note.id } -> list.map { if (it.id == note.id) merge(it, note) else it }
                    else -> listOf(merge(data?.notes?.firstOrNull { it.id == note.id } ?: note, note)) + list
                }
            }
        }

        fun togglePin(note: Note) {
            AppScope.launch {
                try {
                    replace(NotesApi.togglePin(note.id))
                } catch (e: ApiError) {
                    toastError(e)
                }
            }
        }

        val actions =
            NoteActions(
                onPin = ::togglePin,
                onRename = { setRenaming(it) },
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
                if (!unavailable) {
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        loading = creating
                        testId = "notes-new"
                        onClick = ::create
                        +t("notes.new", "New note")
                    }
                }
            }
            if (!unavailable) {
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
                }
            }
            when {
                error != null -> {
                    ListError {
                        this.error = error
                        onRetry = { setReload(reload + 1) }
                    }
                }

                data == null -> {
                    div {
                        className = cx("notes-loading")
                        Skeleton { lines = 5 }
                    }
                }

                (data.notes.isEmpty() && pinned.isEmpty()) || (filtered && data.notes.isEmpty()) -> {
                    EmptyState {
                        icon = if (filtered) IconName.Search else IconName.Note
                        title =
                            when {
                                query.isNotBlank() -> t("notes.no-match", "No notes match \"{q}\"", "q" to query.trim())
                                scope == NoteScope.Shared -> t("notes.none-shared", "Nobody has shared a note with you yet")
                                scope == NoteScope.Mine -> t("notes.none-mine", "You haven't written any notes yet")
                                else -> t("notes.empty", "No notes yet")
                            }
                        body =
                            if (filtered) {
                                null
                            } else {
                                t("notes.empty-body", "Notes are markdown documents you can share and edit with others at the same time.")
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
                    if (!filtered && pinned.isNotEmpty()) {
                        NoteSection {
                            label = t("notes.pinned", "Pinned")
                            icon = IconName.Pin
                            notes = pinned
                            this.actions = actions
                            testId = "notes-pinned"
                        }
                    }
                    val rest = if (filtered) data.notes else NotesLogic.withoutPinned(data.notes, pinned)
                    if (filtered) {
                        NoteSection {
                            label =
                                if (query.isNotBlank()) {
                                    t("notes.results", "Results")
                                } else {
                                    scope.label
                                }
                            count = data.total
                            notes = rest
                            this.actions = actions
                            testId = "notes-results"
                        }
                    } else {
                        for (group in NotesLogic.groupByDay(rest)) {
                            NoteSection {
                                key = react.Key(group.label)
                                label = group.label
                                notes = group.notes
                                this.actions = actions
                                testId = "notes-recent"
                            }
                        }
                    }
                    if (data.more) {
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
            note = renaming
            onClose = { setRenaming(null) }
            onRenamed = { replace(it) }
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
                            NotesApi.delete(target.id)
                            setData { d -> d?.copy(notes = d.notes.filterNot { it.id == target.id }) }
                            setPinned { list -> list.filterNot { it.id == target.id } }
                            setDeleting(null)
                        } catch (e: ApiError) {
                            toastError(e)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

/** A full model from pin/update merged into a list row (keeps the row's owner and preview). */
private fun merge(
    row: Note,
    full: Note,
): Note = row.copy(title = full.title, isPinned = full.isPinned, updatedAt = maxOf(row.updatedAt, full.updatedAt))

/** Row actions shared by every section. */
class NoteActions(
    val onPin: (Note) -> Unit,
    val onRename: (Note) -> Unit,
    val onDelete: (Note) -> Unit,
)

private external interface ListErrorProps : Props {
    var error: ApiError
    var onRetry: () -> Unit
}

/** Load errors: the notes feature turned off for this account reads differently from a network problem. */
private val ListError =
    FC<ListErrorProps>("NotesListError") { props ->
        if (props.error.status == 401 || props.error.status == 403) {
            EmptyState {
                icon = IconName.Lock
                title = t("notes.off", "Notes aren't available on your account")
                body = t("notes.off-body", "An administrator can turn notes on for you.")
            }
        } else {
            Notice {
                kind = NoticeKind.Error
                +t("notes.load-failed", "Couldn't load your notes: {detail}", "detail" to props.error.detail)
            }
            Button {
                variant = ButtonVariant.Secondary
                size = ButtonSize.Sm
                icon = IconName.Refresh
                onClick = props.onRetry
                +t("notes.retry", "Try again")
            }
        }
    }

private external interface NoteSectionProps : Props {
    var label: String
    var icon: IconName?
    var count: Int?
    var notes: List<Note>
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
                props.count?.let {
                    span {
                        className = cx("count")
                        +it.toString()
                    }
                }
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
    var note: Note
    var actions: NoteActions
}

private val NoteRow =
    FC<NoteRowProps>("NoteRow") { props ->
        val note = props.note
        val me = Session.user
        val mine = me != null && (note.ownerId == me.id)
        val canManage = mine || me?.isAdmin == true
        val title = NotesLogic.titleOf(note.title)
        val preview = NotesLogic.preview(NotesLogic.markdownOf(note.data))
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
                    if (note.isPinned) {
                        Icon {
                            name = IconName.Pin
                            size = 13
                            label = t("notes.pinned-one", "Pinned")
                            extraClass = "notes-row-pin"
                        }
                    }
                }
                span {
                    className = cx("notes-row-preview")
                    +preview.ifEmpty { t("notes.no-text", "No text yet") }
                }
                span {
                    className = cx("notes-row-meta")
                    +Format.age(NotesLogic.seconds(note.updatedAt))
                    if (!mine && note.user != null) {
                        +" · "
                        +t("notes.by", "by {name}", "name" to note.user.name.ifBlank { note.user.email })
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
                                if (note.isPinned) t("notes.unpin", "Unpin") else t("notes.pin", "Pin"),
                                { props.actions.onPin(note) },
                                IconName.Pin,
                                testId = "notes-row-pin-toggle",
                            ),
                            if (canManage) {
                                MenuItem(
                                    t("notes.rename", "Rename"),
                                    { props.actions.onRename(note) },
                                    IconName.Pencil,
                                    testId = "notes-row-rename",
                                )
                            } else {
                                null
                            },
                            if (canManage) MenuSeparator else null,
                            if (canManage) {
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

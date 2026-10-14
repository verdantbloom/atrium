package atrium.features.notes

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Downloads
import atrium.core.js.Lazy
import atrium.core.js.MarkdownIt
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.FilePurpose
import atrium.core.server.Note
import atrium.core.server.NoteAttachment
import atrium.core.server.NoteUpdate
import atrium.core.server.Server
import atrium.core.server.UserRef
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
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
import atrium.core.ui.Placement
import atrium.core.ui.SafeHtml
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.ChildrenBuilder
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

/** Stand-in while the session is being set up (hooks need a store either way). */
private val NoSession = Store(CollabState(canWrite = false))

private val markdown by lazy { MarkdownIt(js("({ html: false, linkify: true, breaks: false })")) }

/** `/notes/:id`: the note's title, live editor (or preview), save state, people here, and its actions. */
val NoteEditorPage =
    FC<RouteProps>("NoteEditorPage") { props ->
        val noteId = props.params["id"].orEmpty()
        val auth = useStore(Auth)
        val (note, setNote) = useState<Note?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (session, setSession) = useState<CollabSession?>(null)
        val (reload, setReload) = useState(0)
        val (recheck, setRecheck) = useState(0)
        val (title, setTitle) = useState("")
        val (titleDirty, setTitleDirty) = useState(false)
        val (titleSaving, setTitleSaving) = useState(false)
        val (preview, setPreview) = useState(false)
        val (previewText, setPreviewText) = useState("")
        val (sharing, setSharing) = useState(false)
        val (assisting, setAssisting) = useState(false)
        val (uploading, setUploading) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (loadFailed, setLoadFailed) = useState<String?>(null)
        val collab = useStore(session?.state ?: NoSession)
        val titleRef = useRef<HTMLInputElement>(null)
        val fileRef = useRef<HTMLInputElement>(null)
        val viewRef = useRef<dynamic>(null)
        // Read inside realtime callbacks (closures of the first render): kept current in refs.
        val titleDirtyRef = useRef(false)
        titleDirtyRef.current = titleDirty

        useEffect(noteId, reload) {
            setNote(null)
            setError(null)
            setSession(null)
            setLoadFailed(null)
            setPreview(false)
            setAssisting(false)
            // Changes kept from an earlier visit that never reached the server go first.
            NotesOutbox.flush(noteId)
            val loaded =
                try {
                    Server.notes.getNote(noteId)
                } catch (e: ApiProblem) {
                    setError(e)
                    return@useEffect
                }
            setNote(loaded)
            setTitle(loaded.title)
            setTitleDirty(false)
            val me = Auth.me ?: return@useEffect
            val s =
                try {
                    val y = Lazy.yjs()
                    val cm = Lazy.codeMirror()
                    CollabSession(
                        noteId,
                        NotesLogic.canWrite(loaded.myAccess),
                        me,
                        y,
                        cm.awareness,
                        onChanged = { change ->
                            setNote { n ->
                                n?.copy(
                                    title = change.title ?: n.title,
                                    version = change.version ?: n.version,
                                    updatedAt = change.updatedAt ?: n.updatedAt,
                                    lastEditedAt = change.lastEditedAt ?: n.lastEditedAt,
                                    lastEditedBy = change.lastEditedBy?.let { u -> UserRef(u.id, u.name, u.avatarUrl) } ?: n.lastEditedBy,
                                )
                            }
                            val focused = titleRef.current != null && browser.document.activeElement === titleRef.current
                            if (change.title != null && titleDirtyRef.current != true && !focused) setTitle(change.title)
                            if ("access" in change.changes) setRecheck { it + 1 }
                        },
                        onAccessCheck = { setRecheck { it + 1 } },
                    )
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    setLoadFailed(e.message ?: "unknown error")
                    return@useEffect
                }
            s.start()
            setSession(s)
            try {
                awaitCancellation()
            } finally {
                s.stop()
            }
        }

        // Access, an outside edit or a refused change: refetch the note (new `myAccess`, `access`, editor, owner).
        useEffect(recheck) {
            if (recheck == 0) return@useEffect
            // Losing access arrives as `note.access_revoked` right after `note.changed`: no need to ask then.
            delay(400)
            if (session?.state?.value?.gone != null) return@useEffect
            try {
                val fresh = Server.notes.getNote(noteId)
                setNote(fresh)
                session?.setCanWrite(NotesLogic.canWrite(fresh.myAccess))
                if (!NotesLogic.canWrite(fresh.myAccess)) setSharing(false)
            } catch (e: ApiProblem) {
                // 404: no longer readable; the socket's `note.access_revoked` / `note.deleted` says so too.
                if (!e.isNotFound) toastError(e)
            }
        }

        // Save the title shortly after typing stops.
        useEffect(title, titleDirty) {
            val current = note ?: return@useEffect
            if (!titleDirty) return@useEffect
            delay(700)
            val next = title.trim()
            if (next == current.title) {
                setTitleDirty(false)
                return@useEffect
            }
            setTitleSaving(true)
            try {
                val saved = Server.notes.updateNote(current.id, NoteUpdate(title = next))
                setNote { n -> n?.copy(title = saved.title, version = saved.version, updatedAt = saved.updatedAt) }
                setTitleDirty(false)
                NotesSignal.bump()
            } catch (e: ApiProblem) {
                toastError(e)
                if (e.status == 403) setRecheck { it + 1 }
                setTitleDirty(false)
            } finally {
                setTitleSaving(false)
            }
        }

        // Keep the preview in step with the shared text.
        useEffect(preview, session) {
            val s = session ?: return@useEffect
            if (!preview) return@useEffect
            setPreviewText(s.text.toString())
            val handler: (dynamic, dynamic) -> Unit = { _, _ -> setPreviewText(s.text.toString()) }
            s.doc.on("update", handler)
            try {
                awaitCancellation()
            } finally {
                s.doc.off("update", handler)
            }
        }

        if (auth.me != null && !notesAvailable()) {
            NotesUnavailable {}
            return@FC
        }
        if (error != null) {
            NoteLoadError {
                this.error = error
                onRetry = { setReload(reload + 1) }
            }
            return@FC
        }
        if (note == null) {
            div {
                className = cx("notes-editor-page")
                div {
                    className = cx("notes-editor-loading")
                    Skeleton { lines = 6 }
                }
            }
            return@FC
        }
        collab.gone?.let { reason ->
            NoteGone {
                this.reason = reason
                this.title = NotesLogic.titleOf(title)
            }
            return@FC
        }

        val canWrite = if (session != null) collab.canWrite else NotesLogic.canWrite(note.myAccess)
        val owner = NotesLogic.isOwner(note.myAccess)
        val me = auth.me
        val save =
            when {
                canWrite && (titleSaving || titleDirty) && collab.save == SaveState.Saved -> SaveState.Saving
                else -> collab.save
            }
        val summary = NotesLogic.accessSummary(note.everyoneAccess, note.access?.grants?.size, note.shared)

        fun togglePin() {
            AppScope.launch {
                try {
                    if (note.pinned) Server.notes.unpinNote(note.id) else Server.notes.pinNote(note.id)
                    val pinned = !note.pinned
                    setNote { n -> n?.copy(pinned = pinned) }
                    NotesSignal.bump()
                    Toasts.show(if (pinned) t("notes.pinned-toast", "Pinned") else t("notes.unpinned-toast", "Unpinned"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.code == "notes.too_many_pins") {
                        Toasts.show(t("notes.too-many-pins", "You can pin up to 100 notes. Unpin one first."), ToastKind.Error)
                    } else {
                        toastError(e)
                    }
                }
            }
        }

        fun useInChat() {
            PendingAttachment.set(NoteAttachment(noteId = note.id, title = NotesLogic.titleOf(title)))
            Nav.go("/")
        }

        fun download() {
            AppScope.launch {
                try {
                    val file = Server.notes.exportNote(note.id)
                    Downloads.blob(file.fileName ?: NotesLogic.fileName(title), file.blob())
                } catch (e: ApiProblem) {
                    toastError(e)
                }
            }
        }

        fun attachFiles(files: dynamic) {
            val s = session ?: return
            val list = (0 until (files?.length?.unsafeCast<Int>() ?: 0)).map { files.item(it) }
            if (list.isEmpty()) return
            val view = viewRef.current
            val at: Int =
                view
                    ?.state
                    ?.selection
                    ?.main
                    ?.head
                    ?.unsafeCast<Int>() ?: s.text.length
            val anchor = s.anchor(at)
            setUploading(true)
            AppScope.launch {
                try {
                    for (f in list) {
                        val name = f.name.unsafeCast<String>()
                        val result =
                            Server.files.uploadFile(
                                f.unsafeCast<web.blob.Blob>(),
                                fileName = name,
                                purpose = FilePurpose.NoteAttachment,
                            )
                        val pos = s.indexOf(anchor) ?: s.text.length
                        val before = s.text.toString().substring(0, pos)
                        val md = NotesLogic.fileMarkdown(result.name, result.id, result.mediaType)
                        s.replaceRange(pos, pos, NotesLogic.insertion(md, before, continuing = false) + "\n")
                    }
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setUploading(false)
                    fileRef.current?.value = ""
                }
            }
        }

        div {
            className = cx("notes-editor-page")
            asDynamic()["data-testid"] = "notes-editor-page"
            div {
                className = cx("notes-editor-head")
                div {
                    className = cx("notes-editor-titlebar")
                    IconButton {
                        icon = IconName.ArrowLeft
                        label = t("notes.back", "All notes")
                        size = ButtonSize.Sm
                        testId = "notes-back"
                        onClick = { Nav.go("/notes") }
                    }
                    if (canWrite) {
                        // The page's heading for screen readers; the editable title is the input below.
                        h1 {
                            className = cx("sr-only")
                            +NotesLogic.titleOf(title)
                        }
                        input {
                            ref = titleRef
                            className = cx("notes-title-input")
                            value = title
                            placeholder = NotesLogic.UNTITLED
                            ariaLabel = t("notes.title-label", "Title")
                            maxLength = 200
                            asDynamic()["data-testid"] = "notes-title"
                            onChange = { e ->
                                setTitle(e.target.value)
                                setTitleDirty(true)
                            }
                            onKeyDown = { e ->
                                if (e.key == "Enter") {
                                    e.preventDefault()
                                    viewRef.current?.focus()
                                }
                            }
                        }
                    } else {
                        h1 {
                            className = cx("notes-title-text", "truncate")
                            asDynamic()["data-testid"] = "notes-title"
                            +NotesLogic.titleOf(title)
                        }
                    }
                }
                div {
                    className = cx("notes-editor-bar")
                    div {
                        className = cx("notes-editor-status")
                        SaveIndicator { state = save }
                        when {
                            owner -> {
                                accessChip(summary, if (note.shared) IconName.Users else IconName.Lock) { setSharing(true) }
                            }

                            canWrite -> {
                                staticChip(summary, if (note.shared) IconName.Users else IconName.Lock, "notes-access-summary")
                            }

                            else -> {
                                staticChip(t("notes.read-only", "Read only"), IconName.Eye, "notes-access-readonly")
                            }
                        }
                        Presence {
                            peers = collab.peers
                            left = collab.left
                        }
                    }
                    div {
                        className = cx("notes-editor-actions")
                        IconButton {
                            icon = IconName.Eye
                            label = if (preview) t("notes.edit-mode", "Back to editing") else t("notes.preview", "Preview")
                            pressed = preview
                            testId = "notes-preview-toggle"
                            onClick = { setPreview(!preview) }
                        }
                        IconButton {
                            icon = IconName.Spark
                            label = t("notes.assist", "AI help")
                            pressed = assisting
                            testId = "notes-assist-toggle"
                            disabled = session == null
                            onClick = { setAssisting(!assisting) }
                        }
                        if (canWrite) {
                            IconButton {
                                icon = IconName.Clip
                                label =
                                    if (uploading) t("notes.uploading", "Uploading…") else t("notes.attach-file", "Add an image or file")
                                testId = "notes-attach-file"
                                disabled = session == null || uploading || preview
                                onClick = { fileRef.current?.click() }
                            }
                            input {
                                ref = fileRef
                                type = "file".unsafeCast<InputType>()
                                multiple = true
                                className = cx("sr-only")
                                tabIndex = -1
                                ariaHidden = true
                                asDynamic()["data-testid"] = "notes-file-input"
                                onChange = { e -> attachFiles(e.target.asDynamic().files) }
                            }
                        }
                        IconButton {
                            icon = IconName.Pin
                            label = if (note.pinned) t("notes.unpin", "Unpin") else t("notes.pin", "Pin")
                            pressed = note.pinned
                            testId = "notes-pin"
                            onClick = ::togglePin
                        }
                        if (owner) {
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                icon = IconName.Share
                                testId = "notes-share"
                                extraClass = "notes-share-btn"
                                onClick = { setSharing(true) }
                                +t("notes.share", "Share")
                            }
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Prompt
                            testId = "notes-use-in-chat"
                            extraClass = "notes-chat-btn"
                            ariaLabel = t("notes.use-in-chat", "Use in chat")
                            onClick = ::useInChat
                            span {
                                className = cx("notes-btn-label")
                                +t("notes.use-in-chat", "Use in chat")
                            }
                        }
                        MenuButton {
                            label = t("notes.more-actions", "More actions")
                            icon = IconName.More
                            placement = Placement.BottomEnd
                            testId = "notes-more-menu"
                            items =
                                listOfNotNull(
                                    if (owner) {
                                        MenuItem(
                                            t("notes.share", "Share"),
                                            { setSharing(true) },
                                            IconName.Share,
                                            testId = "notes-menu-share",
                                        )
                                    } else {
                                        null
                                    },
                                    MenuItem(
                                        t("notes.download", "Download as Markdown"),
                                        ::download,
                                        IconName.Download,
                                        testId = "notes-download",
                                    ),
                                    if (owner) MenuSeparator else null,
                                    if (owner) {
                                        MenuItem(
                                            t("notes.delete", "Delete"),
                                            { setConfirmDelete(true) },
                                            IconName.Trash,
                                            danger = true,
                                            testId = "notes-delete",
                                        )
                                    } else {
                                        null
                                    },
                                )
                        }
                    }
                }
            }
            div {
                className = cx("notes-editor-body")
                div {
                    className = cx("notes-editor-column")
                    if (!canWrite && session != null) {
                        div {
                            className = cx("notes-readonly-note")
                            asDynamic()["data-testid"] = "notes-readonly"
                            Notice {
                                kind = NoticeKind.Info
                                +t(
                                    "notes.read-only-body",
                                    "You can read this note and follow live edits. Only people with edit access can change it.",
                                )
                            }
                        }
                    }
                    collab.failure?.let { code ->
                        Notice {
                            kind = NoticeKind.Error
                            +if (code == "document_too_large") {
                                t(
                                    "notes.too-large",
                                    "This note is at its size limit: your last change wasn't saved. Download it and start a new note.",
                                )
                            } else {
                                t(
                                    "notes.change-too-large",
                                    "That change is too large to save in one go. Undo it, or add it in smaller parts.",
                                )
                            }
                        }
                    }
                    loadFailed?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +t("notes.editor-failed", "The editor couldn't start: {detail}", "detail" to it)
                        }
                    }
                    p {
                        className = cx("notes-editor-meta")
                        asDynamic()["data-testid"] = "notes-meta"
                        +editedLine(note, me?.id)
                    }
                    if (assisting && session != null) {
                        AssistPanel {
                            this.session = session
                            this.noteId = note.id
                            this.canWrite = canWrite
                            view = { if (preview) null else viewRef.current }
                            onClose = { setAssisting(false) }
                        }
                    }
                    when {
                        session == null && loadFailed == null -> {
                            Skeleton { lines = 4 }
                        }

                        session == null -> {}

                        preview -> {
                            div {
                                className = cx("notes-preview")
                                asDynamic()["data-testid"] = "notes-preview"
                                if (previewText.isBlank()) {
                                    span {
                                        className = cx("notes-preview-empty")
                                        +t("notes.preview-empty", "Nothing to preview yet.")
                                    }
                                } else {
                                    SafeHtml { html = markdown.render(previewText) }
                                }
                            }
                        }

                        else -> {
                            NoteCodeEditor {
                                this.session = session
                                readOnly = !canWrite
                                onReady = { view ->
                                    viewRef.current = view
                                    if (canWrite && note.title.isEmpty() && note.content.isEmpty()) titleRef.current?.focus()
                                }
                            }
                        }
                    }
                }
            }
        }

        if (owner) {
            AccessDialog {
                open = sharing
                this.note = note
                onClose = { setSharing(false) }
                onSaved = { saved -> setNote(saved) }
            }
        }
        ConfirmDialog {
            open = confirmDelete
            this.title = t("notes.delete-title", "Delete note?")
            message =
                t(
                    "notes.delete-message",
                    "\"{title}\" will be deleted for everyone it is shared with. This can't be undone.",
                    "title" to NotesLogic.titleOf(title),
                )
            confirmLabel = t("notes.delete", "Delete")
            danger = true
            busy = deleting
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                setDeleting(true)
                session?.discard()
                AppScope.launch {
                    try {
                        Server.notes.deleteNote(note.id)
                        NotesSignal.bump()
                        Toasts.show(t("notes.deleted", "Note deleted"), ToastKind.Ok)
                        Nav.go("/notes")
                    } catch (e: ApiProblem) {
                        toastError(e)
                        setDeleting(false)
                        setConfirmDelete(false)
                    }
                }
            }
        }
    }

/** "Edited 3 Oct, 14:05 by Ada · Owner: Bea". */
private fun editedLine(
    note: Note,
    myId: String?,
): String {
    val at = note.lastEditedAt ?: note.updatedAt
    var line = t("notes.edited", "Edited {when}", "when" to Format.dateTime(Format.epochSeconds(at)))
    note.lastEditedBy?.let { line += " " + t("notes.by", "by {name}", "name" to it.name) }
    if (note.owner.id != myId) line += " · " + t("notes.owner", "Owner: {name}", "name" to note.owner.name)
    return line
}

/** The owner's access summary: opens the share dialog. */
private fun ChildrenBuilder.accessChip(
    label: String,
    icon: IconName,
    onClick: () -> Unit,
) {
    react.dom.html.ReactHTML.button {
        type = "button".unsafeCast<web.html.ButtonType>()
        className = cx("notes-access-chip")
        asDynamic()["data-testid"] = "notes-access-summary"
        this.onClick = { onClick() }
        Icon {
            name = icon
            size = 13
        }
        +label
    }
}

private fun ChildrenBuilder.staticChip(
    label: String,
    icon: IconName,
    testId: String,
) {
    span {
        className = cx("notes-access-chip", "notes-access-chip--static")
        asDynamic()["data-testid"] = testId
        Icon {
            name = icon
            size = 13
        }
        +label
    }
}

private external interface SaveIndicatorProps : Props {
    var state: SaveState
}

private val SaveIndicator =
    FC<SaveIndicatorProps>("NotesSaveIndicator") { props ->
        span {
            className = cx("notes-save", "notes-save--${props.state.name.lowercase()}")
            role = role("status")
            asDynamic()["aria-live"] = "polite"
            asDynamic()["data-testid"] = "notes-save-state"
            asDynamic()["data-state"] = props.state.name.lowercase()
            span {
                className = cx("notes-save-dot")
                asDynamic()["aria-hidden"] = "true"
            }
            span {
                className = cx("notes-save-label")
                +props.state.label
            }
        }
    }

private external interface PresenceProps : Props {
    var peers: List<NotePeer>
    var left: String?
}

/** Who else has the note open (their cursor colour and initials), and who just left. */
private val Presence =
    FC<PresenceProps>("NotesPresence") { props ->
        if (props.peers.isNotEmpty()) {
            val names = props.peers.joinToString(", ") { it.name }
            ul {
                className = cx("notes-presence")
                ariaLabel = t("notes.here", "Also here: {names}", "names" to names)
                asDynamic()["data-testid"] = "notes-presence"
                for (p in props.peers.take(5)) {
                    li {
                        key = react.Key("${p.clientId}")
                        className = cx("notes-peer")
                        title = p.name
                        asDynamic()["data-testid"] = "notes-peer"
                        val style = js("({})")
                        style["--peer"] = p.color
                        asDynamic().style = style
                        +Format.initials(p.name)
                    }
                }
                if (props.peers.size > 5) {
                    li {
                        className = cx("notes-peer", "notes-peer--more")
                        +"+${props.peers.size - 5}"
                    }
                }
            }
        }
        span {
            className = cx("notes-left")
            role = role("status")
            asDynamic()["data-testid"] = "notes-left"
            +(props.left ?: "")
        }
    }

private external interface NoteGoneProps : Props {
    var reason: GoneReason
    var title: String
}

/** The note was deleted or is no longer shared with you while it was open (the local copy is dropped). */
private val NoteGone =
    FC<NoteGoneProps>("NoteGone") { props ->
        div {
            className = cx("ui-page", "notes-page")
            asDynamic()["data-testid"] = "notes-gone"
            EmptyState {
                icon = if (props.reason == GoneReason.Deleted) IconName.Trash else IconName.Lock
                heading = 1
                title = t("notes.gone", "Gone")
                body =
                    if (props.reason == GoneReason.Deleted) {
                        t("notes.gone-deleted", "\"{title}\" was deleted.", "title" to props.title)
                    } else {
                        t("notes.gone-revoked", "\"{title}\" is no longer shared with you.", "title" to props.title)
                    }
                BackToNotes {}
            }
        }
    }

private external interface NoteLoadErrorProps : Props {
    var error: ApiProblem
    var onRetry: () -> Unit
}

private val NoteLoadError =
    FC<NoteLoadErrorProps>("NoteLoadError") { props ->
        if (notesOff(props.error)) {
            NotesUnavailable {}
            return@FC
        }
        div {
            className = cx("ui-page", "notes-page")
            asDynamic()["data-testid"] = "notes-editor-error"
            if (props.error.isNotFound) {
                EmptyState {
                    icon = IconName.Note
                    heading = 1
                    title = t("notes.not-found", "This note isn't available")
                    body = t("notes.not-found-body", "It may have been deleted, or it isn't shared with you.")
                    BackToNotes {}
                }
            } else {
                h1 {
                    className = cx("ui-page-title")
                    +t("notes.title", "Notes")
                }
                Notice {
                    kind = NoticeKind.Error
                    +t("notes.open-failed", "Couldn't open the note: {detail}", "detail" to props.error.text)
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
    }

/** Rule 1: the feature or the account's `features.notes` is off. */
val NotesUnavailable =
    FC<Props>("NotesUnavailable") {
        div {
            className = cx("ui-page", "notes-page")
            asDynamic()["data-testid"] = "notes-unavailable"
            EmptyState {
                icon = IconName.Lock
                heading = 1
                title = t("notes.off", "Notes aren't available on your account")
                body = t("notes.off-body", "An administrator can turn notes on for you.")
            }
        }
    }

private val BackToNotes =
    FC<Props>("NotesBackButton") {
        Button {
            variant = ButtonVariant.Secondary
            icon = IconName.ArrowLeft
            onClick = { Nav.go("/notes") }
            +t("notes.back", "All notes")
        }
    }

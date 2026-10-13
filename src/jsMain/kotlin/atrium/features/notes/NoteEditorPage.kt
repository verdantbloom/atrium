package atrium.features.notes

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Lazy
import atrium.core.js.MarkdownIt
import atrium.core.nav.Nav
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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement

/** Stand-in while the session is being set up (hooks need a store either way). */
private val NoSession = Store(CollabState())

private val markdown by lazy { MarkdownIt(js("({ html: false, linkify: true, breaks: false })")) }

/** `/notes/:id`: the note's title, live editor (or preview), save state, people here, and its actions. */
val NoteEditorPage =
    FC<RouteProps>("NoteEditorPage") { props ->
        val noteId = props.params["id"].orEmpty()
        val (note, setNote) = useState<Note?>(null)
        val (error, setError) = useState<ApiError?>(null)
        val (session, setSession) = useState<CollabSession?>(null)
        val (reload, setReload) = useState(0)
        val (title, setTitle) = useState("")
        val (titleDirty, setTitleDirty) = useState(false)
        val (titleSaving, setTitleSaving) = useState(false)
        val (preview, setPreview) = useState(false)
        val (previewText, setPreviewText) = useState("")
        val (sharing, setSharing) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (loadFailed, setLoadFailed) = useState<String?>(null)
        val collab = useStore(session?.state ?: NoSession)
        val titleRef = useRef<HTMLInputElement>(null)
        val viewRef = useRef<dynamic>(null)

        useEffect(noteId, reload) {
            setNote(null)
            setError(null)
            setSession(null)
            setLoadFailed(null)
            setPreview(false)
            val loaded =
                try {
                    NotesApi.get(noteId)
                } catch (e: ApiError) {
                    setError(e)
                    return@useEffect
                }
            setNote(loaded)
            setTitle(loaded.title)
            setTitleDirty(false)
            val user = Session.user ?: return@useEffect
            val s =
                try {
                    val y = Lazy.yjs()
                    val cm = Lazy.codeMirror()
                    CollabSession(noteId, NotesLogic.markdownOf(loaded.data), loaded.writeAccess == true, user, y, cm.awareness)
                } catch (e: Throwable) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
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

        // Save the title shortly after typing stops.
        useEffect(title, titleDirty) {
            val current = note ?: return@useEffect
            if (!titleDirty) return@useEffect
            delay(700)
            val next = title.trim().ifEmpty { NotesLogic.UNTITLED }
            if (next == current.title) {
                setTitleDirty(false)
                return@useEffect
            }
            setTitleSaving(true)
            try {
                val saved = NotesApi.rename(current.id, next)
                setNote { n -> n?.copy(title = saved.title, updatedAt = saved.updatedAt) }
                setTitleDirty(false)
                NotesSignal.bump()
            } catch (e: ApiError) {
                toastError(e)
            } finally {
                setTitleSaving(false)
            }
        }

        // A rename or a sharing change made in another tab.
        useEffect(collab.remoteTitle, collab.remoteGrants) {
            val (remote, updatedAt) = collab.remoteTitle ?: (null to 0L)
            val focused = titleRef.current != null && atrium.core.js.browser.document.activeElement === titleRef.current
            if (remote != null && !titleDirty && !focused && remote != title) setTitle(remote)
            setNote { n ->
                n?.copy(
                    title = remote ?: n.title,
                    updatedAt = maxOf(n.updatedAt, updatedAt),
                    accessGrants = collab.remoteGrants ?: n.accessGrants,
                )
            }
        }

        // Keep the preview in step with the shared text.
        useEffect(preview, session, collab.generation) {
            val s = session ?: return@useEffect
            if (!preview) return@useEffect
            setPreviewText(s.text.toString())
            val handler: (dynamic, dynamic) -> Unit = { _, _ -> setPreviewText(s.text.toString()) }
            val doc = s.doc
            doc.on("update", handler)
            try {
                awaitCancellation()
            } finally {
                doc.off("update", handler)
            }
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

        val canWrite = note.writeAccess == true
        val grants = note.accessGrants.orEmpty()
        val save =
            when {
                titleSaving || (titleDirty && canWrite) -> SaveState.Saving
                !canWrite && !collab.joined -> SaveState.Loading
                else -> collab.save
            }

        fun togglePin() {
            AppScope.launch {
                try {
                    val saved = NotesApi.togglePin(note.id)
                    setNote { n -> n?.copy(isPinned = saved.isPinned) }
                    NotesSignal.bump()
                    Toasts.show(
                        if (saved.isPinned) t("notes.pinned-toast", "Pinned") else t("notes.unpinned-toast", "Unpinned"),
                        ToastKind.Ok,
                    )
                } catch (e: ApiError) {
                    toastError(e)
                }
            }
        }

        fun useInChat() {
            PendingAttachment.set(note.copy(title = title.trim().ifEmpty { note.title }))
            Nav.go("/")
        }

        fun download() {
            val text = session?.text?.toString() ?: NotesLogic.markdownOf(note.data)
            downloadText(NotesLogic.fileName(title), text)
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
                            maxLength = 300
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
                        if (canWrite) {
                            accessChip(
                                cls = "notes-access-chip",
                                label = NotesLogic.accessSummary(grants),
                                icon = if (grants.isEmpty()) IconName.Lock else IconName.Users,
                                testId = "notes-access-summary",
                                onClick = { setSharing(true) },
                            )
                        } else {
                            span {
                                className = cx("notes-access-chip", "notes-access-chip--static")
                                Icon {
                                    name = IconName.Eye
                                    size = 13
                                }
                                +t("notes.read-only", "Read only")
                            }
                        }
                        Presence { peers = collab.peers }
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
                            icon = IconName.Pin
                            label = if (note.isPinned) t("notes.unpin", "Unpin") else t("notes.pin", "Pin")
                            pressed = note.isPinned
                            testId = "notes-pin"
                            onClick = ::togglePin
                        }
                        if (canWrite) {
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
                                    if (canWrite) {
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
                                        t("notes.download", "Download as markdown"),
                                        ::download,
                                        IconName.Download,
                                        testId = "notes-download",
                                    ),
                                    if (canWrite) MenuSeparator else null,
                                    if (canWrite) {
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
                    if (collab.gone) {
                        Notice {
                            kind = NoticeKind.Warn
                            +t("notes.gone", "This note was deleted or is no longer shared with you. Your last changes may not be saved.")
                        }
                    }
                    if (!canWrite) {
                        div {
                            className = cx("notes-readonly-note")
                            asDynamic()["data-testid"] = "notes-readonly"
                            Notice {
                                kind = NoticeKind.Info
                                +t("notes.read-only-body", "You can read this note. Only people with edit access can change it.")
                            }
                        }
                    }
                    loadFailed?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +t("notes.editor-failed", "The editor couldn't start: {detail}", "detail" to it)
                        }
                    }
                    para(
                        "notes-editor-meta",
                        t(
                            "notes.edited",
                            "Edited {when}",
                            "when" to Format.dateTime(NotesLogic.seconds(note.updatedAt)),
                        ) + (
                            note.user?.let { u -> " · " + t("notes.by", "by {name}", "name" to u.name) } ?: ""
                        ),
                    )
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
                                generation = collab.generation
                                readOnly = !canWrite
                                onReady = { view ->
                                    viewRef.current = view
                                    if (canWrite && note.title == NotesLogic.UNTITLED && NotesLogic.markdownOf(note.data).isEmpty()) {
                                        titleRef.current?.select()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AccessDialog {
            open = sharing
            this.note = note
            onClose = { setSharing(false) }
            onSaved = { saved -> setNote { n -> n?.copy(accessGrants = saved.accessGrants) } }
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
                        NotesApi.delete(note.id)
                        NotesSignal.bump()
                        Toasts.show(t("notes.deleted", "Note deleted"), ToastKind.Ok)
                        Nav.go("/notes")
                    } catch (e: ApiError) {
                        toastError(e)
                        setDeleting(false)
                        setConfirmDelete(false)
                    }
                }
            }
        }
    }

/** A paragraph with a class (keeps the page body short). */
private fun react.ChildrenBuilder.para(
    cls: String,
    text: String,
) {
    react.dom.html.ReactHTML.p {
        className = cx(cls)
        +text
    }
}

/** A plain button with an icon and text (the access summary chip). */
private fun react.ChildrenBuilder.accessChip(
    cls: String,
    label: String,
    icon: IconName,
    testId: String,
    onClick: () -> Unit,
) {
    react.dom.html.ReactHTML.button {
        type = "button".unsafeCast<web.html.ButtonType>()
        className = cx(cls)
        asDynamic()["data-testid"] = testId
        this.onClick = { onClick() }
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
}

/** Who else has the note open (their cursor colour and initials). */
private val Presence =
    FC<PresenceProps>("NotesPresence") { props ->
        if (props.peers.isEmpty()) return@FC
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

private external interface NoteLoadErrorProps : Props {
    var error: ApiError
    var onRetry: () -> Unit
}

private val NoteLoadError =
    FC<NoteLoadErrorProps>("NoteLoadError") { props ->
        div {
            className = cx("ui-page", "notes-page")
            asDynamic()["data-testid"] = "notes-editor-error"
            when (props.error.status) {
                404 -> {
                    EmptyState {
                        icon = IconName.Note
                        title = t("notes.not-found", "This note doesn't exist")
                        body = t("notes.not-found-body", "It may have been deleted.")
                        BackToNotes {}
                    }
                }

                403 -> {
                    EmptyState {
                        icon = IconName.Lock
                        title = t("notes.no-access", "You don't have access to this note")
                        body = t("notes.no-access-body", "Ask its owner to share it with you.")
                        BackToNotes {}
                    }
                }

                401 -> {
                    EmptyState {
                        icon = IconName.Lock
                        title = t("notes.off", "Notes aren't available on your account")
                        body = t("notes.off-body", "An administrator can turn notes on for you.")
                    }
                }

                else -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("notes.open-failed", "Couldn't open the note: {detail}", "detail" to props.error.detail)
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

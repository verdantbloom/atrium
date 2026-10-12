package atrium.features.notes

import atrium.core.api.ApiError
import atrium.core.api.SessionUser
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.path
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.chat.newId
import atrium.core.config.Config
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerExtensionProps
import atrium.core.seams.ComposerFile
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Spinner
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import react.FC
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLSpanElement

/** Whether [user] can use notes: the server's `enable_notes` and the account's `features.notes` (default on). */
fun notesAvailable(user: SessionUser): Boolean =
    Config.features?.enableNotes != false && (user.isAdmin || user.permissions.path("features", "notes").bool != false)

/** The `files` entry that gives a chat a note as context (the server reads the note's current text). */
fun noteFileRecord(note: Note): JsonObject = jsonObject("type" to "note", "id" to note.id, "name" to NotesLogic.titleOf(note.title))

/** Attach [note] to the composer (once). */
fun attachNote(
    controller: ComposerController,
    note: Note,
) {
    if (controller.value.files.any { it.record?.get("type").str == "note" && it.fileId == note.id }) return
    controller.addFile(
        ComposerFile(
            localId = newId(),
            name = NotesLogic.titleOf(note.title),
            type = "file",
            fileId = note.id,
            status = ComposerFile.Status.Ready,
            record = noteFileRecord(note),
        ),
    )
}

/**
 * Composer button "Attach a note": pick one of your notes (searchable) to send with the next message as context.
 * Also attaches the note handed over by "Use in chat" on a note.
 */
val NoteAttachButton =
    FC<ComposerExtensionProps>("NoteAttachButton") { props ->
        val session = useStore(Session)
        val pending = useStore(PendingAttachment)
        val anchor = useRef<HTMLSpanElement>(null)
        val (open, setOpen) = useState(false)
        val (query, setQuery) = useState("")
        val (notes, setNotes) = useState<List<Note>?>(null)
        val (error, setError) = useState<String?>(null)

        useEffect(pending, props.controller) {
            val note = PendingAttachment.take() ?: return@useEffect
            attachNote(props.controller, note)
        }

        useEffect(open, query) {
            if (!open) return@useEffect
            if (query.isNotBlank()) delay(250)
            try {
                setNotes(NotesApi.search(query, NoteScope.All).items.take(20))
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        val signedIn = session.user ?: return@FC
        if (!notesAvailable(signedIn)) return@FC
        span {
            ref = anchor
            className = cx("notes-attach")
            IconButton {
                icon = IconName.Note
                label = t("notes.attach", "Attach a note")
                hasPopup = true
                expanded = open
                testId = "notes-attach-btn"
                disabled = props.streaming
                onClick = {
                    setQuery("")
                    setOpen(!open)
                }
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.TopStart
            ariaLabel = t("notes.attach", "Attach a note")
            extraClass = "notes-attach-pop"
            div {
                className = cx("notes-attach-body")
                asDynamic()["data-testid"] = "notes-attach-panel"
                TextField {
                    label = t("notes.attach-search", "Find a note")
                    value = query
                    onChange = { setQuery(it) }
                    type = "search"
                    placeholder = t("notes.search-placeholder", "Search titles and text")
                    autoFocus = true
                    hideLabel = true
                    inputId = "notes-attach-search"
                }
                when {
                    error != null -> {
                        div {
                            className = cx("notes-attach-empty")
                            +error
                        }
                    }

                    notes == null -> {
                        div {
                            className = cx("notes-attach-empty")
                            Spinner { small = true }
                        }
                    }

                    notes.isEmpty() -> {
                        div {
                            className = cx("notes-attach-empty")
                            +if (query.isBlank()) {
                                t("notes.empty", "No notes yet")
                            } else {
                                t(
                                    "notes.no-match",
                                    "No notes match \"{q}\"",
                                    "q" to query.trim(),
                                )
                            }
                        }
                    }

                    else -> {
                        ul {
                            className = cx("notes-attach-list")
                            ariaLabel = t("notes.title", "Notes")
                            for (n in notes) {
                                li {
                                    key = react.Key(n.id)
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("notes-attach-item")
                                        asDynamic()["data-testid"] = "notes-attach-item"
                                        onClick = {
                                            attachNote(props.controller, n)
                                            setOpen(false)
                                        }
                                        Icon { name = IconName.Note }
                                        span {
                                            className = cx("notes-attach-name", "truncate")
                                            +NotesLogic.titleOf(n.title)
                                        }
                                        span {
                                            className = cx("notes-attach-age")
                                            +Format.age(NotesLogic.seconds(n.updatedAt))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

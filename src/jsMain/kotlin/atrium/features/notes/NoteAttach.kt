package atrium.features.notes

import atrium.core.conversation.DraftController
import atrium.core.conversation.DraftExtensionProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.NoteAttachment
import atrium.core.server.NoteSummary
import atrium.core.server.Server
import atrium.core.session.Auth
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

/** Attach [note] to the draft (once): rule 20, the run reads the note's current text when it starts. */
fun attachNote(
    controller: DraftController,
    note: NoteAttachment,
) {
    if (controller.value.attachments.any { (it.attachment as? NoteAttachment)?.noteId == note.noteId }) return
    controller.attach(note, NotesLogic.titleOf(note.title))
}

/** The picker's size (`GET /notes?q=…&limit=20`, rule 19). */
private const val PICKER_LIMIT = 20

/**
 * Composer button "Attach a note": pick a note you can read (searchable) to send with the next message as context.
 * Also attaches the note handed over by "Use in chat" on a note.
 */
val NoteAttachButton =
    FC<DraftExtensionProps>("NoteAttachButton") { props ->
        val auth = useStore(Auth)
        val pending = useStore(PendingAttachment)
        val draft = useStore(props.controller)
        val attached = draft.attachments.filter { it.attachment is NoteAttachment }
        val anchor = useRef<HTMLSpanElement>(null)
        val (open, setOpen) = useState(false)
        val (query, setQuery) = useState("")
        val (notes, setNotes) = useState<List<NoteSummary>?>(null)
        val (error, setError) = useState<String?>(null)
        val q = query.trim().takeIf { NotesLogic.searchable(it) }

        useEffect(pending, props.controller) {
            val note = PendingAttachment.take() ?: return@useEffect
            attachNote(props.controller, note)
        }

        useEffect(open, q) {
            if (!open) return@useEffect
            if (q != null) delay(250)
            try {
                setNotes(Server.notes.listNotes(q = q, limit = PICKER_LIMIT).items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        if (auth.me == null || !notesAvailable()) return@FC
        span {
            ref = anchor
            className = cx("notes-attach")
            IconButton {
                icon = IconName.Note
                label =
                    if (attached.isEmpty()) {
                        t("notes.attach", "Attach a note")
                    } else {
                        t("notes.attach-n", "Attach a note ({n} attached)", "n" to attached.size.toString())
                    }
                pressed = attached.isNotEmpty()
                hasPopup = true
                expanded = open
                testId = "notes-attach-btn"
                disabled = props.streaming
                onClick = {
                    setQuery("")
                    setOpen(!open)
                }
            }
            if (attached.isNotEmpty()) {
                span {
                    className = cx("notes-attach-count")
                    ariaHidden = true
                    asDynamic()["data-testid"] = "notes-attach-count"
                    +attached.size.toString()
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
                if (attached.isNotEmpty()) {
                    ul {
                        className = cx("notes-attach-list", "notes-attach-attached")
                        ariaLabel = t("notes.attached", "Attached to this message")
                        for (a in attached) {
                            li {
                                key = react.Key(a.localId)
                                className = cx("notes-attach-chosen")
                                asDynamic()["data-testid"] = "notes-attached"
                                Icon { name = IconName.Check }
                                span {
                                    className = cx("notes-attach-name", "truncate")
                                    +a.name
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = t("notes.attach-remove", "Remove {title}", "title" to a.name)
                                    size = atrium.core.ui.ButtonSize.Sm
                                    testId = "notes-attached-remove"
                                    onClick = { props.controller.remove(a.localId) }
                                }
                            }
                        }
                    }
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
                            +if (q == null) t("notes.empty", "No notes yet") else t("notes.no-match", "No notes match \"{q}\"", "q" to q)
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
                                            attachNote(props.controller, NoteAttachment(noteId = n.id, title = NotesLogic.titleOf(n.title)))
                                            setOpen(false)
                                        }
                                        Icon { name = IconName.Note }
                                        span {
                                            className = cx("notes-attach-name", "truncate")
                                            +NotesLogic.titleOf(n.title)
                                        }
                                        span {
                                            className = cx("notes-attach-age")
                                            +Format.age(Format.epochSeconds(n.updatedAt))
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

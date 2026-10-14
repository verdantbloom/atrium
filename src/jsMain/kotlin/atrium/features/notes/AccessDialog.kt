package atrium.features.notes

import atrium.core.i18n.t
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.Note
import atrium.core.server.NoteUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

external interface AccessDialogProps : Props {
    var open: Boolean
    var note: Note
    var onClose: () -> Unit
    var onSaved: (Note) -> Unit
}

/**
 * Who may open and edit a note (owner only, rule 3): everyone signed in (with `sharing.notes_public`), and people
 * (`sharing.with_users`) and groups you belong to (`sharing.with_groups`) with "Can read" or "Can edit", all with
 * `sharing.notes`. Saved with `PATCH /notes/{id}` (`access`, `If-Match`); a grant the server refuses is shown on its row.
 */
val AccessDialog =
    FC<AccessDialogProps>("NotesAccessDialog") { props ->
        val allowPublic = Auth.can("sharing.notes_public")
        val allowUsers = Auth.can("sharing.notes") && Auth.can("sharing.with_users")
        val allowGroups = Auth.can("sharing.notes") && Auth.can("sharing.with_groups")
        val (state, setState) = useState(ShareState())
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<ShareEntry>?>(null)
        val (searching, setSearching) = useState(false)
        val (saving, setSaving) = useState(false)
        val (errors, setErrors) = useState<Map<Int, String>>(emptyMap())

        // Fresh state from the note each time the dialog opens.
        useEffect(props.open) {
            if (!props.open) return@useEffect
            setState(NotesLogic.shareOf(props.note.access))
            setQuery("")
            setResults(null)
            setErrors(emptyMap())
        }

        // Search people and groups as the user types (`GET /directory`; `q` needs 2 characters).
        useEffect(query, props.open) {
            val q = query.trim()
            if (!props.open || !NotesLogic.searchable(q)) {
                setResults(null)
                return@useEffect
            }
            delay(250)
            setSearching(true)
            val found = mutableListOf<ShareEntry>()
            for (kind in listOfNotNull("user".takeIf { allowUsers }, "group".takeIf { allowGroups })) {
                try {
                    Server.usersGroups.searchDirectory(kind, q = q, limit = 8).items.forEach { d ->
                        if (d.id == props.note.owner.id) return@forEach
                        val sub = if (d.kind == "group") NotesLogic.groupSub(d.memberCount) else d.email.orEmpty()
                        found += ShareEntry(d.kind, d.id, d.name, sub, AccessLevel.Read)
                    }
                } catch (e: ApiProblem) {
                    if (e.status != 403) toastError(e)
                }
            }
            setResults(found.filterNot { c -> state.entries.any { it.type == c.type && it.id == c.id } }.take(10))
            setSearching(false)
        }

        fun add(entry: ShareEntry) {
            setState(NotesLogic.withEntry(state, entry))
            setQuery("")
            setResults(null)
        }

        fun save() {
            setSaving(true)
            setErrors(emptyMap())
            AppScope.launch {
                try {
                    val saved =
                        Server.notes.updateNote(
                            props.note.id,
                            NoteUpdate(access = NotesLogic.accessOf(state)),
                            ifMatch = props.note.version,
                        )
                    props.onSaved(saved)
                    NotesSignal.bump()
                    Toasts.show(t("notes.share-saved", "Sharing updated"), ToastKind.Ok)
                    props.onClose()
                } catch (e: ApiProblem) {
                    when (e.code) {
                        ApiProblem.VALIDATION_FAILED -> {
                            setErrors(NotesLogic.shareErrors(e))
                        }

                        ApiProblem.VERSION_MISMATCH -> {
                            // Renamed or shared elsewhere meanwhile: start again from the current sharing.
                            try {
                                val fresh = Server.notes.getNote(props.note.id)
                                props.onSaved(fresh)
                                setState(NotesLogic.shareOf(fresh.access))
                            } catch (_: ApiProblem) {
                            }
                            Toasts.show(t("notes.share-stale", "Sharing changed in the meantime. Check it and save again."), ToastKind.Info)
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        val canAdd = allowUsers || allowGroups
        val everyoneOptions =
            listOfNotNull(
                SelectOption(EveryoneAccess.None.value, t("notes.access-private", "Only the people below")),
                if (allowPublic || state.everyone != EveryoneAccess.None) {
                    SelectOption(EveryoneAccess.Read.value, t("notes.access-all-read", "Everyone signed in can read"))
                } else {
                    null
                },
                if (allowPublic || state.everyone == EveryoneAccess.Write) {
                    SelectOption(EveryoneAccess.Write.value, t("notes.access-all-write", "Everyone signed in can edit"))
                } else {
                    null
                },
            )

        Modal {
            open = props.open
            title = t("notes.share-title", "Share \"{title}\"", "title" to NotesLogic.titleOf(props.note.title))
            onClose = props.onClose
            wide = true
            testId = "notes-access-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("notes.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "notes-access-save"
                        onClick = ::save
                        +t("notes.save", "Save")
                    }
                }
            div {
                className = cx("notes-access")
                SelectField {
                    label = t("notes.access-general", "General access")
                    value = state.everyone.value
                    options = everyoneOptions
                    inputId = "notes-access-everyone"
                    disabled = !allowPublic && state.everyone == EveryoneAccess.None
                    error = errors[-1]
                    hint =
                        if (allowPublic) {
                            null
                        } else {
                            t("notes.access-no-public", "Your account can't share notes with everyone.")
                        }
                    onChange = { v -> setState(state.copy(everyone = EveryoneAccess(v))) }
                }
                h3 {
                    className = cx("ui-section-label", "notes-access-label")
                    +t("notes.access-people", "People and groups")
                }
                if (canAdd) {
                    div {
                        className = cx("notes-access-add")
                        TextField {
                            label = t("notes.access-add", "Add people or groups")
                            value = query
                            onChange = { setQuery(it) }
                            type = "search"
                            placeholder =
                                when {
                                    allowUsers && allowGroups -> t("notes.access-add-ph", "Search by name or email, or a group")
                                    allowUsers -> t("notes.access-add-ph-users", "Search by name or email")
                                    else -> t("notes.access-add-ph-groups", "Search your groups")
                                }
                            inputId = "notes-access-search"
                        }
                        if (searching) Spinner { small = true }
                        results?.let { list ->
                            if (list.isEmpty()) {
                                div {
                                    className = cx("notes-access-none")
                                    +t("notes.access-no-results", "No one matches \"{q}\"", "q" to query.trim())
                                }
                            } else {
                                ul {
                                    className = cx("notes-access-results")
                                    ariaLabel = t("notes.access-results", "Matches")
                                    for (c in list) {
                                        li {
                                            key = react.Key("${c.type}:${c.id}")
                                            button {
                                                type = "button".unsafeCast<ButtonType>()
                                                className = cx("notes-access-result")
                                                asDynamic()["data-testid"] = "notes-access-result"
                                                onClick = { add(c) }
                                                Icon { name = if (c.type == "group") IconName.Users else IconName.User }
                                                span {
                                                    className = cx("notes-access-name", "truncate")
                                                    +c.name
                                                }
                                                span {
                                                    className = cx("notes-access-sub", "truncate")
                                                    +c.sub
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Notice {
                        kind = NoticeKind.Info
                        +t("notes.access-cant-add", "Your account can't share notes with specific people or groups.")
                    }
                }
                if (state.entries.isEmpty()) {
                    EmptyState {
                        icon = IconName.Lock
                        heading = 4
                        title =
                            if (state.everyone == EveryoneAccess.None) {
                                t("notes.access-only-you", "Only you can open this note")
                            } else {
                                t("notes.access-no-people", "No one else has been added")
                            }
                    }
                } else {
                    ul {
                        className = cx("notes-access-list")
                        ariaLabel = t("notes.access-people", "People and groups")
                        state.entries.forEachIndexed { index, e ->
                            li {
                                key = react.Key("${e.type}:${e.id}")
                                className = cx("notes-access-row")
                                asDynamic()["data-testid"] = "notes-access-row"
                                Icon { name = if (e.type == "group") IconName.Users else IconName.User }
                                div {
                                    className = cx("notes-access-who")
                                    span {
                                        className = cx("notes-access-name", "truncate")
                                        +e.name
                                    }
                                    span {
                                        className = cx("notes-access-sub", "truncate")
                                        +e.sub
                                    }
                                    errors[index]?.let { msg ->
                                        span {
                                            className = cx("notes-access-error")
                                            asDynamic()["data-testid"] = "notes-access-error"
                                            +msg
                                        }
                                    }
                                }
                                div {
                                    className = cx("notes-access-level")
                                    SelectField {
                                        label = t("notes.access-level-for", "Access for {name}", "name" to e.name)
                                        hideLabel = true
                                        value = e.level.value
                                        options =
                                            listOf(
                                                SelectOption(AccessLevel.Read.value, t("notes.can-read", "Can read")),
                                                SelectOption(AccessLevel.Write.value, t("notes.can-edit", "Can edit")),
                                            )
                                        onChange = { v -> setState(NotesLogic.withEntry(state, e.copy(level = AccessLevel(v)))) }
                                    }
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = t("notes.access-remove", "Remove {name}", "name" to e.name)
                                    size = ButtonSize.Sm
                                    testId = "notes-access-remove"
                                    onClick = { setState(NotesLogic.withoutEntry(state, e.type, e.id)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

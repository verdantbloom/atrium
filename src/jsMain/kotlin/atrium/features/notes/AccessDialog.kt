package atrium.features.notes

import atrium.core.api.ApiError
import atrium.core.api.bool
import atrium.core.api.path
import atrium.core.auth.Session
import atrium.core.i18n.t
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

/** How a person or group is shown in the dialog. */
private data class Principal(
    val name: String,
    val sub: String,
)

private const val PRIVATE = "private"

/**
 * Who may open and edit a note: everyone signed in (when the account may share publicly), and people and groups
 * with "can read" or "can edit". Saved with `access/update`; the server drops grants the account may not give.
 */
val AccessDialog =
    FC<AccessDialogProps>("NotesAccessDialog") { props ->
        val user = Session.user
        val allowPublic = user?.can("sharing", "public_notes") == true
        // Missing keys count as allowed (the server's default); the server drops anything the account may not give.
        val allowUsers = user != null && (user.isAdmin || user.permissions.path("access_grants", "allow_users").bool != false)
        val allowGroups = user != null && (user.isAdmin || user.permissions.path("access_grants", "allow_groups").bool != false)
        val (state, setState) = useState(AccessState())
        val (names, setNames) = useState<Map<String, Principal>>(emptyMap())
        val (groups, setGroups) = useState<List<NoteGroup>>(emptyList())
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<AccessEntryCandidate>?>(null)
        val (searching, setSearching) = useState(false)
        val (saving, setSaving) = useState(false)

        // Fresh state from the note each time the dialog opens; resolve names of the people and groups in it.
        useEffect(props.open) {
            if (!props.open) return@useEffect
            val initial = NotesLogic.accessOf(props.note.accessGrants.orEmpty())
            setState(initial)
            setQuery("")
            setResults(null)
            val known = mutableMapOf<String, Principal>()
            val shareable =
                if (allowGroups) {
                    try {
                        NotesApi.groups()
                    } catch (_: ApiError) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            setGroups(shareable)
            for (g in shareable) known["group:${g.id}"] = groupPrincipal(g)
            for (e in initial.entries) {
                val key = "${e.type}:${e.id}"
                if (key in known) continue
                known[key] =
                    try {
                        if (e.type == "user") {
                            val u = NotesApi.userInfo(e.id)
                            Principal(u.name.ifBlank { u.email }, u.email)
                        } else {
                            groupPrincipal(NotesApi.groupInfo(e.id))
                        }
                    } catch (_: ApiError) {
                        Principal(if (e.type == "user") "Unknown person" else "Unknown group", e.id.take(8))
                    }
            }
            setNames(known.toMap())
        }

        // Search people (server) and groups (already loaded) as the user types.
        useEffect(query, props.open) {
            val q = query.trim()
            if (!props.open || q.isEmpty()) {
                setResults(null)
                return@useEffect
            }
            delay(250)
            setSearching(true)
            val found = mutableListOf<AccessEntryCandidate>()
            if (allowUsers) {
                try {
                    NotesApi.searchUsers(q).users.forEach { u ->
                        if (u.id != props.note.ownerId && u.role != "pending") {
                            found += AccessEntryCandidate("user", u.id, Principal(u.name.ifBlank { u.email }, u.email))
                        }
                    }
                } catch (_: ApiError) {
                }
            }
            groups
                .filter { it.name.contains(q, ignoreCase = true) }
                .forEach { found += AccessEntryCandidate("group", it.id, groupPrincipal(it)) }
            setResults(found.filterNot { c -> state.entries.any { it.type == c.type && it.id == c.id } }.take(8))
            setSearching(false)
        }

        fun add(c: AccessEntryCandidate) {
            setNames(names + ("${c.type}:${c.id}" to c.principal))
            setState(NotesLogic.withEntry(state, AccessEntry(c.type, c.id, AccessLevel.Read)))
            setQuery("")
            setResults(null)
        }

        fun save() {
            setSaving(true)
            AppScope.launch {
                try {
                    val wanted = NotesLogic.grantsOf(state)
                    val saved = NotesApi.updateAccess(props.note.id, wanted)
                    props.onSaved(saved)
                    val kept = saved.accessGrants.orEmpty().size
                    if (kept < wanted.size) {
                        Toasts.show(
                            t("notes.share-partial", "Some sharing wasn't saved: your account isn't allowed to share that way."),
                            ToastKind.Info,
                        )
                    } else {
                        Toasts.show(t("notes.share-saved", "Sharing updated"), ToastKind.Ok)
                    }
                    props.onClose()
                } catch (e: ApiError) {
                    toastError(e)
                } finally {
                    setSaving(false)
                }
            }
        }

        val canAdd = allowUsers || allowGroups
        val everyoneOptions =
            listOfNotNull(
                SelectOption(PRIVATE, t("notes.access-private", "Only the people below")),
                if (allowPublic ||
                    state.everyone != null
                ) {
                    SelectOption(AccessLevel.Read.name, t("notes.access-all-read", "Everyone signed in can read"))
                } else {
                    null
                },
                if (allowPublic || state.everyone == AccessLevel.Write) {
                    SelectOption(AccessLevel.Write.name, t("notes.access-all-write", "Everyone signed in can edit"))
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
                    value = state.everyone?.name ?: PRIVATE
                    options = everyoneOptions
                    disabled = !allowPublic && state.everyone == null
                    hint =
                        if (allowPublic) {
                            null
                        } else {
                            t("notes.access-no-public", "Your account can't share notes with everyone.")
                        }
                    onChange = { v -> setState(state.copy(everyone = if (v == PRIVATE) null else AccessLevel.valueOf(v))) }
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
                                    else -> t("notes.access-add-ph-groups", "Search groups")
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
                                                    +c.principal.name
                                                }
                                                span {
                                                    className = cx("notes-access-sub", "truncate")
                                                    +c.principal.sub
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
                        title = t("notes.access-only-you", "Only you (and administrators) can open this note")
                    }
                } else {
                    ul {
                        className = cx("notes-access-list")
                        ariaLabel = t("notes.access-people", "People and groups")
                        for (e in state.entries) {
                            val p = names["${e.type}:${e.id}"]
                            li {
                                key = react.Key("${e.type}:${e.id}")
                                className = cx("notes-access-row")
                                asDynamic()["data-testid"] = "notes-access-row"
                                Icon { name = if (e.type == "group") IconName.Users else IconName.User }
                                div {
                                    className = cx("notes-access-who")
                                    span {
                                        className = cx("notes-access-name", "truncate")
                                        +(p?.name ?: "…")
                                    }
                                    span {
                                        className = cx("notes-access-sub", "truncate")
                                        +(p?.sub ?: "")
                                    }
                                }
                                div {
                                    className = cx("notes-access-level")
                                    SelectField {
                                        label = t("notes.access-level-for", "Access for {name}", "name" to (p?.name ?: e.id))
                                        hideLabel = true
                                        value = e.level.name
                                        options = AccessLevel.entries.map { SelectOption(it.name, it.label) }
                                        onChange = { v -> setState(NotesLogic.withEntry(state, e.copy(level = AccessLevel.valueOf(v)))) }
                                    }
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = t("notes.access-remove", "Remove {name}", "name" to (p?.name ?: e.id))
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

/** A search result that can be added. */
private data class AccessEntryCandidate(
    val type: String,
    val id: String,
    val principal: Principal,
)

private fun groupPrincipal(g: NoteGroup): Principal =
    Principal(
        g.name,
        g.memberCount?.let { if (it == 1L) "Group · 1 member" else "Group · $it members" } ?: "Group",
    )

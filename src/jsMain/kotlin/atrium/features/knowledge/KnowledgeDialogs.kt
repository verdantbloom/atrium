package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.InputType
import web.html.button
import web.html.radio
import web.html.submit

external interface KnowledgeFormDialogProps : Props {
    var open: Boolean

    /** Null: create a new base; else edit this one's name and description. */
    var editing: KnowledgeBase?
    var onClose: () -> Unit
    var onSaved: (KnowledgeBase) -> Unit
}

/** Create a base (name, description, private or everyone) or edit a base's name and description. */
val KnowledgeFormDialog =
    FC<KnowledgeFormDialogProps>("KnowledgeFormDialog") { props ->
        val user = useStoreSelect(Session) { it.user }
        val rights = KnowledgeLogic.sharingRights(user)
        val editing = props.editing
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (public, setPublic) = useState(false)
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (nameError, setNameError) = useState<String?>(null)

        useEffect(props.open) {
            if (props.open) {
                setName(editing?.name.orEmpty())
                setDescription(editing?.description.orEmpty())
                setPublic(false)
                setError(null)
                setNameError(null)
                setBusy(false)
            }
        }

        fun save() {
            if (busy) return
            if (name.isBlank()) {
                setNameError(t("knowledge.name-required", "Give it a name."))
                return
            }
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val kb =
                        if (editing == null) {
                            val grants = if (public) KnowledgeLogic.grantsOf(AccessState(public = true)) else emptyList()
                            KnowledgeApi.create(name.trim(), description.trim(), grants)
                        } else {
                            KnowledgeApi.update(editing.id, name.trim(), description.trim())
                        }
                    props.onSaved(kb)
                } catch (e: ApiError) {
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(false)
            }
        }

        Modal {
            open = props.open
            title = if (editing == null) t("knowledge.new-title", "New knowledge base") else t("knowledge.edit-title", "Edit details")
            onClose = props.onClose
            testId = "knowledge-form-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "knowledge-form-save"
                        onClick = { save() }
                        +(if (editing == null) t("knowledge.create", "Create") else t("knowledge.save", "Save"))
                    }
                }
            form {
                className = cx("knowledge-form")
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                TextField {
                    label = t("knowledge.name", "Name")
                    value = name
                    onChange = {
                        setName(it)
                        setNameError(null)
                    }
                    inputId = "knowledge-name"
                    autoFocus = true
                    autoComplete = "off"
                    this.error = nameError
                    placeholder = t("knowledge.name-placeholder", "e.g. Product handbook")
                }
                TextArea {
                    label = t("knowledge.description", "Description")
                    value = description
                    onChange = { setDescription(it) }
                    inputId = "knowledge-description"
                    rows = 3
                    hint = t("knowledge.description-hint", "What's in it. Models see this when they choose what to read.")
                }
                if (editing == null) {
                    fieldset {
                        className = cx("knowledge-options")
                        legend {
                            className = cx("ui-field-label")
                            +t("knowledge.who", "Who can read it")
                        }
                        AccessOption {
                            this.name = "knowledge-create-access"
                            checked = !public
                            label = t("knowledge.private", "Private")
                            hint = t("knowledge.private-hint", "Only you and admins. You can share it later.")
                            icon = IconName.Lock
                            testId = "knowledge-create-private"
                            onPick = { setPublic(false) }
                        }
                        AccessOption {
                            this.name = "knowledge-create-access"
                            checked = public
                            label = t("knowledge.everyone", "Everyone")
                            hint =
                                if (rights.public) {
                                    t("knowledge.everyone-hint", "Anyone signed in can read it. Only you can change it.")
                                } else {
                                    t("knowledge.everyone-denied", "Sharing with everyone needs permission from an admin.")
                                }
                            icon = IconName.Globe
                            disabled = !rights.public
                            testId = "knowledge-create-public"
                            onPick = { setPublic(true) }
                        }
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                // Enter in the name field submits.
                button {
                    type = ButtonType.submit
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                }
            }
        }
    }

external interface AccessOptionProps : Props {
    var name: String
    var checked: Boolean
    var label: String
    var hint: String
    var icon: IconName
    var disabled: Boolean?
    var testId: String?
    var onPick: () -> Unit
}

/** A radio choice drawn as a card. */
val AccessOption =
    FC<AccessOptionProps>("KnowledgeAccessOption") { props ->
        label {
            className = cx("knowledge-option")
            if (props.disabled == true) asDynamic()["data-disabled"] = "true"
            input {
                type = InputType.radio
                name = props.name
                checked = props.checked
                disabled = props.disabled == true
                props.testId?.let { asDynamic()["data-testid"] = it }
                onChange = { if (props.disabled != true) props.onPick() }
            }
            Icon { name = props.icon }
            span {
                className = cx("knowledge-option-text")
                span {
                    className = cx("knowledge-option-label")
                    +props.label
                }
                span {
                    className = cx("knowledge-option-hint")
                    +props.hint
                }
            }
        }
    }

external interface AccessDialogProps : Props {
    var open: Boolean
    var kb: KnowledgeBase
    var onClose: () -> Unit
    var onSaved: (List<AccessGrant>) -> Unit
}

/** A person or group the user can add. */
private data class Candidate(
    val type: String,
    val id: String,
    val name: String,
    val sub: String?,
)

/** Who can read and who can edit: everyone (public), named people and groups with read or edit access. */
val AccessDialog =
    FC<AccessDialogProps>("KnowledgeAccessDialog") { props ->
        val user = useStoreSelect(Session) { it.user }
        val rights = KnowledgeLogic.sharingRights(user)
        val (state, setState) = useState(AccessState())
        val (names, setNames) = useState<Map<String, Pair<String, String?>>>(emptyMap())
        val (groups, setGroups) = useState<List<KbGroup>>(emptyList())
        val (query, setQuery) = useState("")
        val (found, setFound) = useState<List<KbUser>>(emptyList())
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val original = KnowledgeLogic.accessOf(props.kb.accessGrants)

        // Load the current grants and the names behind them.
        useEffect(props.open, props.kb.id) {
            if (!props.open) return@useEffect
            setState(original)
            setQuery("")
            setFound(emptyList())
            setError(null)
            setBusy(false)
            val known = HashMap<String, Pair<String, String?>>()
            val loaded =
                if (rights.groups || original.entries.any { it.type == "group" }) {
                    try {
                        KnowledgeApi.groups()
                    } catch (_: ApiError) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            setGroups(loaded)
            for (g in loaded) known["group:${g.id}"] = g.name to null
            for (e in original.entries.filter { it.type == "user" }) {
                try {
                    val u = KnowledgeApi.userInfo(e.id)
                    known["user:${u.id}"] = u.name to u.email
                } catch (_: ApiError) {
                    known["user:${e.id}"] = t("knowledge.unknown-user", "Unknown person") to null
                }
            }
            setNames(known)
        }

        // People search (debounced).
        useEffect(query, props.open) {
            if (!props.open || !rights.users || query.isBlank()) {
                setFound(emptyList())
                return@useEffect
            }
            delay(250)
            try {
                setFound(KnowledgeApi.searchUsers(query).filter { it.id != props.kb.userId })
            } catch (_: ApiError) {
                setFound(emptyList())
            }
        }

        val q = query.trim().lowercase()
        val candidates =
            if (q.isEmpty()) {
                emptyList()
            } else {
                val gs =
                    if (rights.groups) {
                        groups.filter { it.name.lowercase().contains(q) }.map {
                            Candidate(
                                "group",
                                it.id,
                                it.name,
                                it.memberCount.let { n ->
                                    if (n ==
                                        1
                                    ) {
                                        "1 member"
                                    } else {
                                        "$n members"
                                    }
                                },
                            )
                        }
                    } else {
                        emptyList()
                    }
                (gs + found.map { Candidate("user", it.id, it.name, it.email) })
                    .filterNot { c -> state.entries.any { it.type == c.type && it.id == c.id } }
                    .take(8)
            }

        fun add(c: Candidate) {
            setNames(names + ("${c.type}:${c.id}" to (c.name to c.sub)))
            setState(KnowledgeLogic.setEntry(state, AccessEntry(c.type, c.id, AccessLevel.Read)))
            setQuery("")
        }

        fun save() {
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val saved = KnowledgeApi.updateAccess(props.kb.id, KnowledgeLogic.grantsOf(state))
                    props.onSaved(saved.accessGrants)
                } catch (e: ApiError) {
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(false)
            }
        }

        val losesSome = KnowledgeLogic.allowed(state, rights) != state

        Modal {
            open = props.open
            title = t("knowledge.access-title", "Access")
            onClose = props.onClose
            wide = true
            testId = "knowledge-access-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "knowledge-access-save"
                        onClick = { save() }
                        +t("knowledge.save", "Save")
                    }
                }
            div {
                className = cx("knowledge-access")
                fieldset {
                    className = cx("knowledge-options")
                    legend {
                        className = cx("ui-field-label")
                        +t("knowledge.general-access", "General access")
                    }
                    AccessOption {
                        name = "knowledge-access"
                        checked = !state.public
                        label = t("knowledge.restricted", "Restricted")
                        hint = t("knowledge.restricted-hint", "The owner, admins, and the people and groups below.")
                        icon = IconName.Lock
                        testId = "knowledge-access-restricted"
                        onPick = { setState(state.copy(public = false)) }
                    }
                    AccessOption {
                        name = "knowledge-access"
                        checked = state.public
                        label = t("knowledge.everyone-read", "Everyone can read")
                        hint =
                            if (rights.public) {
                                t("knowledge.everyone-read-hint", "Anyone signed in can find it and use it in chats.")
                            } else {
                                t("knowledge.everyone-denied", "Sharing with everyone needs permission from an admin.")
                            }
                        icon = IconName.Globe
                        disabled = !rights.public
                        testId = "knowledge-access-public"
                        onPick = { setState(state.copy(public = true)) }
                    }
                }
                div {
                    className = cx("knowledge-people")
                    div {
                        className = cx("ui-field-label")
                        +t("knowledge.people", "People and groups")
                    }
                    if (rights.users || rights.groups) {
                        TextField {
                            label =
                                when {
                                    rights.users && rights.groups -> t("knowledge.add-people", "Add people or groups")
                                    rights.users -> t("knowledge.add-users", "Add people")
                                    else -> t("knowledge.add-groups", "Add groups")
                                }
                            hideLabel = true
                            type = "search"
                            value = query
                            onChange = { setQuery(it) }
                            autoComplete = "off"
                            inputId = "knowledge-access-search"
                            placeholder =
                                when {
                                    rights.users && rights.groups -> {
                                        t(
                                            "knowledge.add-people-ph",
                                            "Search people by name or email, or groups…",
                                        )
                                    }

                                    rights.users -> {
                                        t("knowledge.add-users-ph", "Search people by name or email…")
                                    }

                                    else -> {
                                        t("knowledge.add-groups-ph", "Search groups…")
                                    }
                                }
                        }
                        if (q.isNotEmpty()) {
                            if (candidates.isEmpty()) {
                                p {
                                    className = cx("knowledge-hint")
                                    +t("knowledge.no-people", "No one matches “{q}”.", "q" to query.trim())
                                }
                            } else {
                                ul {
                                    className = cx("knowledge-results")
                                    asDynamic()["aria-label"] = t("knowledge.matches", "Matches")
                                    for (c in candidates) {
                                        li {
                                            key = react.Key("${c.type}:${c.id}")
                                            button {
                                                type = "button".unsafeCast<ButtonType>()
                                                className = cx("knowledge-result")
                                                asDynamic()["data-testid"] = "knowledge-access-candidate"
                                                onClick = { add(c) }
                                                Icon { name = if (c.type == "group") IconName.Users else IconName.User }
                                                span {
                                                    className = cx("knowledge-result-text")
                                                    span {
                                                        className = cx("truncate")
                                                        +c.name
                                                    }
                                                    c.sub?.let {
                                                        span {
                                                            className = cx("knowledge-result-sub", "truncate")
                                                            +it
                                                        }
                                                    }
                                                }
                                                span {
                                                    className = cx("knowledge-result-add")
                                                    +t("knowledge.add", "Add")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        p {
                            className = cx("knowledge-hint")
                            +t("knowledge.no-sharing", "Sharing with people and groups needs permission from an admin.")
                        }
                    }
                    if (state.entries.isEmpty()) {
                        p {
                            className = cx("knowledge-hint")
                            +t("knowledge.nobody", "Not shared with anyone yet.")
                        }
                    } else {
                        ul {
                            className = cx("knowledge-grantees")
                            asDynamic()["data-testid"] = "knowledge-grantees"
                            for (e in state.entries) {
                                val (label, sub) = names["${e.type}:${e.id}"] ?: (t("knowledge.loading-name", "Loading…") to null)
                                li {
                                    key = react.Key("${e.type}:${e.id}")
                                    className = cx("knowledge-grantee")
                                    asDynamic()["data-testid"] = "knowledge-grantee"
                                    Icon { name = if (e.type == "group") IconName.Users else IconName.User }
                                    span {
                                        className = cx("knowledge-result-text")
                                        span {
                                            className = cx("truncate")
                                            +label
                                        }
                                        span {
                                            className = cx("knowledge-result-sub", "truncate")
                                            +(sub ?: if (e.type == "group") t("knowledge.group", "Group") else "")
                                        }
                                    }
                                    SelectField {
                                        this.label = t("knowledge.level-for", "Access for {name}", "name" to label)
                                        hideLabel = true
                                        value = e.level.name
                                        options =
                                            listOf(
                                                SelectOption(AccessLevel.Read.name, t("knowledge.can-read", "Can read")),
                                                SelectOption(AccessLevel.Write.name, t("knowledge.can-edit", "Can edit")),
                                            )
                                        onChange = { v -> setState(KnowledgeLogic.setEntry(state, e.copy(level = AccessLevel.valueOf(v)))) }
                                    }
                                    IconButton {
                                        icon = IconName.Close
                                        this.label = t("knowledge.remove-person", "Remove {name}", "name" to label)
                                        size = ButtonSize.Sm
                                        onClick = { setState(KnowledgeLogic.removeEntry(state, e.type, e.id)) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (losesSome) {
                    Notice {
                        kind = NoticeKind.Warn
                        +t(
                            "knowledge.will-drop",
                            "Some of this access was given by an admin. Saving removes the parts you aren't allowed to share.",
                        )
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
    }

external interface NameDialogProps : Props {
    var open: Boolean
    var title: String
    var label: String
    var initial: String
    var confirm: String
    var onClose: () -> Unit

    /** Save the name; return an error message to show, or null when done. */
    var onSubmit: suspend (String) -> String?
}

/** Ask for one name (new folder, rename folder). */
val NameDialog =
    FC<NameDialogProps>("KnowledgeNameDialog") { props ->
        val (value, setValue) = useState("")
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        useEffect(props.open) {
            if (props.open) {
                setValue(props.initial)
                setError(null)
                setBusy(false)
            }
        }

        fun submit() {
            if (busy) return
            if (value.isBlank()) {
                setError(t("knowledge.name-required", "Give it a name."))
                return
            }
            if ('/' in value) {
                setError(t("knowledge.no-slash", "Names can't contain “/”."))
                return
            }
            setBusy(true)
            AppScope.launch {
                setError(props.onSubmit(value.trim()))
                setBusy(false)
            }
        }
        Modal {
            open = props.open
            title = props.title
            onClose = props.onClose
            testId = "knowledge-name-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "knowledge-name-save"
                        onClick = { submit() }
                        +props.confirm
                    }
                }
            form {
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                TextField {
                    label = props.label
                    this.value = value
                    onChange = {
                        setValue(it)
                        setError(null)
                    }
                    autoFocus = true
                    autoComplete = "off"
                    inputId = "knowledge-name-input"
                    this.error = error
                }
            }
        }
    }

/** A centred spinner with a label (dialog bodies while loading). */
fun ChildrenBuilder.loadingRow(text: String) {
    div {
        className = cx("knowledge-loading")
        Spinner { small = true }
        span { +text }
    }
}

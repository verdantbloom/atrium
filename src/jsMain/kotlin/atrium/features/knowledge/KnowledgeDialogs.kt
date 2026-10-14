package atrium.features.knowledge

import atrium.core.i18n.t
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.EveryoneAccess
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeBaseCreate
import atrium.core.server.KnowledgeBaseUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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

/** The sharing rights of the signed-in user (admins hold every key). */
fun myRights(): SharingRights = KnowledgeLogic.rights { Auth.can(it) }

external interface KnowledgeFormDialogProps : Props {
    var open: Boolean

    /** Null: create a new base; else edit this one's name and description. */
    var editing: KnowledgeBase?
    var onClose: () -> Unit
    var onSaved: (KnowledgeBase) -> Unit

    /** Edit only: someone else changed the base (412); [current] is the stored one. */
    var onStale: ((KnowledgeBase?) -> Unit)?
}

/** Create a base (name, description, who can read it, people and groups) or edit its name and description. */
val KnowledgeFormDialog =
    FC<KnowledgeFormDialogProps>("KnowledgeFormDialog") { props ->
        val editing = props.editing
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (access, setAccess) = useState(AccessDraft())
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (stale, setStale) = useState(false)
        // The version the form was opened on: the page refreshes the base on realtime hints while the dialog is open,
        // and a save must still be refused (412) when someone else changed it meanwhile.
        val (baseVersion, setBaseVersion) = useState<Int?>(null)
        val (nameError, setNameError) = useState<String?>(null)
        val (accessErrors, setAccessErrors) = useState<Map<Int, String>>(emptyMap())

        useEffect(props.open) {
            if (props.open) {
                setName(editing?.name.orEmpty())
                setDescription(editing?.description.orEmpty())
                setBaseVersion(editing?.version)
                setAccess(AccessDraft())
                setError(null)
                setStale(false)
                setNameError(null)
                setAccessErrors(emptyMap())
                setBusy(false)
            }
        }

        fun save() {
            if (busy) return
            if (name.isBlank()) {
                setNameError(t("knowledge.name-required", "Give it a name."))
                return
            }
            if (description.length > 2000) {
                setError(t("knowledge.description-long", "The description can be at most 2,000 characters."))
                return
            }
            setBusy(true)
            setError(null)
            setAccessErrors(emptyMap())
            AppScope.launch {
                try {
                    val kb =
                        if (editing == null) {
                            Server.knowledge.createKnowledgeBase(
                                KnowledgeBaseCreate(name = name.trim(), description = description.trim(), access = access.toAccess()),
                            )
                        } else {
                            Server.knowledge.updateKnowledgeBase(
                                editing.id,
                                KnowledgeBaseUpdate(name = name.trim(), description = description.trim()),
                                ifMatch = baseVersion ?: editing.version,
                            )
                        }
                    props.onSaved(kb)
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VERSION_MISMATCH) setStale(true)
                    val errs = KnowledgeLogic.accessErrors(e)
                    setAccessErrors(errs)
                    setNameError(e.fieldError("name")?.message)
                    setError(
                        if (errs.isNotEmpty()) {
                            t("knowledge.access-not-allowed", "Some of this access isn't allowed. Change the marked entries.")
                        } else {
                            KnowledgeLogic.message(e)
                        },
                    )
                }
                setBusy(false)
            }
        }

        Modal {
            open = props.open
            title = if (editing == null) t("knowledge.new-title", "New knowledge base") else t("knowledge.edit-title", "Edit details")
            onClose = props.onClose
            wide = editing == null
            testId = "knowledge-form-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    if (stale) {
                        Button {
                            variant = ButtonVariant.Secondary
                            testId = "knowledge-form-reload"
                            onClick = { props.onStale?.invoke(null) }
                            +t("knowledge.reload", "Reload")
                        }
                    } else {
                        Button {
                            variant = ButtonVariant.Primary
                            loading = busy
                            testId = "knowledge-form-save"
                            onClick = { save() }
                            +(if (editing == null) t("knowledge.create", "Create") else t("knowledge.save", "Save"))
                        }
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
                    hint = t("knowledge.description-hint", "What's in it. Models see this when they choose what to search.")
                }
                if (editing == null) {
                    AccessEditor {
                        draft = access
                        onChange = { setAccess(it) }
                        everyoneWrite = false
                        ownerId = Auth.me?.id
                        errors = accessErrors
                        idPrefix = "knowledge-create"
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        span {
                            asDynamic()["data-testid"] = "knowledge-form-error"
                            +it
                        }
                    }
                }
                button {
                    type = ButtonType.submit
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                }
            }
        }
    }

external interface AccessEditorProps : Props {
    var draft: AccessDraft
    var onChange: (AccessDraft) -> Unit

    /** Offer "Everyone can edit" (the Access dialog); the create dialog has Private / Everyone. */
    var everyoneWrite: Boolean
    var ownerId: String?

    /** Field errors of a refused save by grant index (-1: the general access). */
    var errors: Map<Int, String>
    var idPrefix: String
}

/** Who can read a base: general access (Private / Everyone) and people and groups with read or edit access. */
val AccessEditor =
    FC<AccessEditorProps>("KnowledgeAccessEditor") { props ->
        val rights = myRights()
        val draft = props.draft
        val (query, setQuery) = useState("")
        val (found, setFound) = useState<List<DirectoryEntry>>(emptyList())
        val (searched, setSearched) = useState(false)
        val q = KnowledgeLogic.searchable(query)

        useEffect(q) {
            setSearched(false)
            if (q == null) {
                setFound(emptyList())
                return@useEffect
            }
            delay(250)
            val out = ArrayList<DirectoryEntry>()
            try {
                if (rights.groups) out += Server.usersGroups.searchDirectory("group", q = q, limit = 8).items
                if (rights.users) out += Server.usersGroups.searchDirectory("user", q = q, limit = 8).items
            } catch (_: ApiProblem) {
                // The picker just shows no matches.
            }
            setFound(out)
            setSearched(true)
        }

        val candidates =
            found
                .filterNot { it.kind == "user" && it.id == props.ownerId }
                .filterNot { c -> draft.grants.any { it.principalType == c.kind && it.principalId == c.id } }

        fun add(c: DirectoryEntry) {
            val principal =
                buildJsonObject {
                    put("name", JsonPrimitive(c.name))
                    c.email?.let { put("email", JsonPrimitive(it)) }
                }
            props.onChange(KnowledgeLogic.setGrant(draft, AccessGrant(c.kind, c.id, AccessLevel.Read, principal)))
            setQuery("")
        }

        val general =
            buildList {
                add(
                    Triple(
                        EveryoneAccess.None,
                        t("knowledge.private", "Private"),
                        t("knowledge.private-hint", "Only you, admins and the people and groups below."),
                    ),
                )
                add(
                    Triple(
                        EveryoneAccess.Read,
                        t("knowledge.everyone", "Everyone"),
                        if (rights.public) {
                            t("knowledge.everyone-hint", "Anyone signed in can read it and use it in chats.")
                        } else {
                            t("knowledge.everyone-denied", "Sharing with everyone needs permission from an admin.")
                        },
                    ),
                )
                if (props.everyoneWrite || draft.everyone == EveryoneAccess.Write) {
                    add(
                        Triple(
                            EveryoneAccess.Write,
                            t("knowledge.everyone-edit", "Everyone can edit"),
                            t("knowledge.everyone-edit-hint", "Anyone signed in can add and change files."),
                        ),
                    )
                }
            }

        div {
            className = cx("knowledge-access")
            fieldset {
                className = cx("knowledge-options")
                legend {
                    className = cx("ui-field-label")
                    +t("knowledge.who", "Who can read it")
                }
                for ((level, text, hint) in general) {
                    val disabled = level != EveryoneAccess.None && !rights.public && draft.everyone != level
                    label {
                        key = react.Key(level.value)
                        className = cx("knowledge-option")
                        if (disabled) asDynamic()["data-disabled"] = "true"
                        input {
                            type = InputType.radio
                            name = "${props.idPrefix}-everyone"
                            checked = draft.everyone == level
                            this.disabled = disabled
                            asDynamic()["data-testid"] = "${props.idPrefix}-everyone-${level.value}"
                            onChange = { if (!disabled) props.onChange(draft.copy(everyone = level)) }
                        }
                        Icon {
                            name =
                                when (level) {
                                    EveryoneAccess.None -> IconName.Lock
                                    else -> IconName.Globe
                                }
                        }
                        span {
                            className = cx("knowledge-option-text")
                            span {
                                className = cx("knowledge-option-label")
                                +text
                            }
                            span {
                                className = cx("knowledge-option-hint")
                                +hint
                            }
                        }
                    }
                }
                props.errors[-1]?.let {
                    p {
                        className = cx("knowledge-field-error")
                        +it
                    }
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
                        inputId = "${props.idPrefix}-people"
                        placeholder =
                            if (rights.users) {
                                t("knowledge.add-people-ph", "Search people by name or email, or your groups…")
                            } else {
                                t("knowledge.add-groups-ph", "Search your groups…")
                            }
                    }
                    if (q != null && searched) {
                        if (candidates.isEmpty()) {
                            p {
                                className = cx("knowledge-hint")
                                +t("knowledge.no-people", "No one matches “{q}”.", "q" to q)
                            }
                        } else {
                            ul {
                                className = cx("knowledge-results")
                                asDynamic()["aria-label"] = t("knowledge.matches", "Matches")
                                for (c in candidates) {
                                    li {
                                        key = react.Key("${c.kind}:${c.id}")
                                        button {
                                            type = ButtonType.button
                                            className = cx("knowledge-result")
                                            asDynamic()["data-testid"] = "knowledge-access-candidate"
                                            onClick = { add(c) }
                                            Icon { name = if (c.kind == "group") IconName.Users else IconName.User }
                                            span {
                                                className = cx("knowledge-result-text")
                                                span {
                                                    className = cx("truncate")
                                                    +c.name
                                                }
                                                (c.email ?: c.memberCount?.let { KnowledgeText.members(it) })?.let {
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
                if (draft.grants.isEmpty()) {
                    p {
                        className = cx("knowledge-hint")
                        +t("knowledge.nobody", "Not shared with anyone yet.")
                    }
                } else {
                    ul {
                        className = cx("knowledge-grantees")
                        asDynamic()["data-testid"] = "knowledge-grantees"
                        draft.grants.forEachIndexed { i, g ->
                            val who = KnowledgeLogic.principalName(g)
                            li {
                                key = react.Key("${g.principalType}:${g.principalId}")
                                className = cx("knowledge-grantee")
                                asDynamic()["data-testid"] = "knowledge-grantee"
                                Icon { name = if (g.principalType == "group") IconName.Users else IconName.User }
                                span {
                                    className = cx("knowledge-result-text")
                                    span {
                                        className = cx("truncate")
                                        +who
                                    }
                                    props.errors[i]?.let {
                                        span {
                                            className = cx("knowledge-field-error")
                                            +it
                                        }
                                    }
                                }
                                SelectField {
                                    this.label = t("knowledge.level-for", "Access for {name}", "name" to who)
                                    hideLabel = true
                                    value = g.level.value
                                    options =
                                        listOf(
                                            SelectOption(AccessLevel.Read.value, t("knowledge.can-read", "Can read")),
                                            SelectOption(AccessLevel.Write.value, t("knowledge.can-edit", "Can edit")),
                                        )
                                    onChange =
                                        { v ->
                                            props.onChange(KnowledgeLogic.setGrant(draft, g.copy(level = KnowledgeLogic.grantLevel(v))))
                                        }
                                }
                                IconButton {
                                    icon = IconName.Close
                                    this.label = t("knowledge.remove-person", "Remove {name}", "name" to who)
                                    size = ButtonSize.Sm
                                    onClick = { props.onChange(KnowledgeLogic.removeGrant(draft, g.principalType, g.principalId)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface AccessDialogProps : Props {
    var open: Boolean
    var kb: KnowledgeBase
    var onClose: () -> Unit
    var onSaved: (KnowledgeBase) -> Unit
    var onStale: () -> Unit
}

/** The owner's (or an admin's) Access dialog: general access and grants, saved with `If-Match`. */
val AccessDialog =
    FC<AccessDialogProps>("KnowledgeAccessDialog") { props ->
        val (draft, setDraft) = useState(AccessDraft())
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (stale, setStale) = useState(false)
        val (errors, setErrors) = useState<Map<Int, String>>(emptyMap())
        // The version the dialog was opened on (see KnowledgeFormDialog).
        val (baseVersion, setBaseVersion) = useState<Int?>(null)

        useEffect(props.open, props.kb.id) {
            if (!props.open) return@useEffect
            setBaseVersion(props.kb.version)
            val a = props.kb.access
            setDraft(AccessDraft(a?.everyone ?: EveryoneAccess.None, a?.grants.orEmpty()))
            setError(null)
            setErrors(emptyMap())
            setStale(false)
            setBusy(false)
        }

        fun save() {
            setBusy(true)
            setError(null)
            setErrors(emptyMap())
            AppScope.launch {
                try {
                    props.onSaved(
                        Server.knowledge.updateKnowledgeBase(
                            props.kb.id,
                            KnowledgeBaseUpdate(access = draft.toAccess()),
                            ifMatch = baseVersion ?: props.kb.version,
                        ),
                    )
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VERSION_MISMATCH) setStale(true)
                    val errs = KnowledgeLogic.accessErrors(e)
                    setErrors(errs)
                    setError(
                        if (errs.isNotEmpty()) {
                            t("knowledge.access-not-allowed", "Some of this access isn't allowed. Change the marked entries.")
                        } else {
                            KnowledgeLogic.message(e)
                        },
                    )
                }
                setBusy(false)
            }
        }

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
                    if (stale) {
                        Button {
                            variant = ButtonVariant.Secondary
                            onClick = props.onStale
                            +t("knowledge.reload", "Reload")
                        }
                    } else {
                        Button {
                            variant = ButtonVariant.Primary
                            loading = busy
                            testId = "knowledge-access-save"
                            onClick = { save() }
                            +t("knowledge.save", "Save")
                        }
                    }
                }
            AccessEditor {
                this.draft = draft
                onChange = { setDraft(it) }
                everyoneWrite = true
                ownerId = props.kb.owner.id
                this.errors = errors
                idPrefix = "knowledge-access"
            }
            error?.let {
                Notice {
                    kind = NoticeKind.Error
                    span {
                        asDynamic()["data-testid"] = "knowledge-access-error"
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

/** Ask for one name (new folder, rename folder, rename a file's display name). */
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

/** Small wording helpers. */
object KnowledgeText {
    fun members(n: Int): String = if (n == 1) "1 member" else "$n members"
}

/** A centred spinner with a label (dialog bodies while loading). */
fun ChildrenBuilder.loadingRow(text: String) {
    div {
        className = cx("knowledge-loading")
        Spinner { small = true }
        span { +text }
    }
}

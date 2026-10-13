package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.i18n.plural
import atrium.core.i18n.t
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
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useEffectOnce
import react.useState

internal external interface ModelDialogProps : Props {
    var model: AdminModel
    var onSave: suspend (ModelDraft) -> Unit
    var onClose: () -> Unit
}

/** Settings of one connection model: name, description, picker visibility, on/off and who may use it. */
internal val ModelDialog =
    FC<ModelDialogProps>("AdminModelsDialog") { props ->
        val m = props.model
        val (draft, setDraft) = useState { ModelDraft.of(m) }
        val (saving, setSaving) = useState(false)
        val (error, setError) = useState<String?>(null)

        fun save() {
            setSaving(true)
            setError(null)
            AppScope.launch {
                try {
                    props.onSave(draft)
                } catch (e: Throwable) {
                    setError(ConnectionsLogic.errorText(e))
                    setSaving(false)
                }
            }
        }

        useFocusOnOpen("$P-model-name")
        Modal {
            open = true
            title = t("$P.model.title", "Model settings")
            wide = true
            testId = "$P-model-dialog"
            onClose = { if (!saving) props.onClose() }
            footer =
                div.create {
                    className = cx("$P-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        onClick = props.onClose
                        +t("$P.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "$P-model-save"
                        onClick = { save() }
                        +t("$P.save", "Save")
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                p {
                    className = cx("$P-hint", "$P-model-id")
                    +t("$P.model.from", "{id} · {source}", "id" to m.id, "source" to m.sourceLabel())
                }
                TextField {
                    label = t("$P.model.name", "Name")
                    value = draft.name
                    inputId = "$P-model-name"
                    autoFocus = true
                    autoComplete = "off"
                    placeholder = m.providerName
                    hint = t("$P.model.name-hint", "What people see in the model picker. Empty: {name}.", "name" to m.providerName)
                    onChange = { v -> setDraft { it.copy(name = v) } }
                }
                TextArea {
                    label = t("$P.model.desc", "Description (optional)")
                    value = draft.description
                    inputId = "$P-model-desc"
                    rows = 2
                    onChange = { v -> setDraft { it.copy(description = v) } }
                }
                div {
                    className = cx("$P-grid")
                    div {
                        className = cx("$P-field-switch")
                        asDynamic()["data-testid"] = "$P-model-active"
                        Toggle {
                            label = t("$P.model.active", "Turned on")
                            checked = draft.active
                            onChange = { v -> setDraft { it.copy(active = v) } }
                        }
                        p {
                            className = cx("$P-hint")
                            +t("$P.model.active-hint", "Off: nobody can chat with it, admins included.")
                        }
                    }
                    div {
                        className = cx("$P-field-switch")
                        asDynamic()["data-testid"] = "$P-model-visible"
                        Toggle {
                            label = t("$P.model.visible", "Shown in the model picker")
                            checked = !draft.hidden
                            onChange = { v -> setDraft { it.copy(hidden = !v) } }
                        }
                        p {
                            className = cx("$P-hint")
                            +t("$P.model.visible-hint", "Hidden models still answer in chats that already use them.")
                        }
                    }
                }
                AccessPicker {
                    everyone = draft.everyone
                    principals = draft.principals
                    onEveryone = { v -> setDraft { it.copy(everyone = v) } }
                    onPrincipals = { list -> setDraft { it.copy(principals = list) } }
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

internal external interface AccessPickerProps : Props {
    var everyone: Boolean
    var principals: List<Principal>
    var onEveryone: (Boolean) -> Unit
    var onPrincipals: (List<Principal>) -> Unit
}

/** "Who can use it": everyone signed in, or admins plus the listed groups and people. */
internal val AccessPicker =
    FC<AccessPickerProps>("AdminModelsAccess") { props ->
        val (groups, setGroups) = useState<List<GroupRow>>(emptyList())
        val (people, setPeople) = useState<Map<String, UserRow>>(emptyMap())
        val (query, setQuery) = useState("")
        val (hits, setHits) = useState<List<UserRow>>(emptyList())

        useEffectOnce {
            try {
                setGroups(AdminModelsApi.groups())
            } catch (_: ApiError) {
                setGroups(emptyList())
            }
        }
        val unknown = props.principals.filter { it.type == "user" && it.id !in people }.map { it.id }
        useEffect(unknown.joinToString(",")) {
            for (id in unknown) {
                val u = runCatching { AdminModelsApi.userInfo(id) }.getOrNull() ?: UserRow(id, id)
                setPeople { it + (id to u) }
            }
        }
        useEffect(query) {
            if (query.isBlank()) {
                setHits(emptyList())
                return@useEffect
            }
            delay(250)
            try {
                val found = AdminModelsApi.searchUsers(query)
                setHits(found)
                setPeople { known -> known + found.associateBy { it.id } }
            } catch (_: ApiError) {
                setHits(emptyList())
            }
        }

        val listed = props.principals.toSet()
        val q = query.trim()
        val candidates =
            if (q.isEmpty()) {
                emptyList()
            } else {
                groups.filter { it.name.contains(q, ignoreCase = true) }.map {
                    Triple(
                        Principal("group", it.id),
                        it.name,
                        it.memberCount?.let { n ->
                            plural(n, "member", "members")
                        },
                    )
                } +
                    hits.map { Triple(Principal("user", it.id), it.name.ifBlank { it.email ?: it.id }, it.email) }
            }.filter { it.first !in listed }.take(8)

        fieldset {
            className = cx("$P-access")
            legend {
                className = cx("ui-field-label")
                +t("$P.access.title", "Who can use it")
            }
            div {
                className = cx("$P-field-switch")
                asDynamic()["data-testid"] = "$P-access-everyone"
                Toggle {
                    label = t("$P.access.everyone", "Everyone signed in")
                    checked = props.everyone
                    onChange = props.onEveryone
                }
                p {
                    className = cx("$P-hint")
                    +(
                        if (props.everyone) {
                            t("$P.access.everyone-on", "Every user can pick this model.")
                        } else {
                            t("$P.access.everyone-off", "Only admins and the groups and people below can pick it.")
                        }
                    )
                }
            }
            if (!props.everyone) {
                if (props.principals.isEmpty()) {
                    p {
                        className = cx("$P-hint")
                        +t("$P.access.nobody", "Nobody added yet.")
                    }
                } else {
                    ul {
                        className = cx("$P-access-list")
                        asDynamic()["data-testid"] = "$P-access-list"
                        for (pr in props.principals) {
                            val group = if (pr.type == "group") groups.firstOrNull { it.id == pr.id } else null
                            val person = if (pr.type == "user") people[pr.id] else null
                            val display = group?.name ?: person?.name?.ifBlank { null } ?: pr.id
                            li {
                                key = react.Key("${pr.type}:${pr.id}")
                                className = cx("$P-access-row")
                                Icon { name = if (pr.type == "group") IconName.Users else IconName.User }
                                span {
                                    className = cx("$P-access-name", "truncate")
                                    +display
                                }
                                span {
                                    className = cx("$P-hint", "truncate")
                                    +(
                                        if (pr.type ==
                                            "group"
                                        ) {
                                            t("$P.access.group", "Group")
                                        } else {
                                            person?.email ?: t("$P.access.person", "Person")
                                        }
                                    )
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = t("$P.access.remove", "Remove {name}", "name" to display)
                                    size = ButtonSize.Sm
                                    onClick = { props.onPrincipals(props.principals - pr) }
                                }
                            }
                        }
                    }
                }
                TextField {
                    label = t("$P.access.add", "Add groups or people")
                    type = "search"
                    value = query
                    inputId = "$P-access-search"
                    autoComplete = "off"
                    placeholder = t("$P.access.add-placeholder", "Search by name or email…")
                    onChange = { setQuery(it) }
                }
                if (q.isNotEmpty()) {
                    if (candidates.isEmpty()) {
                        p {
                            className = cx("$P-hint")
                            +t("$P.access.no-match", "No group or person matches “{q}”.", "q" to q)
                        }
                    } else {
                        ul {
                            className = cx("$P-access-results")
                            asDynamic()["data-testid"] = "$P-access-results"
                            for ((pr, who, sub) in candidates) {
                                li {
                                    key = react.Key("${pr.type}:${pr.id}")
                                    className = cx("$P-access-row")
                                    Icon { name = if (pr.type == "group") IconName.Users else IconName.User }
                                    span {
                                        className = cx("$P-access-name", "truncate")
                                        +who
                                    }
                                    sub?.let {
                                        span {
                                            className = cx("$P-hint", "truncate")
                                            +it
                                        }
                                    }
                                    Button {
                                        variant = ButtonVariant.Secondary
                                        size = ButtonSize.Sm
                                        icon = IconName.Plus
                                        ariaLabel = t("$P.access.add-one", "Add {name}", "name" to who)
                                        testId = "$P-access-add"
                                        onClick = {
                                            props.onPrincipals(props.principals + pr)
                                            setQuery("")
                                        }
                                        +t("$P.add", "Add")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

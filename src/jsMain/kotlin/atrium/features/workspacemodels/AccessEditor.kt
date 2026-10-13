package atrium.features.workspacemodels

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useEffectOnce
import react.useState

external interface AccessEditorProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var perms: ModelPerms
    var disabled: Boolean
}

/** One thing that can be added to the access list (a search result). */
private data class Candidate(
    val type: String,
    val id: String,
    val name: String,
    val sub: String?,
)

/** "Who can use it": everyone or only the listed people and groups, each able to use or also to edit. */
val AccessEditor =
    FC<AccessEditorProps>("WorkspaceModelsAccess") { props ->
        val me = useStore(Session).user
        val draft = props.draft
        val perms = props.perms
        val (groups, setGroups) = useState<List<GroupItem>>(emptyList())
        val (people, setPeople) = useState<Map<String, UserHit>>(emptyMap())
        val (search, setSearch) = useState("")
        val (userHits, setUserHits) = useState<List<UserHit>>(emptyList())
        val canAdd = !props.disabled && (perms.shareUsers || perms.shareGroups)

        useEffectOnce {
            if (perms.shareGroups || draft.principals.any { it.type == "group" }) {
                try {
                    setGroups(WorkspaceModelsApi.groups())
                } catch (_: ApiError) {
                    setGroups(emptyList())
                }
            }
        }
        // Names of the people already on the list.
        val unknownUsers = draft.principals.filter { it.type == "user" && it.id !in people }.map { it.id }
        useEffect(unknownUsers.joinToString(",")) {
            for (id in unknownUsers) {
                val hit = runCatching { WorkspaceModelsApi.userInfo(id) }.getOrNull() ?: UserHit(id, "Unknown person")
                setPeople { it + (id to hit) }
            }
        }
        useEffect(search) {
            if (!perms.shareUsers || props.disabled || search.isBlank()) {
                setUserHits(emptyList())
                return@useEffect
            }
            delay(250)
            try {
                val found = WorkspaceModelsApi.searchUsers(search).users
                setUserHits(found)
                setPeople { known -> known + found.associateBy { it.id } }
            } catch (_: ApiError) {
                setUserHits(emptyList())
            }
        }

        val listed = draft.principals.map { it.type to it.id }.toSet()
        val q = search.trim()
        val candidates =
            if (q.isEmpty()) {
                emptyList()
            } else {
                val g =
                    if (perms.shareGroups) {
                        groups
                            .filter { it.name.contains(q, ignoreCase = true) }
                            .map { Candidate("group", it.id, it.name, plural(it.memberCount, "member", "members")) }
                    } else {
                        emptyList()
                    }
                val u =
                    userHits
                        .filter { it.id != me?.id }
                        .map { Candidate("user", it.id, it.name, it.email) }
                (g + u).filter { (it.type to it.id) !in listed }.take(8)
            }

        div {
            className = cx("workspace-models-access")
            SelectField {
                label = t("workspace-models.access-who", "Who can use it")
                value = if (draft.isPublic) "public" else "private"
                options =
                    listOf(
                        SelectOption("private", t("workspace-models.access-private", "Only me and the people below")),
                        SelectOption("public", t("workspace-models.access-public", "Everyone signed in")),
                    )
                disabled = props.disabled || (!perms.sharePublic && !draft.isPublic)
                hint =
                    if (!perms.sharePublic && !props.disabled) {
                        t("workspace-models.access-public-off", "Sharing with everyone is turned off for your account.")
                    } else {
                        t("workspace-models.access-admins", "Admins can always see and edit every model.")
                    }
                onChange = { v -> props.onChange { it.copy(isPublic = v == "public") } }
            }
            div {
                className = cx("ui-field-label", "workspace-models-access-label")
                +t("workspace-models.access-people", "People and groups")
            }
            if (draft.principals.isEmpty()) {
                p {
                    className = cx("workspace-models-muted")
                    +t("workspace-models.access-nobody", "Nobody else has been added.")
                }
            } else {
                ul {
                    className = cx("workspace-models-access-list")
                    asDynamic()["data-testid"] = "workspace-models-access-list"
                    for (p in draft.principals) {
                        val group = if (p.type == "group") groups.firstOrNull { it.id == p.id } else null
                        val person = if (p.type == "user") people[p.id] else null
                        val display = group?.name ?: person?.name ?: p.id
                        li {
                            key = react.Key("${p.type}:${p.id}")
                            className = cx("workspace-models-access-row")
                            asDynamic()["data-testid"] = "workspace-models-access-row"
                            Icon { name = if (p.type == "group") IconName.Users else IconName.User }
                            div {
                                className = cx("workspace-models-access-who")
                                span {
                                    className = cx("truncate")
                                    +display
                                }
                                span {
                                    className = cx("workspace-models-access-sub", "truncate")
                                    +(
                                        if (p.type == "group") {
                                            group?.memberCount?.let { plural(it, "member", "members") }
                                                ?: t("workspace-models.group", "Group")
                                        } else {
                                            person?.email ?: t("workspace-models.person", "Person")
                                        }
                                    )
                                }
                            }
                            SelectField {
                                label = t("workspace-models.access-level", "Access for {name}", "name" to display)
                                hideLabel = true
                                value = if (p.canEdit) "write" else "read"
                                disabled = props.disabled
                                options =
                                    listOf(
                                        SelectOption("read", t("workspace-models.can-use", "Can use")),
                                        SelectOption("write", t("workspace-models.can-edit", "Can edit")),
                                    )
                                onChange = { v -> props.onChange { it.withPrincipal(p.copy(canEdit = v == "write")) } }
                            }
                            if (!props.disabled) {
                                IconButton {
                                    icon = IconName.Close
                                    label = t("workspace-models.access-remove", "Remove {name}", "name" to display)
                                    size = ButtonSize.Sm
                                    onClick = { props.onChange { it.withoutPrincipal(p.type, p.id) } }
                                }
                            }
                        }
                    }
                }
            }
            if (canAdd) {
                div {
                    className = cx("workspace-models-access-add")
                    TextField {
                        label =
                            when {
                                perms.shareUsers && perms.shareGroups -> t("workspace-models.access-add", "Add people or groups")
                                perms.shareUsers -> t("workspace-models.access-add-people", "Add people")
                                else -> t("workspace-models.access-add-groups", "Add groups")
                            }
                        type = "search"
                        value = search
                        placeholder = t("workspace-models.access-add-placeholder", "Search by name or email…")
                        autoComplete = "off"
                        inputId = "workspace-models-access-search"
                        onChange = { setSearch(it) }
                    }
                    if (q.isNotEmpty()) {
                        if (candidates.isEmpty()) {
                            p {
                                className = cx("workspace-models-muted")
                                +t("workspace-models.access-no-match", "No one matches “{q}”.", "q" to q)
                            }
                        } else {
                            ul {
                                className = cx("workspace-models-access-results")
                                asDynamic()["data-testid"] = "workspace-models-access-results"
                                for (c in candidates) {
                                    li {
                                        key = react.Key("${c.type}:${c.id}")
                                        className = cx("workspace-models-access-row")
                                        Icon { name = if (c.type == "group") IconName.Users else IconName.User }
                                        div {
                                            className = cx("workspace-models-access-who")
                                            span {
                                                className = cx("truncate")
                                                +c.name
                                            }
                                            c.sub?.let {
                                                span {
                                                    className = cx("workspace-models-access-sub", "truncate")
                                                    +it
                                                }
                                            }
                                        }
                                        Button {
                                            variant = ButtonVariant.Secondary
                                            size = ButtonSize.Sm
                                            icon = IconName.Plus
                                            ariaLabel = t("workspace-models.access-add-one", "Add {name}", "name" to c.name)
                                            testId = "workspace-models-access-add"
                                            onClick = {
                                                if (c.type == "user") setPeople { it + (c.id to UserHit(c.id, c.name, c.sub.orEmpty())) }
                                                props.onChange { it.withPrincipal(Principal(c.type, c.id)) }
                                                setSearch("")
                                            }
                                            +t("workspace-models.add", "Add")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (!props.disabled) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("workspace-models.access-sharing-off", "Sharing with specific people and groups is turned off for your account.")
                }
            }
        }
    }

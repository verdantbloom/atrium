package atrium.features.workspacemodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.session.Auth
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
import react.useState

external interface AccessEditorProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var perms: ModelPerms

    /** Only the owner (or an admin) changes access; others see it. */
    var disabled: Boolean
    var error: String?
}

/**
 * "Who can use it" (permissions.md §4): everyone (use, or use and edit) or only the listed people and groups, each
 * able to use or also to edit. Sharing beyond the owner needs the `sharing.models*` keys.
 */
val AccessEditor =
    FC<AccessEditorProps>("WorkspaceModelsAccess") { props ->
        val me = useStore(Auth).me
        val draft = props.draft
        val perms = props.perms
        val (search, setSearch) = useState("")
        val (hits, setHits) = useState<List<DirectoryEntry>>(emptyList())
        val (searchError, setSearchError) = useState<String?>(null)
        val canAdd = !props.disabled && (perms.shareUsers || perms.shareGroups)
        val q = search.trim()

        useEffect(q) {
            if (!canAdd || q.length < 2) {
                setHits(emptyList())
                return@useEffect
            }
            delay(250)
            try {
                val users = if (perms.shareUsers) WorkspaceModelsApi.directory("user", q) else emptyList()
                val groups = if (perms.shareGroups) WorkspaceModelsApi.directory("group", q) else emptyList()
                setHits(groups + users.filter { it.id != me?.id })
                setSearchError(null)
            } catch (e: ApiProblem) {
                setHits(emptyList())
                setSearchError(problemText(e))
            }
        }

        val listed = draft.grants.map { it.type to it.id }.toSet()
        val candidates = hits.filter { (it.kind to it.id) !in listed }.take(8)
        val publicAllowed = perms.sharePublic

        div {
            className = cx("workspace-models-access")
            asDynamic()["data-testid"] = "workspace-models-access"
            SelectField {
                label = t("workspace-models.access-who", "Who can use it")
                inputId = "workspace-models-access-everyone"
                value = draft.everyone
                options =
                    listOfNotNull(
                        SelectOption("none", t("workspace-models.access-private", "Only me and the people below")),
                        SelectOption("read", t("workspace-models.access-public", "Everyone signed in can use it"))
                            .takeIf { publicAllowed || draft.everyone == "read" },
                        SelectOption("write", t("workspace-models.access-public-write", "Everyone signed in can use and edit it"))
                            .takeIf { publicAllowed || draft.everyone == "write" },
                    )
                disabled = props.disabled
                error = props.error
                hint =
                    when {
                        props.disabled -> t("workspace-models.access-owner-only", "Only the owner can change who has access.")
                        !publicAllowed -> t("workspace-models.access-public-off", "Sharing with everyone is turned off for your account.")
                        else -> t("workspace-models.access-admins", "Admins can always see and edit every model.")
                    }
                onChange = { v -> props.onChange { it.copy(everyone = v) } }
            }
            div {
                className = cx("ui-field-label", "workspace-models-access-label")
                +t("workspace-models.access-people", "People and groups")
            }
            if (draft.grants.isEmpty()) {
                p {
                    className = cx("workspace-models-muted")
                    +t("workspace-models.access-nobody", "Nobody else has been added.")
                }
            } else {
                ul {
                    className = cx("workspace-models-access-list")
                    asDynamic()["data-testid"] = "workspace-models-access-list"
                    for (g in draft.grants) {
                        val display =
                            g.name
                                ?: if (g.type == "group") t("workspace-models.group", "Group") else t("workspace-models.person", "Person")
                        li {
                            key = react.Key("${g.type}:${g.id}")
                            className = cx("workspace-models-access-row")
                            asDynamic()["data-testid"] = "workspace-models-access-row"
                            Icon { name = if (g.type == "group") IconName.Users else IconName.User }
                            div {
                                className = cx("workspace-models-access-who")
                                span {
                                    className = cx("truncate")
                                    +display
                                }
                                span {
                                    className = cx("workspace-models-access-sub", "truncate")
                                    +(
                                        g.sub
                                            ?: if (g.type ==
                                                "group"
                                            ) {
                                                t("workspace-models.group", "Group")
                                            } else {
                                                t("workspace-models.person", "Person")
                                            }
                                    )
                                }
                            }
                            SelectField {
                                label = t("workspace-models.access-level", "Access for {name}", "name" to display)
                                hideLabel = true
                                value = g.level
                                disabled = props.disabled
                                options =
                                    listOf(
                                        SelectOption("read", t("workspace-models.can-use", "Can use")),
                                        SelectOption("write", t("workspace-models.can-edit", "Can edit")),
                                    )
                                onChange = { v -> props.onChange { it.withGrant(g.copy(level = v)) } }
                            }
                            if (!props.disabled) {
                                IconButton {
                                    icon = IconName.Close
                                    label = t("workspace-models.access-remove", "Remove {name}", "name" to display)
                                    size = ButtonSize.Sm
                                    onClick = { props.onChange { it.withoutGrant(g.type, g.id) } }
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
                        error = searchError
                        onChange = { setSearch(it) }
                    }
                    if (q.length >= 2) {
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
                                        key = react.Key("${c.kind}:${c.id}")
                                        className = cx("workspace-models-access-row")
                                        Icon { name = if (c.kind == "group") IconName.Users else IconName.User }
                                        val sub =
                                            if (c.kind ==
                                                "group"
                                            ) {
                                                c.memberCount?.let { if (it == 1) "1 member" else "$it members" }
                                            } else {
                                                c.email
                                            }
                                        div {
                                            className = cx("workspace-models-access-who")
                                            span {
                                                className = cx("truncate")
                                                +c.name
                                            }
                                            sub?.let {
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
                                                props.onChange { it.withGrant(GrantDraft(c.kind, c.id, "read", c.name, sub)) }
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

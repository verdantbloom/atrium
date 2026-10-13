package atrium.features.adminusersgroups

import atrium.core.api.ApiError
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

private enum class GroupPanel(
    val id: String,
    val label: String,
) {
    Details("details", "Details"),
    Permissions("permissions", "Permissions"),
    Members("members", "Members"),
}

external interface GroupDetailProps : Props {
    var groupId: String
}

/** One group: details, permissions and members, as tabs (`&tab=` in the URL). */
val GroupDetail =
    FC<GroupDetailProps>("AdminGroupDetail") { props ->
        val location = useStore(Nav)
        val panel = GroupPanel.entries.firstOrNull { it.id == location.query("tab") } ?: GroupPanel.Details
        val (group, setGroup) = useState<Group?>(null)
        val (defaults, setDefaults) = useState<JsonObject?>(null)
        val (error, setError) = useState<String?>(null)

        useEffect(props.groupId) {
            try {
                // The admin list carries everything (one group by id answers 401 when it's gone).
                val found = AdminApi.groups().firstOrNull { it.id == props.groupId }
                if (found == null) {
                    setError("")
                } else {
                    setGroup(found)
                    setDefaults(AdminApi.defaultPermissions())
                }
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun select(p: GroupPanel) = Nav.go(groupsPath(props.groupId) + "&tab=" + p.id, replace = true)

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-group"
            BackToGroups { label = t("admin-users-groups.all-groups", "All groups") }
            when {
                error == "" -> {
                    EmptyState {
                        icon = IconName.Users
                        title = t("admin-users-groups.group-gone", "This group doesn't exist")
                        body = t("admin-users-groups.group-gone-body", "It may have been deleted. Pick another one from the list.")
                    }
                }

                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("admin-users-groups.group-failed", "Couldn't load the group: {error}", "error" to error)
                    }
                }

                group == null || defaults == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    div {
                        className = cx("ui-page-head")
                        div {
                            className = cx("admin-users-groups-head-text")
                            h1 {
                                className = cx("ui-page-title")
                                asDynamic()["data-testid"] = "aug-group-title"
                                +group.name
                            }
                            if (group.description.isNotBlank()) {
                                p {
                                    className = cx("ui-page-sub")
                                    +group.description
                                }
                            }
                        }
                        span { className = cx("spacer") }
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Users
                            +plural(group.memberCount, "member", "members")
                        }
                    }
                    Tabs {
                        items = GroupPanel.entries.map { TabItem(it.id, it.label) }
                        selected = panel.id
                        onSelect = { id -> GroupPanel.entries.firstOrNull { it.id == id }?.let { select(it) } }
                        ariaLabel = t("admin-users-groups.group-sections", "Group sections")
                        idPrefix = "aug-group"
                        extraClass = "admin-users-groups-tabs"
                    }
                    div {
                        id = id("aug-group-panel-${panel.id}")
                        role = role("tabpanel")
                        asDynamic()["aria-labelledby"] = "aug-group-tab-${panel.id}"
                        className = cx("admin-users-groups-panel")
                        when (panel) {
                            GroupPanel.Details -> {
                                GroupDetailsPanel {
                                    this.group = group
                                    onSaved = { setGroup(it) }
                                }
                            }

                            GroupPanel.Permissions -> {
                                GroupPermissionsPanel {
                                    this.group = group
                                    this.defaults = defaults
                                    onSaved = { setGroup(it) }
                                }
                            }

                            GroupPanel.Members -> {
                                GroupMembersPanel {
                                    this.group = group
                                    onChanged = { setGroup(it) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface GroupPanelProps : Props {
    var group: Group
    var defaults: JsonObject
    var onSaved: (Group) -> Unit
    var onChanged: (Group) -> Unit
}

private val GroupDetailsPanel =
    FC<GroupPanelProps>("AdminGroupDetailsPanel") { props ->
        val g = props.group
        val (name, setName) = useState(g.name)
        val (description, setDescription) = useState(g.description)
        val (nameError, setNameError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val dirty = name.trim() != g.name || description.trim() != g.description

        fun save() {
            if (name.isBlank()) {
                setNameError(t("admin-users-groups.group-name-needed", "Give the group a name."))
                return
            }
            setNameError(null)
            setSaving(true)
            AppScope.launch {
                try {
                    val saved = AdminApi.updateGroup(g.id, name.trim(), description.trim(), null)
                    setName(saved.name)
                    setDescription(saved.description)
                    props.onSaved(saved)
                    toast(t("admin-users-groups.group-saved", "Group saved"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setSaving(false)
            }
        }

        form {
            className = cx("admin-users-groups-form", "ui-card")
            noValidate = true
            onSubmit = { e ->
                e.preventDefault()
                if (dirty) save()
            }
            TextField {
                label = t("admin-users-groups.group-name", "Name")
                value = name
                onChange = { setName(it) }
                error = nameError
                autoComplete = "off"
                inputId = "aug-edit-group-name"
            }
            TextArea {
                label = t("admin-users-groups.group-description", "Description")
                value = description
                onChange = { setDescription(it) }
                rows = 3
                inputId = "aug-edit-group-description"
            }
            div {
                className = cx("admin-users-groups-form-actions")
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    disabled = !dirty || saving
                    onClick = {
                        setName(g.name)
                        setDescription(g.description)
                        setNameError(null)
                    }
                    +t("admin-users-groups.discard", "Discard")
                }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    submit = true
                    disabled = !dirty
                    loading = saving
                    testId = "aug-group-save"
                    +t("admin-users-groups.save", "Save")
                }
            }
        }
        div {
            className = cx("admin-users-groups-danger", "ui-card")
            div {
                className = cx("admin-users-groups-who")
                span {
                    className = cx("admin-users-groups-name")
                    +t("admin-users-groups.delete-group", "Delete group")
                }
                span {
                    className = cx("admin-users-groups-email")
                    +t(
                        "admin-users-groups.delete-group-sub",
                        "Members lose what the group gave them. Their accounts and content stay.",
                    )
                }
            }
            Button {
                variant = ButtonVariant.Danger
                size = ButtonSize.Sm
                icon = IconName.Trash
                testId = "aug-group-delete"
                onClick = { setDeleting(true) }
                +t("admin-users-groups.delete", "Delete")
            }
        }
        ConfirmDialog {
            open = deleting
            title = t("admin-users-groups.delete-group-title", "Delete {name}?", "name" to g.name)
            message =
                t(
                    "admin-users-groups.delete-group-body",
                    "Its {n} lose the permissions it gives, and anything shared with the group is no longer shared with them.",
                    "n" to plural(g.memberCount, "member", "members"),
                )
            confirmLabel = t("admin-users-groups.delete", "Delete")
            danger = true
            busy = deleteBusy
            onCancel = { setDeleting(false) }
            onConfirm = {
                setDeleteBusy(true)
                AppScope.launch {
                    try {
                        AdminApi.deleteGroup(g.id)
                        toast(t("admin-users-groups.group-deleted", "Deleted {name}", "name" to g.name), ToastKind.Ok)
                        setDeleting(false)
                        Nav.go(groupsPath())
                    } catch (e: ApiError) {
                        toast(e.detail, ToastKind.Error)
                    }
                    setDeleteBusy(false)
                }
            }
        }
    }

private val GroupPermissionsPanel =
    FC<GroupPanelProps>("AdminGroupPermissionsPanel") { props ->
        val g = props.group
        val saved = PermissionTree.completeForGroup(g.permissions, props.defaults)
        val (draft, setDraft) = useState(saved)
        val (saving, setSaving) = useState(false)

        fun save() {
            setSaving(true)
            AppScope.launch {
                try {
                    val updated = AdminApi.updateGroup(g.id, g.name, g.description, draft)
                    props.onSaved(updated)
                    setDraft(PermissionTree.completeForGroup(updated.permissions, props.defaults))
                    toast(t("admin-users-groups.perms-saved", "Permissions saved"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setSaving(false)
            }
        }

        Notice {
            kind = NoticeKind.Info
            +t(
                "admin-users-groups.perms-add",
                "Members get everything switched on here on top of the default permissions. Switching something off here doesn't take it away if everyone has it.",
            )
        }
        PermissionsEditor {
            value = draft
            template = props.defaults
            everyone = props.defaults
            onChange = { setDraft(it) }
            testId = "aug-group-perms"
        }
        SaveBar {
            dirty = !PermissionTree.sameSwitches(draft, saved, props.defaults)
            this.saving = saving
            onSave = { save() }
            onDiscard = { setDraft(saved) }
            extra = null
        }
    }

/** Members first, then everyone else; a switch per person adds or removes them. */
private val GroupMembersPanel =
    FC<GroupPanelProps>("AdminGroupMembersPanel") { props ->
        val g = props.group
        val (query, setQuery) = useState("")
        val (rows, setRows) = useState<List<AdminUser>?>(null)
        val (total, setTotal) = useState(0)
        val (page, setPage) = useState(1)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (busyIds, setBusyIds) = useState<Set<String>>(emptySet())
        val order = "group_id:${g.id}"

        useEffect(query) {
            if (query.isNotBlank()) delay(250)
            try {
                val first = AdminApi.users(query, order, "desc", 1)
                setRows(first.users)
                setTotal(first.total)
                setPage(1)
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
                setRows(emptyList())
            }
        }

        fun more() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = AdminApi.users(query, order, "desc", page + 1)
                    setRows { prev -> (prev.orEmpty() + next.users).distinctBy { it.id } }
                    setTotal(next.total)
                    setPage(page + 1)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        fun toggle(
            u: AdminUser,
            member: Boolean,
        ) {
            setBusyIds { it + u.id }
            AppScope.launch {
                try {
                    val updated = if (member) AdminApi.addMembers(g.id, listOf(u.id)) else AdminApi.removeMembers(g.id, listOf(u.id))
                    setRows { list ->
                        list?.map {
                            if (it.id != u.id) {
                                it
                            } else {
                                it.copy(groupIds = if (member) it.groupIds + g.id else it.groupIds - g.id)
                            }
                        }
                    }
                    props.onChanged(updated)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setBusyIds { it - u.id }
            }
        }

        p {
            className = cx("admin-users-groups-panel-sub")
            asDynamic()["data-testid"] = "aug-member-count"
            +t(
                "admin-users-groups.members-sub",
                "{n} in this group. Switch someone on to add them.",
                "n" to plural(g.memberCount, "person", "people"),
            )
        }
        div {
            className = cx("admin-users-groups-search")
            TextField {
                label = t("admin-users-groups.members-search", "Search people")
                hideLabel = true
                type = "search"
                placeholder = t("admin-users-groups.search-placeholder", "Search by name or email…")
                value = query
                onChange = { setQuery(it) }
                autoComplete = "off"
                inputId = "aug-members-search"
            }
        }
        when {
            error != null -> {
                Notice {
                    kind = NoticeKind.Error
                    +t("admin-users-groups.users-failed", "Couldn't load users: {error}", "error" to error)
                }
            }

            rows == null -> {
                Skeleton { lines = 5 }
            }

            rows.isEmpty() -> {
                EmptyState {
                    icon = IconName.Users
                    title = t("admin-users-groups.no-users-match", "No users match")
                }
            }

            else -> {
                ul {
                    className = cx("admin-users-groups-member-list")
                    asDynamic()["data-testid"] = "aug-member-list"
                    for (u in rows) {
                        val member = g.id in u.groupIds
                        li {
                            key = react.Key(u.id)
                            className = cx("admin-users-groups-member-row", "admin-users-groups-member-row--in".takeIf { member })
                            asDynamic()["data-testid"] = "aug-member-row"
                            asDynamic()["data-email"] = u.email
                            Avatar {
                                name = u.name
                                imageUrl = avatarImage(u.profileImageUrl)
                            }
                            span {
                                className = cx("admin-users-groups-who")
                                span {
                                    className = cx("admin-users-groups-name")
                                    +u.name
                                }
                                span {
                                    className = cx("admin-users-groups-email")
                                    +u.email
                                }
                            }
                            if (u.role != Roles.USER) {
                                Tag {
                                    tone = if (u.role == Roles.PENDING) TagTone.Warn else TagTone.Accent
                                    +Roles.label(u.role)
                                }
                            }
                            Toggle {
                                label = t("admin-users-groups.member-of", "{name} is a member", "name" to u.name)
                                hideLabel = true
                                checked = member
                                disabled = u.id in busyIds
                                onChange = { toggle(u, it) }
                            }
                        }
                    }
                }
                if (rows.size < total) {
                    div {
                        className = cx("admin-users-groups-more-row")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = loadingMore
                            onClick = { more() }
                            +t("admin-users-groups.more", "Show more")
                        }
                    }
                }
            }
        }
    }

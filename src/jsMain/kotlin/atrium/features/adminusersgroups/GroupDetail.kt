package atrium.features.adminusersgroups

import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.server.ApiProblem
import atrium.core.server.Group
import atrium.core.server.GroupMember
import atrium.core.server.GroupMembersChange
import atrium.core.server.GroupUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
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
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useEffectOnce
import react.useState
import web.html.InputType
import web.html.checkbox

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

/** What a failed group change says (`ApiProblem.code`). */
fun groupProblemText(e: ApiProblem): String =
    when (e.code) {
        GroupProblems.NAME_TAKEN -> {
            t("admin-users-groups.name-taken", "Another group already has this name.")
        }

        GroupProblems.MANAGED_EXTERNALLY -> {
            t(
                "admin-users-groups.group-managed",
                "This group's name and members come from its source; change them there.",
            )
        }

        ApiProblem.VERSION_MISMATCH -> {
            t(
                "admin-users-groups.group-conflict",
                "Someone else changed this group. The latest version is shown now.",
            )
        }

        else -> {
            e.text
        }
    }

/** One group: details, permissions and members, as tabs (`&tab=` in the URL). */
val GroupDetail =
    FC<GroupDetailProps>("AdminGroupDetail") { props ->
        val location = useStore(Nav)
        val panel = GroupPanel.entries.firstOrNull { it.id == location.query("tab") } ?: GroupPanel.Details
        val (group, setGroup) = useState<Group?>(null)
        val (ctx, setCtx) = useState<PermissionContext?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (version, setVersion) = useState(0)
        val (deleted, setDeleted) = useState(false)
        // While a panel has unsaved edits it keeps the version they were made on: a change made elsewhere doesn't
        // wipe them, and saving them is refused (412) and then shows the latest.
        val (held, setHeld) = useState<Group?>(null)
        val tick =
            useLiveTick(listOf(AdminEvents.GROUP_CHANGED)) { e ->
                (e.data["groupId"] as? JsonPrimitive)?.contentOrNull == props.groupId
            }
        // Deleted (here or elsewhere): there is nothing to load any more.
        useEffect(props.groupId) {
            val off =
                Realtime.on(AdminEvents.GROUP_DELETED) { e ->
                    if ((e.data["groupId"] as? JsonPrimitive)?.contentOrNull == props.groupId) setDeleted(true)
                }
            try {
                awaitCancellation()
            } finally {
                off()
            }
        }

        useEffect(props.groupId, version, tick) {
            if (deleted) return@useEffect
            try {
                setGroup(Server.usersGroups.getGroup(props.groupId))
                setCtx(loadPermissionContext())
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }

        fun select(p: GroupPanel) = Nav.go(groupsPath(props.groupId) + "&tab=" + p.id, replace = true)

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-group"
            BackToGroups { label = t("admin-users-groups.all-groups", "All groups") }
            when {
                deleted || error?.isNotFound == true -> {
                    EmptyState {
                        icon = IconName.Users
                        heading = 1
                        title = t("admin-users-groups.group-gone", "This group doesn't exist")
                        body = t("admin-users-groups.group-gone-body", "It may have been deleted. Pick another one from the list.")
                    }
                }

                error != null && group == null -> {
                    LoadFailed {
                        message = t("admin-users-groups.group-failed", "Couldn't load the group: {error}", "error" to error.text)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                group == null || ctx == null -> {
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
                        if (managedExternally(group.source)) {
                            Tag {
                                tone = TagTone.Warn
                                +groupSourceLabel(group.source)
                            }
                        }
                        Tag {
                            tone = TagTone.Muted
                            icon = IconName.Users
                            asDynamic()["data-testid"] = "aug-group-count"
                            +plural(group.memberCount, "member", "members")
                        }
                    }
                    if (managedExternally(group.source)) {
                        Notice {
                            kind = NoticeKind.Info
                            +t(
                                "admin-users-groups.group-synced",
                                "This group is kept in step by {source}: its name and members are managed there. You can still change its description and permissions.",
                                "source" to groupSourceLabel(group.source),
                            )
                        }
                    }
                    val shown = held ?: group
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
                                    key = react.Key("d-${shown.version}")
                                    this.group = shown
                                    this.ctx = ctx
                                    onSaved = {
                                        setHeld(null)
                                        setGroup(it)
                                    }
                                    onStale = {
                                        setHeld(null)
                                        setVersion { it + 1 }
                                    }
                                    onDirty = { d -> setHeld { cur -> if (d) cur ?: group else null } }
                                }
                            }

                            GroupPanel.Permissions -> {
                                GroupPermissionsPanel {
                                    key = react.Key("p-${shown.version}")
                                    this.group = shown
                                    this.ctx = ctx
                                    onSaved = {
                                        setHeld(null)
                                        setGroup(it)
                                    }
                                    onStale = {
                                        setHeld(null)
                                        setVersion { it + 1 }
                                    }
                                    onDirty = { d -> setHeld { cur -> if (d) cur ?: group else null } }
                                }
                            }

                            GroupPanel.Members -> {
                                GroupMembersPanel {
                                    this.group = group
                                    this.ctx = ctx
                                    onSaved = { setGroup(it) }
                                    onStale = { setVersion { it + 1 } }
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
    var ctx: PermissionContext
    var onSaved: (Group) -> Unit

    /** The group changed elsewhere (`412`): load it again. */
    var onStale: () -> Unit

    /** The panel has unsaved edits (true) or not any more (false). */
    var onDirty: ((Boolean) -> Unit)?
}

/** Tells the page whether the panel has unsaved edits, and that it has none once it is gone. */
private fun reportDirty(
    props: GroupPanelProps,
    dirty: Boolean,
) {
    useEffect(dirty) { props.onDirty?.invoke(dirty) }
    useEffectOnce {
        try {
            awaitCancellation()
        } finally {
            props.onDirty?.invoke(false)
        }
    }
}

private val GroupDetailsPanel =
    FC<GroupPanelProps>("AdminGroupDetailsPanel") { props ->
        val g = props.group
        val managed = managedExternally(g.source)
        val (name, setName) = useState(g.name)
        val (description, setDescription) = useState(g.description)
        val (nameError, setNameError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val dirty = name.trim() != g.name || description.trim() != g.description
        reportDirty(props, dirty)

        fun save() {
            if (name.isBlank()) {
                setNameError(t("admin-users-groups.group-name-needed", "Give the group a name."))
                return
            }
            setNameError(null)
            setSaving(true)
            AppScope.launch {
                try {
                    val body =
                        GroupUpdate(
                            name = name.trim().takeIf { it != g.name },
                            description = description.trim().takeIf { it != g.description },
                        )
                    props.onSaved(Server.usersGroups.updateGroup(g.id, body, ifMatch = g.version))
                    toast(t("admin-users-groups.group-saved", "Group saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.code == GroupProblems.NAME_TAKEN || e.fieldError("name") != null) {
                        setNameError(e.fieldError("name")?.message ?: groupProblemText(e))
                    } else {
                        toast(groupProblemText(e), ToastKind.Error)
                    }
                    if (e.code == ApiProblem.VERSION_MISMATCH) props.onStale()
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
                disabled = managed
                hint =
                    if (managed) t("admin-users-groups.name-managed", "Set by {source}.", "source" to groupSourceLabel(g.source)) else null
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
                        Server.usersGroups.deleteGroup(g.id)
                        toast(t("admin-users-groups.group-deleted", "Deleted {name}", "name" to g.name), ToastKind.Ok)
                        setDeleting(false)
                        Nav.go(groupsPath())
                    } catch (e: ApiProblem) {
                        toast(groupProblemText(e), ToastKind.Error)
                    }
                    setDeleteBusy(false)
                }
            }
        }
    }

private val GroupPermissionsPanel =
    FC<GroupPanelProps>("AdminGroupPermissionsPanel") { props ->
        val g = props.group
        val keys = props.ctx.keys
        val (draft, setDraft) = useState(g.permissions)
        val (saving, setSaving) = useState(false)
        val dirty = !Perms.same(draft, g.permissions, keys)
        reportDirty(props, dirty)

        fun save() {
            setSaving(true)
            AppScope.launch {
                try {
                    val body = GroupUpdate(permissions = Perms.patch(g.permissions, draft, keys))
                    props.onSaved(Server.usersGroups.updateGroup(g.id, body, ifMatch = g.version))
                    toast(t("admin-users-groups.perms-saved", "Permissions saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(groupProblemText(e), ToastKind.Error)
                    if (e.code == ApiProblem.VERSION_MISMATCH) props.onStale()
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
        p {
            className = cx("admin-users-groups-muted")
            asDynamic()["data-testid"] = "aug-group-perms-total"
            +t("admin-users-groups.n-of-m", "{on} of {n} on", "on" to Perms.countOn(draft, keys), "n" to keys.size)
        }
        PermissionsEditor {
            value = draft
            catalog = props.ctx.catalog
            everyone = props.ctx.defaults.permissions
            disabled = saving
            onChange = { setDraft(it) }
            testId = "aug-group-perms"
        }
        SaveBar {
            this.dirty = dirty
            this.saving = saving
            onSave = { save() }
            onDiscard = { setDraft(g.permissions) }
            extra = null
        }
    }

/**
 * Everyone, members first (`GET /groups/{id}/members?scope=all`): a switch per person adds or removes them at once
 * (`PUT`/`DELETE …/members/{userId}`); ticking people and "Add"/"Remove selected" changes many in one request
 * (`PATCH …/members`). Synced groups show the list read-only.
 */
private val GroupMembersPanel =
    FC<GroupPanelProps>("AdminGroupMembersPanel") { props ->
        val g = props.group
        val managed = managedExternally(g.source)
        val (query, setQuery) = useState("")
        val (rows, setRows) = useState<List<GroupMember>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (busyIds, setBusyIds) = useState<Set<String>>(emptySet())
        val (selection, setSelection) = useState(MemberSelection())
        val (bulkBusy, setBulkBusy) = useState(false)
        val (reload, setReload) = useState(0)
        val q = UserPaging.query(query)

        useEffect(q, reload) {
            if (q != null) delay(250)
            try {
                val first = Server.usersGroups.listGroupMembers(g.id, limit = 50, q = q, scope = "all")
                setRows(first.items)
                setCursor(first.nextCursor)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
                setRows(emptyList())
            }
        }

        fun more() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = Server.usersGroups.listGroupMembers(g.id, cursor = c, limit = 50, q = q, scope = "all")
                    setRows { prev -> (prev.orEmpty() + next.items).distinctBy { it.user.id } }
                    setCursor(next.nextCursor)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        fun countChanged(n: Int) = props.onSaved(g.copy(memberCount = n))

        fun toggle(
            m: GroupMember,
            member: Boolean,
        ) {
            setBusyIds { it + m.user.id }
            AppScope.launch {
                try {
                    if (member) {
                        Server.usersGroups.addGroupMember(
                            g.id,
                            m.user.id,
                        )
                    } else {
                        Server.usersGroups.removeGroupMember(g.id, m.user.id)
                    }
                    setRows { list -> list?.map { if (it.user.id == m.user.id) it.copy(member = member) else it } }
                    countChanged(g.memberCount + if (member) 1 else -1)
                } catch (e: ApiProblem) {
                    toast(groupProblemText(e), ToastKind.Error)
                }
                setBusyIds { it - m.user.id }
            }
        }

        fun bulk(adding: Boolean) {
            val memberOf = rows.orEmpty().associate { it.user.id to it.member }
            val (add, remove) = selection.split { memberOf[it] == true }
            val change = if (adding) GroupMembersChange(add = add) else GroupMembersChange(remove = remove)
            if ((adding && add.isEmpty()) || (!adding && remove.isEmpty())) return
            setBulkBusy(true)
            AppScope.launch {
                try {
                    val result = Server.usersGroups.changeGroupMembers(g.id, change)
                    countChanged(result.memberCount)
                    setSelection(MemberSelection())
                    setReload { it + 1 }
                    toast(
                        if (adding) {
                            t("admin-users-groups.bulk-added", "Added {n}", "n" to plural(add.size, "person", "people"))
                        } else {
                            t("admin-users-groups.bulk-removed", "Removed {n}", "n" to plural(remove.size, "person", "people"))
                        },
                        ToastKind.Ok,
                    )
                } catch (e: ApiProblem) {
                    toast(groupProblemText(e), ToastKind.Error)
                }
                setBulkBusy(false)
            }
        }

        p {
            className = cx("admin-users-groups-panel-sub")
            asDynamic()["data-testid"] = "aug-member-count"
            +if (managed) {
                t("admin-users-groups.members-sub-managed", "{n} in this group.", "n" to plural(g.memberCount, "person", "people"))
            } else {
                t(
                    "admin-users-groups.members-sub",
                    "{n} in this group. Switch someone on to add them.",
                    "n" to plural(g.memberCount, "person", "people"),
                )
            }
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
        if (!managed && selection.ids.isNotEmpty()) {
            val memberOf = rows.orEmpty().associate { it.user.id to it.member }
            val (add, remove) = selection.split { memberOf[it] == true }
            div {
                className = cx("admin-users-groups-bulkbar")
                asDynamic()["data-testid"] = "aug-bulk"
                span {
                    className = cx("admin-users-groups-muted")
                    +t("admin-users-groups.selected", "{n} selected", "n" to selection.ids.size)
                }
                span { className = cx("spacer") }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    disabled = add.isEmpty()
                    loading = bulkBusy
                    testId = "aug-bulk-add"
                    onClick = { bulk(true) }
                    +t("admin-users-groups.bulk-add", "Add {n}", "n" to add.size)
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    disabled = remove.isEmpty()
                    loading = bulkBusy
                    testId = "aug-bulk-remove"
                    onClick = { bulk(false) }
                    +t("admin-users-groups.bulk-remove", "Remove {n}", "n" to remove.size)
                }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    onClick = { setSelection(MemberSelection()) }
                    +t("admin-users-groups.clear-selection", "Clear")
                }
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
                    for (m in rows) {
                        val u = m.user
                        li {
                            key = react.Key(u.id)
                            className = cx("admin-users-groups-member-row", "admin-users-groups-member-row--in".takeIf { m.member })
                            asDynamic()["data-testid"] = "aug-member-row"
                            asDynamic()["data-email"] = m.email
                            asDynamic()["data-member"] = m.member.toString()
                            if (!managed) {
                                input {
                                    type = InputType.checkbox
                                    className = cx("admin-users-groups-check")
                                    checked = u.id in selection.ids
                                    ariaLabel = t("admin-users-groups.select-person", "Select {name}", "name" to u.name)
                                    onChange = { e -> setSelection(selection.toggle(u.id, e.target.checked)) }
                                }
                            }
                            Avatar {
                                name = u.name
                                imageUrl = u.avatarUrl
                            }
                            span {
                                className = cx("admin-users-groups-who")
                                span {
                                    className = cx("admin-users-groups-name")
                                    +u.name
                                }
                                span {
                                    className = cx("admin-users-groups-email")
                                    +m.email
                                }
                            }
                            if (m.role != atrium.core.server.UserRole.User) {
                                Tag {
                                    tone = if (m.role == atrium.core.server.UserRole.Pending) TagTone.Warn else TagTone.Accent
                                    +Roles.label(m.role)
                                }
                            }
                            Toggle {
                                label = t("admin-users-groups.member-of", "{name} is a member", "name" to u.name)
                                hideLabel = true
                                checked = m.member
                                disabled = managed || u.id in busyIds
                                onChange = { toggle(m, it) }
                            }
                        }
                    }
                }
                if (cursor != null) {
                    div {
                        className = cx("admin-users-groups-more-row")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = loadingMore
                            testId = "aug-members-more"
                            onClick = { more() }
                            +t("admin-users-groups.more", "Show more")
                        }
                    }
                }
            }
        }
    }

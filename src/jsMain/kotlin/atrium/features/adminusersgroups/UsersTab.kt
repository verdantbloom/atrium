package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.User
import atrium.core.server.UserList
import atrium.core.server.UserRole
import atrium.core.server.UserRoleCounts
import atrium.core.server.UserSource
import atrium.core.server.UserUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.MenuButton
import atrium.core.ui.MenuEntry
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Placement
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useEffect
import react.useState
import web.html.ButtonType

/** Show only active or only deactivated accounts. */
private enum class StatusFilter(
    val active: Boolean?,
) {
    Any(null),
    Deactivated(false),
}

/** What a row action asks to confirm. */
private enum class Confirm { Reject, Deactivate }

/**
 * `/admin/users`: every account (`GET /users`, 30 per page with `total` and `roleCounts`), with search, role filter,
 * sorting and the row actions. Live: `user.created`, `user.changed`, `user.deleted` (and group changes, which rename
 * the group chips) refetch the page and the pending count; so does a reconnect.
 */
val UsersTab =
    FC<Props>("AdminUsersTab") {
        val auth = useStore(Auth)
        val meId = auth.me?.id
        val chatAccess = Auth.feature("admin_chat_access")
        val (text, setText) = useState("")
        val (roleFilter, setRoleFilter) = useState(Nav.value.query("role")?.let { r -> Roles.all.firstOrNull { it.value == r } })
        val (status, setStatus) = useState(StatusFilter.Any)
        val (sort, setSort) = useState(UserSort())
        val (page, setPage) = useState(1)
        val (view, setView) = useState<UserList?>(null)
        val (error, setError) = useState<String?>(null)
        val (totals, setTotals) = useState<UserRoleCounts?>(null)
        val (version, setVersion) = useState(0)
        val (adding, setAdding) = useState(false)
        val (editing, setEditing) = useState<User?>(null)
        val (deleting, setDeleting) = useState<User?>(null)
        val (confirming, setConfirming) = useState<Pair<User, Confirm>?>(null)
        val (chatsOf, setChatsOf) = useState<User?>(null)
        val (busy, setBusy) = useState(false)
        val tick = useLiveTick(AdminEvents.users + AdminEvents.groups)
        val q = UserPaging.query(text)

        fun reload() = setVersion { it + 1 }

        useEffect(q, roleFilter, status, sort, page, version, tick) {
            if (q != null) delay(250)
            try {
                val list =
                    Server.usersGroups.listUsers(
                        q = q,
                        role = roleFilter?.let { listOf(it) },
                        active = status.active,
                        sort = sort.param,
                        offset = UserPaging.offset(page),
                        limit = UserPaging.PAGE_SIZE,
                    )
                // A page past the end (rows deleted elsewhere): step back.
                if (list.items.isEmpty() && page > 1) {
                    setPage(UserPaging.pageCount(list.total))
                } else {
                    setView(list)
                    setError(null)
                }
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }
        // Everyone, unfiltered: the header count and the "N people are waiting" notice.
        useEffect(version, tick) {
            try {
                setTotals(Server.usersGroups.listUsers(limit = 1).roleCounts)
            } catch (_: ApiProblem) {
                // the table shows the error
            }
        }

        fun changeRole(r: UserRole?) {
            setRoleFilter(r)
            setPage(1)
        }

        fun patch(
            u: User,
            body: UserUpdate,
            done: String,
        ) {
            AppScope.launch {
                try {
                    Server.usersGroups.updateUser(u.id, body)
                    toast(done, ToastKind.Ok)
                    reload()
                } catch (e: ApiProblem) {
                    toast(UserProblems.text(e), ToastKind.Error)
                }
            }
        }

        val actions =
            UserActions(
                edit = { setEditing(it) },
                chats = { setChatsOf(it) },
                approve = { u ->
                    patch(u, UserUpdate(role = UserRole.User), t("admin-users-groups.approved", "{name} can sign in now", "name" to u.name))
                },
                reject = { setConfirming(it to Confirm.Reject) },
                deactivate = { setConfirming(it to Confirm.Deactivate) },
                reactivate = { u ->
                    patch(u, UserUpdate(active = true), t("admin-users-groups.reactivated", "{name} can sign in again", "name" to u.name))
                },
                delete = { setDeleting(it) },
            )
        val all = totals?.all ?: 0
        val pending = totals?.pending ?: 0
        val counts = view?.roleCounts

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-users"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("admin-users-groups-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("admin-users-groups.users-title", "Users")
                    }
                    p {
                        className = cx("ui-page-sub")
                        asDynamic()["data-testid"] = "aug-users-sub"
                        +if (all > 0) {
                            t("admin-users-groups.users-sub-n", "{n} on this server.", "n" to plural(all, "account", "accounts"))
                        } else {
                            t("admin-users-groups.users-sub", "Everyone who can sign in to this server.")
                        }
                    }
                }
                span { className = cx("spacer") }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "aug-add-user"
                    onClick = { setAdding(true) }
                    +t("admin-users-groups.add-user", "Add user")
                }
            }
            if (pending > 0 && roleFilter != UserRole.Pending) {
                div {
                    className = cx("admin-users-groups-pending")
                    asDynamic()["data-testid"] = "aug-pending-notice"
                    Notice {
                        kind = NoticeKind.Warn
                        span {
                            +if (pending == 1) {
                                t("admin-users-groups.pending-one", "1 person is waiting for approval.")
                            } else {
                                t("admin-users-groups.pending-n", "{n} people are waiting for approval.", "n" to pending)
                            }
                        }
                        +" "
                        button {
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("admin-users-groups-linkbtn")
                            asDynamic()["data-testid"] = "aug-show-pending"
                            onClick = {
                                setText("")
                                setStatus(StatusFilter.Any)
                                changeRole(UserRole.Pending)
                            }
                            +t("admin-users-groups.show-pending", "Review them")
                        }
                    }
                }
            }
            div {
                className = cx("admin-users-groups-tools")
                div {
                    className = cx("admin-users-groups-search")
                    TextField {
                        label = t("admin-users-groups.search", "Search users")
                        hideLabel = true
                        type = "search"
                        placeholder = t("admin-users-groups.search-placeholder", "Search by name or email…")
                        value = text
                        onChange = {
                            setText(it)
                            setPage(1)
                        }
                        autoComplete = "off"
                        inputId = "aug-users-search"
                    }
                }
                div {
                    className = cx("admin-users-groups-sort-select")
                    SelectField {
                        label = t("admin-users-groups.sort", "Sort by")
                        hideLabel = true
                        value = sort.param
                        options = UserSort.options.map { (v, l) -> SelectOption(v, l) }
                        inputId = "aug-sort-select"
                        onChange = {
                            setSort(UserSort.parse(it))
                            setPage(1)
                        }
                    }
                }
            }
            div {
                className = cx("admin-users-groups-filters")
                role = role("group")
                ariaLabel = t("admin-users-groups.filter-role", "Filter by role")
                Chip {
                    label = counts?.let { "All ${it.all}" } ?: t("admin-users-groups.all", "All")
                    small = true
                    pressed = roleFilter == null
                    testId = "aug-filter-all"
                    onClick = { changeRole(null) }
                }
                for (r in Roles.all) {
                    Chip {
                        key = react.Key(r.value)
                        val n =
                            when (r) {
                                UserRole.Admin -> counts?.admin
                                UserRole.User -> counts?.user
                                else -> counts?.pending
                            }
                        label = if (n != null) "${Roles.plural(r)} $n" else Roles.plural(r)
                        small = true
                        pressed = roleFilter == r
                        testId = "aug-filter-${r.value}"
                        onClick = { changeRole(if (roleFilter == r) null else r) }
                    }
                }
                Chip {
                    label = t("admin-users-groups.deactivated-only", "Deactivated")
                    small = true
                    pressed = status == StatusFilter.Deactivated
                    testId = "aug-filter-deactivated"
                    onClick = {
                        setStatus(if (status == StatusFilter.Deactivated) StatusFilter.Any else StatusFilter.Deactivated)
                        setPage(1)
                    }
                }
            }
            when {
                error != null && view == null -> {
                    LoadFailed {
                        message = t("admin-users-groups.users-failed", "Couldn't load users: {error}", "error" to error)
                        onRetry = { reload() }
                    }
                }

                view == null -> {
                    Skeleton { lines = 8 }
                }

                view.items.isEmpty() -> {
                    val nobodyWaiting = roleFilter == UserRole.Pending && q == null
                    EmptyState {
                        icon = IconName.Users
                        title =
                            if (nobodyWaiting) {
                                t("admin-users-groups.no-pending", "Nobody is waiting")
                            } else {
                                t("admin-users-groups.no-users-match", "No users match")
                            }
                        body =
                            if (nobodyWaiting) {
                                t("admin-users-groups.no-pending-body", "New sign-ups that need approval show up here.")
                            } else {
                                t("admin-users-groups.no-users-match-body", "Try another name, email or role.")
                            }
                    }
                }

                else -> {
                    if (error != null) {
                        Notice {
                            kind = NoticeKind.Error
                            +t("admin-users-groups.users-failed", "Couldn't load users: {error}", "error" to error)
                        }
                    }
                    UsersTable {
                        rows = view.items
                        this.sort = sort
                        onSort = {
                            setSort(sort.toggle(it))
                            setPage(1)
                        }
                        this.meId = meId
                        this.chatAccess = chatAccess
                        this.actions = actions
                    }
                    Pager {
                        this.page = page
                        shown = view.items.size
                        total = view.total
                        onPage = { setPage(it) }
                    }
                }
            }
        }

        AddUserDialog {
            open = adding
            onClose = { setAdding(false) }
            onAdded = { u ->
                setAdding(false)
                toast(t("admin-users-groups.added", "Added {name}", "name" to u.name), ToastKind.Ok)
                reload()
            }
        }
        EditUserDialog {
            user = editing
            self = editing != null && editing.id == meId
            onClose = { setEditing(null) }
            onSaved = { u ->
                setEditing(null)
                toast(t("admin-users-groups.saved", "Saved {name}", "name" to u.name), ToastKind.Ok)
                reload()
            }
        }
        DeleteUserDialog {
            user = deleting
            onClose = { setDeleting(null) }
            onDeleted = { u ->
                setDeleting(null)
                toast(t("admin-users-groups.deleted", "Deleted {name}", "name" to u.name), ToastKind.Ok)
                reload()
            }
        }
        UserChatsDialog {
            user = chatsOf
            onClose = { setChatsOf(null) }
        }
        val target = confirming
        ConfirmDialog {
            open = target != null
            val name = target?.first?.name ?: ""
            if (target?.second == Confirm.Deactivate) {
                title = t("admin-users-groups.deactivate-title", "Deactivate {name}?", "name" to name)
                message =
                    t(
                        "admin-users-groups.deactivate-body",
                        "They are signed out everywhere at once and can't sign in until you reactivate them. Their chats and everything they made stay.",
                    )
                confirmLabel = t("admin-users-groups.deactivate", "Deactivate")
            } else {
                title = t("admin-users-groups.reject-title", "Reject {name}?", "name" to name)
                message =
                    t(
                        "admin-users-groups.reject-body",
                        "Their account request is removed. They can ask again if sign-ups are open.",
                    )
                confirmLabel = t("admin-users-groups.reject", "Reject")
            }
            danger = true
            this.busy = busy
            onCancel = { setConfirming(null) }
            onConfirm = {
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        val (u, what) = target
                        try {
                            if (what == Confirm.Deactivate) {
                                Server.usersGroups.updateUser(u.id, UserUpdate(active = false))
                                toast(t("admin-users-groups.deactivated", "Deactivated {name}", "name" to u.name), ToastKind.Ok)
                            } else {
                                Server.usersGroups.deleteUser(u.id)
                                toast(t("admin-users-groups.rejected", "Rejected {name}", "name" to u.name), ToastKind.Ok)
                            }
                            setConfirming(null)
                            reload()
                        } catch (e: ApiProblem) {
                            toast(UserProblems.text(e), ToastKind.Error)
                        }
                        setBusy(false)
                    }
                }
            }
        }
    }

class UserActions(
    val edit: (User) -> Unit,
    val chats: (User) -> Unit,
    val approve: (User) -> Unit,
    val reject: (User) -> Unit,
    val deactivate: (User) -> Unit,
    val reactivate: (User) -> Unit,
    val delete: (User) -> Unit,
)

private external interface UsersTableProps : Props {
    var rows: List<User>
    var sort: UserSort
    var onSort: (UserSortColumn) -> Unit
    var meId: String?
    var chatAccess: Boolean
    var actions: UserActions
}

private external interface SortHeaderProps : Props {
    var column: UserSortColumn
    var sort: UserSort
    var onSort: (UserSortColumn) -> Unit
}

/** A header button that sorts by its column (and shows the direction). */
private val SortButton =
    FC<SortHeaderProps>("AdminUsersSortButton") { props ->
        val active = props.sort.column == props.column
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("admin-users-groups-sort", "admin-users-groups-sort--on".takeIf { active })
            asDynamic()["data-testid"] = "aug-sort-${props.column.param}"
            onClick = { props.onSort(props.column) }
            +props.column.label
            span {
                className = cx("admin-users-groups-sort-mark")
                ariaHidden = true
                +when {
                    !active -> ""
                    props.sort.ascending -> " ↑"
                    else -> " ↓"
                }
            }
        }
    }

private val UsersTable =
    FC<UsersTableProps>("AdminUsersTable") { props ->
        val sort = props.sort
        div {
            className = cx("admin-users-groups-table-wrap")
            table {
                className = cx("admin-users-groups-table")
                asDynamic()["data-testid"] = "aug-users-table"
                caption {
                    className = cx("sr-only")
                    +t("admin-users-groups.users-caption", "Users")
                }
                thead {
                    tr {
                        th {
                            asDynamic()["scope"] = "col"
                            asDynamic()["aria-sort"] =
                                sort.ariaSort(if (sort.column == UserSortColumn.Email) UserSortColumn.Email else UserSortColumn.Name)
                            SortButton {
                                column = UserSortColumn.Name
                                this.sort = sort
                                onSort = props.onSort
                            }
                            span {
                                className = cx("admin-users-groups-sort-sep")
                                ariaHidden = true
                                +"/"
                            }
                            SortButton {
                                column = UserSortColumn.Email
                                this.sort = sort
                                onSort = props.onSort
                            }
                        }
                        th {
                            asDynamic()["scope"] = "col"
                            asDynamic()["aria-sort"] = sort.ariaSort(UserSortColumn.Role)
                            SortButton {
                                column = UserSortColumn.Role
                                this.sort = sort
                                onSort = props.onSort
                            }
                        }
                        th {
                            asDynamic()["scope"] = "col"
                            className = cx("admin-users-groups-col-groups")
                            +t("admin-users-groups.groups-col", "Groups")
                        }
                        for (c in listOf(UserSortColumn.LastActive, UserSortColumn.Created)) {
                            th {
                                key = react.Key(c.param)
                                asDynamic()["scope"] = "col"
                                asDynamic()["aria-sort"] = sort.ariaSort(c)
                                SortButton {
                                    column = c
                                    this.sort = sort
                                    onSort = props.onSort
                                }
                            }
                        }
                        th {
                            asDynamic()["scope"] = "col"
                            span {
                                className = cx("sr-only")
                                +t("admin-users-groups.actions-col", "Actions")
                            }
                        }
                    }
                }
                tbody {
                    for (u in props.rows) {
                        UserRow {
                            key = react.Key(u.id)
                            user = u
                            self = u.id == props.meId
                            chatAccess = props.chatAccess
                            actions = props.actions
                        }
                    }
                }
            }
        }
    }

private external interface UserRowProps : Props {
    var user: User
    var self: Boolean
    var chatAccess: Boolean
    var actions: UserActions
}

private val UserRow =
    FC<UserRowProps>("AdminUsersRow") { props ->
        val u = props.user
        val a = props.actions
        val pending = u.role == UserRole.Pending
        tr {
            className =
                cx(
                    "admin-users-groups-row",
                    "admin-users-groups-row--pending".takeIf { pending },
                    "admin-users-groups-row--off".takeIf { !u.active },
                )
            asDynamic()["data-testid"] = "aug-user-row"
            asDynamic()["data-email"] = u.email
            td {
                className = cx("admin-users-groups-cell-user")
                Avatar {
                    name = u.name
                    imageUrl = u.avatarUrl
                }
                div {
                    className = cx("admin-users-groups-who")
                    span {
                        className = cx("admin-users-groups-name")
                        +u.name
                        if (props.self) {
                            span {
                                className = cx("admin-users-groups-you")
                                +t("admin-users-groups.you", " (you)")
                            }
                        }
                    }
                    span {
                        className = cx("admin-users-groups-email")
                        +u.email
                    }
                }
            }
            td {
                className = cx("admin-users-groups-cell-role")
                Tag {
                    tone =
                        when (u.role) {
                            UserRole.Admin -> TagTone.Accent
                            UserRole.Pending -> TagTone.Warn
                            else -> TagTone.Muted
                        }
                    if (u.role == UserRole.Admin) icon = IconName.Shield
                    +Roles.label(u.role)
                }
                if (!u.active) {
                    Tag {
                        tone = TagTone.Danger
                        +t("admin-users-groups.deactivated-tag", "Deactivated")
                    }
                }
                if (u.source != UserSource.Local) {
                    Tag {
                        tone = TagTone.Muted
                        +sourceLabel(u.source)
                    }
                }
            }
            td {
                className = cx("admin-users-groups-cell-groups", "admin-users-groups-col-groups")
                asDynamic()["data-testid"] = "aug-user-groups"
                if (u.groupCount == 0) {
                    span {
                        className = cx("admin-users-groups-none")
                        +"—"
                        span {
                            className = cx("sr-only")
                            +t("admin-users-groups.no-groups", "No groups")
                        }
                    }
                } else {
                    for (g in u.groups.take(2)) {
                        Tag {
                            key = react.Key(g.id)
                            tone = TagTone.Muted
                            +g.name
                        }
                    }
                    if (u.groupCount > 2) {
                        span {
                            className = cx("admin-users-groups-more")
                            title = u.groups.drop(2).joinToString(", ") { it.name }
                            +"+${u.groupCount - 2}"
                        }
                    }
                }
            }
            td {
                className = cx("admin-users-groups-cell-active")
                val last = Format.epochSeconds(u.lastActiveAt)
                if (last <= 0) {
                    span {
                        className = cx("admin-users-groups-none")
                        +t("admin-users-groups.never", "Never")
                    }
                } else {
                    span {
                        title = Format.dateTime(last)
                        if (activeNow(u.lastActiveAt)) {
                            span {
                                className = cx("admin-users-groups-online")
                                ariaHidden = true
                            }
                            +t("admin-users-groups.active-now", "Active now")
                        } else {
                            span {
                                className = cx("admin-users-groups-cell-label")
                                +t("admin-users-groups.active-label", "Active ")
                            }
                            +Format.age(last)
                        }
                    }
                }
            }
            td {
                className = cx("admin-users-groups-cell-joined")
                val joined = Format.epochSeconds(u.createdAt)
                span {
                    title = Format.dateTime(joined)
                    span {
                        className = cx("admin-users-groups-cell-label")
                        +t("admin-users-groups.joined-label", "Joined ")
                    }
                    +Format.shortDate(joined)
                }
            }
            td {
                className = cx("admin-users-groups-cell-actions")
                if (pending) {
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Check
                        testId = "aug-approve"
                        ariaLabel = t("admin-users-groups.approve-name", "Approve {name}", "name" to u.name)
                        onClick = { a.approve(u) }
                        +t("admin-users-groups.approve", "Approve")
                    }
                }
                MenuButton {
                    label = t("admin-users-groups.user-actions", "Actions for {name}", "name" to u.name)
                    testId = "aug-user-menu"
                    size = ButtonSize.Sm
                    placement = Placement.BottomEnd
                    items = userMenu(u, props.self, props.chatAccess, a)
                }
            }
        }
    }

private fun userMenu(
    u: User,
    self: Boolean,
    chatAccess: Boolean,
    a: UserActions,
): List<MenuEntry> =
    buildList {
        add(MenuItem(t("admin-users-groups.edit", "Edit"), { a.edit(u) }, IconName.Pencil, testId = "aug-action-edit"))
        if (chatAccess) {
            add(MenuItem(t("admin-users-groups.view-chats", "View chats"), { a.chats(u) }, IconName.Prompt, testId = "aug-action-chats"))
        }
        add(MenuSeparator)
        if (u.role == UserRole.Pending) {
            add(MenuItem(t("admin-users-groups.approve", "Approve"), { a.approve(u) }, IconName.Check, testId = "aug-action-approve"))
            add(
                MenuItem(
                    t("admin-users-groups.reject", "Reject"),
                    { a.reject(u) },
                    IconName.Close,
                    danger = true,
                    testId = "aug-action-reject",
                ),
            )
            return@buildList
        }
        // Your own account: these can't work (`users.self_change`), so they are shown disabled.
        val selfNote = if (self) t("admin-users-groups.not-yourself", "not yourself") else null
        if (u.active) {
            add(
                MenuItem(
                    t("admin-users-groups.deactivate", "Deactivate"),
                    { a.deactivate(u) },
                    IconName.Lock,
                    meta = selfNote,
                    disabled = self,
                    testId = "aug-action-deactivate",
                ),
            )
        } else {
            add(
                MenuItem(
                    t("admin-users-groups.reactivate", "Reactivate"),
                    { a.reactivate(u) },
                    IconName.Refresh,
                    testId = "aug-action-reactivate",
                ),
            )
        }
        add(
            MenuItem(
                t("admin-users-groups.delete", "Delete"),
                { a.delete(u) },
                IconName.Trash,
                meta = selfNote,
                danger = true,
                disabled = self,
                testId = "aug-action-delete",
            ),
        )
    }

private external interface PagerProps : Props {
    var page: Int
    var shown: Int
    var total: Int
    var onPage: (Int) -> Unit
}

private val Pager =
    FC<PagerProps>("AdminUsersPager") { props ->
        val pages = UserPaging.pageCount(props.total)
        div {
            className = cx("admin-users-groups-pager")
            span {
                className = cx("admin-users-groups-range")
                asDynamic()["data-testid"] = "aug-range"
                role = role("status")
                +UserPaging.rangeLabel(props.page, props.shown, props.total)
            }
            if (pages > 1) {
                span { className = cx("spacer") }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    icon = IconName.Left
                    disabled = props.page <= 1
                    testId = "aug-prev"
                    onClick = { props.onPage(props.page - 1) }
                    +t("admin-users-groups.prev", "Previous")
                }
                span {
                    className = cx("admin-users-groups-page-no")
                    +t("admin-users-groups.page", "Page {n} of {m}", "n" to props.page, "m" to pages)
                }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    icon = IconName.Right
                    disabled = props.page >= pages
                    testId = "aug-next"
                    onClick = { props.onPage(props.page + 1) }
                    +t("admin-users-groups.next", "Next")
                }
            }
        }
    }

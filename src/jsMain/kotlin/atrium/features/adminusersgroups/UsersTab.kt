package atrium.features.adminusersgroups

import atrium.core.api.ApiError
import atrium.core.api.jsonObject
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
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
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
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

/** What the table shows: one page, plus the total for the pager. */
private data class UsersView(
    val rows: List<AdminUser>,
    val total: Int,
)

/**
 * Users matching [query] in [sort] order, one page. Without a role filter that is one server page; with one, every
 * page is read and filtered here (the list endpoint has no role filter), then sliced.
 */
private suspend fun loadUsers(
    query: String,
    sort: UserSort,
    roleFilter: String?,
    page: Int,
): UsersView {
    if (roleFilter == null) {
        val p = AdminApi.users(query, sort.column.param, sort.direction, page)
        return UsersView(p.users, p.total)
    }
    val all = LinkedHashMap<String, AdminUser>()
    var n = 1
    while (true) {
        val p = AdminApi.users(query, sort.column.param, sort.direction, n)
        p.users.forEach { all[it.id] = it }
        if (p.users.isEmpty() || all.size >= p.total || n >= UserPaging.pageCount(p.total)) break
        n++
    }
    val matching = all.values.filter { it.role == roleFilter }
    return UsersView(UserPaging.slice(matching, page), matching.size)
}

/** `/admin/users`: every account, with search, role filter, sorting, paging and the row actions. */
val UsersTab =
    FC<Props>("AdminUsersTab") {
        val me = useStore(Session).user
        val config = useStore(Config)
        val chatAccess = config?.features?.enableAdminChatAccess != false
        val (query, setQuery) = useState("")
        val (roleFilter, setRoleFilter) = useState<String?>(null)
        val (sort, setSort) = useState(UserSort())
        val (page, setPage) = useState(1)
        val (view, setView) = useState<UsersView?>(null)
        val (error, setError) = useState<String?>(null)
        val (counts, setCounts) = useState<Map<String, Int>>(emptyMap())
        val (groupNames, setGroupNames) = useState<Map<String, String>>(emptyMap())
        val (version, setVersion) = useState(0)
        val (adding, setAdding) = useState(false)
        val (editing, setEditing) = useState<AdminUser?>(null)
        val (deleting, setDeleting) = useState<Pair<AdminUser, Boolean>?>(null)
        val (chatsOf, setChatsOf) = useState<AdminUser?>(null)
        val (busy, setBusy) = useState(false)

        fun reload() = setVersion { it + 1 }

        useEffect(query, roleFilter, sort, page, version) {
            if (query.isNotBlank()) delay(250)
            try {
                val v = loadUsers(query, sort, roleFilter, page)
                // A page past the end (rows deleted elsewhere): step back.
                if (v.rows.isEmpty() && page > 1) {
                    setPage(UserPaging.pageCount(v.total))
                } else {
                    setView(v)
                    setError(null)
                }
            } catch (e: ApiError) {
                setError(e.detail)
                setView(UsersView(emptyList(), 0))
            }
        }
        useEffect(version) {
            try {
                setCounts(UserPaging.roleCounts(AdminApi.allUsers().users))
            } catch (_: ApiError) {
                setCounts(emptyMap())
            }
            try {
                setGroupNames(AdminApi.groups().associate { it.id to it.name })
            } catch (_: ApiError) {
                setGroupNames(emptyMap())
            }
        }
        // No socket events exist for accounts: refresh when the admin comes back to the tab (new sign-ups).
        useEffect(Unit) {
            listenDocument("visibilitychange") {
                if (atrium.core.js.browser.document.visibilityState == "visible") reload()
            }
        }

        fun changeFilter(role: String?) {
            setRoleFilter(role)
            setPage(1)
        }

        fun approve(u: AdminUser) {
            AppScope.launch {
                try {
                    AdminApi.updateUser(u.id, jsonObject("role" to Roles.USER))
                    toast(t("admin-users-groups.approved", "{name} can sign in now", "name" to u.name), ToastKind.Ok)
                    reload()
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
            }
        }

        val total = counts.values.sum()
        val pending = counts[Roles.PENDING] ?: 0
        val actions =
            UserActions(
                edit = { setEditing(it) },
                chats = { setChatsOf(it) },
                approve = { approve(it) },
                reject = { setDeleting(it to true) },
                delete = { setDeleting(it to false) },
            )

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
                        +if (total > 0) {
                            t("admin-users-groups.users-sub-n", "{n} on this server.", "n" to plural(total, "account", "accounts"))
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
            if (pending > 0 && roleFilter != Roles.PENDING) {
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
                            onClick = { changeFilter(Roles.PENDING) }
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
                        value = query
                        onChange = {
                            setQuery(it)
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
                        value = sort.key()
                        options = UserSort.options.map { (v, l) -> SelectOption(v, l) }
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
                    label = if (total > 0) "All $total" else t("admin-users-groups.all", "All")
                    small = true
                    pressed = roleFilter == null
                    testId = "aug-filter-all"
                    onClick = { changeFilter(null) }
                }
                for (r in Roles.all) {
                    Chip {
                        key = react.Key(r)
                        val n = counts[r]
                        label = if (n != null) "${Roles.plural(r)} $n" else Roles.plural(r)
                        small = true
                        pressed = roleFilter == r
                        testId = "aug-filter-$r"
                        onClick = { changeFilter(if (roleFilter == r) null else r) }
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("admin-users-groups.users-failed", "Couldn't load users: {error}", "error" to error)
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        extraClass = "admin-users-groups-retry"
                        onClick = { reload() }
                        +t("admin-users-groups.retry", "Try again")
                    }
                }

                view == null -> {
                    Skeleton { lines = 8 }
                }

                view.rows.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Users
                        title =
                            when {
                                roleFilter == Roles.PENDING && query.isBlank() -> t("admin-users-groups.no-pending", "Nobody is waiting")
                                else -> t("admin-users-groups.no-users-match", "No users match")
                            }
                        body =
                            when {
                                roleFilter == Roles.PENDING && query.isBlank() -> {
                                    t("admin-users-groups.no-pending-body", "New sign-ups that need approval show up here.")
                                }

                                else -> {
                                    t("admin-users-groups.no-users-match-body", "Try another name, email or role.")
                                }
                            }
                    }
                }

                else -> {
                    UsersTable {
                        rows = view.rows
                        this.sort = sort
                        onSort = {
                            setSort(sort.toggle(it))
                            setPage(1)
                        }
                        meId = me?.id
                        this.groupNames = groupNames
                        this.chatAccess = chatAccess
                        this.actions = actions
                    }
                    Pager {
                        this.page = page
                        shown = view.rows.size
                        this.total = view.total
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
            self = editing != null && editing.id == me?.id
            onClose = { setEditing(null) }
            onSaved = { u ->
                setEditing(null)
                toast(t("admin-users-groups.saved", "Saved {name}", "name" to u.name), ToastKind.Ok)
                reload()
            }
        }
        UserChatsDialog {
            user = chatsOf
            onClose = { setChatsOf(null) }
        }
        val target = deleting
        ConfirmDialog {
            open = target != null
            val name = target?.first?.name ?: ""
            if (target?.second == true) {
                title = t("admin-users-groups.reject-title", "Reject {name}?", "name" to name)
                message =
                    t(
                        "admin-users-groups.reject-body",
                        "Their account request is removed. They can ask again if sign-ups are open.",
                    )
                confirmLabel = t("admin-users-groups.reject", "Reject")
            } else {
                title = t("admin-users-groups.delete-title", "Delete {name}?", "name" to name)
                message =
                    t(
                        "admin-users-groups.delete-body",
                        "Their account, chats, notes and files are deleted for good. This can't be undone.",
                    )
                confirmLabel = t("admin-users-groups.delete", "Delete")
            }
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            AdminApi.deleteUser(target.first.id)
                            toast(
                                if (target.second) {
                                    t("admin-users-groups.rejected", "Rejected {name}", "name" to target.first.name)
                                } else {
                                    t("admin-users-groups.deleted", "Deleted {name}", "name" to target.first.name)
                                },
                                ToastKind.Ok,
                            )
                            setDeleting(null)
                            reload()
                        } catch (e: ApiError) {
                            toast(e.detail, ToastKind.Error)
                        }
                        setBusy(false)
                    }
                }
            }
        }
    }

class UserActions(
    val edit: (AdminUser) -> Unit,
    val chats: (AdminUser) -> Unit,
    val approve: (AdminUser) -> Unit,
    val reject: (AdminUser) -> Unit,
    val delete: (AdminUser) -> Unit,
)

private external interface UsersTableProps : Props {
    var rows: List<AdminUser>
    var sort: UserSort
    var onSort: (UserSortColumn) -> Unit
    var meId: String?
    var groupNames: Map<String, String>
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
                                if (sort.column ==
                                    UserSortColumn.Email
                                ) {
                                    sort.ariaSort(UserSortColumn.Email)
                                } else {
                                    sort.ariaSort(UserSortColumn.Name)
                                }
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
                        for (c in listOf(UserSortColumn.Role)) {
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
                            groupNames = props.groupNames
                            chatAccess = props.chatAccess
                            actions = props.actions
                        }
                    }
                }
            }
        }
    }

private external interface UserRowProps : Props {
    var user: AdminUser
    var self: Boolean
    var groupNames: Map<String, String>
    var chatAccess: Boolean
    var actions: UserActions
}

/** Active in the last three minutes (the server's own "active" window). */
private fun activeNow(lastActiveAt: Long?): Boolean =
    lastActiveAt != null && lastActiveAt > 0 && (kotlin.js.Date.now() / 1000 - lastActiveAt) < 180

private val UserRow =
    FC<UserRowProps>("AdminUsersRow") { props ->
        val u = props.user
        val a = props.actions
        val pending = u.role == Roles.PENDING
        tr {
            className = cx("admin-users-groups-row", "admin-users-groups-row--pending".takeIf { pending })
            asDynamic()["data-testid"] = "aug-user-row"
            asDynamic()["data-email"] = u.email
            td {
                className = cx("admin-users-groups-cell-user")
                Avatar {
                    name = u.name
                    imageUrl = avatarImage(u.profileImageUrl)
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
                            Roles.ADMIN -> TagTone.Accent
                            Roles.PENDING -> TagTone.Warn
                            else -> TagTone.Muted
                        }
                    if (u.role == Roles.ADMIN) icon = IconName.Shield
                    +Roles.label(u.role)
                }
            }
            td {
                className = cx("admin-users-groups-cell-groups", "admin-users-groups-col-groups")
                val names = u.groupIds.mapNotNull { props.groupNames[it] }
                if (names.isEmpty()) {
                    span {
                        className = cx("admin-users-groups-none")
                        +"—"
                        span {
                            className = cx("sr-only")
                            +t("admin-users-groups.no-groups", "No groups")
                        }
                    }
                } else {
                    for (n in names.take(2)) {
                        Tag {
                            key = react.Key(n)
                            tone = TagTone.Muted
                            +n
                        }
                    }
                    if (names.size > 2) {
                        span {
                            className = cx("admin-users-groups-more")
                            title = names.drop(2).joinToString(", ")
                            +"+${names.size - 2}"
                        }
                    }
                }
            }
            td {
                className = cx("admin-users-groups-cell-active")
                val last = u.lastActiveAt
                if (last == null || last <= 0) {
                    span {
                        className = cx("admin-users-groups-none")
                        +t("admin-users-groups.never", "Never")
                    }
                } else {
                    span {
                        title = Format.dateTime(last)
                        if (activeNow(last)) {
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
                u.createdAt?.let {
                    span {
                        title = Format.dateTime(it)
                        span {
                            className = cx("admin-users-groups-cell-label")
                            +t("admin-users-groups.joined-label", "Joined ")
                        }
                        +Format.shortDate(it)
                    }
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
    u: AdminUser,
    self: Boolean,
    chatAccess: Boolean,
    a: UserActions,
): List<MenuEntry> =
    buildList {
        add(MenuItem(t("admin-users-groups.edit", "Edit"), { a.edit(u) }, IconName.Pencil, testId = "aug-action-edit"))
        if (chatAccess) {
            add(MenuItem(t("admin-users-groups.view-chats", "View chats"), { a.chats(u) }, IconName.Prompt, testId = "aug-action-chats"))
        }
        if (u.role == Roles.PENDING) {
            add(MenuSeparator)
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
        } else if (!self) {
            add(MenuSeparator)
            add(
                MenuItem(
                    t("admin-users-groups.delete", "Delete"),
                    { a.delete(u) },
                    IconName.Trash,
                    danger = true,
                    testId = "aug-action-delete",
                ),
            )
        }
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

package atrium.features.sidebar

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.api.ChatListItem
import atrium.core.api.ChatsApi
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** `/archived`: archived chats, searchable, with restore and delete (one or all). */
val ArchivedPage =
    FC<RouteProps>("SidebarArchivedPage") {
        val (query, setQuery) = useState("")
        val (sort, setSort) = useState(ChatSort.Updated)
        val (rows, setRows) = useState<List<ChatListItem>?>(null)
        val (page, setPage) = useState(1)
        val (hasMore, setHasMore) = useState(false)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (count, setCount) = useState<Int?>(null)
        val (version, setVersion) = useState(0)
        val (confirmAll, setConfirmAll) = useState(false)
        val (deleting, setDeleting) = useState<ChatListItem?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(query, sort, version) {
            if (query.isNotBlank()) delay(250)
            try {
                val first = SidebarApi.archived(1, query, sort)
                setRows(first)
                setPage(1)
                setHasMore(first.size >= PAGE_SIZE)
                setCount(SidebarApi.archivedCount())
                setError(null)
            } catch (e: ApiError) {
                setError(friendlyError(e))
                setRows(emptyList())
            }
        }

        fun loadMore() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = SidebarApi.archived(page + 1, query, sort)
                    setRows { SidebarLogic.merge(it.orEmpty(), next) }
                    setPage(page + 1)
                    setHasMore(next.size >= PAGE_SIZE)
                } catch (e: ApiError) {
                    toast(friendlyError(e), ToastKind.Error)
                    setHasMore(false)
                }
                setLoadingMore(false)
            }
        }

        fun removed(id: String) {
            setRows { it?.filterNot { c -> c.id == id } }
            setCount { (it ?: 1) - 1 }
            SidebarStore.archivedChanged()
        }

        fun restore(c: ChatListItem) {
            AppScope.launch {
                try {
                    ChatsApi.toggleArchive(c.id)
                    removed(c.id)
                    toast(t("sidebar.restored", "Chat restored"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(friendlyError(e), ToastKind.Error)
                }
            }
        }

        div {
            className = cx("ui-page", "sidebar-archived-page")
            asDynamic()["data-testid"] = "archived-page"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("sidebar-archived-head")
                    h1 {
                        className = cx("ui-page-title")
                        +t("sidebar.archived-title", "Archived chats")
                    }
                    span {
                        className = cx("ui-page-sub")
                        asDynamic()["data-testid"] = "archived-count"
                        +(
                            count?.let {
                                if (it == 0) t("sidebar.archived-none", "Nothing archived") else plural(it, "chat", "chats")
                            } ?: ""
                        )
                    }
                }
                span { className = cx("spacer") }
                if ((count ?: 0) > 0) {
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        testId = "archived-restore-all"
                        onClick = { setConfirmAll(true) }
                        +t("sidebar.restore-all", "Restore all")
                    }
                }
            }
            div {
                className = cx("sidebar-archived-tools")
                div {
                    className = cx("sidebar-archived-search")
                    TextField {
                        label = t("sidebar.archived-search", "Search archived chats")
                        hideLabel = true
                        type = "search"
                        placeholder = t("sidebar.archived-search-placeholder", "Search by title…")
                        value = query
                        onChange = { setQuery(it) }
                        autoComplete = "off"
                        inputId = "archived-search"
                    }
                }
                SelectField {
                    label = t("sidebar.sort-by", "Sort by")
                    hideLabel = true
                    value = sort.id
                    options = ChatSort.entries.map { SelectOption(it.id, it.label) }
                    onChange = { setSort(ChatSort.parse(it)) }
                }
            }
            when {
                error != null -> {
                    LoadFailed {
                        message = t("sidebar.archived-failed", "Couldn't load archived chats: {error}", "error" to error)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                rows == null -> {
                    Skeleton { lines = 5 }
                }

                rows.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Archive
                        title =
                            if (query.isBlank()) {
                                t("sidebar.archived-empty", "No archived chats")
                            } else {
                                t("sidebar.archived-nomatch", "No archived chats match “{q}”", "q" to query.trim())
                            }
                        body =
                            t(
                                "sidebar.archived-empty-body",
                                "Archive a chat from its menu in the sidebar to put it away without deleting it.",
                            ).takeIf { query.isBlank() }
                    }
                }

                else -> {
                    ul {
                        className = cx("sidebar-archived-list")
                        for (c in rows) {
                            val title = c.title.ifBlank { t("sidebar.untitled", "New chat") }
                            li {
                                key = react.Key(c.id)
                                className = cx("sidebar-archived-row")
                                asDynamic()["data-testid"] = "archived-row"
                                div {
                                    className = cx("sidebar-archived-text")
                                    Link {
                                        to = "/c/${c.id}"
                                        className = cx("sidebar-archived-title")
                                        +title
                                    }
                                    span {
                                        className = cx("sidebar-archived-date")
                                        +t("sidebar.updated", "Updated {when}", "when" to Format.dateTime(c.updatedAt))
                                    }
                                }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    icon = IconName.Refresh
                                    testId = "archived-restore"
                                    ariaLabel = t("sidebar.restore-one", "Restore {title}", "title" to title)
                                    onClick = { restore(c) }
                                    +t("sidebar.restore", "Restore")
                                }
                                IconButton {
                                    icon = IconName.Trash
                                    label = t("sidebar.delete-one", "Delete {title}", "title" to title)
                                    testId = "archived-delete"
                                    onClick = { setDeleting(c) }
                                }
                            }
                        }
                    }
                    if (hasMore) {
                        div {
                            className = cx("sidebar-archived-more")
                            Button {
                                variant = ButtonVariant.Ghost
                                loading = loadingMore
                                onClick = { loadMore() }
                                +t("sidebar.show-more", "Show more")
                            }
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirmAll
            title = t("sidebar.restore-all-title", "Restore all archived chats?")
            message = t("sidebar.restore-all-body", "Every archived chat goes back to your chat list.")
            confirmLabel = t("sidebar.restore-all", "Restore all")
            this.busy = busy
            onConfirm = {
                setBusy(true)
                AppScope.launch {
                    try {
                        SidebarApi.unarchiveAll()
                        toast(t("sidebar.restored-all", "All chats restored"), ToastKind.Ok)
                    } catch (e: ApiError) {
                        toast(friendlyError(e), ToastKind.Error)
                    }
                    setBusy(false)
                    setConfirmAll(false)
                    SidebarStore.archivedChanged()
                    setVersion { it + 1 }
                }
            }
            onCancel = { setConfirmAll(false) }
        }
        val target = deleting
        ConfirmDialog {
            open = target != null
            title = t("sidebar.delete-title", "Delete chat?")
            message =
                t(
                    "sidebar.delete-body",
                    "“{title}” and all its messages will be deleted. This can't be undone.",
                    "title" to (target?.title ?: ""),
                )
            confirmLabel = t("sidebar.delete", "Delete")
            danger = true
            onConfirm = {
                val c = target
                setDeleting(null)
                if (c != null) {
                    AppScope.launch {
                        try {
                            ChatsApi.delete(c.id)
                            removed(c.id)
                            toast(t("sidebar.deleted", "Chat deleted"), ToastKind.Ok)
                        } catch (e: ApiError) {
                            toast(friendlyError(e), ToastKind.Error)
                        }
                    }
                }
            }
            onCancel = { setDeleting(null) }
        }
    }

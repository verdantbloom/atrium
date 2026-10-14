package atrium.features.sidebar

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.server.ChatUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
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
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** `/archived`: archived chats, searchable (titles and messages), with restore (one or all) and delete (one or all). */
val ArchivedPage =
    FC<RouteProps>("SidebarArchivedPage") {
        val (query, setQuery) = useState("")
        val (sort, setSort) = useState(ChatSort.Updated)
        val (rows, setRows) = useState<List<ChatSummary>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (count, setCount) = useState<Int?>(null)
        val (version, setVersion) = useState(0)
        val (confirmAll, setConfirmAll) = useState(false)
        val (confirmDeleteAll, setConfirmDeleteAll) = useState(false)
        val (deleting, setDeleting) = useState<ChatSummary?>(null)
        val q = query.trim().takeIf { SidebarLogic.searchable(it) }
        val canDelete = Auth.can("chat.delete")
        val (busy, setBusy) = useState(false)

        // Changes from elsewhere (another tab, "archive all") show up here too.
        useEffect(Unit) {
            val bump = { setVersion { it + 1 } }
            val offs =
                listOf(
                    atrium.core.realtime.Realtime
                        .on(atrium.core.realtime.RealtimeEvents.ChatsBulkChanged) { _, _ -> bump() },
                    atrium.core.realtime.Realtime.on(atrium.core.realtime.RealtimeEvents.ChatUpdated) { d, _ ->
                        if ("archived" in d.changes) bump()
                    },
                    atrium.core.realtime.Realtime
                        .onReconnect { bump() },
                )
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                offs.forEach { it() }
            }
        }

        useEffect(q, sort, version) {
            if (q != null) delay(250)
            try {
                val first = SidebarApi.page(null, sort, archived = "true", q = q)
                setRows(first.items)
                setCursor(first.nextCursor)
                setCount(Server.chats.getChatStats().archived)
                setError(null)
            } catch (e: ApiProblem) {
                setError(friendly(e))
                setRows(emptyList())
            }
        }

        fun loadMore() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = SidebarApi.page(c, sort, archived = "true", q = q)
                    setRows { SidebarLogic.merge(it.orEmpty(), next.items) }
                    setCursor(next.nextCursor)
                } catch (e: ApiProblem) {
                    toast(friendly(e), ToastKind.Error)
                    setCursor(null)
                }
                setLoadingMore(false)
            }
        }

        fun removed(id: String) {
            setRows { it?.filterNot { c -> c.id == id } }
            setCount { ((it ?: 1) - 1).coerceAtLeast(0) }
            SidebarStore.reload()
        }

        fun restore(c: ChatSummary) {
            AppScope.launch {
                try {
                    Server.chats.updateChat(c.id, ChatUpdate(archived = false))
                    removed(c.id)
                    toast(t("sidebar.restored", "Chat restored"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(friendly(e), ToastKind.Error)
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
                    div {
                        className = cx("sidebar-archived-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Refresh
                            testId = "archived-restore-all"
                            onClick = { setConfirmAll(true) }
                            +t("sidebar.restore-all", "Restore all")
                        }
                        if (canDelete) {
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Trash
                                extraClass = "sidebar-danger"
                                testId = "archived-delete-all"
                                onClick = { setConfirmDeleteAll(true) }
                                +t("sidebar.delete-all-archived", "Delete all")
                            }
                        }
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
                        placeholder = t("sidebar.archived-search-placeholder", "Search titles and messages…")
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
                            if (q == null) {
                                t("sidebar.archived-empty", "No archived chats")
                            } else {
                                t("sidebar.archived-nomatch", "No archived chats match “{q}”", "q" to query.trim())
                            }
                        body =
                            t(
                                "sidebar.archived-empty-body",
                                "Archive a chat from its menu in the sidebar to put it away without deleting it.",
                            ).takeIf { q == null }
                    }
                }

                else -> {
                    ul {
                        className = cx("sidebar-archived-list")
                        for (c in rows) {
                            val title = SidebarLogic.titleOf(c.title)
                            val snippet = c.snippet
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
                                    if (snippet?.messageId != null) {
                                        Snippet {
                                            text = snippet.text
                                            highlights = snippet.highlights
                                        }
                                    }
                                    span {
                                        className = cx("sidebar-archived-date")
                                        +t(
                                            "sidebar.archived-when",
                                            "Archived {when}",
                                            "when" to Format.dateTime(Format.epochSeconds(c.archivedAt ?: c.updatedAt)),
                                        )
                                        if (c.tags.isNotEmpty()) +" · ${c.tags.joinToString(", ")}"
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
                                if (canDelete) {
                                    IconButton {
                                        icon = IconName.Trash
                                        label = t("sidebar.delete-one", "Delete {title}", "title" to title)
                                        testId = "archived-delete"
                                        onClick = { setDeleting(c) }
                                    }
                                }
                            }
                        }
                    }
                    if (cursor != null) {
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
                        val r = Server.chats.unarchiveAllChats()
                        toast(t("sidebar.restored-all", "Restored {n}", "n" to plural(r.count, "chat", "chats")), ToastKind.Ok)
                    } catch (e: ApiProblem) {
                        toast(friendly(e), ToastKind.Error)
                    }
                    setBusy(false)
                    setConfirmAll(false)
                    SidebarStore.reload()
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
                    "title" to SidebarLogic.titleOf(target?.title),
                )
            confirmLabel = t("sidebar.delete", "Delete")
            danger = true
            onConfirm = {
                val c = target
                setDeleting(null)
                if (c != null) {
                    AppScope.launch {
                        try {
                            SidebarStore.leaveIfOpen(c.id)
                            Server.chats.deleteChat(c.id)
                            removed(c.id)
                            toast(t("sidebar.deleted", "Chat deleted"), ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toast(friendly(e), ToastKind.Error)
                        }
                    }
                }
            }
            onCancel = { setDeleting(null) }
        }
        ConfirmDialog {
            open = confirmDeleteAll
            title = t("sidebar.delete-all-archived-title", "Delete all archived chats?")
            message = t("sidebar.delete-all-archived-body", "Every archived chat and its messages will be deleted. This can't be undone.")
            confirmLabel = t("sidebar.delete-all-archived", "Delete all")
            danger = true
            this.busy = busy
            onConfirm = {
                setBusy(true)
                AppScope.launch {
                    try {
                        val r = Server.chats.deleteAllChats(confirm = true, scope = "archived")
                        val n = r.ok?.count
                        toast(
                            if (n !=
                                null
                            ) {
                                t("sidebar.deleted-n", "Deleted {n}", "n" to plural(n, "chat", "chats"))
                            } else {
                                t("sidebar.deleting", "Deleting…")
                            },
                            ToastKind.Ok,
                        )
                    } catch (e: ApiProblem) {
                        toast(friendly(e), ToastKind.Error)
                    }
                    setBusy(false)
                    setConfirmDeleteAll(false)
                    SidebarStore.reload()
                    setVersion { it + 1 }
                }
            }
            onCancel = { setConfirmDeleteAll(false) }
        }
    }

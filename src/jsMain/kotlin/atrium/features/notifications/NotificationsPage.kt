package atrium.features.notifications

import atrium.app.RouteProps
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.NotificationKind
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

/** `/notifications`: every notification, filtered by unread and kind, with mark all read and clearing. */
val NotificationsPage =
    FC<RouteProps>("NotificationsPage") {
        val inbox = useStore(Inbox)
        useStore(Auth)
        val (unreadOnly, setUnreadOnly) = useState(false)
        val (kind, setKind) = useState("")
        val (confirm, setConfirm) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val feed =
            useMemo(unreadOnly, kind) {
                NotificationFeed(FeedFilter(unreadOnly, if (kind.isEmpty()) emptySet() else setOf(NotificationKind(kind))), pageSize = 20)
            }
        val st = useStore(feed)
        useEffect(feed) {
            val off = Inbox.attach(feed)
            feed.reload()
            try {
                awaitCancellation()
            } finally {
                off()
            }
        }
        val kinds =
            KINDS.filter { k -> (k.feature == null || Auth.feature(k.feature)) && (!k.adminOnly || Auth.isAdmin) }
        div {
            className = cx("ui-page", "notifications-page")
            div {
                className = cx("ui-page-head")
                h1 {
                    className = cx("ui-page-title")
                    +t("notifications.title", "Notifications")
                }
                if (inbox.unread > 0) {
                    p {
                        className = cx("ui-page-sub")
                        asDynamic()["data-testid"] = "notifications-page-unread"
                        +t("notifications.unread-count", "{n} unread", "n" to unreadText(inbox.unread))
                    }
                }
            }
            div {
                className = cx("notifications-toolbar")
                div {
                    className = cx("notifications-toolbar-filters")
                    role = atrium.core.ui.role("group")
                    ariaLabel = t("notifications.show", "Show")
                    Chip {
                        label = t("notifications.all", "All")
                        pressed = !unreadOnly
                        testId = "notifications-filter-all"
                        onClick = { setUnreadOnly(false) }
                    }
                    Chip {
                        label = t("notifications.unread", "Unread")
                        pressed = unreadOnly
                        testId = "notifications-filter-unread"
                        onClick = { setUnreadOnly(true) }
                    }
                }
                div {
                    className = cx("notifications-toolbar-kind")
                    asDynamic()["data-testid"] = "notifications-filter-kind"
                    SelectField {
                        label = t("notifications.kind", "Kind")
                        hideLabel = true
                        value = kind
                        options =
                            listOf(SelectOption("", t("notifications.all-kinds", "All kinds"))) +
                            kinds.map { SelectOption(it.kind.value, it.label) }
                        onChange = { setKind(it) }
                    }
                }
                div {
                    className = cx("notifications-toolbar-actions")
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Check
                        disabled = inbox.unread == 0
                        testId = "notifications-page-mark-all"
                        onClick = { Inbox.markAllRead() }
                        +t("notifications.mark-all", "Mark all read")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        testId = "notifications-clear-read"
                        onClick = { setConfirm("read") }
                        +t("notifications.clear-read", "Clear read")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        testId = "notifications-clear-all"
                        onClick = { setConfirm("all") }
                        +t("notifications.clear-all", "Clear all")
                    }
                }
            }
            when {
                st.error != null && st.items.isEmpty() -> {
                    LoadFailed {
                        message = st.error.text
                        onRetry = { feed.reload() }
                    }
                }

                !st.loaded -> {
                    Skeleton { lines = 5 }
                }

                st.items.isEmpty() -> {
                    div {
                        asDynamic()["data-testid"] = "notifications-empty"
                        EmptyState {
                            icon = IconName.Bell
                            title =
                                if (unreadOnly || kind.isNotEmpty()) {
                                    t("notifications.none-match", "Nothing here")
                                } else {
                                    t("notifications.none", "No notifications yet.")
                                }
                            body =
                                if (unreadOnly || kind.isNotEmpty()) {
                                    t("notifications.none-match-body", "No notifications match these filters.")
                                } else {
                                    t(
                                        "notifications.none-body",
                                        "Finished replies, mentions, shares and reminders show up here.",
                                    )
                                }
                            heading = 2
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("notifications-list", "notifications-list--page")
                        ariaLabel = t("notifications.title", "Notifications")
                        for (n in st.items) {
                            NotificationRow {
                                key = react.Key(n.id)
                                notification = n
                                deletable = true
                            }
                        }
                    }
                    if (st.hasMore) {
                        div {
                            className = cx("notifications-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                loading = st.loading
                                testId = "notifications-load-more"
                                onClick = { feed.loadMore() }
                                +t("notifications.load-more", "Load more")
                            }
                        }
                    }
                    st.error?.let { e ->
                        p {
                            className = cx("notifications-error")
                            role = atrium.core.ui.role("alert")
                            +e.text
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirm != null
            title =
                if (confirm == "all") {
                    t("notifications.clear-all-title", "Clear all notifications?")
                } else {
                    t("notifications.clear-read-title", "Clear read notifications?")
                }
            message =
                if (confirm == "all") {
                    t("notifications.clear-all-body", "Every notification is deleted, read or not. This can't be undone.")
                } else {
                    t("notifications.clear-read-body", "Notifications you have read are deleted. Unread ones stay.")
                }
            confirmLabel = if (confirm == "all") t("notifications.clear-all", "Clear all") else t("notifications.clear-read", "Clear read")
            danger = true
            this.busy = busy
            onCancel = { setConfirm(null) }
            onConfirm = {
                val all = confirm == "all"
                setBusy(true)
                AppScope.launch {
                    try {
                        Inbox.clear(all)
                        setConfirm(null)
                    } catch (e: ApiProblem) {
                        toastError(e)
                    } finally {
                        setBusy(false)
                    }
                }
            }
        }
    }

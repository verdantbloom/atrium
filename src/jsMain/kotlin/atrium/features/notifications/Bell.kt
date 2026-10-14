package atrium.features.notifications

import atrium.app.TopBarItemProps
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import atrium.core.ui.focusables
import kotlinx.coroutines.awaitCancellation
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLDivElement
import web.html.HTMLSpanElement

/** Whether the bell's panel is open (the command palette opens it too). */
object InboxPanel : Store<Boolean>(false) {
    fun open() = set(true)

    fun close() = set(false)
}

/** The panel's "Unread" list (attached while it is shown). */
private val unreadPanel = NotificationFeed(FeedFilter(unreadOnly = true), pageSize = 15)

/** The bell in the top bar: the unread count (live) and the inbox panel. */
val NotificationsBell =
    FC<TopBarItemProps>("NotificationsBell") {
        val inbox = useStore(Inbox)
        val open = useStore(InboxPanel)
        val anchor = useRef<HTMLSpanElement>(null)
        val badge = badgeText(inbox.unread)
        span {
            ref = anchor
            className = cx("notifications-bell")
            IconButton {
                icon = IconName.Bell
                label =
                    if (inbox.unread > 0) {
                        t("notifications.bell-unread", "Notifications, {n} unread", "n" to unreadText(inbox.unread))
                    } else {
                        t("notifications.bell", "Notifications")
                    }
                testId = "notifications-bell"
                hasPopup = true
                expanded = open
                onClick = { if (open) InboxPanel.close() else InboxPanel.open() }
                if (badge != null) {
                    span {
                        className = cx("notifications-bell-badge")
                        asDynamic()["data-testid"] = "notifications-badge"
                        ariaHidden = true
                        +badge
                    }
                }
            }
        }
        Popover {
            this.open = open
            onClose = { InboxPanel.close() }
            // The button itself: Escape returns the focus there.
            this.anchor = anchor.current?.querySelector("button")
            placement = Placement.BottomEnd
            ariaLabel = t("notifications.title", "Notifications")
            extraClass = "notifications-panel"
            InboxPanelBody {}
        }
    }

private val InboxPanelBody =
    FC<Props>("InboxPanelBody") {
        val inbox = useStore(Inbox)
        val (unreadOnly, setUnreadOnly) = useState(false)
        val root = useRef<HTMLDivElement>(null)
        useEffect(Unit) {
            // Move focus into the panel so the keyboard continues there (Escape returns it to the bell).
            browser.setTimeout({ focusables(root.current).firstOrNull()?.focus() }, 0)
        }
        div {
            ref = root
            className = cx("notifications-panel-body")
            asDynamic()["data-testid"] = "notifications-panel"
            div {
                className = cx("notifications-panel-head")
                h2 {
                    className = cx("notifications-panel-title")
                    +t("notifications.title", "Notifications")
                }
                if (inbox.unread > 0) {
                    span {
                        className = cx("notifications-panel-count")
                        +t("notifications.unread-count", "{n} unread", "n" to unreadText(inbox.unread))
                    }
                }
                span { className = cx("spacer") }
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    disabled = inbox.unread == 0
                    testId = "notifications-mark-all"
                    onClick = { Inbox.markAllRead() }
                    +t("notifications.mark-all", "Mark all read")
                }
            }
            div {
                className = cx("notifications-panel-filter")
                role = atrium.core.ui.role("group")
                ariaLabel = t("notifications.show", "Show")
                Chip {
                    label = t("notifications.all", "All")
                    small = true
                    pressed = !unreadOnly
                    testId = "notifications-panel-all"
                    onClick = { setUnreadOnly(false) }
                }
                Chip {
                    label = t("notifications.unread", "Unread")
                    small = true
                    pressed = unreadOnly
                    testId = "notifications-panel-unread"
                    onClick = { setUnreadOnly(true) }
                }
            }
            // One component per list: each reads its own store, so switching never shows the other list's rows.
            PanelFeed {
                key = react.Key(if (unreadOnly) "unread" else "all")
                this.unreadOnly = unreadOnly
            }
            div {
                className = cx("notifications-panel-foot")
                Link {
                    to = "/notifications"
                    className = cx("notifications-panel-link")
                    testId = "notifications-see-all"
                    onNavigate = { InboxPanel.close() }
                    +t("notifications.see-all", "See all notifications")
                }
                IconButton {
                    icon = IconName.Sliders
                    label = t("notifications.preferences", "Notification preferences")
                    size = ButtonSize.Sm
                    testId = "notifications-preferences"
                    onClick = {
                        InboxPanel.close()
                        Nav.go("/settings/notifications")
                    }
                }
            }
        }
    }

private external interface PanelFeedProps : Props {
    var unreadOnly: Boolean
}

/** The panel's list: the latest notifications, or the unread ones (attached to the live events while shown). */
private val PanelFeed =
    FC<PanelFeedProps>("PanelFeed") { props ->
        val unreadOnly = props.unreadOnly
        val feed = if (unreadOnly) unreadPanel else Inbox.panel
        val st = useStore(feed)
        useEffect(Unit) {
            val off = if (unreadOnly) Inbox.attach(unreadPanel) else null
            // The unread list is fetched fresh each time (what it held last time may be read by now).
            if (unreadOnly) unreadPanel.set(FeedState())
            if (unreadOnly || !feed.value.loaded) feed.reload()
            try {
                awaitCancellation()
            } finally {
                off?.invoke()
            }
        }
        when {
            st.error != null && st.items.isEmpty() -> {
                div {
                    className = cx("notifications-panel-pad")
                    LoadFailed {
                        message = st.error.text
                        onRetry = { feed.reload() }
                    }
                }
            }

            !st.loaded -> {
                div {
                    className = cx("notifications-panel-pad")
                    Skeleton { lines = 3 }
                }
            }

            st.items.isEmpty() -> {
                p {
                    className = cx("notifications-empty")
                    asDynamic()["data-testid"] = "notifications-empty"
                    +if (unreadOnly) {
                        t("notifications.none-unread", "You're all caught up.")
                    } else {
                        t("notifications.none", "No notifications yet.")
                    }
                }
            }

            else -> {
                ul {
                    className = cx("notifications-list")
                    ariaLabel = t("notifications.title", "Notifications")
                    for (n in st.items) {
                        NotificationRow {
                            key = react.Key(n.id)
                            notification = n
                            onOpened = { InboxPanel.close() }
                        }
                    }
                }
            }
        }
    }

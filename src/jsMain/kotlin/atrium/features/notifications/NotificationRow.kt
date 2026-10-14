package atrium.features.notifications

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.nav.safeAppPath
import atrium.core.server.Notification
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import web.html.ButtonType

external interface NotificationRowProps : Props {
    var notification: Notification

    /** Also offer "Delete" (the page; the panel keeps rows short). */
    var deletable: Boolean?

    /** After the row opened its target (the panel closes). */
    var onOpened: (() -> Unit)?
}

/** Open what a notification is about: mark it read and go to its link (a path inside the app only). */
fun openNotification(n: Notification): Boolean {
    Inbox.setRead(n, true)
    val to = safeAppPath(n.link) ?: return false
    Nav.go(to)
    return true
}

/**
 * One notification: kind icon, title (with "×3" when events were folded into it), body, who and when; unread ones
 * carry a dot. The main area opens the target; the buttons mark it read or unread (and delete it on the page).
 */
val NotificationRow =
    FC<NotificationRowProps>("NotificationRow") { props ->
        val n = props.notification
        val info = kindInfo(n.kind)
        val unread = n.readAt == null
        li {
            className = cx("notifications-row", if (unread) "notifications-row--unread" else null)
            asDynamic()["data-testid"] = "notification"
            asDynamic()["data-id"] = n.id
            asDynamic()["data-kind"] = n.kind.value
            asDynamic()["data-unread"] = unread.toString()
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("notifications-row-main")
                asDynamic()["data-testid"] = "notification-open"
                onClick = {
                    openNotification(n)
                    props.onOpened?.invoke()
                }
                span {
                    className = cx("notifications-row-icon")
                    Icon {
                        name = info.icon
                        size = 16
                    }
                }
                span {
                    className = cx("notifications-row-text")
                    span {
                        className = cx("notifications-row-title")
                        if (unread) {
                            span {
                                className = cx("sr-only")
                                +t("notifications.unread-sr", "Unread: ")
                            }
                        }
                        +n.title
                        if (n.count > 1) {
                            span {
                                className = cx("notifications-row-count")
                                asDynamic()["data-testid"] = "notification-count"
                                title = t("notifications.folded", "{n} events", "n" to n.count.toString())
                                +"×${n.count}"
                            }
                        }
                    }
                    if (n.body.isNotBlank()) {
                        span {
                            className = cx("notifications-row-body")
                            +n.body
                        }
                    }
                    span {
                        className = cx("notifications-row-meta")
                        +listOfNotNull(info.label, n.actor?.name, Format.dateTime(Format.epochSeconds(n.updatedAt))).joinToString(" · ")
                    }
                }
                if (unread) span { className = cx("notifications-row-dot") }
            }
            div {
                className = cx("notifications-row-actions")
                IconButton {
                    icon = if (unread) IconName.Check else IconName.Mail
                    label =
                        if (unread) {
                            t("notifications.mark-read", "Mark as read")
                        } else {
                            t("notifications.mark-unread", "Mark as unread")
                        }
                    size = ButtonSize.Sm
                    testId = if (unread) "notification-mark-read" else "notification-mark-unread"
                    onClick = { Inbox.setRead(n, unread) }
                }
                if (props.deletable == true) {
                    IconButton {
                        icon = IconName.Trash
                        label = t("notifications.delete", "Delete notification")
                        size = ButtonSize.Sm
                        testId = "notification-delete"
                        onClick = { Inbox.delete(n) }
                    }
                }
            }
        }
    }

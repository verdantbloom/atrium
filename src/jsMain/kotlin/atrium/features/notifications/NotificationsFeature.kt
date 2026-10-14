package atrium.features.notifications

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SettingsTab
import atrium.app.TopBarItem
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `notifications`: in-app notifications (spec `features/notifications.md`): the top-bar bell with the
 * unread count (live over realtime) and its panel, the `/notifications` page (filters, mark read, mark all, clear),
 * and Settings › Notifications (per-kind preferences for the app and the personal webhook, the webhook with its
 * secret, test delivery and status). The server offers no e-mail channel.
 */
object NotificationsFeature : Feature {
    override val id = "notifications"
    override val usesServerApi = true

    override val routes = listOf(RouteDef("/notifications", "Notifications", NotificationsPage))

    override val topBarItems = listOf(TopBarItem("notifications.bell", NotificationsBell, order = 80))

    override val settingsTabs = listOf(SettingsTab("notifications", "Notifications", IconName.Bell, PreferencesTab, order = 30))

    override val commands =
        listOf(
            Command("notifications.open", "Show notifications", { InboxPanel.open() }, IconName.Bell, listOf("inbox", "bell", "unread")),
            Command("notifications.read-all", "Mark all notifications read", { Inbox.markAllRead() }, IconName.Check, listOf("inbox")),
        )

    override fun onSignedIn(me: Me) {
        Inbox.start()
    }

    override fun onSignedOut() {
        InboxPanel.close()
        Inbox.stop()
    }
}

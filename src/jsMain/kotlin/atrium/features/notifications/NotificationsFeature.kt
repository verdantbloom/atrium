package atrium.features.notifications

import atrium.app.Feature

/**
 * Feature `notifications`: in-app notifications (spec `features/notifications.md`): the top-bar bell with an
 * unread count, the notification list, per-kind preferences and the personal webhook (settings tab).
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object NotificationsFeature : Feature {
    override val id = "notifications"
    override val usesServerApi = false
}

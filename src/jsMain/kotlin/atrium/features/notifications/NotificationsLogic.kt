package atrium.features.notifications

import atrium.core.server.Notification
import atrium.core.server.NotificationChannels
import atrium.core.server.NotificationChannelsUpdate
import atrium.core.server.NotificationKind
import atrium.core.server.NotificationPreferences
import atrium.core.server.NotificationPreferencesUpdate
import atrium.core.server.UserWebhook
import atrium.core.ui.IconName
import kotlin.js.Date

/** Which notifications a list shows (`GET /notifications?unread=&kind=`). */
data class FeedFilter(
    val unreadOnly: Boolean = false,
    val kinds: Set<NotificationKind> = emptySet(),
) {
    fun matches(n: Notification): Boolean = (!unreadOnly || n.readAt == null) && (kinds.isEmpty() || n.kind in kinds)
}

/** A loaded list of notifications: newest first by `updatedAt`, then `id` (notifications.md, NOTIF-4). */
data class FeedState(
    val items: List<Notification> = emptyList(),
    val nextCursor: String? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: atrium.core.server.ApiProblem? = null,
) {
    val hasMore: Boolean get() = nextCursor != null
}

/** Pure changes to a [FeedState] from realtime events and own actions. HTTP stays the source of truth. */
object Feed {
    private fun ms(iso: String?): Double = if (iso.isNullOrEmpty()) 0.0 else Date.parse(iso).let { if (it.isNaN()) 0.0 else it }

    /** The list order: `updatedAt` descending, ties by `id` descending (ids are UUIDv7, so they sort by time). */
    val order: Comparator<Notification> =
        Comparator { a, b ->
            val t = ms(b.updatedAt).compareTo(ms(a.updatedAt))
            if (t != 0) t else b.id.compareTo(a.id)
        }

    /**
     * `notification.created`: a new notification, or an event folded into one (same id, higher `count`): it moves to
     * the top. Not shown when [filter] excludes it, or when it would sort below the last loaded item while more pages
     * remain (it arrives with those pages).
     */
    fun upsert(
        state: FeedState,
        n: Notification,
        filter: FeedFilter,
    ): FeedState {
        val rest = state.items.filter { it.id != n.id }
        if (!filter.matches(n)) return state.copy(items = rest)
        val last = rest.lastOrNull()
        if (state.hasMore && last != null && order.compare(n, last) > 0) return state.copy(items = rest)
        return state.copy(items = (rest + n).sortedWith(order))
    }

    /** Replace a notification in place (the answer of a `PATCH`), keeping the order. */
    fun replace(
        state: FeedState,
        n: Notification,
        filter: FeedFilter,
    ): FeedState =
        if (!filter.matches(n)) {
            state.copy(items = state.items.filter { it.id != n.id })
        } else {
            state.copy(items = state.items.map { if (it.id == n.id) n else it })
        }

    /** `notification.changed`: marked read (`readAt` set) or unread (`readAt: null`). */
    fun changed(
        state: FeedState,
        id: String,
        readAt: String?,
        filter: FeedFilter,
    ): FeedState {
        val next = state.items.map { if (it.id == id) it.copy(readAt = readAt) else it }
        return state.copy(items = next.filter { it.id != id || filter.matches(it) })
    }

    fun deleted(
        state: FeedState,
        id: String,
    ): FeedState = state.copy(items = state.items.filter { it.id != id })

    /** `notifications.read_all`: every unread notification with `updatedAt` ≤ [before] is now read. */
    fun readAll(
        state: FeedState,
        readAt: String,
        before: String?,
        filter: FeedFilter,
    ): FeedState {
        val limit = if (before == null) Double.MAX_VALUE else ms(before)
        val next = state.items.map { if (it.readAt == null && ms(it.updatedAt) <= limit) it.copy(readAt = readAt) else it }
        return state.copy(items = next.filter { filter.matches(it) })
    }

    /** `notifications.cleared`: the read ones (`scope=read`) or all of them are gone. */
    fun cleared(
        state: FeedState,
        scope: String,
    ): FeedState = state.copy(items = if (scope == "all") emptyList() else state.items.filter { it.readAt == null })

    /**
     * How the unread count changes with a `notification.created` event: a new notification (`count` 1) adds one; an
     * event folded into an existing one leaves it, because only unread notifications absorb events (rule 4).
     */
    fun unreadDelta(n: Notification): Int = if (n.readAt == null && n.count <= 1) 1 else 0
}

/** The badge text: nothing at 0, then the count, "99+" above 99 (`unreadCount` itself stops counting at 1000). */
fun badgeText(unread: Int): String? =
    when {
        unread <= 0 -> null
        unread > 99 -> "99+"
        else -> unread.toString()
    }

/** "999+" where the server stopped counting (1000), else the exact number. */
fun unreadText(unread: Int): String = if (unread >= 1000) "999+" else unread.toString()

/** What the UI says about each kind; [feature] hides the preference row while that instance feature is off. */
data class KindInfo(
    val kind: NotificationKind,
    val label: String,
    val description: String,
    val icon: IconName,
    val feature: String? = null,
    val adminOnly: Boolean = false,
    /** Webhook forwarding can't be turned on (rule 6: `webhook_disabled`). */
    val noWebhook: Boolean = false,
)

val KINDS: List<KindInfo> =
    listOf(
        KindInfo(NotificationKind.ReplyCompleted, "Finished replies", "A reply finished while Atrium wasn't open.", IconName.Bot),
        KindInfo(NotificationKind.Mention, "Mentions", "Someone mentioned you in a channel.", IconName.Hash, feature = "channels"),
        KindInfo(
            NotificationKind.ChannelReply,
            "Thread replies",
            "Someone replied in a channel thread you take part in.",
            IconName.Prompt,
            feature = "channels",
        ),
        KindInfo(NotificationKind.Share, "Shares", "Someone gave you access to a chat, note, prompt or other item.", IconName.Share),
        KindInfo(
            NotificationKind.CalendarReminder,
            "Calendar reminders",
            "An event reminder is due.",
            IconName.Calendar,
            feature = "calendar",
        ),
        KindInfo(
            NotificationKind.AutomationCompleted,
            "Automation runs",
            "An automation finished a run and asks to tell you.",
            IconName.Check,
            feature = "automations",
        ),
        KindInfo(
            NotificationKind.AutomationFailed,
            "Automation failures",
            "An automation run failed, or the automation was paused.",
            IconName.Alert,
            feature = "automations",
        ),
        KindInfo(
            NotificationKind.WebhookDisabled,
            "Webhook turned off",
            "Your webhook was turned off after deliveries kept failing.",
            IconName.Link,
            noWebhook = true,
        ),
        KindInfo(
            NotificationKind.System,
            "System notices",
            "Notices for admins, such as an event webhook that was turned off.",
            IconName.Shield,
            adminOnly = true,
        ),
    )

fun kindInfo(kind: NotificationKind): KindInfo =
    KINDS.firstOrNull { it.kind == kind } ?: KindInfo(kind, kind.value.replace('_', ' '), "", IconName.Bell)

/** The preference entry of [kind] (keys are the kind in camelCase). */
fun NotificationPreferences.of(kind: NotificationKind): NotificationChannels? =
    when (kind) {
        NotificationKind.ReplyCompleted -> replyCompleted
        NotificationKind.Mention -> mention
        NotificationKind.ChannelReply -> channelReply
        NotificationKind.Share -> share
        NotificationKind.CalendarReminder -> calendarReminder
        NotificationKind.AutomationCompleted -> automationCompleted
        NotificationKind.AutomationFailed -> automationFailed
        NotificationKind.WebhookDisabled -> webhookDisabled
        NotificationKind.System -> system
        else -> null
    }

/** A merge patch that changes one switch of one kind (NOTIF-16); null for an unknown kind. */
fun preferencePatch(
    kind: NotificationKind,
    inApp: Boolean? = null,
    webhook: Boolean? = null,
): NotificationPreferencesUpdate? {
    val c = NotificationChannelsUpdate(inApp = inApp, webhook = webhook)
    return when (kind) {
        NotificationKind.ReplyCompleted -> NotificationPreferencesUpdate(replyCompleted = c)
        NotificationKind.Mention -> NotificationPreferencesUpdate(mention = c)
        NotificationKind.ChannelReply -> NotificationPreferencesUpdate(channelReply = c)
        NotificationKind.Share -> NotificationPreferencesUpdate(share = c)
        NotificationKind.CalendarReminder -> NotificationPreferencesUpdate(calendarReminder = c)
        NotificationKind.AutomationCompleted -> NotificationPreferencesUpdate(automationCompleted = c)
        NotificationKind.AutomationFailed -> NotificationPreferencesUpdate(automationFailed = c)
        NotificationKind.WebhookDisabled -> NotificationPreferencesUpdate(webhookDisabled = c)
        NotificationKind.System -> NotificationPreferencesUpdate(system = c)
        else -> null
    }
}

/** The same preferences with one switch changed (shown at once, before the server answers). */
fun NotificationPreferences.with(
    kind: NotificationKind,
    inApp: Boolean? = null,
    webhook: Boolean? = null,
): NotificationPreferences {
    val old = of(kind) ?: return this
    val c = NotificationChannels(inApp = inApp ?: old.inApp, webhook = webhook ?: old.webhook)
    return when (kind) {
        NotificationKind.ReplyCompleted -> copy(replyCompleted = c)
        NotificationKind.Mention -> copy(mention = c)
        NotificationKind.ChannelReply -> copy(channelReply = c)
        NotificationKind.Share -> copy(share = c)
        NotificationKind.CalendarReminder -> copy(calendarReminder = c)
        NotificationKind.AutomationCompleted -> copy(automationCompleted = c)
        NotificationKind.AutomationFailed -> copy(automationFailed = c)
        NotificationKind.WebhookDisabled -> copy(webhookDisabled = c)
        NotificationKind.System -> copy(system = c)
        else -> this
    }
}

/**
 * Checks a webhook URL before it is sent (rule 9: `http(s)`, at most 2048 characters, no user info or fragment).
 * Returns the problem, or null. The server still checks the address.
 */
fun webhookUrlProblem(url: String): String? {
    val u = url.trim()
    if (u.isEmpty()) return "Enter the address of your receiver."
    if (u.length > 2048) return "At most 2048 characters."
    val m = Regex("^(https?)://([^/?#]*)([^#]*)(#.*)?$", RegexOption.IGNORE_CASE).find(u) ?: return "Use an http:// or https:// address."
    val authority = m.groupValues[2]
    if (authority.isEmpty()) return "The address needs a host name."
    if ('@' in authority) return "Leave out the user name and password."
    if (m.groupValues[4].isNotEmpty()) return "Leave out the #fragment."
    return null
}

/** Why the server turned the webhook off, in words; null while it is on (or the user turned it off). */
fun disabledText(w: UserWebhook): String? =
    when (w.disabledReason) {
        null -> null
        "failures" -> "Turned off after ${w.consecutiveFailures} failed deliveries in a row. Fix the receiver and turn it on again."
        "gone" -> "Turned off because the receiver answered 410 Gone. Turn it on again when it is back."
        else -> "Turned off by the server (${w.disabledReason})."
    }

/** The message for a 422 on the webhook URL (codes of rule 9). */
fun webhookFieldText(
    code: String?,
    message: String?,
): String =
    when (code) {
        "address_not_allowed" -> "Atrium can't send to this address: personal webhooks reach public addresses only."
        "unresolvable" -> "This host name doesn't resolve."
        else -> message?.takeIf { it.isNotBlank() } ?: "This address can't be used."
    }

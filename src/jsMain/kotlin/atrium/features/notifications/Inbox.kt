package atrium.features.notifications

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Notification
import atrium.core.server.NotificationReadAll
import atrium.core.server.NotificationUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.toastError
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One list of notifications (the bell's panel, the page) with its [filter], loaded page by page and kept current by
 * the realtime events that [Inbox] passes to every live feed.
 */
class NotificationFeed(
    val filter: FeedFilter,
    private val pageSize: Int = 20,
) : Store<FeedState>(FeedState()) {
    private var job: Job? = null

    fun reload() {
        job?.cancel()
        update { it.copy(loading = true, error = null) }
        job = AppScope.launch { load(null) }
    }

    fun loadMore() {
        val s = value
        if (s.loading || s.nextCursor == null) return
        set(s.copy(loading = true, error = null))
        job = AppScope.launch { load(s.nextCursor) }
    }

    private suspend fun load(cursor: String?) {
        try {
            val page =
                Server.notifications.listNotifications(
                    cursor = cursor,
                    limit = pageSize,
                    unread = if (filter.unreadOnly) true else null,
                    kind = filter.kinds.takeIf { it.isNotEmpty() }?.toList(),
                )
            Inbox.setUnread(page.unreadCount)
            update { s ->
                val base = if (cursor == null) emptyList() else s.items
                val seen = base.map { it.id }.toMutableSet()
                s.copy(
                    items = base + page.items.filter { seen.add(it.id) },
                    nextCursor = page.nextCursor,
                    loading = false,
                    loaded = true,
                    error = null,
                )
            }
        } catch (e: ApiProblem) {
            update { it.copy(loading = false, error = e) }
        }
    }

    internal fun apply(transform: (FeedState) -> FeedState) = update(transform)
}

/** What the bell shows: the unread count (live) and whether it is known yet. */
data class InboxState(
    val unread: Int = 0,
    val known: Boolean = false,
)

/**
 * The signed-in user's notifications: the unread count for the bell, kept live over realtime (`notification.*`,
 * `notifications.*` on `user:<me>`), the feeds on screen, and the actions (mark read, mark all, delete, clear).
 */
object Inbox : Store<InboxState>(InboxState()) {
    /** The bell's panel: the latest notifications, read or not. */
    val panel = NotificationFeed(FeedFilter(), pageSize = 15)

    private val feeds = mutableListOf<NotificationFeed>(panel)
    private var offs: List<() -> Unit> = emptyList()
    private var countJob: Job? = null

    /** Listeners for new notifications (the webhook section reloads on `webhook_disabled`). */
    private val createdListeners = mutableListOf<(Notification) -> Unit>()

    fun start() {
        stop()
        offs =
            listOf(
                Realtime.on(RealtimeEvents.NotificationCreated) { n, _ ->
                    update { it.copy(unread = it.unread + Feed.unreadDelta(n)) }
                    each { f -> f.apply { Feed.upsert(it, n, f.filter) } }
                    createdListeners.toList().forEach { it(n) }
                },
                Realtime.on(RealtimeEvents.NotificationChanged) { d, _ ->
                    each { f -> f.apply { Feed.changed(it, d.notificationId, d.readAt, f.filter) } }
                    refreshCount()
                },
                Realtime.on(RealtimeEvents.NotificationDeleted) { d, _ ->
                    each { f -> f.apply { Feed.deleted(it, d.notificationId) } }
                    refreshCount()
                },
                Realtime.on(RealtimeEvents.NotificationsReadAll) { d, _ ->
                    val at = d.readAt ?: return@on refreshCount()
                    each { f -> f.apply { Feed.readAll(it, at, d.before, f.filter) } }
                    refreshCount()
                },
                Realtime.on(RealtimeEvents.NotificationsCleared) { d, _ ->
                    each { f -> f.apply { Feed.cleared(it, d.scope) } }
                    refreshCount()
                },
                // Events are not replayed after a reconnect: fetch again what is shown.
                Realtime.onReconnect { each { it.reload() } },
            )
        panel.reload()
    }

    fun stop() {
        offs.forEach { it() }
        offs = emptyList()
        countJob?.cancel()
        panel.set(FeedState())
        set(InboxState())
    }

    private fun each(action: (NotificationFeed) -> Unit) = feeds.toList().forEach(action)

    /** Keep [feed] current while it is on screen; returns the function that stops it. */
    fun attach(feed: NotificationFeed): () -> Unit {
        feeds += feed
        return { feeds -= feed }
    }

    fun onCreated(listener: (Notification) -> Unit): () -> Unit {
        createdListeners += listener
        return { createdListeners -= listener }
    }

    internal fun setUnread(n: Int) = set(InboxState(unread = n, known = true))

    /** Ask the server for the unread count (after events that change it in ways a list can't tell). */
    fun refreshCount() {
        countJob?.cancel()
        countJob =
            AppScope.launch {
                delay(150)
                try {
                    setUnread(Server.notifications.listNotifications(limit = 1).unreadCount)
                } catch (_: ApiProblem) {
                    // The next event or reload tries again.
                }
            }
    }

    /** Mark one notification read or unread (NOTIF-5); the change shows at once. */
    fun setRead(
        n: Notification,
        read: Boolean,
    ) {
        if ((n.readAt != null) == read) return
        val stamp = if (read) kotlin.js.Date().toISOString() else null
        each { f -> f.apply { Feed.changed(it, n.id, stamp, f.filter) } }
        update { it.copy(unread = (it.unread + if (read) -1 else 1).coerceAtLeast(0)) }
        AppScope.launch {
            try {
                val saved = Server.notifications.updateNotification(n.id, NotificationUpdate(read = read))
                each { f -> f.apply { Feed.replace(it, saved, f.filter) } }
            } catch (e: ApiProblem) {
                toastError(e)
                each { it.reload() }
            }
            refreshCount()
        }
    }

    /** Mark every unread notification read (NOTIF-6). */
    fun markAllRead() {
        AppScope.launch {
            try {
                val r = Server.notifications.markAllNotificationsRead(NotificationReadAll())
                each { f -> f.apply { Feed.readAll(it, r.readAt, r.readAt, f.filter) } }
            } catch (e: ApiProblem) {
                toastError(e)
            }
            refreshCount()
        }
    }

    fun delete(n: Notification) {
        each { f -> f.apply { Feed.deleted(it, n.id) } }
        if (n.readAt == null) update { it.copy(unread = (it.unread - 1).coerceAtLeast(0)) }
        AppScope.launch {
            try {
                Server.notifications.deleteNotification(n.id)
            } catch (e: ApiProblem) {
                if (!e.isNotFound) toastError(e)
            }
            refreshCount()
        }
    }

    /** Delete the read notifications, or all with [all] (NOTIF-7). */
    suspend fun clear(all: Boolean) {
        Server.notifications.deleteNotifications(confirm = true, scope = if (all) "all" else "read")
        each { f -> f.apply { Feed.cleared(it, if (all) "all" else "read") } }
        refreshCount()
    }
}

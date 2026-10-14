package atrium.features.channels

import atrium.core.realtime.ChannelChangedData
import atrium.core.realtime.ChannelMessageData
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvent
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.ChannelReadState
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class DirectoryState(
    /** Active channels the caller can read, newest activity first. */
    val channels: List<Channel> = emptyList(),
    val loaded: Boolean = false,
    val error: ApiProblem? = null,
) {
    val unread: Int get() = channels.sumOf { it.unreadCount }.coerceAtMost(ChannelsLogic.COUNT_CAP)
    val mentions: Int get() = channels.sumOf { it.mentionCount }.coerceAtMost(ChannelsLogic.COUNT_CAP)

    fun byId(id: String): Channel? = channels.firstOrNull { it.id == id }
}

/**
 * The channels the signed-in user can read, with their unread and mention counts (the sidebar tab and its badge).
 *
 * Rule 16: the server sends `channel.unread_changed` only when the user's own marker moves or they are mentioned, so
 * the directory subscribes to the `channel:<id>` topics of the channels it lists, counts `channel.message_created`
 * by others itself, and refetches `GET /channels` after reconnecting.
 */
object ChannelDirectory : Store<DirectoryState>(DirectoryState()) {
    /** At most this many channel topics are followed for counts (a connection may hold 200 subscriptions). */
    private const val MAX_TOPICS = 100

    private val offs = mutableListOf<() -> Unit>()
    private val topics = mutableMapOf<String, () -> Unit>()
    private var me: String? = null
    private var job: Job? = null

    /** The channel whose page is open and visible: its new messages are read, not counted. */
    var reading: String? = null

    val enabled: Boolean get() = Auth.feature("channels") && Auth.can("features.channels")

    fun start(userId: String) {
        stop()
        me = userId
        if (!enabled) return
        offs +=
            Realtime.on(RealtimeEvents.ChannelUnreadChanged) { d, _ ->
                update { s ->
                    s.copy(
                        channels =
                            s.channels.map {
                                if (it.id == d.channelId) {
                                    it.copy(
                                        unreadCount = d.unreadCount,
                                        mentionCount = d.mentionCount,
                                        lastReadMessageId = d.lastReadMessageId,
                                    )
                                } else {
                                    it
                                }
                            },
                    )
                }
                // A mention in a channel not listed yet (just shared with us): pick it up.
                if (value.loaded && value.byId(d.channelId) == null) reload()
            }
        offs += Realtime.onReconnect { reload() }
        offs +=
            Realtime.onTopicEnded { ended ->
                val id = ended.topic.removePrefix("channel:")
                if (ended.topic.startsWith("channel:") && topics.containsKey(id)) remove(id)
            }
        reload()
    }

    fun stop() {
        job?.cancel()
        for (off in offs) off()
        offs.clear()
        for (off in topics.values) off()
        topics.clear()
        reading = null
        set(DirectoryState())
    }

    fun reload() {
        if (!enabled) return
        job?.cancel()
        job =
            AppScope.launch {
                try {
                    val list =
                        Paging.all(maxPages = 5) { c ->
                            Server.channels.listChannels(cursor = c, limit = 100, sort = "-lastMessageAt")
                        }
                    set(DirectoryState(channels = list, loaded = true))
                    syncTopics()
                } catch (e: ApiProblem) {
                    update { it.copy(loaded = true, error = e) }
                }
            }
    }

    /** A channel created, opened or changed here: put the server's copy in the list (archived ones leave it). */
    fun upsert(channel: Channel) {
        if (channel.archived) {
            remove(channel.id)
            return
        }
        update { s ->
            val rest = s.channels.filterNot { it.id == channel.id }
            s.copy(channels = (rest + channel).sortedByDescending { ChannelsLogic.activityKey(it) })
        }
        syncTopics()
    }

    fun remove(id: String) {
        update { s -> s.copy(channels = s.channels.filterNot { it.id == id }) }
        topics.remove(id)?.invoke()
    }

    /** The answer of `PUT /read` (or `channel.unread_changed`). */
    fun applyRead(read: ChannelReadState) {
        update { s ->
            s.copy(
                channels =
                    s.channels.map {
                        if (it.id == read.channelId) {
                            it.copy(
                                unreadCount = read.unreadCount,
                                mentionCount = read.mentionCount,
                                lastReadMessageId = read.lastReadMessageId,
                            )
                        } else {
                            it
                        }
                    },
            )
        }
    }

    private fun syncTopics() {
        val wanted =
            value.channels
                .take(MAX_TOPICS)
                .map { it.id }
                .toSet()
        for (id in topics.keys.toList()) if (id !in wanted) topics.remove(id)?.invoke()
        for (id in wanted) if (id !in topics) topics[id] = Realtime.subscribe("channel:$id") { e -> onEvent(id, e) }
    }

    private fun onEvent(
        id: String,
        e: RealtimeEvent,
    ) {
        when (e.event) {
            RealtimeEvents.ChannelMessageCreated.name -> {
                val data = runCatching { e.decode(ChannelMessageData.serializer()) }.getOrNull() ?: return
                update { s ->
                    s.copy(
                        channels =
                            s.channels
                                .map { c ->
                                    when {
                                        c.id != id -> c
                                        reading == id -> c.copy(lastMessageAt = data.message.createdAt)
                                        else -> ChannelsLogic.countAfterCreate(c, data.message, me)
                                    }
                                }.sortedByDescending { ChannelsLogic.activityKey(it) },
                    )
                }
            }

            RealtimeEvents.ChannelChanged.name -> {
                val d = runCatching { e.decode(ChannelChangedData.serializer()) }.getOrNull() ?: return
                if (d.archived == true) {
                    remove(id)
                    return
                }
                update { s ->
                    s.copy(
                        channels =
                            s.channels.map { c ->
                                if (c.id != id) {
                                    c
                                } else {
                                    c.copy(
                                        name = d.name ?: c.name,
                                        description = d.description ?: c.description,
                                        version = d.version ?: c.version,
                                    )
                                }
                            },
                    )
                }
            }

            RealtimeEvents.ChannelDeleted.name -> {
                remove(id)
            }

            else -> {}
        }
    }
}

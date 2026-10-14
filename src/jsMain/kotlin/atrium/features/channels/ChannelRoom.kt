package atrium.features.channels

import atrium.core.js.browser
import atrium.core.js.clearTimeout
import atrium.core.js.setTimeout
import atrium.core.realtime.ChannelChangedData
import atrium.core.realtime.ChannelMessageData
import atrium.core.realtime.ChannelMessageDeletedData
import atrium.core.realtime.ChannelMessageDeltaData
import atrium.core.realtime.ChannelReactionChangedData
import atrium.core.realtime.ChannelTypingData
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvent
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.ChannelAttachment
import atrium.core.server.ChannelAuthor
import atrium.core.server.ChannelMentions
import atrium.core.server.ChannelMentionsModelsItem
import atrium.core.server.ChannelMessage
import atrium.core.server.ChannelMessageCreate
import atrium.core.server.ChannelMessageStatus
import atrium.core.server.ChannelMessageUpdate
import atrium.core.server.ChannelReaction
import atrium.core.server.ChannelReadUpdate
import atrium.core.server.Ids
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.server.UserRef
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.js.Date

/** The thread side panel: a top-level message and its replies, oldest first. */
data class ThreadState(
    val parentId: String,
    val parent: ChannelMessage? = null,
    val replies: List<ChannelMessage> = emptyList(),
    val loading: Boolean = true,
    val error: ApiProblem? = null,
    /** The top-level message was removed while the thread was open. */
    val gone: Boolean = false,
)

data class RoomState(
    val channel: Channel? = null,
    val loading: Boolean = true,
    val error: ApiProblem? = null,
    /** Top-level messages, oldest first. */
    val messages: List<ChannelMessage> = emptyList(),
    val hasOlder: Boolean = false,
    val loadingOlder: Boolean = false,
    /** Where the "New" divider goes (set when the channel opens, kept while it stays open). */
    val firstUnreadId: String? = null,
    val thread: ThreadState? = null,
    /** Pinned messages, newest pin first; null until asked for. */
    val pins: List<ChannelMessage>? = null,
    val typing: List<TypingEntry> = emptyList(),
    /** Model replies being written, by reply id: the thread they are in and the model's name. */
    val streaming: Map<String, Pair<String, String>> = emptyMap(),
    /** Sent but not confirmed yet. */
    val pending: Set<String> = emptySet(),
    /** Sends that failed, by message id: why. */
    val failed: Map<String, String> = emptyMap(),
    /** Why the channel went away while open: `deleted`, `access_revoked`, `feature_disabled`, `not_found`. */
    val ended: String? = null,
)

/** A message the user is sending: kept to retry it with the same id and body. */
private data class Outgoing(
    val body: ChannelMessageCreate,
    val at: Double,
)

/**
 * One open channel: its messages, the open thread, pins, typing, read marker and every action, kept live over the
 * `channel:<id>` topic (rules 5-17). The page creates one per channel and calls [open] / the returned close.
 */
class ChannelRoom(
    val channelId: String,
    val me: UserRef,
) : Store<RoomState>(RoomState()) {
    private val offs = mutableListOf<() -> Unit>()
    private val outgoing = mutableMapOf<String, Outgoing>()
    private var readJob: Job? = null
    private var lastTypingAt = 0.0
    private var typingTimer: Int? = null
    private var closed = false

    /** After "Mark unread" the marker stays where the user put it while the channel stays open. */
    private var holdRead = false

    private val topic get() = "channel:$channelId"

    /** Subscribe and load. Returns the function that closes the room. */
    fun open(): () -> Unit {
        offs += Realtime.subscribe(topic) { e -> onEvent(e) }
        offs += Realtime.onReconnect { catchUp() }
        offs +=
            Realtime.onTopicEnded { ended ->
                if (ended.topic == topic) update { it.copy(ended = ended.reason) }
            }
        AppScope.launch { load() }
        return ::close
    }

    private fun close() {
        closed = true
        for (off in offs) off()
        offs.clear()
        readJob?.cancel()
        typingTimer?.let { clearTimeout(it) }
    }

    // ---------------------------------------------------------------------------------------------- loading

    suspend fun load() {
        try {
            val channel = Server.channels.getChannel(channelId)
            val page = Server.channels.listChannelMessages(channelId, limit = PAGE)
            val messages = page.items.reversed()
            ChannelDirectory.upsert(channel)
            update {
                it.copy(
                    channel = channel,
                    loading = false,
                    error = null,
                    messages = ChannelsLogic.merge(it.messages, messages),
                    hasOlder = page.nextCursor != null,
                    firstUnreadId = ChannelsLogic.firstUnread(messages, channel.lastReadMessageId, me.id, channel.unreadCount),
                )
            }
        } catch (e: ApiProblem) {
            update { it.copy(loading = false, error = e) }
        }
    }

    fun loadOlder() {
        val s = value
        val oldest = s.messages.firstOrNull { it.id !in s.pending } ?: return
        if (s.loadingOlder || !s.hasOlder) return
        update { it.copy(loadingOlder = true) }
        AppScope.launch {
            try {
                val page = Server.channels.listChannelMessages(channelId, limit = PAGE, before = oldest.id)
                update {
                    it.copy(
                        messages = ChannelsLogic.merge(it.messages, page.items),
                        hasOlder = page.nextCursor != null,
                        loadingOlder = false,
                    )
                }
            } catch (e: ApiProblem) {
                update { it.copy(loadingOlder = false) }
                toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    /** After a reconnect: the channel, the newest page (merged, or replacing a list with a gap), the thread, pins. */
    private fun catchUp() {
        if (closed || value.ended != null) return
        AppScope.launch {
            try {
                val channel = Server.channels.getChannel(channelId)
                val page = Server.channels.listChannelMessages(channelId, limit = PAGE)
                val fresh = page.items.reversed()
                update { s ->
                    val newestKnown = s.messages.lastOrNull { it.id !in s.pending }?.id
                    val gap = newestKnown != null && fresh.isNotEmpty() && fresh.first().id > newestKnown && page.nextCursor != null
                    val local = s.messages.filter { it.id in s.pending }
                    s.copy(
                        channel = channel,
                        messages = if (gap) ChannelsLogic.merge(local, fresh) else ChannelsLogic.merge(s.messages, fresh),
                        hasOlder = if (gap) true else s.hasOlder,
                    )
                }
                value.thread?.let { loadThread(it.parentId) }
                if (value.pins != null) loadPins()
            } catch (e: ApiProblem) {
                if (e.status == 404) update { it.copy(ended = "not_found") }
            }
        }
    }

    fun refreshChannel() {
        AppScope.launch {
            try {
                val channel = Server.channels.getChannel(channelId)
                update { it.copy(channel = channel) }
                ChannelDirectory.upsert(channel)
            } catch (e: ApiProblem) {
                if (e.status == 404) update { it.copy(ended = "not_found") }
            }
        }
    }

    fun setChannel(channel: Channel) {
        update { it.copy(channel = channel) }
        ChannelDirectory.upsert(channel)
    }

    // ---------------------------------------------------------------------------------------------- thread

    fun openThread(parentId: String) {
        if (value.thread?.parentId == parentId) return
        update { it.copy(thread = ThreadState(parentId, parent = it.messages.firstOrNull { m -> m.id == parentId })) }
        AppScope.launch { loadThread(parentId) }
    }

    fun closeThread() = update { it.copy(thread = null) }

    private suspend fun loadThread(parentId: String) {
        try {
            val parent = Server.channels.getChannelMessage(channelId, parentId)
            val replies =
                Paging.all(maxPages = 10) { c -> Server.channels.listChannelMessageReplies(channelId, parentId, cursor = c, limit = 100) }
            update { s ->
                val t = s.thread
                if (t?.parentId != parentId) {
                    s
                } else {
                    val local = t.replies.filter { it.id in s.pending }
                    s.copy(thread = t.copy(parent = parent, replies = ChannelsLogic.merge(local, replies), loading = false, error = null))
                }
            }
        } catch (e: ApiProblem) {
            update { s -> if (s.thread?.parentId == parentId) s.copy(thread = s.thread.copy(loading = false, error = e)) else s }
        }
    }

    // ---------------------------------------------------------------------------------------------- pins

    fun loadPins() {
        AppScope.launch {
            try {
                val pins = Server.channels.listChannelPins(channelId).items
                update { it.copy(pins = pins) }
            } catch (e: ApiProblem) {
                toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    fun setPinned(
        message: ChannelMessage,
        pinned: Boolean,
    ) {
        AppScope.launch {
            try {
                val m =
                    if (pinned) {
                        Server.channels.pinChannelMessage(
                            channelId,
                            message.id,
                        )
                    } else {
                        Server.channels.unpinChannelMessage(channelId, message.id)
                    }
                applyMessage(m)
                toast(if (pinned) "Pinned to the channel" else "Unpinned", ToastKind.Ok)
            } catch (e: ApiProblem) {
                toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------- posting

    /**
     * Send a message (a reply when [parentId] is set). It shows at once under a client-made UUIDv7 id (rule 6), which
     * also makes a retry safe. Returns the stored message, or null when it failed (the row offers to retry).
     */
    suspend fun send(
        content: String,
        attachments: List<ChannelAttachment>,
        parentId: String?,
        picks: List<MentionPick>,
    ): ChannelMessage? {
        val id = Ids.uuid7()
        val body =
            ChannelMessageCreate(
                id = id,
                content = content,
                attachments = attachments.map { it.fileId }.ifEmpty { null },
                parentId = parentId,
            )
        val now = Date()
        val local =
            ChannelMessage(
                id = id,
                channelId = channelId,
                parentId = parentId,
                author = ChannelAuthor(type = "user", id = me.id, name = me.name, avatarUrl = me.avatarUrl),
                content = content,
                attachments = attachments,
                mentions =
                    ChannelMentions(
                        users = picks.filter { it.kind == "user" }.map { UserRef(it.id, it.name, null) },
                        models = picks.filter { it.kind == "model" }.map { ChannelMentionsModelsItem(it.id, it.name) },
                    ),
                reactions = emptyList(),
                replyCount = 0,
                lastReplyAt = null,
                pinned = false,
                pinnedAt = null,
                pinnedBy = null,
                deleted = false,
                status = ChannelMessageStatus.Complete,
                error = null,
                inReplyToMessageId = null,
                triggeredBy = null,
                runId = null,
                editedAt = null,
                createdAt = now.toISOString(),
                updatedAt = now.toISOString(),
            )
        outgoing[id] = Outgoing(body, Date.now())
        update { s ->
            val withLocal =
                if (parentId == null) {
                    s.copy(messages = ChannelsLogic.upsert(s.messages, local))
                } else if (s.thread?.parentId == parentId) {
                    s.copy(thread = s.thread.copy(replies = ChannelsLogic.upsert(s.thread.replies, local)))
                } else {
                    s
                }
            withLocal.copy(pending = withLocal.pending + id, failed = withLocal.failed - id)
        }
        return post(id)
    }

    /** Send a failed message again (same id and body; a new id when the old one is too old for the server). */
    fun retry(id: String) {
        AppScope.launch { post(id) }
    }

    /** Drop a message that could not be sent. */
    fun discard(id: String) {
        outgoing.remove(id)
        update { s ->
            s.copy(
                messages = ChannelsLogic.remove(s.messages, id),
                thread = s.thread?.copy(replies = ChannelsLogic.remove(s.thread.replies, id)),
                pending = s.pending - id,
                failed = s.failed - id,
            )
        }
    }

    private suspend fun post(id: String): ChannelMessage? {
        val out = outgoing[id] ?: return null
        update { it.copy(pending = it.pending + id, failed = it.failed - id) }
        return try {
            val stored = Server.channels.createChannelMessage(channelId, out.body, idempotencyKey = id)
            outgoing.remove(id)
            update { it.copy(pending = it.pending - id) }
            applyMessage(stored, insert = true)
            stored
        } catch (e: ApiProblem) {
            update { it.copy(failed = it.failed + (id to ChannelsLogic.problemText(e))) }
            null
        }
    }

    // ---------------------------------------------------------------------------------------------- editing

    suspend fun edit(
        message: ChannelMessage,
        content: String,
    ): String? =
        try {
            applyMessage(Server.channels.updateChannelMessage(channelId, message.id, ChannelMessageUpdate(content = content)))
            null
        } catch (e: ApiProblem) {
            ChannelsLogic.problemText(e)
        }

    fun delete(message: ChannelMessage) {
        AppScope.launch {
            try {
                Server.channels.deleteChannelMessage(channelId, message.id)
                // The events say whether it became a tombstone or went away; until then, take it out of view only when
                // nothing keeps it (a reply, or a message without replies).
                if (message.parentId != null || message.replyCount == 0) removeMessage(message.id)
            } catch (e: ApiProblem) {
                if (e.status == 404) removeMessage(message.id) else toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    fun stopReply(message: ChannelMessage) {
        AppScope.launch {
            try {
                applyMessage(Server.channels.stopChannelReply(channelId, message.id))
            } catch (e: ApiProblem) {
                toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------- reactions

    fun toggleReaction(
        message: ChannelMessage,
        emoji: String,
    ) {
        val mine = message.reactions.firstOrNull { it.emoji == emoji }?.reactedByMe == true
        AppScope.launch {
            try {
                val list =
                    if (mine) {
                        Server.channels.removeChannelReaction(channelId, message.id, emoji)
                    } else {
                        Server.channels.addChannelReaction(channelId, message.id, emoji)
                    }
                setReactions(message.id) { list.items }
            } catch (e: ApiProblem) {
                toast(ChannelsLogic.problemText(e), ToastKind.Error)
            }
        }
    }

    /** Names of the people who reacted with [emoji] (oldest first), for the reaction's tooltip. */
    suspend fun reactors(
        message: ChannelMessage,
        emoji: String,
    ): List<String> =
        Server.channels
            .listChannelReactionUsers(channelId, message.id, emoji, limit = 20)
            .items
            .map { it.name }

    // ---------------------------------------------------------------------------------------------- read state

    /**
     * The user has seen these messages (the page is visible): move the read marker forward to the newest of them
     * (rule 15), at most once every half second.
     */
    fun markSeen(ids: List<String>) {
        if (closed || holdRead || value.ended != null) return
        val channel = value.channel ?: return
        val next = ChannelsLogic.nextMarker(channel.lastReadMessageId, ids.filter { it !in value.pending }) ?: return
        readJob?.cancel()
        readJob =
            AppScope.launch {
                delay(400)
                setMarker(next)
            }
    }

    /** "Mark unread": the marker goes back to just before [message] (rule 15 lets it move backwards). */
    fun markUnreadFrom(message: ChannelMessage) {
        val list = value.messages.filter { it.id !in value.pending }
        val i = list.indexOfFirst { it.id == message.id }
        val before = if (i > 0) list[i - 1].id else null
        if (before == null) {
            toast("This is the oldest message loaded; there is nothing to mark before it.", ToastKind.Info)
            return
        }
        readJob?.cancel()
        holdRead = true
        AppScope.launch {
            setMarker(before)
            update { it.copy(firstUnreadId = message.id) }
            toast("Marked as unread", ToastKind.Ok)
        }
    }

    private suspend fun setMarker(id: String) {
        if (closed || value.ended != null) return
        try {
            val read = Server.channels.markChannelRead(channelId, ChannelReadUpdate(lastReadMessageId = id))
            update { s ->
                s.copy(
                    channel =
                        s.channel?.copy(
                            lastReadMessageId = read.lastReadMessageId,
                            unreadCount = read.unreadCount,
                            mentionCount = read.mentionCount,
                        ),
                )
            }
            ChannelDirectory.applyRead(read)
        } catch (e: ApiProblem) {
            if (e.status == 404) update { it.copy(ended = "not_found") }
        }
    }

    // ---------------------------------------------------------------------------------------------- typing

    /** The user typed: tell the others, at most once every 3 seconds (rule 17). */
    fun typing(parentId: String?) {
        val now = Date.now()
        if (now - lastTypingAt < ChannelsLogic.TYPING_PUBLISH_MS) return
        if (value.channel?.archived != false || value.ended != null) return
        lastTypingAt = now
        Realtime.publish(
            topic,
            RealtimeEvents.ChannelTyping.name,
            buildJsonObject {
                put("channelId", channelId)
                if (parentId == null) put("parentId", JsonNull) else put("parentId", parentId)
            },
        )
    }

    private fun pruneTyping() {
        typingTimer = null
        val now = Date.now()
        val live = value.typing.filter { it.untilMs > now }
        update { it.copy(typing = live) }
        live.minOfOrNull { it.untilMs }?.let { next -> typingTimer = setTimeout({ pruneTyping() }, (next - now + 50).toInt()) }
    }

    // ---------------------------------------------------------------------------------------------- events

    /** Put a message the server sent back (an answer or an event) where it belongs. */
    private fun applyMessage(
        m: ChannelMessage,
        insert: Boolean = false,
    ) {
        update { s ->
            val messages =
                if (m.parentId == null) {
                    if (insert) ChannelsLogic.upsert(s.messages, m) else ChannelsLogic.replace(s.messages, m)
                } else {
                    s.messages
                }
            val thread =
                s.thread?.let { t ->
                    when {
                        t.parentId == m.id -> {
                            t.copy(parent = m)
                        }

                        m.parentId == t.parentId -> {
                            t.copy(
                                replies = if (insert) ChannelsLogic.upsert(t.replies, m) else ChannelsLogic.replace(t.replies, m),
                            )
                        }

                        else -> {
                            t
                        }
                    }
                }
            val pins =
                s.pins?.let { list ->
                    val rest = list.filterNot { it.id == m.id }
                    if (m.pinned) (rest + m).sortedByDescending { it.pinnedAt ?: "" } else rest
                }
            val streaming =
                if (ChannelsLogic.isModel(m) && ChannelsLogic.isStreaming(m) && m.parentId != null) {
                    s.streaming + (m.id to (m.parentId to m.author.name))
                } else {
                    s.streaming - m.id
                }
            s.copy(messages = messages, thread = thread, pins = pins, streaming = streaming, pending = s.pending - m.id)
        }
    }

    private fun removeMessage(id: String) {
        update { s ->
            s.copy(
                messages = ChannelsLogic.remove(s.messages, id),
                thread =
                    s.thread?.let { t ->
                        if (t.parentId == id) t.copy(gone = true) else t.copy(replies = ChannelsLogic.remove(t.replies, id))
                    },
                pins = s.pins?.filterNot { it.id == id },
                streaming = s.streaming - id,
            )
        }
    }

    private fun setReactions(
        id: String,
        transform: (List<ChannelReaction>) -> List<ChannelReaction>,
    ) {
        update { s ->
            s.copy(
                messages = ChannelsLogic.withReactions(s.messages, id, transform),
                thread =
                    s.thread?.let { t ->
                        val parent = t.parent?.let { p -> if (p.id == id) p.copy(reactions = transform(p.reactions)) else p }
                        t.copy(parent = parent, replies = ChannelsLogic.withReactions(t.replies, id, transform))
                    },
            )
        }
    }

    /** One event of the `channel:<id>` topic (internal: unit tests feed recorded frames). */
    internal fun onEvent(e: RealtimeEvent) {
        if (closed) return
        try {
            when (e.event) {
                RealtimeEvents.ChannelMessageCreated.name -> {
                    applyMessage(e.decode(ChannelMessageData.serializer()).message, insert = true)
                }

                RealtimeEvents.ChannelMessageUpdated.name -> {
                    applyMessage(e.decode(ChannelMessageData.serializer()).message)
                }

                RealtimeEvents.ChannelMessageDeleted.name -> {
                    removeMessage(e.decode(ChannelMessageDeletedData.serializer()).messageId)
                }

                RealtimeEvents.ChannelMessageDelta.name -> {
                    val d = e.decode(ChannelMessageDeltaData.serializer())
                    update { s ->
                        s.copy(
                            messages = ChannelsLogic.appendDelta(s.messages, d.messageId, d.delta),
                            thread = s.thread?.copy(replies = ChannelsLogic.appendDelta(s.thread.replies, d.messageId, d.delta)),
                        )
                    }
                }

                RealtimeEvents.ChannelReactionChanged.name -> {
                    val d = e.decode(ChannelReactionChangedData.serializer())
                    setReactions(d.messageId) { previous ->
                        ChannelsLogic.reactionsFromEvent(previous, d.reactions, d.userId, d.emoji, d.added, me.id)
                    }
                }

                RealtimeEvents.ChannelTyping.name -> {
                    val d = e.decode(ChannelTypingData.serializer())
                    if (d.user.id == me.id || d.user.id.isEmpty()) return
                    val now = Date.now()
                    update {
                        it.copy(
                            typing =
                                ChannelsLogic.typingAdd(
                                    it.typing,
                                    TypingEntry(
                                        d.user.id,
                                        d.user.name,
                                        d.parentId,
                                        now + ChannelsLogic.TYPING_MS,
                                    ),
                                    now,
                                ),
                        )
                    }
                    if (typingTimer == null) typingTimer = setTimeout({ pruneTyping() }, ChannelsLogic.TYPING_MS.toInt() + 50)
                }

                RealtimeEvents.ChannelChanged.name -> {
                    val d = e.decode(ChannelChangedData.serializer())
                    update { s ->
                        s.copy(
                            channel =
                                s.channel?.copy(
                                    name = d.name ?: s.channel.name,
                                    description = d.description ?: s.channel.description,
                                    archived = d.archived ?: s.channel.archived,
                                    version = d.version ?: s.channel.version,
                                ),
                        )
                    }
                    // Access may have changed too (my role, the members): the server's copy has it.
                    refreshChannel()
                }

                RealtimeEvents.ChannelDeleted.name -> {
                    update { it.copy(ended = "deleted") }
                }

                else -> {}
            }
        } catch (x: Throwable) {
            console.error("atrium.channels: unreadable ${e.event}: ${x.message}")
        }
    }

    /** Whether the page is in front (read markers move only while the user can see the messages). */
    val visible: Boolean get() = browser.document.visibilityState == "visible"

    companion object {
        const val PAGE = 50
    }
}

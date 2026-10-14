package atrium.features.channels

import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.ChannelMessage
import atrium.core.server.ChannelMessageStatus
import atrium.core.server.ChannelReaction
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import kotlin.js.Date
import atrium.core.realtime.ChannelReaction as EventReaction

/** A person or model the composer can mention (`<@user:ID>`, `<@model:ID>`, rule 9). */
data class MentionPick(
    /** `user` or `model`. */
    val kind: String,
    val id: String,
    /** What the composer shows after `@`. */
    val name: String,
    /** Email for people, the model id for models. */
    val sub: String = "",
)

/** Someone typing in the channel (`parentId` null) or in a thread, shown until [untilMs]. */
data class TypingEntry(
    val userId: String,
    val name: String,
    val parentId: String?,
    val untilMs: Double,
)

/** One row of the message list: a day heading, the "New" divider, or a message (compact when it continues a run). */
sealed interface TimelineRow {
    val key: String

    data class Day(
        val label: String,
    ) : TimelineRow {
        override val key = "day:$label"
    }

    data object NewDivider : TimelineRow {
        override val key = "new"
    }

    data class Item(
        val message: ChannelMessage,
        val compact: Boolean,
    ) : TimelineRow {
        override val key = message.id
    }
}

/**
 * The channels feature's pure logic (spec features/channels.md): names, mention tokens, the message timeline reducer,
 * reactions, typing, unread counts and who may do what. No I/O, so it is unit-tested.
 */
object ChannelsLogic {
    /** Typing indicators last this long after the last event (rule 17). */
    const val TYPING_MS = 5_000.0

    /** At most one typing publish per this interval and channel (rule 17). */
    const val TYPING_PUBLISH_MS = 3_000.0

    /** Unread and mention counts stop at this value (rule 15). */
    const val COUNT_CAP = 100

    /** Content limit of a message (rule 5). */
    const val MAX_CONTENT = 20_000

    /** Attachments per message (rule 5). */
    const val MAX_ATTACHMENTS = 10

    /** Messages by the same author within this many seconds are drawn as one run. */
    private const val RUN_SECONDS = 5 * 60

    private val NAME = Regex("^[a-z0-9][a-z0-9_-]{0,79}$")
    private val SHORTCODE = Regex("^:[a-z0-9_+-]{1,62}:$")
    private val TOKEN = Regex("<@(user|model):([A-Za-z0-9][A-Za-z0-9._:@/+-]{0,199})>")

    /** The quick reactions offered first. */
    val quickEmoji = listOf("👍", "❤️", "😄", "🎉", "👀", "✅", "🙏", "🚀")

    // ------------------------------------------------------------------------------------------------ names

    /** What the server stores for [input] (rule 1): trimmed, one leading `#` removed, lower case. */
    fun normalizeName(input: String): String = input.trim().removePrefix("#").lowercase()

    /** Why [input] is not a valid channel name, or null when it is (rule 1). */
    fun nameProblem(input: String): String? {
        val name = normalizeName(input)
        return when {
            name.isEmpty() -> "Give the channel a name."
            name.length > 80 -> "Use at most 80 characters."
            !NAME.matches(name) -> "Use lower-case letters, digits, - and _ (no spaces); start with a letter or digit."
            else -> null
        }
    }

    // ------------------------------------------------------------------------------------------------ access

    fun canWrite(access: MyAccess): Boolean = access == MyAccess.Write || access == MyAccess.Owner

    fun isOwner(access: MyAccess): Boolean = access == MyAccess.Owner

    /** Everyone signed in may read it (only owners see `access`; others get null). */
    fun isPublic(channel: Channel): Boolean = channel.access?.everyone?.let { it != EveryoneAccess.None } == true

    /** "Owner", "Moderator", "Member". */
    fun roleLabel(access: MyAccess): String =
        when (access) {
            MyAccess.Owner -> "Owner"
            MyAccess.Write -> "Moderator"
            else -> "Member"
        }

    fun isMine(
        message: ChannelMessage,
        me: String?,
    ): Boolean = message.author.type == "user" && message.author.id != null && message.author.id == me

    fun isModel(message: ChannelMessage): Boolean = message.author.type == "model"

    fun isStreaming(message: ChannelMessage): Boolean = message.status == ChannelMessageStatus.Streaming

    /** Author or writer; not tombstones, not streaming model replies, not in archived channels (rule 8). */
    fun canEdit(
        message: ChannelMessage,
        channel: Channel,
        me: String?,
    ): Boolean =
        !channel.archived && !message.deleted && !isStreaming(message) &&
            (isMine(message, me) || canWrite(channel.myAccess))

    /** Author or writer (rule 7); tombstones are gone already. */
    fun canDelete(
        message: ChannelMessage,
        channel: Channel,
        me: String?,
    ): Boolean = !channel.archived && !message.deleted && (isMine(message, me) || canWrite(channel.myAccess))

    fun canPin(
        message: ChannelMessage,
        channel: Channel,
    ): Boolean = !channel.archived && !message.deleted && canWrite(channel.myAccess)

    fun canReact(
        message: ChannelMessage,
        channel: Channel,
    ): Boolean = !channel.archived && !message.deleted

    /** The triggering user or a writer may stop a streaming model reply (rule 12). */
    fun canStop(
        message: ChannelMessage,
        channel: Channel,
        me: String?,
    ): Boolean = isStreaming(message) && (message.triggeredBy?.id == me || canWrite(channel.myAccess))

    // ------------------------------------------------------------------------------------------------ mentions

    /** [content] with mention tokens shown as `@Name` (rule 9); unknown ids fall back to [names], then "someone". */
    fun displayText(
        message: ChannelMessage,
        names: (String) -> String? = { null },
    ): String {
        if (isModel(message)) {
            // Mentions inside model replies are never resolved; still show them readably.
            return TOKEN.replace(message.content) { m -> "@" + (names(m.groupValues[2]) ?: m.groupValues[2]) }
        }
        val users = message.mentions.users.associate { it.id to it.name }
        val models = message.mentions.models.associate { it.id to it.name }
        return TOKEN.replace(message.content) { m ->
            val id = m.groupValues[2]
            val name =
                if (m.groupValues[1] == "user") {
                    users[id] ?: names(id) ?: "someone"
                } else {
                    models[id] ?: id
                }
            "@$name"
        }
    }

    /** The composer's text for editing [message]: tokens as `@Name`, plus the picks that turn them back on save. */
    fun editableText(message: ChannelMessage): Pair<String, List<MentionPick>> {
        val picks = mutableListOf<MentionPick>()
        val users = message.mentions.users.associate { it.id to it.name }
        val models = message.mentions.models.associate { it.id to it.name }
        val text =
            TOKEN.replace(message.content) { m ->
                val kind = m.groupValues[1]
                val id = m.groupValues[2]
                val name = (if (kind == "user") users[id] else models[id])
                if (name == null) {
                    m.value
                } else {
                    picks += MentionPick(kind, id, name)
                    "@$name"
                }
            }
        return text to picks.distinct()
    }

    /**
     * The content to send: each `@Name` of a [picks] entry still in [text] becomes its token. Longer names first, so
     * "@Ada Lovelace" wins over "@Ada"; a name must end at a word boundary.
     */
    fun encodeMentions(
        text: String,
        picks: List<MentionPick>,
    ): String {
        var out = text
        for (p in picks.distinctBy { it.name }.sortedByDescending { it.name.length }) {
            val pattern = Regex("@" + Regex.escape(p.name) + "(?![\\p{L}\\p{N}_])")
            out = pattern.replace(out) { "<@${p.kind}:${p.id}>" }
        }
        return out
    }

    /** The `@query` being typed just before [caret], or null: `(start index of '@', query)`. */
    fun mentionQuery(
        text: String,
        caret: Int,
    ): Pair<Int, String>? {
        val before = text.substring(0, caret.coerceIn(0, text.length))
        val at = before.lastIndexOf('@')
        if (at < 0) return null
        if (at > 0 && !before[at - 1].isWhitespace() && before[at - 1] != '(') return null
        val query = before.substring(at + 1)
        if (query.length > 40 || query.any { it.isWhitespace() || it == '@' }) return null
        return at to query
    }

    /** [text] with `text[start until caret]` replaced by `@name `; returns the new text and caret. */
    fun insertMention(
        text: String,
        start: Int,
        caret: Int,
        name: String,
    ): Pair<String, Int> {
        val insert = "@$name "
        val end = caret.coerceIn(start, text.length)
        val next = text.substring(0, start) + insert + text.substring(end).removePrefix(" ")
        return next to start + insert.length
    }

    /** Candidates whose name or sub starts a word with [query] (case-insensitive), best first. */
    fun filterPicks(
        picks: List<MentionPick>,
        query: String,
        limit: Int = 8,
    ): List<MentionPick> {
        val q = query.lowercase()
        if (q.isEmpty()) return picks.take(limit)

        fun score(p: MentionPick): Int {
            val n = p.name.lowercase()
            val s = p.sub.lowercase()
            return when {
                n.startsWith(q) -> 0
                n.split(' ', '-', '.', '_').any { it.startsWith(q) } -> 1
                s.startsWith(q) -> 2
                n.contains(q) || s.contains(q) -> 3
                else -> 9
            }
        }
        return picks
            .map { it to score(it) }
            .filter { it.second < 9 }
            .sortedBy { it.second }
            .map { it.first }
            .take(limit)
    }

    // ------------------------------------------------------------------------------------------------ timeline

    /** Ids are UUIDv7 and order messages by time (rule 6). */
    fun byId(list: List<ChannelMessage>): List<ChannelMessage> = list.sortedBy { it.id }

    /** Insert or replace [message] (by id), keeping [list] oldest first. */
    fun upsert(
        list: List<ChannelMessage>,
        message: ChannelMessage,
    ): List<ChannelMessage> {
        val i = list.indexOfFirst { it.id == message.id }
        if (i >= 0) return list.toMutableList().also { it[i] = message }
        if (list.isEmpty() || list.last().id < message.id) return list + message
        return byId(list + message)
    }

    /** Replace [message] if it is in [list]; otherwise [list] unchanged. */
    fun replace(
        list: List<ChannelMessage>,
        message: ChannelMessage,
    ): List<ChannelMessage> {
        val i = list.indexOfFirst { it.id == message.id }
        return if (i < 0) list else list.toMutableList().also { it[i] = message }
    }

    fun remove(
        list: List<ChannelMessage>,
        id: String,
    ): List<ChannelMessage> = list.filterNot { it.id == id }

    /** Merge a page into [list] (older history, a catch-up after reconnecting). */
    fun merge(
        list: List<ChannelMessage>,
        page: List<ChannelMessage>,
    ): List<ChannelMessage> {
        val byKey = LinkedHashMap<String, ChannelMessage>()
        for (m in list) byKey[m.id] = m
        for (m in page) byKey[m.id] = m
        return byId(byKey.values.toList())
    }

    /** A model reply's streamed text (`channel.message_delta`): appended while it is streaming. */
    fun appendDelta(
        list: List<ChannelMessage>,
        id: String,
        delta: String,
    ): List<ChannelMessage> {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return list
        val m = list[i]
        if (!isStreaming(m)) return list
        return list.toMutableList().also { it[i] = m.copy(content = m.content + delta) }
    }

    /**
     * The reactions after `channel.reaction_changed`: the event omits `reactedByMe` (it differs per receiver), so it is
     * taken from the event when [me] reacted, else from the previous summary, else from the user ids.
     */
    fun reactionsFromEvent(
        previous: List<ChannelReaction>,
        event: List<EventReaction>,
        actor: String,
        emoji: String,
        added: Boolean,
        me: String?,
    ): List<ChannelReaction> =
        event.map { r ->
            val mine =
                when {
                    actor == me && r.emoji == emoji -> added
                    else -> previous.firstOrNull { it.emoji == r.emoji }?.reactedByMe ?: (me != null && me in r.userIds)
                }
            ChannelReaction(emoji = r.emoji, count = r.count, reactedByMe = mine, userIds = r.userIds)
        }

    fun withReactions(
        list: List<ChannelMessage>,
        id: String,
        transform: (List<ChannelReaction>) -> List<ChannelReaction>,
    ): List<ChannelMessage> {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return list
        return list.toMutableList().also { it[i] = list[i].copy(reactions = transform(list[i].reactions)) }
    }

    /** Rows for the list: day headings, the "New" divider before the first unread message, compact runs. */
    fun rows(
        messages: List<ChannelMessage>,
        firstUnreadId: String?,
        nowMs: Double = Date.now(),
    ): List<TimelineRow> {
        val out = mutableListOf<TimelineRow>()
        var lastDay: String? = null
        var prev: ChannelMessage? = null
        for (m in messages) {
            val at = atSeconds(m)
            val day = dayLabel(at, nowMs)
            if (day != lastDay) {
                out += TimelineRow.Day(day)
                lastDay = day
                prev = null
            }
            val divider = m.id == firstUnreadId
            if (divider) {
                out += TimelineRow.NewDivider
                prev = null
            }
            val p = prev
            val compact =
                p != null && !p.deleted && !m.deleted && p.author.type == m.author.type && p.author.id == m.author.id &&
                    p.author.name == m.author.name && at - atSeconds(p) < RUN_SECONDS && p.replyCount == 0
            out += TimelineRow.Item(m, compact)
            prev = m
        }
        return out
    }

    /** Seconds since the epoch of a message's creation. */
    fun atSeconds(m: ChannelMessage): Long = (Date.parse(m.createdAt) / 1000).let { if (it.isNaN()) 0L else it.toLong() }

    /** "Today", "Yesterday", "Monday, March 4" (this year), "March 4, 2025". */
    fun dayLabel(
        epochSeconds: Long,
        nowMs: Double = Date.now(),
    ): String {
        val d = Date(epochSeconds * 1000.0)
        val today = Date(nowMs)
        val startToday = Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime()
        val startThen = Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime()
        val days = kotlin.math.round((startToday - startThen) / 86_400_000.0).toInt()
        val months =
            listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        val weekdays = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        return when {
            days <= 0 -> "Today"
            days == 1 -> "Yesterday"
            d.getFullYear() == today.getFullYear() -> "${weekdays[d.getDay()]}, ${months[d.getMonth()]} ${d.getDate()}"
            else -> "${months[d.getMonth()]} ${d.getDate()}, ${d.getFullYear()}"
        }
    }

    /** The first top-level message after [marker] not written by [me] (where "New" goes), or null. */
    fun firstUnread(
        messages: List<ChannelMessage>,
        marker: String?,
        me: String?,
        unreadCount: Int,
    ): String? {
        if (unreadCount <= 0) return null
        return messages.firstOrNull { (marker == null || it.id > marker) && !isMine(it, me) && !it.deleted }?.id
    }

    /** The newest id among [ids] if it is past [marker] (the read marker only moves forward by itself). */
    fun nextMarker(
        marker: String?,
        ids: List<String>,
    ): String? {
        val newest = ids.maxOrNull() ?: return null
        return if (marker == null || newest > marker) newest else null
    }

    // ------------------------------------------------------------------------------------------------ unread counts

    /**
     * The caller's counts after a message was created in a channel they are not reading (rules 15-16): top-level
     * messages by others count as unread, any message that mentions them as a mention. Both stop at 100.
     */
    fun countAfterCreate(
        channel: Channel,
        message: ChannelMessage,
        me: String?,
    ): Channel {
        if (isMine(message, me) || message.deleted) return channel
        if (channel.lastReadMessageId != null && message.id <= channel.lastReadMessageId) return channel
        val unread = if (message.parentId == null) (channel.unreadCount + 1).coerceAtMost(COUNT_CAP) else channel.unreadCount
        val mentioned = !isModel(message) && message.mentions.users.any { it.id == me }
        val mentions = if (mentioned) (channel.mentionCount + 1).coerceAtMost(COUNT_CAP) else channel.mentionCount
        return channel.copy(unreadCount = unread, mentionCount = mentions, lastMessageAt = message.createdAt)
    }

    /** A badge's text: "3", "99+" when capped. */
    fun countText(n: Int): String = if (n >= COUNT_CAP) "99+" else n.toString()

    /** The sidebar order: newest activity first, channels without messages by creation time (CHAN-5). */
    fun activityKey(channel: Channel): String = channel.lastMessageAt ?: channel.createdAt

    // ------------------------------------------------------------------------------------------------ typing

    /** [list] with [entry] added (replacing the same user in the same place) and expired entries dropped. */
    fun typingAdd(
        list: List<TypingEntry>,
        entry: TypingEntry,
        nowMs: Double,
    ): List<TypingEntry> = list.filter { it.untilMs > nowMs && !(it.userId == entry.userId && it.parentId == entry.parentId) } + entry

    fun typingLive(
        list: List<TypingEntry>,
        parentId: String?,
        nowMs: Double,
    ): List<TypingEntry> = list.filter { it.parentId == parentId && it.untilMs > nowMs }

    /** "Ada is typing…", "Ada and Bob are typing…", "Ada, Bob and 2 others are typing…". */
    fun typingLabel(names: List<String>): String? {
        val n = names.distinct()
        return when (n.size) {
            0 -> null
            1 -> "${n[0]} is typing…"
            2 -> "${n[0]} and ${n[1]} are typing…"
            3 -> "${n[0]}, ${n[1]} and ${n[2]} are typing…"
            else -> "${n[0]}, ${n[1]} and ${n.size - 2} others are typing…"
        }
    }

    // ------------------------------------------------------------------------------------------------ reactions

    /** One emoji grapheme or a `:shortcode:` (rule 13); the server has the last word. */
    fun isEmoji(input: String): Boolean {
        val s = input.trim()
        if (s.isEmpty() || s.length > 64) return false
        if (SHORTCODE.matches(s)) return true
        if (s.any { it.isLetterOrDigit() && it.code < 128 } || s.any { it.isWhitespace() }) return false
        val segments = graphemes(s)
        return segments == 1
    }

    private fun graphemes(s: String): Int {
        val seg = js("typeof Intl !== 'undefined' && Intl.Segmenter ? new Intl.Segmenter() : null")
        if (seg == null) return 1
        val it = seg.segment(s)
        val arr: Array<dynamic> = js("Array").from(it).unsafeCast<Array<dynamic>>()
        return arr.size
    }

    // ------------------------------------------------------------------------------------------------ problems

    /** A user-facing sentence for a refused channel action. */
    fun problemText(problem: ApiProblem): String =
        when (problem.code) {
            "channels.archived" -> {
                "This channel is archived; it's read-only."
            }

            "channels.name_taken" -> {
                "Another channel already has this name."
            }

            "channels.invalid_parent" -> {
                "That thread can't take replies any more."
            }

            "channels.message_deleted" -> {
                "That message was deleted."
            }

            "channels.reply_running" -> {
                "Wait until the reply is finished."
            }

            "channels.reply_not_running" -> {
                "The reply already finished."
            }

            "channels.too_many_reactions" -> {
                "This message has as many different reactions as it can take."
            }

            "channels.too_many_pins" -> {
                "This channel already has 100 pinned messages."
            }

            "channels.message_id_taken" -> {
                "That message could not be sent. Try again."
            }

            else -> {
                val field = problem.errors.firstOrNull()
                when (field?.code) {
                    "model_not_allowed" -> "You can't use a model you mentioned."
                    "too_many_mentions" -> "Mention at most 50 people and 3 models in one message."
                    "required" -> "Write something or attach a file."
                    else -> field?.message?.takeIf { it.isNotBlank() } ?: problem.text
                }
            }
        }
}

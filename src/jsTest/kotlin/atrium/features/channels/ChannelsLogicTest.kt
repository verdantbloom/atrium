package atrium.features.channels

import atrium.core.server.Channel
import atrium.core.server.ChannelAuthor
import atrium.core.server.ChannelMentions
import atrium.core.server.ChannelMentionsModelsItem
import atrium.core.server.ChannelMessage
import atrium.core.server.ChannelMessageStatus
import atrium.core.server.MyAccess
import atrium.core.server.ServerJson
import atrium.core.server.UserRef
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A message for the tests: [id] sorts like a UUIDv7 (time order). */
internal fun msg(
    id: String,
    author: String = "u1",
    content: String = "hi",
    parentId: String? = null,
    createdAt: String = "2026-10-14T10:00:00.000Z",
    type: String = "user",
    status: ChannelMessageStatus = ChannelMessageStatus.Complete,
    users: List<UserRef> = emptyList(),
    replyCount: Int = 0,
    deleted: Boolean = false,
): ChannelMessage =
    ChannelMessage(
        id = id,
        channelId = "c1",
        parentId = parentId,
        author = ChannelAuthor(type = type, id = author, name = "Name $author", avatarUrl = null),
        content = content,
        attachments = emptyList(),
        mentions = ChannelMentions(users = users, models = emptyList()),
        reactions = emptyList(),
        replyCount = replyCount,
        lastReplyAt = null,
        pinned = false,
        pinnedAt = null,
        pinnedBy = null,
        deleted = deleted,
        status = status,
        error = null,
        inReplyToMessageId = null,
        triggeredBy = null,
        runId = null,
        editedAt = null,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

private val ownerChannel: Channel get() = ServerJson.decodeFromString(Channel.serializer(), ChannelsRecorded.channel)

class ChannelsLogicTest {
    @Test
    fun namesAreNormalisedLikeTheServer() {
        // CHAN-1 / CHAN-3: trimmed, one leading '#', lower case; spaces are refused.
        assertEquals("release-team", ChannelsLogic.normalizeName("  #Release-Team "))
        assertNull(ChannelsLogic.nameProblem("#Release-Team"))
        assertNotNull(ChannelsLogic.nameProblem("Release Team"))
        assertNotNull(ChannelsLogic.nameProblem(""))
        assertNotNull(ChannelsLogic.nameProblem("#"))
        assertNotNull(ChannelsLogic.nameProblem("_hidden"))
        assertNull(ChannelsLogic.nameProblem("a".repeat(80)))
        assertNotNull(ChannelsLogic.nameProblem("a".repeat(81)))
        assertNull(ChannelsLogic.nameProblem("ops_2026"))
    }

    @Test
    fun mentionTokensShowAsNames() {
        val m =
            msg(
                "01",
                content = "Hi <@user:aaa>, <@user:zzz> and <@model:mock>!",
                users = listOf(UserRef("aaa", "Ada Lovelace", null)),
            ).copy(mentions = ChannelMentions(listOf(UserRef("aaa", "Ada Lovelace", null)), listOf(ChannelMentionsModelsItem("mock", "Mock"))))
        assertEquals("Hi @Ada Lovelace, @someone and @Mock!", ChannelsLogic.displayText(m))
        assertEquals("Hi @Ada Lovelace, @Zed and @Mock!", ChannelsLogic.displayText(m) { if (it == "zzz") "Zed" else null })
        // Mentions in model replies are never resolved (rule 9), but still readable.
        val reply = msg("02", type = "model", author = "mock", content = "Ask <@model:other>")
        assertEquals("Ask @other", ChannelsLogic.displayText(reply))
    }

    @Test
    fun editingRoundTripsMentionTokens() {
        val m =
            msg("01", content = "<@user:aaa> ping <@model:mock> now")
                .copy(mentions = ChannelMentions(listOf(UserRef("aaa", "Ada Lovelace", null)), listOf(ChannelMentionsModelsItem("mock", "mock"))))
        val (text, picks) = ChannelsLogic.editableText(m)
        assertEquals("@Ada Lovelace ping @mock now", text)
        assertEquals(m.content, ChannelsLogic.encodeMentions(text, picks))
        // A mention removed while editing is not sent back.
        assertEquals("ping <@model:mock> now", ChannelsLogic.encodeMentions("ping @mock now", picks))
    }

    @Test
    fun longerNamesWinAndNamesEndAtAWordBoundary() {
        val picks = listOf(MentionPick("user", "a", "Ada"), MentionPick("user", "b", "Ada Lovelace"))
        assertEquals(
            "<@user:b> and <@user:a>, not @Adam",
            ChannelsLogic.encodeMentions("@Ada Lovelace and @Ada, not @Adam", picks),
        )
    }

    @Test
    fun theMentionBeingTyped() {
        assertEquals(3 to "be", ChannelsLogic.mentionQuery("hi @be", 6))
        assertEquals(0 to "", ChannelsLogic.mentionQuery("@", 1))
        assertNull(ChannelsLogic.mentionQuery("mail@x", 6), "an @ inside a word is not a mention")
        assertNull(ChannelsLogic.mentionQuery("@be ob", 6), "a space ends it")
        assertEquals(0 to "b", ChannelsLogic.mentionQuery("@be ob", 2), "only up to the caret")
        val (text, caret) = ChannelsLogic.insertMention("hi @be there", 3, 6, "Bea Fixture")
        assertEquals("hi @Bea Fixture there", text)
        assertEquals(16, caret)
    }

    @Test
    fun candidatesStartingWithTheQueryComeFirst() {
        val picks =
            listOf(
                MentionPick("user", "1", "Zoe Mockett", "zoe@x"),
                MentionPick("model", "mock", "mock", "mock"),
                MentionPick("user", "2", "Bea", "bea@mock.test"),
            )
        assertEquals(listOf("mock", "Zoe Mockett", "Bea"), ChannelsLogic.filterPicks(picks, "mo").map { it.name })
        assertEquals(3, ChannelsLogic.filterPicks(picks, "").size)
        assertTrue(ChannelsLogic.filterPicks(picks, "qq").isEmpty())
    }

    @Test
    fun timelineKeepsIdOrder() {
        val a = msg("0001")
        val c = msg("0003")
        val list = ChannelsLogic.upsert(listOf(a, c), msg("0002"))
        assertEquals(listOf("0001", "0002", "0003"), list.map { it.id })
        val edited = ChannelsLogic.upsert(list, msg("0002", content = "edited"))
        assertEquals("edited", edited[1].content)
        assertEquals(3, edited.size)
        assertEquals(list, ChannelsLogic.replace(list, msg("0009")), "replace ignores unknown ids")
        assertEquals(listOf("0001", "0003"), ChannelsLogic.remove(list, "0002").map { it.id })
        val merged = ChannelsLogic.merge(listOf(c), listOf(a, msg("0003", content = "fresh")))
        assertEquals(listOf("0001", "0003"), merged.map { it.id })
        assertEquals("fresh", merged[1].content)
    }

    @Test
    fun deltasGrowOnlyStreamingReplies() {
        val streaming = msg("0001", type = "model", content = "The ", status = ChannelMessageStatus.Streaming)
        val done = msg("0002", type = "model", content = "Done")
        val list = ChannelsLogic.appendDelta(ChannelsLogic.appendDelta(listOf(streaming, done), "0001", "release"), "0002", "x")
        assertEquals("The release", list[0].content)
        assertEquals("Done", list[1].content)
    }

    @Test
    fun rowsHaveDayHeadingsDividerAndRuns() {
        val now = Date.parse("2026-10-14T12:00:00.000Z")
        val day1 = "2026-10-13T10:00:00.000Z"
        val rows =
            ChannelsLogic.rows(
                listOf(
                    msg("0001", createdAt = day1),
                    msg("0002", createdAt = "2026-10-14T10:00:00.000Z"),
                    msg("0003", createdAt = "2026-10-14T10:01:00.000Z"),
                    msg("0004", author = "u2", createdAt = "2026-10-14T10:02:00.000Z"),
                    msg("0005", author = "u2", createdAt = "2026-10-14T10:03:00.000Z"),
                ),
                firstUnreadId = "0005",
                nowMs = now,
            )
        val shape =
            rows.map {
                when (it) {
                    is TimelineRow.Day -> "day"
                    is TimelineRow.NewDivider -> "new"
                    is TimelineRow.Item -> if (it.compact) "+${it.message.id}" else it.message.id
                }
            }
        assertEquals(listOf("day", "0001", "day", "0002", "+0003", "0004", "new", "0005"), shape)
    }

    @Test
    fun unreadDividerAndMarker() {
        val list = listOf(msg("0001"), msg("0002", author = "me"), msg("0003"), msg("0004"))
        assertEquals("0003", ChannelsLogic.firstUnread(list, "0002", "me", 2))
        assertNull(ChannelsLogic.firstUnread(list, "0002", "me", 0))
        assertEquals("0001", ChannelsLogic.firstUnread(list, null, "me", 4))
        assertEquals("0004", ChannelsLogic.nextMarker("0002", listOf("0003", "0004", "0001")))
        assertNull(ChannelsLogic.nextMarker("0004", listOf("0003", "0004")), "the marker only moves forward by itself")
        assertEquals("0001", ChannelsLogic.nextMarker(null, listOf("0001")))
    }

    @Test
    fun countsOfAChannelNotBeingRead() {
        // Rules 15-16 and CHAN-30/31: top-level messages by others count; own posts and replies don't; mentions do.
        val c = ownerChannel.copy(unreadCount = 0, mentionCount = 0, lastReadMessageId = "0005")
        val me = ChannelsRecorded.adminId
        val other = ChannelsLogic.countAfterCreate(c, msg("0006", author = "bea"), me)
        assertEquals(1, other.unreadCount)
        assertEquals(0, other.mentionCount)
        assertEquals(c, ChannelsLogic.countAfterCreate(c, msg("0007", author = me), me), "own messages are read")
        assertEquals(c, ChannelsLogic.countAfterCreate(c, msg("0004", author = "bea"), me), "older than the marker")
        val reply = ChannelsLogic.countAfterCreate(c, msg("0008", author = "bea", parentId = "0006", users = listOf(UserRef(me, "Admin", null))), me)
        assertEquals(0, reply.unreadCount, "replies are not unread messages")
        assertEquals(1, reply.mentionCount)
        val capped = ChannelsLogic.countAfterCreate(c.copy(unreadCount = 100), msg("0009", author = "bea"), me)
        assertEquals(100, capped.unreadCount)
        assertEquals("99+", ChannelsLogic.countText(100))
        assertEquals("7", ChannelsLogic.countText(7))
    }

    @Test
    fun typingLastsFiveSeconds() {
        var list = ChannelsLogic.typingAdd(emptyList(), TypingEntry("a", "Ada", null, 5_000.0), 0.0)
        list = ChannelsLogic.typingAdd(list, TypingEntry("b", "Bea", "t1", 6_000.0), 1_000.0)
        list = ChannelsLogic.typingAdd(list, TypingEntry("a", "Ada", null, 7_000.0), 2_000.0)
        assertEquals(2, list.size, "the same person in the same place is one entry")
        assertEquals(listOf("Ada"), ChannelsLogic.typingLive(list, null, 6_500.0).map { it.name })
        assertTrue(ChannelsLogic.typingLive(list, "t1", 6_500.0).isEmpty())
        assertNull(ChannelsLogic.typingLabel(emptyList()))
        assertEquals("Ada is typing…", ChannelsLogic.typingLabel(listOf("Ada")))
        assertEquals("Ada and Bea are typing…", ChannelsLogic.typingLabel(listOf("Ada", "Bea")))
        assertEquals("A, B and 3 others are typing…", ChannelsLogic.typingLabel(listOf("A", "B", "C", "D", "E")))
    }

    @Test
    fun emojiOrShortcode() {
        // CHAN-27: one emoji or a :shortcode:; words and two emoji are refused.
        assertTrue(ChannelsLogic.isEmoji("👍"))
        assertTrue(ChannelsLogic.isEmoji("👍🏽"))
        assertTrue(ChannelsLogic.isEmoji("❤️"))
        assertTrue(ChannelsLogic.isEmoji(":party_parrot:"))
        assertFalse(ChannelsLogic.isEmoji("hello"))
        assertFalse(ChannelsLogic.isEmoji("👍👍"))
        assertFalse(ChannelsLogic.isEmoji(""))
        assertFalse(ChannelsLogic.isEmoji(":Upper:"))
    }

    @Test
    fun whoMayDoWhat() {
        val owner = ownerChannel
        val reader = owner.copy(myAccess = MyAccess.Read)
        val mine = msg("0001", author = "me")
        val theirs = msg("0002", author = "them")
        assertTrue(ChannelsLogic.canEdit(mine, reader, "me"))
        assertFalse(ChannelsLogic.canEdit(theirs, reader, "me"), "CHAN-6: a reader can't edit someone else's message")
        assertTrue(ChannelsLogic.canEdit(theirs, owner, "me"), "CHAN-14: a writer can")
        assertFalse(ChannelsLogic.canPin(theirs, reader), "CHAN-6: readers can't pin")
        assertTrue(ChannelsLogic.canPin(theirs, owner))
        assertFalse(ChannelsLogic.canEdit(mine, reader.copy(archived = true), "me"), "CHAN-34: archived is read-only")
        assertFalse(ChannelsLogic.canReact(mine, reader.copy(archived = true)))
        assertFalse(ChannelsLogic.canReact(mine.copy(deleted = true), reader), "tombstones get no reactions")
        val streaming =
            msg("0003", type = "model", author = "mock", status = ChannelMessageStatus.Streaming).copy(triggeredBy = UserRef("me", "Me", null))
        assertTrue(ChannelsLogic.canStop(streaming, reader, "me"), "the triggering user may stop it")
        assertFalse(ChannelsLogic.canStop(streaming, reader, "other"), "CHAN-23: another reader may not")
        assertTrue(ChannelsLogic.canStop(streaming, owner, "other"))
        assertFalse(ChannelsLogic.canEdit(streaming, owner, "me"), "streaming replies can't be edited")
        assertEquals("Moderator", ChannelsLogic.roleLabel(MyAccess.Write))
    }
}

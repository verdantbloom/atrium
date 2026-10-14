package atrium.features.channels

import atrium.core.realtime.RealtimeEvent
import atrium.core.server.Channel
import atrium.core.server.ChannelMessagePage
import atrium.core.server.ChannelMessageStatus
import atrium.core.server.ChannelReactionList
import atrium.core.server.ChannelReadState
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import atrium.core.server.ServerJson
import atrium.core.server.UserRef
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A recorded `event` frame as the realtime client hands it on. */
private fun event(frame: String): RealtimeEvent {
    val f = ServerJson.parseToJsonElement(frame).jsonObject
    return RealtimeEvent(
        topic = (f["topic"] as JsonPrimitive).content,
        event = (f["event"] as JsonPrimitive).content,
        data = f["data"] as JsonObject,
        ts = (f["ts"] as? JsonPrimitive)?.contentOrNull,
        seq = 1,
    )
}

/** Real answers and frames of atrium-server ([ChannelsRecorded]) decode, and the room applies them. */
class ChannelsModelsTest {
    @Test
    fun channelForTheOwnerAndForAWriter() {
        val owner = ServerJson.decodeFromString(Channel.serializer(), ChannelsRecorded.channel)
        assertEquals("release-team", owner.name)
        assertEquals(MyAccess.Owner, owner.myAccess)
        assertEquals(EveryoneAccess.None, owner.access?.everyone)
        assertEquals(1, owner.access?.grants?.size)
        val members = Members.of(owner.access)
        assertEquals("Bea Fixture", members.grants.single().name, "the grant's principal names the member")
        assertEquals(owner.access?.grants?.map { it.principalId to it.level }, members.access().grants.map { it.principalId to it.level })
        val writer = ServerJson.decodeFromString(Channel.serializer(), ChannelsRecorded.channelAsWriter)
        assertEquals(MyAccess.Write, writer.myAccess)
        assertEquals(owner.access, writer.access, "writers see who has access (readers get null)")
        assertTrue(ChannelsLogic.canWrite(writer.myAccess))
        assertFalse(ChannelsLogic.isOwner(writer.myAccess))
    }

    @Test
    fun repliesReactionsAndReadState() {
        val page = ServerJson.decodeFromString(ChannelMessagePage.serializer(), ChannelsRecorded.replies)
        val model = page.items.first { ChannelsLogic.isModel(it) }
        assertEquals(ChannelMessageStatus.Complete, model.status)
        assertEquals(ChannelsRecorded.topId, model.parentId)
        assertEquals(ChannelsRecorded.topId, model.inReplyToMessageId)
        assertEquals(ChannelsRecorded.adminId, model.triggeredBy?.id)
        assertNotNull(page.items.firstOrNull { it.id == ChannelsRecorded.replyId })
        assertEquals(page.items.sortedBy { it.id }, page.items, "replies come oldest first")
        val reactions = ServerJson.decodeFromString(ChannelReactionList.serializer(), ChannelsRecorded.reactions)
        assertEquals("👍", reactions.items.single().emoji)
        assertTrue(reactions.items.single().reactedByMe)
        val read = ServerJson.decodeFromString(ChannelReadState.serializer(), ChannelsRecorded.readState)
        assertEquals(ChannelsRecorded.topId, read.lastReadMessageId)
        assertEquals(0, read.unreadCount)
    }

    @Test
    fun theRoomFollowsTheRecordedFrames() {
        val channel = ServerJson.decodeFromString(Channel.serializer(), ChannelsRecorded.channel)
        val room = ChannelRoom(channel.id, UserRef(ChannelsRecorded.adminId, "Admin", null))
        room.set(RoomState(channel = channel, loading = false, thread = ThreadState(ChannelsRecorded.topId, loading = false)))

        room.onEvent(event(ChannelsRecorded.created))
        val top = room.value.messages.single()
        assertEquals(ChannelsRecorded.topId, top.id)
        assertEquals(listOf("Bea Fixture"), top.mentions.users.map { it.name })
        assertEquals("Hello @Bea Fixture, @mock please summarise.", ChannelsLogic.displayText(top))

        // CHAN-21: the model reply appears in the thread, streams, and completes.
        room.onEvent(event(ChannelsRecorded.modelCreated))
        val placeholder =
            room.value.thread!!
                .replies
                .single()
        assertEquals(ChannelMessageStatus.Streaming, placeholder.status)
        assertEquals(ChannelsRecorded.topId to "mock", room.value.streaming[placeholder.id])
        assertTrue(room.value.messages.none { it.id == placeholder.id }, "replies stay out of the main list")
        room.onEvent(event(ChannelsRecorded.delta))
        val delta = ServerJson.parseToJsonElement(ChannelsRecorded.delta).jsonObject["data"]!!.jsonObject["delta"]
        assertEquals(
            (delta as JsonPrimitive).content,
            room.value.thread!!
                .replies
                .single()
                .content,
        )
        room.onEvent(event(ChannelsRecorded.modelDone))
        val done =
            room.value.thread!!
                .replies
                .single()
        assertEquals(ChannelMessageStatus.Complete, done.status)
        assertTrue(done.content.length > delta.content.length)
        assertTrue(room.value.streaming.isEmpty())

        // CHAN-26: Bea's reaction; the event has no reactedByMe, so it is derived for the admin (not theirs).
        room.onEvent(event(ChannelsRecorded.reactionChanged))
        val r =
            room.value.messages
                .single()
                .reactions
                .single()
        assertEquals("👍", r.emoji)
        assertEquals(1, r.count)
        assertFalse(r.reactedByMe)

        // CHAN-33: typing relayed with the server-filled user.
        room.onEvent(event(ChannelsRecorded.typing))
        val typing = room.value.typing.single()
        assertEquals(ChannelsRecorded.beaId, typing.userId)
        assertEquals("Bea Fixture", typing.name)
        assertNull(typing.parentId)
    }

    @Test
    fun theReactorSeesTheirOwnReaction() {
        val channel = ServerJson.decodeFromString(Channel.serializer(), ChannelsRecorded.channelAsWriter)
        val room = ChannelRoom(channel.id, UserRef(ChannelsRecorded.beaId, "Bea Fixture", null))
        room.set(RoomState(channel = channel, loading = false))
        room.onEvent(event(ChannelsRecorded.created))
        room.onEvent(event(ChannelsRecorded.reactionChanged))
        assertTrue(
            room.value.messages
                .single()
                .reactions
                .single()
                .reactedByMe,
        )
        // Their own typing (another tab) is not shown.
        room.onEvent(event(ChannelsRecorded.typing))
        assertTrue(room.value.typing.isEmpty())
    }
}

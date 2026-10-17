package atrium.features.chatthread

import atrium.core.conversation.ConversationState
import atrium.core.conversation.Draft
import atrium.core.runs.RecordedStreams
import atrium.core.runs.RunReducer
import atrium.core.runs.RunView
import atrium.core.server.Chat
import atrium.core.server.ChatThread
import atrium.core.server.FinishReason
import atrium.core.server.Message
import atrium.core.server.MessageCompletedEvent
import atrium.core.server.MessageRole
import atrium.core.server.MessageStatus
import atrium.core.server.Model
import atrium.core.server.RunEvent
import atrium.core.server.ServerJson
import atrium.core.server.SseParser
import atrium.core.server.Suggestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun events(sse: String): List<RunEvent> = SseParser().feed(sse + "\n\n").map { ServerJson.decodeFromString(RunEvent.serializer(), it.data) }

private fun play(
    sse: String,
    upTo: Int = Int.MAX_VALUE,
): RunView {
    val all = events(sse).take(upTo)
    return RunReducer.applyAll(RunReducer.empty(all.first().runId), all)
}

private fun msg(
    id: String,
    role: MessageRole,
    parentId: String?,
    content: String = id,
    status: MessageStatus = MessageStatus.Completed,
    runId: String? = null,
) = ThreadLogic.localUserMessage(id, "c1", parentId, Draft(text = content)).copy(role = role, status = status, runId = runId)

private fun thread(json: String): ChatThread = ServerJson.decodeFromString(ChatThread.serializer(), json)

private fun item(
    id: String,
    parent: String?,
    role: String,
    siblings: String = "[\"$id\"]",
) = """{"id":"$id","chatId":"c1","parentId":${parent?.let { "\"$it\"" } ?: "null"},"role":"$role","content":"$id","parts":[],"attachments":[],"model":null,"modelName":null,"arena":null,"status":"completed","finishReason":null,"error":null,"citations":[],"statusSteps":[],"usage":null,"followUps":[],"rating":null,"runId":null,"edited":false,"createdAt":"2026-10-14T07:00:00Z","updatedAt":"2026-10-14T07:00:00Z","completedAt":null,"siblingIds":$siblings,"childIds":[]}"""

class MergeRunTest {
    @Test
    fun aSentMessageIsReplacedByTheServersCopyAndTheReplyFollows() {
        val view = play(RecordedStreams.basic)
        val userId = view.userMessage!!.id
        val local = msg(userId, MessageRole.User, null, "Hello there")
        val s = ThreadLogic.mergeRun(ConversationState(messages = listOf(local)), view)
        assertEquals(listOf(userId, view.replyIds.single()), s.messages.map { it.id })
        assertEquals("Hello there", s.messages[0].content)
        assertTrue(s.messages[0].createdAt.isNotEmpty(), "the server's copy replaced the local one")
        assertEquals(MessageStatus.Completed, s.messages[1].status)
        assertEquals(view, s.runs[view.runId])
    }

    @Test
    fun whileStreamingTheReplyGrowsInPlace() {
        val early = play(RecordedStreams.basic, upTo = 6)
        val late = play(RecordedStreams.basic, upTo = 12)
        val userId = early.userMessage!!.id
        var s = ThreadLogic.mergeRun(ConversationState(messages = listOf(msg(userId, MessageRole.User, null))), early)
        val first = s.messages.last().content
        s = ThreadLogic.mergeRun(s, late)
        assertEquals(2, s.messages.size)
        val grown = s.messages.last().content
        assertTrue(grown.startsWith(first) && grown.length > first.length)
        assertTrue(s.isStreaming)
        assertEquals(setOf(late.replyIds.single()), s.streamingIds)
    }

    @Test
    fun aRegeneratedAnswerTakesTheOldOnesPlace() {
        val basic = play(RecordedStreams.basic)
        val user = basic.userMessage!!
        val old = basic.messages.single()
        val regen = play(RecordedStreams.regenerate)
        // The store cut the branch at the old answer before following the new run.
        val s = ThreadLogic.mergeRun(ConversationState(messages = listOf(user)), regen)
        assertEquals(listOf(user.id, regen.replyIds.single()), s.messages.map { it.id })
        assertTrue(regen.replyIds.single() != old.id)
        assertEquals(user.id, s.messages.last().parentId)
    }

    @Test
    fun continuingAReplyKeepsWhatFollowsIt() {
        val view = play(RecordedStreams.basic)
        val user = view.userMessage!!
        val reply = view.messages.single()
        val next = msg("q2", MessageRole.User, reply.id)
        val s0 = ConversationState(messages = listOf(user, reply.copy(content = "short"), next))
        val s = ThreadLogic.mergeRun(s0, view.copy(userMessage = null))
        assertEquals(listOf(user.id, reply.id, "q2"), s.messages.map { it.id })
        assertEquals(reply.content, s.messages[1].content)
    }

    @Test
    fun severalModelsAreVersionsOfEachOther() {
        val view = play(RecordedStreams.compare)
        val user = view.userMessage!!
        val s = ThreadLogic.mergeRun(ConversationState(messages = listOf(user)), view)
        assertEquals(2, s.messages.size, "one reply on the branch")
        val ids = view.replyIds
        assertEquals(2, ids.size)
        assertEquals(ids, s.siblings[ids[0]])
        assertEquals(ids, s.siblings[ids[1]])
        val group = ThreadLogic.compareGroup(s, emptyMap(), s.messages.last())
        assertEquals(ids, group.map { it.id })
    }

    @Test
    fun temporaryChatsKeepTheirLocalQuestion() {
        val view = play(RecordedStreams.basic)
        val local = msg("local-q", MessageRole.User, null, "Hello there")
        val s = ThreadLogic.mergeRun(ConversationState(messages = listOf(local), temporary = true), view, ignoreUser = true)
        assertEquals(listOf("local-q", view.replyIds.single()), s.messages.map { it.id })
        assertEquals("local-q", s.messages.last().parentId)
        assertEquals(listOf("local-q"), ThreadLogic.deleteLocal(s.messages, view.replyIds.single()).map { it.id })
        assertTrue(ThreadLogic.deleteLocal(s.messages, "local-q").isEmpty(), "a question goes with its answer")
    }

    @Test
    fun aGeneratedTitleReachesTheChat() {
        val view = play(RecordedStreams.basic)
        val chat = ServerJson.decodeFromString(Chat.serializer(), CHAT)
        val s = ThreadLogic.mergeRun(ConversationState(chat = chat, messages = listOf(view.userMessage!!)), view)
        assertEquals("Hello there", s.title)
    }
}

class CompareGroupTest {
    @Test
    fun storedVersionsOfTheSameRunAreComparedAfterAReload() {
        val a = msg("a1", MessageRole.Assistant, "q", runId = "r1")
        val b = msg("a2", MessageRole.Assistant, "q", runId = "r1")
        val c = msg("a3", MessageRole.Assistant, "q", runId = "r2")
        val s = ConversationState(messages = listOf(msg("q", MessageRole.User, null), a), siblings = mapOf("a1" to listOf("a1", "a2", "a3")))
        assertEquals(listOf("a1", "a2"), ThreadLogic.compareGroup(s, mapOf("a2" to b, "a3" to c), a).map { it.id })
        assertTrue(ThreadLogic.compareGroup(s, emptyMap(), a).isEmpty(), "until the versions are loaded")
        assertTrue(ThreadLogic.compareGroup(s, mapOf("a3" to c), a).isEmpty(), "a regenerated version is not compared")
    }
}

class BranchTest {
    @Test
    fun threadAndEarlierMessages() {
        val newest =
            thread(
                """{"chatId":"c1","leafId":"a2","activeLeafId":"a2","earlierCount":2,"activeRunIds":[],"items":[${item("q2", "a1", "user")},${item("a2", "q2", "assistant", "[\"a2\",\"a2b\"]")}]}""",
            )
        var s = ThreadLogic.withThread(ConversationState(), newest)
        assertEquals(listOf("q2", "a2"), s.messages.map { it.id })
        assertEquals(2, s.earlierCount)
        assertEquals(listOf("a2", "a2b"), s.siblings["a2"])
        assertEquals(1 to 2, ThreadLogic.position(s.siblings["a2"]!!, "a2"))
        assertNull(ThreadLogic.position(listOf("q2"), "q2"))
        val older =
            thread(
                """{"chatId":"c1","leafId":"a1","activeLeafId":"a2","earlierCount":0,"activeRunIds":[],"items":[${item("q1", null, "user")},${item("a1", "q1", "assistant")}]}""",
            )
        s = ThreadLogic.withEarlier(s, older)
        assertEquals(listOf("q1", "a1", "q2", "a2"), s.messages.map { it.id })
        assertEquals(0, s.earlierCount)
        // A page that does not end where the branch starts (the branch changed meanwhile) is not used.
        val stale = thread("""{"chatId":"c1","leafId":"x","activeLeafId":"a2","earlierCount":0,"activeRunIds":[],"items":[${item("x", null, "user")}]}""")
        assertEquals(s, ThreadLogic.withEarlier(s, stale))
    }

    @Test
    fun replaceOneMessage() {
        val s = ConversationState(messages = listOf(msg("q", MessageRole.User, null), msg("a", MessageRole.Assistant, "q")))
        val edited = s.messages[1].copy(content = "fixed", edited = true)
        assertEquals("fixed", ThreadLogic.replaceMessage(s, edited).messages[1].content)
    }
}

class RepliesTest {
    @Test
    fun continueIsOfferedForRepliesThatStoppedEarly() {
        val done = msg("a", MessageRole.Assistant, "q")
        assertFalse(ThreadLogic.canContinue(done.copy(finishReason = FinishReason.Stop)))
        assertTrue(ThreadLogic.canContinue(done.copy(finishReason = FinishReason.Length)))
        assertTrue(ThreadLogic.canContinue(done.copy(status = MessageStatus.Cancelled, finishReason = FinishReason.Cancelled)))
        assertFalse(ThreadLogic.canContinue(done.copy(status = MessageStatus.Cancelled, content = "")))
        assertFalse(ThreadLogic.canContinue(msg("q", MessageRole.User, null).copy(finishReason = FinishReason.Length)))
    }

    @Test
    fun aReplyNobodyWritesAnyMoreIsInterrupted() {
        val stuck = msg("a", MessageRole.Assistant, "q", status = MessageStatus.Streaming)
        assertTrue(ThreadLogic.interrupted(stuck, ConversationState(messages = listOf(stuck))))
        assertFalse(ThreadLogic.interrupted(stuck, ConversationState(messages = listOf(stuck), loading = true)))
        val view = play(RecordedStreams.basic, upTo = 6)
        val live = view.messages.single()
        assertFalse(ThreadLogic.interrupted(live, ConversationState(messages = listOf(live), runs = mapOf(view.runId to view))))
    }

    @Test
    fun temporaryHistoryLeavesOutFailedReplies() {
        val list =
            listOf(
                msg("q1", MessageRole.User, null, "first"),
                msg("a1", MessageRole.Assistant, "q1", "answer"),
                msg("q2", MessageRole.User, "a1", "second"),
                msg("a2", MessageRole.Assistant, "q2", "", status = MessageStatus.Failed),
                msg("q3", MessageRole.User, "a2", "third"),
            )
        assertEquals(listOf("first", "answer", "second", "third"), ThreadLogic.temporaryHistory(list).map { it.content })
    }

    @Test
    fun finalTextIsWhatTheServerStored() {
        val view = play(RecordedStreams.basic)
        val completed = events(RecordedStreams.basic).filterIsInstance<MessageCompletedEvent>().single().message
        assertEquals(completed.content.trim(), ThreadLogic.copyText(view.messages.single()))
    }
}

class SuggestionsTest {
    @Test
    fun theModelsOwnWinOverTheServers() {
        val server = listOf(Suggestion("Plan a trip", "to Lisbon", "Plan a 3-day trip to Lisbon"), Suggestion(" ", null, "  "))
        assertEquals(listOf("Plan a trip"), ThreadLogic.suggestions(null, server).map { it.title })
        assertEquals("to Lisbon", ThreadLogic.suggestions(null, server).single().detail)
        val model = ServerJson.decodeFromString(Model.serializer(), MODEL)
        assertEquals(listOf("Explain"), ThreadLogic.suggestions(model, server).map { it.title })
        assertEquals(4, ThreadLogic.suggestions(null, List(6) { Suggestion("t$it", null, "p$it") }).size)
    }
}

private const val CHAT =
    """{"id":"01a13917-3a86-7108-be3a-7407b96cf439","owner":{"id":"u1","name":"Ann","avatarUrl":null},"title":null,"pinned":false,"archived":false,"archivedAt":null,"projectId":null,"tags":[],"models":["mock"],"systemPrompt":null,"params":{},"toolIds":[],"features":null,"activeLeafId":null,"contextSummaryEnabled":true,"usageSummary":{"inputTokens":0,"outputTokens":0,"reasoningTokens":0,"cachedInputTokens":0,"totalTokens":0,"modelCalls":0,"costMicros":null,"costComplete":true,"currency":"USD"},"messageCount":0,"lastMessageAt":null,"lastReadAt":null,"unread":false,"active":false,"createdAt":"2026-10-14T06:26:26Z","updatedAt":"2026-10-14T06:26:26Z"}"""

private const val MODEL =
    """{"id":"m1","kind":"custom","name":"Tutor","description":null,"baseModelId":"mock","connection":null,"otherConnections":[],"upstreamId":null,"ownedBy":null,"owner":null,"tags":[],"iconUrl":null,"enabled":true,"hidden":false,"available":true,"unavailableReason":null,"overridden":false,"isDefault":false,"position":0,"capabilities":{"vision":false,"fileUpload":true,"fileContext":true,"webSearch":true,"imageGeneration":false,"codeInterpreter":true,"citations":true,"statusUpdates":true,"builtinTools":true,"usage":true,"reasoning":false,"toolCalling":true},"defaultFeatures":{"webSearch":false,"imageGeneration":false,"codeInterpreter":false},"params":null,"systemPrompt":null,"suggestions":[{"title":"Explain","prompt":"Explain this to me"}],"knowledgeIds":[],"toolServerIds":[],"builtinTools":null,"skillIds":[],"voice":null,"access":null,"accessInherited":true,"contextWindow":null,"contextWindowSource":"unknown","myAccess":"read","arena":null,"contextWindowTokens":null,"maxOutputTokens":null,"meta":{},"version":0,"createdAt":"2026-10-14T06:26:26Z","updatedAt":"2026-10-14T06:26:26Z"}"""

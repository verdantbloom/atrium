package atrium.features.chatthread

import atrium.core.api.ApiJson
import atrium.core.api.Chat
import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.chat.MessageTree
import atrium.core.seams.ChatState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun j(s: String): JsonElement = ApiJson.parseToJsonElement(s)

private fun user(
    id: String,
    parent: String?,
    vararg children: String,
) = ChatMessage(id = id, parentId = parent, childrenIds = children.toList(), role = "user", content = "q $id", timestamp = 1)

private fun ai(
    id: String,
    parent: String?,
    vararg children: String,
) = ChatMessage(id = id, parentId = parent, childrenIds = children.toList(), role = "assistant", content = "a $id", done = true, model = "mock")

private fun tree(
    current: String,
    vararg ms: ChatMessage,
) = ChatHistory(ms.associateBy { it.id }, current)

/** u1 → a1 → u2 → (a2 | a2b); a2b is the current branch. */
private val branched =
    tree(
        "a2b",
        user("u1", null, "a1"),
        ai("a1", "u1", "u2"),
        user("u2", "a1", "a2", "a2b"),
        ai("a2", "u2"),
        ai("a2b", "u2"),
    )

class SiblingsTest {
    @Test
    fun answersToTheSameQuestionAreSiblings() {
        val s = ThreadLogic.siblings(branched, "a2b")
        assertEquals(listOf("a2", "a2b"), s.ids)
        assertEquals(1, s.index)
        assertEquals("a2", s.previous)
        assertNull(s.next)
        assertEquals(1, ThreadLogic.siblings(branched, "a1").count)
    }

    @Test
    fun rootQuestionsAreSiblingsToo() {
        val h =
            tree(
                "a9",
                user("u1", null, "a1"),
                ai("a1", "u1"),
                user("u9", null, "a9").copy(timestamp = 2),
                ai("a9", "u9"),
            )
        val s = ThreadLogic.siblings(h, "u9")
        assertEquals(listOf("u1", "u9"), s.ids)
        assertEquals(1, s.index)
    }

    @Test
    fun switchingToASiblingFollowsItsLatestBranch() {
        val h = branched.copy(currentId = MessageTree.latestLeaf(branched, "a2"))
        assertEquals("a2", h.currentId)
        assertEquals(listOf("u1", "a1", "u2", "a2"), MessageTree.branch(h).map { it.id })
    }
}

class DeleteMessageTest {
    @Test
    fun deletingAQuestionRemovesItsAnswersAndKeepsLaterTurns() {
        val h = ThreadLogic.deleteMessage(branched, "u2")
        assertEquals(setOf("u1", "a1"), h.messages.keys)
        assertEquals(emptyList(), h.messages.getValue("a1").childrenIds)
        assertEquals("a1", h.currentId)
    }

    @Test
    fun deletingAnAnswerMovesTheNextQuestionUp() {
        // Same rule as the server: the message and its direct replies go, their replies move to the parent.
        val h =
            tree(
                "a2",
                user("u1", null, "a1"),
                ai("a1", "u1", "u2"),
                user("u2", "a1", "a2"),
                ai("a2", "u2"),
            )
        val out = ThreadLogic.deleteMessage(h, "a1")
        assertEquals(setOf("u1", "a2"), out.messages.keys)
        assertEquals(listOf("a2"), out.messages.getValue("u1").childrenIds)
        assertEquals("u1", out.messages.getValue("a2").parentId)
        assertEquals("a2", out.currentId)
    }

    @Test
    fun deletingOneOfTwoAnswersKeepsTheOther() {
        val out = ThreadLogic.deleteMessage(branched, "a2b")
        assertEquals(listOf("a2"), out.messages.getValue("u2").childrenIds)
        assertEquals("a2", out.currentId)
    }

    @Test
    fun deletingTheOnlyRootEmptiesTheChat() {
        val h = tree("a1", user("u1", null, "a1"), ai("a1", "u1"))
        val out = ThreadLogic.deleteMessage(h, "u1")
        assertTrue(out.messages.isEmpty())
        assertNull(out.currentId)
    }

    @Test
    fun unknownIdChangesNothing() {
        assertEquals(branched, ThreadLogic.deleteMessage(branched, "nope"))
    }
}

class EventReducerTest {
    private val streamingState =
        ChatState(
            chatId = "c1",
            history =
                tree(
                    "a1",
                    user("u1", null, "a1"),
                    ChatMessage(id = "a1", parentId = "u1", role = "assistant", done = false, model = "mock"),
                ),
            streaming = setOf("a1"),
        )

    private fun ev(
        type: String,
        data: String?,
        chat: String? = "c1",
        message: String? = "a1",
    ) = ThreadEvent(type, chat, message, data?.let { j(it) })

    private fun delta(text: String) =
        ev(
            "response:completion",
            """{"type":"response.output_text.delta","item_id":"msg_1","output_index":0,"content_index":0,"delta":"$text"}""",
        )

    @Test
    fun deltasAppendAndTheFinalEventEndsTheStream() {
        var s = streamingState
        for (d in listOf("The", " latency", " is", " so.")) s = ThreadLogic.apply(s, delta(d))
        assertEquals(
            "The latency is so.",
            s.history.messages
                .getValue("a1")
                .content,
        )
        assertTrue(s.isStreaming)
        s =
            ThreadLogic.apply(
                s,
                ev(
                    "chat:completion",
                    """{"done":true,"title":"Latency","output":[{"type":"message","id":"msg_1","status":"completed","role":"assistant","content":[{"type":"output_text","text":"The latency is so."}]}]}""",
                ),
            )
        assertFalse(s.isStreaming)
        assertEquals(
            true,
            s.history.messages
                .getValue("a1")
                .done,
        )
        assertEquals("Latency", s.title)
    }

    @Test
    fun eventsOfOtherChatsAndUnknownMessagesAreIgnored() {
        assertEquals(streamingState, ThreadLogic.apply(streamingState, delta("x").copy(chatId = "c2")))
        assertEquals(streamingState, ThreadLogic.apply(streamingState, delta("x").copy(messageId = "other")))
        assertEquals(streamingState, ThreadLogic.apply(streamingState, ev("chat:title", "\"Other\"", chat = "c2")))
    }

    @Test
    fun aNewChatAdoptsTheServerIdFromItsFirstEvent() {
        val fresh = streamingState.copy(chatId = null)
        val s = ThreadLogic.apply(fresh, delta("Hi").copy(chatId = "server-id"))
        assertEquals("server-id", s.chatId)
        assertEquals(
            "Hi",
            s.history.messages
                .getValue("a1")
                .content,
        )
        // An early title event (before the HTTP response) is kept too.
        val titled = ThreadLogic.apply(fresh, ev("chat:title", "\"Greeting\"", chat = "server-id"))
        assertEquals("server-id", titled.chatId)
        assertEquals("Greeting", titled.title)
    }

    @Test
    fun temporaryChatsNeverAdoptAnId() {
        val temp = streamingState.copy(chatId = null, temporary = true)
        val s = ThreadLogic.apply(temp, delta("Hi").copy(chatId = "temporary:sid"))
        assertNull(s.chatId)
        assertEquals(
            "Hi",
            s.history.messages
                .getValue("a1")
                .content,
        )
    }

    @Test
    fun emptyTitlesAreIgnored() {
        val s = ThreadLogic.apply(streamingState.copy(title = "Kept"), ev("chat:title", "\"\""))
        assertEquals("Kept", s.title)
    }

    @Test
    fun errorsEndTheStreamWithTheMessage() {
        val s = ThreadLogic.apply(streamingState, ev("chat:message:error", """{"error":{"content":"Upstream said no"},"done":true}"""))
        assertFalse(s.isStreaming)
        assertEquals(
            "Upstream said no",
            s.history.messages
                .getValue("a1")
                .errorText,
        )
    }

    @Test
    fun cancelKeepsThePartialOutputAndStopsEveryAnswerToTheQuestion() {
        var s = ThreadLogic.apply(streamingState, delta("Partial"))
        s =
            s.copy(
                history = MessageTree.append(s.history, ChatMessage(id = "a1b", parentId = "u1", role = "assistant", done = false)),
                streaming = s.streaming + "a1b",
            )
        s =
            ThreadLogic.apply(
                s,
                ev(
                    "chat:tasks:cancel",
                    """{"output":[{"type":"message","id":"msg_1","status":"incomplete","role":"assistant","content":[{"type":"output_text","text":"Partial"}]}]}""",
                ),
            )
        assertFalse(s.isStreaming)
        assertEquals(
            "Partial",
            s.history.messages
                .getValue("a1")
                .content,
        )
        assertEquals(
            true,
            s.history.messages
                .getValue("a1b")
                .done,
        )
    }

    @Test
    fun followUpsLandOnTheAnswer() {
        val s = ThreadLogic.apply(streamingState, ev("chat:message:follow_ups", """{"follow_ups":["Why?","How?"]}"""))
        assertEquals(
            listOf("Why?", "How?"),
            s.history.messages
                .getValue("a1")
                .followUps,
        )
    }

    @Test
    fun outletsReplaceTheContentOfTheMessagesTheyReturn() {
        val done = ThreadLogic.apply(streamingState, delta("raw answer"))
        val s =
            ThreadLogic.apply(
                done,
                ev("chat:outlet", """{"messages":[{"id":"u1","role":"user","content":"q u1"},{"id":"a1","role":"assistant","content":"raw answer (filtered)"},{"id":"zz","content":"x"}]}"""),
            )
        assertEquals(
            "raw answer (filtered)",
            s.history.messages
                .getValue("a1")
                .content,
        )
        assertTrue(s.history.messages.getValue("u1") === done.history.messages.getValue("u1"), "unchanged messages keep their identity")
        assertFalse("zz" in s.history.messages)
    }

    @Test
    fun effectsOfChatLevelEvents() {
        val idle = streamingState.copy(streaming = emptySet())
        assertEquals(EventEffect.RefreshList, ThreadLogic.effect(idle, ev("chat:list", """{"chat_id":"c1"}""")))
        // A reply started elsewhere for the open chat: load it.
        assertEquals(EventEffect.Refresh, ThreadLogic.effect(idle, ev("chat:active", """{"active":true}""", message = "elsewhere")))
        // The server finished but we still think it streams: settle.
        assertEquals(EventEffect.Reconcile, ThreadLogic.effect(streamingState, ev("chat:active", """{"active":false}""")))
        assertEquals(EventEffect.RefreshList, ThreadLogic.effect(idle, ev("chat:active", """{"active":false}""")))
        assertEquals(EventEffect.RefreshList, ThreadLogic.effect(idle, ev("chat:active", """{"active":true}""", chat = "c2")))
        assertEquals(EventEffect.Refresh, ThreadLogic.effect(idle, ev("chat:reload", null)))
        assertEquals(EventEffect.None, ThreadLogic.effect(idle, delta("x")))
    }

    @Test
    fun tagsPayload() {
        assertEquals(listOf("science", "space"), ThreadLogic.tags(j("""["science","space"]""")))
        assertNull(ThreadLogic.tags(j("{}")))
    }
}

class TreeHelpersTest {
    @Test
    fun unfinishedRepliesAreThoseNotDone() {
        val h =
            tree(
                "a2",
                user("u1", null, "a1", "a2"),
                ai("a1", "u1"),
                ChatMessage(id = "a2", parentId = "u1", role = "assistant", done = false),
            )
        assertEquals(setOf("a2"), ThreadLogic.unfinished(h))
    }

    @Test
    fun mergeKeepsFinishedRepliesAndCanKeepTheVisibleBranch() {
        val local = branched.copy(currentId = "a2")
        val server = branched.copy(messages = branched.messages + ("a2" to ai("a2", "u2").copy(done = false)), currentId = "a2b")
        val merged = ThreadLogic.mergeHistory(local, server, keepCurrent = true)
        assertEquals(true, merged.messages.getValue("a2").done)
        assertEquals("a2", merged.currentId)
        assertEquals("a2b", ThreadLogic.mergeHistory(local, server, keepCurrent = false).currentId)
    }

    @Test
    fun promptMessagesSkipFailedAndEmptyAnswers() {
        val branch =
            listOf(
                user("u1", null),
                ai("a1", "u1").copy(content = "", error = j("""{"content":"x"}""")),
                user("u2", "a1"),
            )
        val out = ThreadLogic.promptMessages(branch)
        assertEquals(listOf("user", "user"), out.map { it["role"].str })
        assertEquals("q u2", out[1]["content"].str)
    }
}

class HookBodyTest {
    @Test
    fun completedAndActionBodiesCarryTheBranch() {
        val branch = MessageTree.branch(branched)
        val body = ThreadLogic.hookBody("mock", branch, "c1", "a2b", "sid-1")
        // Shape of contract/fixtures/inference/completed.json ("echo").
        assertEquals(setOf("model", "messages", "chat_id", "id", "session_id"), body.keys)
        assertEquals("a2b", body["id"].str)
        val msgs = body["messages"] as kotlinx.serialization.json.JsonArray
        assertEquals(listOf("u1", "a1", "u2", "a2b"), msgs.map { it.obj!!["id"].str })
        assertEquals(setOf("id", "role", "content"), msgs[0].obj!!.keys)
    }
}

class TaskResultTest {
    private fun completion(content: String): JsonElement =
        JsonObject(
            mapOf(
                "object" to j("\"chat.completion\""),
                "choices" to
                    j("""[{"index":0,"message":{"role":"assistant","content":${ApiJson.encodeToString(kotlinx.serialization.json.JsonPrimitive(content))}}}]"""),
            ),
        )

    @Test
    fun readsTheJsonInsideTheText() {
        val res = completion("Sure! {\"title\": \"Rust vs Kotlin\"} hope that helps")
        assertEquals("Rust vs Kotlin", ThreadLogic.titleFrom(res, "question"))
        assertEquals(listOf("tech", "lang"), ThreadLogic.tagsFrom(completion("{\"tags\": [\"tech\", \" lang \", \"\"]}")))
        assertEquals(listOf("Why?", "How?"), ThreadLogic.followUpsFrom(completion("{\"follow_ups\": [\"Why?\", \"How?\"]}")))
    }

    @Test
    fun fallsBackToTheQuestionWhenTheModelSaysNothingUseful() {
        // The mock model answers with prose; the fixture's echo model with an object without "title".
        assertEquals("What is up", ThreadLogic.titleFrom(completion("no json here"), "What is  up"))
        assertEquals("What is up", ThreadLogic.titleFrom(completion("{\"max_tokens\":1000}"), "  What is\nup "))
        assertEquals("a".repeat(100) + "...", ThreadLogic.titleFrom(null, "a".repeat(150)))
        assertEquals(emptyList(), ThreadLogic.tagsFrom(j("""{"detail":"Tags generation is disabled"}""")))
        assertEquals(emptyList(), ThreadLogic.followUpsFrom(completion("{broken")))
    }
}

/** `GET /api/v1/chats/{id}` as recorded in contract/fixtures/inference/socket.json ("history has both turns"). */
private const val CHAT_FIXTURE = """{"id": "c0000000-0000-0000-0000-000000000001", "user_id": "00000000-0000-0000-0000-000000000001", "title": "Existing", "chat": {"id": "c0000000-0000-0000-0000-000000000001", "title": "Existing", "models": ["mock"], "params": {}, "history": {"currentId": "a0000000-0000-0000-0000-000000000002", "messages": {"b0000000-0000-0000-0000-000000000001": {"id": "b0000000-0000-0000-0000-000000000001", "parentId": null, "childrenIds": ["a0000000-0000-0000-0000-000000000001"], "role": "user", "content": "first question", "timestamp": 1700001000, "models": ["mock"]}, "a0000000-0000-0000-0000-000000000001": {"id": "a0000000-0000-0000-0000-000000000001", "parentId": "b0000000-0000-0000-0000-000000000001", "childrenIds": ["b0000000-0000-0000-0000-000000000002"], "role": "assistant", "content": "first answer", "model": "mock", "done": true, "timestamp": 1700001001}, "b0000000-0000-0000-0000-000000000002": {"id": "b0000000-0000-0000-0000-000000000002", "parentId": "a0000000-0000-0000-0000-000000000001", "childrenIds": ["a0000000-0000-0000-0000-000000000002"], "role": "user", "content": "second question", "timestamp": 1700000000, "models": ["mock"]}, "a0000000-0000-0000-0000-000000000002": {"id": "a0000000-0000-0000-0000-000000000002", "parentId": "b0000000-0000-0000-0000-000000000002", "childrenIds": [], "role": "assistant", "content": "Server load returns. Under.", "done": true, "model": "mock", "timestamp": 1700001002, "modelIdx": 0, "output": [{"type": "message", "id": "msg_0123456789abcdef01234567", "status": "completed", "role": "assistant", "content": [{"type": "output_text", "text": "Server load returns. Under."}]}], "usage": {"prompt_tokens": 4, "completion_tokens": 4, "total_tokens": 8, "input_tokens": 4, "output_tokens": 4}}}}, "messages": [], "tags": [], "files": [], "timestamp": 1700001000000}, "updated_at": 1700001002, "created_at": 1700001000, "share_id": null, "archived": false, "pinned": false, "meta": {}, "variables": {}, "folder_id": null, "tasks": null, "summary": null, "current_message_id": "a0000000-0000-0000-0000-000000000002", "context_usage": null}"""

class ChatFixtureTest {
    @Test
    fun aRecordedChatDecodesIntoTheVisibleBranch() {
        val chat = ApiJson.decodeFromString(Chat.serializer(), CHAT_FIXTURE)
        val branch = MessageTree.branch(chat.chat.history)
        assertEquals(listOf("first question", "first answer", "second question", "Server load returns. Under."), branch.map { it.content })
        assertEquals(emptySet(), ThreadLogic.unfinished(chat.chat.history))
        assertEquals("mock", modelLabel(branch.last()))
        assertEquals(
            "message",
            branch
                .last()
                .output!!
                .first()
                .obj!!["type"]
                .str,
        )
    }
}

class PromptSuggestionsTest {
    private fun json(s: String): JsonElement = ApiJson.parseToJsonElement(s)

    @Test
    fun serverDefaultsWithTwoLineTitles() {
        val server = json("""[{"title": ["Plan a trip", "to the coast"], "content": "Plan a weekend trip."}, {"title": [], "content": "  "}]""")
        val list = ThreadLogic.suggestions(null, server)
        assertEquals(listOf(PromptSuggestion("Plan a trip", "to the coast", "Plan a weekend trip.")), list)
    }

    @Test
    fun theModelsOwnWinAndAtMostFour() {
        val own = (1..6).map { json("""{"title": "Idea $it", "content": "Do $it"}""").obj!! }
        val server = json("""[{"title": ["Server"], "content": "x"}]""")
        val list = ThreadLogic.suggestions(own, server)
        assertEquals(4, list.size)
        assertEquals(PromptSuggestion("Idea 1", null, "Do 1"), list.first())
    }

    @Test
    fun aMissingTitleUsesTheTextsFirstLine() {
        val list = ThreadLogic.suggestions(null, json("""[{"content": "Summarise this\nin three points"}]"""))
        assertEquals("Summarise this", list.single().title)
        assertTrue(ThreadLogic.suggestions(null, null).isEmpty())
    }
}

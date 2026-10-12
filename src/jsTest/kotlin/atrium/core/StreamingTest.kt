package atrium.core

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.Model
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.socket.ChatActive
import atrium.core.socket.StatusEvent
import atrium.core.socket.decodeAs
import atrium.core.streaming.CompletionRequest
import atrium.core.streaming.MessageEvents
import atrium.core.streaming.OutputItems
import atrium.core.streaming.SseParser
import atrium.core.streaming.applyCompletionChunk
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun j(s: String): JsonElement = ApiJson.parseToJsonElement(s)

private fun o(s: String): JsonObject = j(s) as JsonObject

class OutputItemsTest {
    @Test
    fun textDeltasCreateTheMessageItem() {
        var out = JsonArray(emptyList())
        for (d in listOf("Hel", "lo ", "world")) {
            out = OutputItems.applyResponseStreamEvent(out, o("""{"type":"response.output_text.delta","item_id":"msg_1","output_index":0,"content_index":0,"delta":"$d"}"""))
        }
        assertEquals(1, out.size)
        assertEquals("message", out[0].obj!!["type"].str)
        assertEquals("Hello world", OutputItems.text(out))
    }

    @Test
    fun reasoningThenMessage() {
        var out = JsonArray(emptyList())
        out = OutputItems.applyResponseStreamEvent(out, o("""{"type":"response.reasoning_text.delta","item_id":"r_1","output_index":0,"content_index":0,"delta":"think"}"""))
        out = OutputItems.applyResponseStreamEvent(out, o("""{"type":"response.output_text.delta","item_id":"msg_1","output_index":1,"content_index":0,"delta":"answer"}"""))
        assertEquals(listOf("reasoning", "message"), out.map { it.obj!!["type"].str })
        assertEquals("answer", OutputItems.text(out))
        assertEquals("think", OutputItems.reasoning(out))
    }

    @Test
    fun functionCallItemsAndArguments() {
        var out = JsonArray(emptyList())
        out =
            OutputItems.applyResponseStreamEvent(
                out,
                o("""{"type":"response.output_item.added","output_index":0,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"search","arguments":"","status":"in_progress"}}"""),
            )
        out = OutputItems.applyResponseStreamEvent(out, o("""{"type":"response.function_call_arguments.delta","item_id":"call_1","output_index":0,"delta":"{\"q\":"}"""))
        out = OutputItems.applyResponseStreamEvent(out, o("""{"type":"response.function_call_arguments.delta","item_id":"call_1","output_index":0,"delta":"1}"}"""))
        assertEquals("{\"q\":1}", OutputItems.ofType(out, "function_call").single()["arguments"].str)
        out =
            OutputItems.applyResponseStreamEvent(
                out,
                o("""{"type":"response.output_item.done","output_index":0,"item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"search","arguments":"{}","status":"completed"}}"""),
            )
        assertEquals(1, out.size)
        assertEquals("completed", out[0].obj!!["status"].str)
    }

    @Test
    fun unknownEventsAreIgnored() {
        val out = OutputItems.applyResponseStreamEvent(JsonArray(emptyList()), o("""{"type":"response.something_new","x":1}"""))
        assertTrue(out.isEmpty())
    }
}

class MessageEventsTest {
    private val start = ChatMessage(id = "a1", role = "assistant", done = false)

    @Test
    fun streamedDeltasThenTerminalSnapshot() {
        var m = start
        for (d in listOf("The ", "latency ", "is so. ")) {
            m = MessageEvents.apply(m, "response:completion", j("""{"type":"response.output_text.delta","item_id":"msg_1","output_index":0,"content_index":0,"delta":"$d"}"""))
        }
        assertEquals("The latency is so. ", m.content)
        val done = j("""{"done":true,"output":[{"type":"message","id":"msg_1","status":"completed","role":"assistant","content":[{"type":"output_text","text":"The latency is so."}]}],"title":"T","usage":{"total_tokens":5}}""")
        assertTrue(MessageEvents.isTerminal("chat:completion", done))
        m = MessageEvents.apply(m, "chat:completion", done)
        assertEquals("The latency is so.", m.content, "the final output replaces the streamed text (trailing space stripped)")
        assertEquals(true, m.done)
        assertEquals(5, m.usage!!["total_tokens"].toString().toInt())
    }

    @Test
    fun rawPassthroughChunksAreIgnored() {
        val m = MessageEvents.apply(start, "response:completion", j("""{"choices":[{"delta":{"role":"assistant","content":""}}]}"""))
        assertEquals(start, m)
    }

    @Test
    fun nonStreamingCompletion() {
        val m = MessageEvents.apply(start, "chat:completion", j("""{"id":"x","choices":[{"message":{"content":"whole answer"}}]}"""))
        assertEquals("whole answer", m.content)
        assertFalse(MessageEvents.isTerminal("chat:completion", j("""{"choices":[]}""")))
    }

    @Test
    fun errorsAndCancel() {
        val e = MessageEvents.apply(start, "chat:message:error", j("""{"error":{"content":"Model not found"},"done":true}"""))
        assertEquals("Model not found", e.errorText)
        assertEquals(true, e.done)
        val streamErr = MessageEvents.apply(start, "chat:completion", j("""{"error":"upstream failed"}"""))
        assertEquals("upstream failed", streamErr.errorText)
        val cancelled = MessageEvents.apply(start.copy(content = "par"), "chat:tasks:cancel", JsonNull)
        assertEquals(true, cancelled.done)
        assertEquals("par", cancelled.content)
        assertTrue(MessageEvents.isTerminal("chat:tasks:cancel", null))
    }

    @Test
    fun statusSourcesFollowUpsFilesEmbeds() {
        var m = MessageEvents.apply(start, "status", j("""{"action":"web_search","description":"Searching","done":false}"""))
        m = MessageEvents.apply(m, "status", j("""{"description":"Done","done":true}"""))
        assertEquals(2, m.statusHistory!!.size)
        assertEquals("Done", MessageEvents.statusText(m.statusHistory.last()))
        m = MessageEvents.apply(m, "source", j("""{"source":{"name":"doc.pdf"},"document":["x"],"metadata":[{}]}"""))
        m = MessageEvents.apply(m, "citation", j("""{"type":"code_execution","id":"ce1","code":"print(1)"}"""))
        m = MessageEvents.apply(m, "citation", j("""{"type":"code_execution","id":"ce1","result":{"output":"1"}}"""))
        assertEquals(1, m.sources!!.size)
        assertEquals(1, m.codeExecutions!!.size)
        m = MessageEvents.apply(m, "chat:message:follow_ups", j("""{"follow_ups":["Why?","How?"]}"""))
        assertEquals(listOf("Why?", "How?"), m.followUps)
        m = MessageEvents.apply(m, "files", j("""{"files":[{"type":"image","url":"/x.png"}]}"""))
        assertEquals(1, m.files!!.size)
        m = MessageEvents.apply(m, "embeds", j("""{"embeds":["<b>1</b>"]}"""))
        m = MessageEvents.apply(m, "chat:message:embeds", j("""{"embeds":["<b>2</b>"]}"""))
        assertEquals(2, m.embeds!!.size)
        m = MessageEvents.apply(m, "embeds", j("""{"embeds":["<b>3</b>"],"replace":true}"""))
        assertEquals(1, m.embeds!!.size)
    }

    @Test
    fun pluginContentEvents() {
        var m = MessageEvents.apply(start, "message", j("""{"content":"a"}"""))
        m = MessageEvents.apply(m, "chat:message:delta", j("""{"content":"b"}"""))
        assertEquals("ab", m.content)
        m = MessageEvents.apply(m, "replace", j("""{"content":"z"}"""))
        assertEquals("z", m.content)
        assertEquals(m, MessageEvents.apply(m, "chat:title", j("\"x\"")))
    }
}

class SseTest {
    @Test
    fun eventsAcrossChunkBoundaries() {
        val p = SseParser()
        val out = mutableListOf<String>()
        out += p.feed("data: {\"a\"")
        out += p.feed(":1}\n\ndata: second\r\n")
        out += p.feed("\n: comment\n\ndata: [DONE]\n\n")
        assertEquals(listOf("{\"a\":1}", "second", "[DONE]"), out)
    }

    @Test
    fun multiLineDataAndFinish() {
        val p = SseParser()
        assertEquals(emptyList(), p.feed("data: one\ndata: two\n"))
        assertEquals(listOf("one\ntwo"), p.feed("\n"))
        assertEquals(emptyList(), p.feed("data: tail"))
        assertEquals(listOf("tail"), p.finish())
    }

    @Test
    fun directModeChunks() {
        var m = ChatMessage(id = "a", role = "assistant")
        m = m.applyCompletionChunk("""{"sources":[{"source":{"name":"s"}}]}""")
        m = m.applyCompletionChunk("""{"choices":[{"delta":{"reasoning_content":"hmm"}}]}""")
        m = m.applyCompletionChunk("""{"choices":[{"delta":{"content":"Hi"}}]}""")
        m = m.applyCompletionChunk("""{"choices":[{"delta":{"content":" there"},"finish_reason":null}]}""")
        m = m.applyCompletionChunk("""{"usage":{"total_tokens":3}}""")
        m = m.applyCompletionChunk("not json")
        assertEquals("Hi there", m.content)
        assertEquals("hmm", OutputItems.reasoning(m.output))
        assertEquals(1, m.sources!!.size)
        assertEquals(3, m.usage!!["total_tokens"].toString().toInt())
    }
}

class CompletionRequestTest {
    private val model = Model(id = "mock", name = "mock", ownedBy = "openai")
    private val user = ChatMessage(id = "u1", role = "user", content = "hi", childrenIds = listOf("a1"), models = listOf("mock"))

    @Test
    fun newSavedChat() {
        val body = CompletionRequest(model, user, "a1", "sid", newChat = true).toJson()
        assertEquals(JsonNull, body["parent_id"], "parent_id must be an explicit null for a new chat")
        assertNull(body["chat_id"])
        assertNull(body["messages"])
        assertEquals("sid", body["session_id"].str)
        assertEquals("a1", body["id"].str)
        assertEquals("a1", (body["message_ids"] as JsonArray)[0].obj!!["message_id"].str)
        assertEquals(true, body["background_tasks"].obj!!["title_generation"].toString().toBoolean())
        assertEquals("hi", body["user_message"].obj!!["content"].str)
        assertTrue(body["variables"].obj!!.containsKey("{{CURRENT_DATE}}"))
    }

    @Test
    fun temporaryChatSendsHistoryAndFeatures() {
        val body =
            CompletionRequest(
                model,
                user.copy(parentId = "a0"),
                "a1",
                "sid",
                chatId = "temporary:x",
                parentId = "a0",
                history = listOf(atrium.core.api.jsonObject("role" to "user", "content" to "hi")),
                features = mapOf("web_search" to true),
            ).toJson()
        assertEquals("temporary:x", body["chat_id"].str)
        assertEquals("a0", body["parent_id"].str)
        assertEquals(1, (body["messages"] as JsonArray).size)
        assertEquals("true", body["features"].obj!!["web_search"].toString())
        assertEquals("false", body["features"].obj!!["image_generation"].toString())
        assertNull(body["background_tasks"].obj!!["title_generation"])
    }
}

class SocketEventsTest {
    @Test
    fun typedPayloads() {
        val active = j("""{"active":true,"folder_id":null}""").let { it.decodeAs<ChatActive>() }
        assertEquals(true, active?.active)
        val status = j("""{"action":"web_search","description":"Searching","done":false,"urls":["u"]}""").let { it.decodeAs<StatusEvent>() }
        assertEquals(listOf("u"), status?.urls)
        assertNull(j("[1]").let { it.decodeAs<ChatActive>() })
    }
}

package atrium.features.chatthread

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.Model
import atrium.core.api.jsonObject
import atrium.core.api.str
import atrium.core.streaming.CompletionRequest
import atrium.core.streaming.SseParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DirectStreamTest {
    private val socketBody =
        CompletionRequest(
            model = Model(id = "mock", name = "mock"),
            userMessage = ChatMessage(id = "u1", role = "user", content = "hi"),
            assistantId = "a1",
            sessionId = null,
            chatId = "c1",
            parentId = null,
            newChat = true,
        ).toJson()

    @Test
    fun theDirectBodyHasNoRoutingFieldsAndTheWholeConversation() {
        assertTrue("parent_id" in socketBody)
        val body = DirectStream.body(socketBody, listOf(jsonObject("role" to "user", "content" to "hi")))
        for (key in listOf("session_id", "chat_id", "id", "message_ids", "parent_id", "user_message", "background_tasks")) {
            assertFalse(key in body, "$key must be dropped (it would switch the server to socket or emitter mode)")
        }
        assertEquals("mock", body["model"].str)
        assertEquals(1, (body["messages"] as JsonArray).size)
        assertTrue("features" in body && "variables" in body && "stream" in body)
        assertFalse(body.values.any { it == JsonNull })
    }

    @Test
    fun sseChunksBuildTheAnswer() {
        // Frames as the server passes them through from the upstream (contract/streaming.md §9).
        val stream =
            "data: {\"id\":\"chatcmpl-1\",\"object\":\"chat.completion.chunk\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"\"},\"finish_reason\":null}]}\n\n" +
                "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hel\"}}]}\n\n" +
                "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"}}]}\n\n" +
                "data: {\"id\":\"chatcmpl-1\",\"choices\":[],\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":2}}\n\n" +
                "data: [DONE]\n\n"
        val parser = SseParser()
        var m = ChatMessage(id = "a1", role = "assistant")
        // Fed in uneven pieces, like a network would.
        for (piece in stream.chunked(37)) {
            for (data in parser.feed(piece)) if (data != "[DONE]") m = DirectStream.apply(m, data)
        }
        assertEquals("Hello", m.content)
        assertEquals("2", m.usage?.get("completion_tokens").toString())
    }

    @Test
    fun aWholeJsonReplyAndErrorFramesAreUnderstood() {
        var m = ChatMessage(id = "a1", role = "assistant")
        m = DirectStream.apply(m, """{"id":"x","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"Whole"}}]}""")
        assertEquals("Whole", m.content)
        m = DirectStream.apply(m, """{"error":{"message":"Chat completion stream failed"}}""")
        assertEquals("Chat completion stream failed", m.errorText)
        assertEquals(m, DirectStream.apply(m, "not json"))
        assertEquals("x", ApiJson.parseToJsonElement("\"x\"").str)
    }
}

package atrium.core.server

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The generated client covers the spec: one function per operation, with the spec's method and path. */
class OperationCoverageTest {
    @Test
    fun everyOperationHasAFunction() {
        val index = OperationIndex.entries.associateBy { it.operationId }
        val missing = specOperations.filter { it.first !in index }.map { it.first }
        assertEquals(emptyList(), missing, "operations without a function")
        for ((id, method, path) in specOperations) {
            val e = index.getValue(id)
            assertEquals(method, e.method, id)
            assertEquals(path, e.path, id)
        }
        assertEquals(specOperations.size, OperationIndex.entries.size)
        assertEquals(specOperations.map { it.first }.toSet().size, specOperations.size, "operationIds are unique")
        assertTrue(specOperations.size > 400)
    }

    @Test
    fun noOperationIsOfTheRetiredApi() {
        for ((id, _, path) in specOperations) {
            assertTrue(path.startsWith("/api/v1/") || path.startsWith("/scim/v2/") || path.startsWith("/health/") || path.startsWith("/.well-known/"), "$id $path")
            assertFalse(path.contains("/auths/") || path.contains("/socket.io") || path.endsWith("/"), "$id $path")
        }
    }
}

class HttpTest {
    @Test
    fun queryLeavesOutNullsAndRepeatsLists() {
        assertEquals("/api/v1/chats", Http.url("/api/v1/chats", listOf("cursor" to null)))
        assertEquals(
            "/api/v1/chats?limit=20&tag=a%20b&tag=c&pinned=false",
            Http.url("/api/v1/chats", listOf("limit" to 20, "tag" to listOf("a b", "c"), "pinned" to false, "q" to null)),
        )
        assertEquals("/x?kind=custom", Http.url("/x", listOf("kind" to listOf(ModelKind("custom")))))
    }

    @Test
    fun modelIdsWithSlashesAreOneSegment() {
        assertEquals("openrouter%2Fanthropic%2Fclaude-x", Http.seg("openrouter/anthropic/claude-x"))
        assertEquals("llama3.1%3A8b", Http.seg("llama3.1:8b"))
    }

    @Test
    fun requestBodiesOmitUnsetFieldsAndKeepRequiredNulls() {
        val body = Http.jsonBody(SendMessageRequest.serializer(), SendMessageRequest(parentId = null, content = "Hi", models = listOf("mock")))
        val json = (body as Http.RequestBody.JsonBody).json.jsonObject
        assertEquals(JsonNull, json["parentId"], "required nullable fields are sent as null")
        assertEquals(setOf("parentId", "content", "models"), json.keys)
    }

    @Test
    fun patchClearSendsExplicitNulls() {
        val body = Http.jsonBody(ChatUpdate.serializer(), ChatUpdate(title = "New"), clear = setOf("projectId"))
        val json = (body as Http.RequestBody.JsonBody).json.jsonObject
        assertEquals(JsonPrimitive("New"), json["title"])
        assertEquals(JsonNull, json["projectId"])
        assertEquals(2, json.size)
    }

    @Test
    fun discriminatorsAreAlwaysSent() {
        val a: Attachment = FileAttachment(fileId = "0192a3c4-5d6e-7f80-9a1b-2c3d4e5f6a7b")
        val json = ServerJsonOut.encodeToJsonElement(Attachment.serializer(), a).jsonObject
        assertEquals("file", json["type"]?.jsonPrimitive?.content)
        val back = ServerJson.decodeFromJsonElement(Attachment.serializer(), json)
        assertEquals(a, back)
    }
}

class ProblemTest {
    @Test
    fun problemBodiesKeepCodeAndFieldErrors() {
        val p = ApiProblem.fromResponse(422, "Unprocessable", RecordedResponses.problem422, null)
        assertEquals(422, p.status)
        assertEquals(ApiProblem.VALIDATION_FAILED, p.code)
        assertEquals("unknown_field", p.fieldError("bogus")?.code)
        assertTrue(p.requestId!!.isNotEmpty())
        assertEquals("bogus: is not a known field.", p.text)
    }

    @Test
    fun extensionsAndRetryAfter() {
        val body = """{"type":"t","title":"No","status":403,"code":"permission_denied","detail":"Needs chat.share.","requestId":"r","errors":[],"permission":"chat.share"}"""
        val p = ApiProblem.fromResponse(403, "Forbidden", body, null)
        assertEquals("chat.share", p.permission)
        val limited = ApiProblem.fromResponse(429, "Too Many Requests", """{"type":"t","title":"Slow down","status":429,"code":"rate_limited","detail":null,"requestId":"r","errors":[]}""", "12")
        assertEquals(12, limited.retryAfterSeconds)
        assertEquals("Slow down", limited.text)
    }

    @Test
    fun nonProblemBodies() {
        val p = ApiProblem.fromResponse(502, "Bad Gateway", "<html>proxy</html>", null)
        assertEquals("http_502", p.code)
        assertEquals("Bad Gateway", p.title)
        assertTrue(ApiProblem.network().isNetwork)
        assertEquals(ApiProblem.UNAUTHENTICATED, ApiProblem.fromResponse(401, "", RecordedResponses.problem401, null).code)
        assertTrue(ApiProblem.fromResponse(404, "", RecordedResponses.problem404, null).isNotFound)
    }
}

/** The generated models read what the real server sends (recorded by scripts/capture-streams.mjs). */
class ApiDecodeTest {
    @Test
    fun instanceAndMethods() {
        val i = ServerJson.decodeFromString(Instance.serializer(), RecordedResponses.instance)
        assertEquals("atrium.v1", i.realtime.protocol)
        assertTrue(i.features.containsKey("notes"))
        val m = ServerJson.decodeFromString(AuthMethods.serializer(), RecordedResponses.authMethods)
        assertTrue(m.passwordLogin)
        assertFalse(m.setupRequired)
    }

    @Test
    fun meAndSettings() {
        val me = ServerJson.decodeFromString(Me.serializer(), RecordedResponses.me)
        assertEquals(UserRole.Admin, me.role)
        assertEquals(true, me.permissions["chat.share"])
        assertFalse(me.pending)
        val s = ServerJson.decodeFromString(UserSettings.serializer(), RecordedResponses.mySettings)
        assertTrue(s.version >= 0)
    }

    @Test
    fun modelsChatsThreadBannersRuns() {
        val models = ServerJson.decodeFromString(ModelPage.serializer(), RecordedResponses.models)
        assertTrue(models.items.any { it.id == "mock" })
        val chat = ServerJson.decodeFromString(Chat.serializer(), RecordedResponses.chat)
        assertEquals(listOf("mock"), chat.models)
        val page = ServerJson.decodeFromString(ChatPage.serializer(), RecordedResponses.chatPage)
        assertTrue(page.items.isNotEmpty())
        assertIs<CursorPage<ChatSummary>>(page)
        val thread = ServerJson.decodeFromString(ChatThread.serializer(), RecordedResponses.thread)
        assertEquals(MessageRole.User, thread.items.first().role)
        assertTrue(
            thread.items
                .last()
                .parts
                .isNotEmpty(),
        )
        val banners = ServerJson.decodeFromString(BannerList.serializer(), RecordedResponses.banners)
        assertEquals(BannerKind.Warning, banners.items.single().kind)
        val runs = ServerJson.decodeFromString(RunPage.serializer(), RecordedResponses.runs)
        assertTrue(runs.items.all { it.status == RunStatus.Completed })
    }

    @Test
    fun unknownEnumValuesAndVariantsAreKept() {
        assertEquals("sideways", ServerJson.decodeFromString(RunStatus.serializer(), "\"sideways\"").value)
        val part = ServerJson.decodeFromString(MessagePart.serializer(), """{"type":"hologram","x":1}""")
        assertIs<MessagePartUnknown>(part)
        assertEquals("hologram", part.type)
        val parts = ServerJson.decodeFromString(ListSerializer(MessagePart.serializer()), """[{"type":"text","text":"a"},{"type":"later"}]""")
        assertIs<TextPart>(parts[0])
        val event = ServerJson.decodeFromString(RunEvent.serializer(), """{"type":"run.teleported","runId":"r","seq":7}""")
        assertIs<RunEventUnknown>(event)
        assertEquals(7, event.seq)
        assertEquals(JsonObject(mapOf("type" to JsonPrimitive("later"))), (parts[1] as MessagePartUnknown).raw)
    }
}

class IdsTest {
    @Test
    fun uuid7() {
        val a = Ids.uuid7(1_700_000_000_000.0)
        val b = Ids.uuid7(1_700_000_000_001.0)
        assertTrue(Ids.isUuid7(a), a)
        assertTrue(a < b, "time ordered")
        assertEquals("018bcfe5-6800", a.substring(0, 13))
        assertNull(Regex("[A-F]").find(a))
    }
}

class SseParserTest {
    @Test
    fun eventsAcrossChunks() {
        val p = SseParser()
        assertEquals(emptyList(), p.feed("id: 1\nevent: run.sta"))
        val out = p.feed("rted\ndata: {\"a\":1}\n\n: ping\n\nid: 2\r\ndata: x\r\ndata: y\r\n\r\n")
        assertEquals(listOf(SseEvent("1", "run.started", "{\"a\":1}"), SseEvent("2", "message", "x\ny")), out)
    }

    @Test
    fun idPersistsAndIncompleteEventsAreDropped() {
        val p = SseParser()
        val out = p.feed("id: 5\ndata: a\n\ndata: b\n\ndata: c")
        assertEquals(listOf("5", "5"), out.map { it.id })
        assertEquals(emptyList(), p.finish())
    }

    @Test
    fun contentDisposition() {
        assertEquals("Q3 report.pdf", contentDispositionFileName("attachment; filename*=UTF-8''Q3%20report.pdf"))
        assertEquals("a.txt", contentDispositionFileName("attachment; filename=\"a.txt\""))
        assertNull(contentDispositionFileName(null))
    }
}

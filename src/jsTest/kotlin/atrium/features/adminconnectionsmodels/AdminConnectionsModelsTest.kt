package atrium.features.adminconnectionsmodels

import atrium.core.server.ApiProblem
import atrium.core.server.Connection
import atrium.core.server.ConnectionKind
import atrium.core.server.EveryoneAccess
import atrium.core.server.FieldError
import atrium.core.server.Model
import atrium.core.server.ServerJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Answers recorded from atrium-server (`GET /connections`, `GET /models`) for the backend's "Mock LLM". */
class AdminConnectionsModelsTest {
    private val connection =
        ServerJson.decodeFromString(
            Connection.serializer(),
            """{"id":"c1","kind":"openai","name":"Mock LLM","baseUrl":"http://127.0.0.1:22461/v1","auth":{"type":"api_key"},"apiKey":"********","prefix":null,
               "locality":"local","modelAllowlist":[],"tags":[],"headers":{},"enabled":true,"position":0,"azure":null,
               "timeouts":{"connectTimeoutMs":null,"firstTokenTimeoutMs":null,"idleTimeoutMs":null},"status":"ready","modelCount":3,
               "lastRefreshedAt":"2026-10-14T08:55:48.422Z","lastError":null,"version":1,"createdAt":"2026-10-14T08:55:48.392Z","updatedAt":"2026-10-14T08:55:48.392Z"}""",
        )

    private val model =
        ServerJson.decodeFromString(
            Model.serializer(),
            """{"id":"mock","kind":"base","name":"mock","description":null,"baseModelId":null,"connection":{"id":"c1","kind":"openai","name":"Mock LLM","personal":false},
               "otherConnections":[],"upstreamId":"mock","ownedBy":null,"owner":null,"tags":[],"iconUrl":null,"enabled":true,"hidden":false,"available":true,
               "unavailableReason":null,"overridden":false,"isDefault":false,"position":0,
               "capabilities":{"vision":true,"fileUpload":true,"fileContext":true,"webSearch":true,"imageGeneration":true,"codeInterpreter":true,"citations":true,"statusUpdates":true,"builtinTools":true,"usage":false,"reasoning":true,"toolCalling":true},
               "defaultFeatures":{"webSearch":false,"imageGeneration":false,"codeInterpreter":false},
               "params":{"temperature":null,"maxTokens":null,"topP":null,"topK":null,"minP":null,"frequencyPenalty":null,"presencePenalty":null,"seed":null,"stop":null,"reasoningEffort":null,"reasoningBudgetTokens":null,"functionCalling":null,"contextWindow":null,"keepAlive":null,"extra":null},
               "systemPrompt":null,"suggestions":[],"knowledgeIds":[],"toolServerIds":[],"builtinTools":null,"skillIds":[],"voice":null,
               "access":{"everyone":"none","grants":[]},"accessInherited":true,"contextWindow":null,"contextWindowSource":"unknown","myAccess":"owner","arena":null,"contextWindowTokens":null,"maxOutputTokens":null,
               "meta":{},"version":0,"createdAt":"2026-10-14T08:55:48.422Z","updatedAt":"2026-10-14T08:55:48.422Z"}""",
        )

    private fun obj(s: String) = ServerJson.parseToJsonElement(s) as JsonObject

    @Test
    fun mergePatchesKeepUnchangedFieldsOut() {
        assertEquals(obj("""{"b": {"c": 2}, "d": null}"""), mergePatch(obj("""{"a": 1, "b": {"c": 1}, "d": 3}"""), obj("""{"a": 1, "b": {"c": 2}}""")))
        val whole = patchReplacingWhole(obj("""{"h": {"x": "1", "y": "2"}, "n": "a"}"""), obj("""{"h": {"x": "1"}, "n": "a"}"""), setOf("h"))
        assertEquals(obj("""{"h": {"x": "1"}}"""), whole, "headers go whole, so a removed header is gone")
    }

    @Test
    fun connectionDraftRoundTripsAndPatches() {
        val d = ConnectionDraft.of(connection)
        assertTrue(d.errors().isEmpty())
        assertEquals(obj("{}"), d.patch(connection))
        // a new address carries the masked key, so the server can refuse it (CONN-20)
        val moved = d.copy(url = "http://10.0.0.5/v1/").patch(connection)
        assertEquals(JsonPrimitive("http://10.0.0.5/v1"), moved["baseUrl"])
        assertEquals(JsonPrimitive(MASK), moved["apiKey"])
        assertTrue(d.copy(url = "http://10.0.0.5/v1").needsKeyAgain(connection))
        assertEquals(obj("""{"timeouts": {"connectTimeoutMs": 5000}}"""), d.copy(connectTimeout = "5").patch(connection))
        assertEquals(setOf("name", "url", "key"), ConnectionDraft().errors().keys)
        val ollama = ConnectionDraft.empty(ConnectionKind.Ollama)
        assertEquals("none", ollama.authType)
        assertEquals("local", ollama.locality)
    }

    @Test
    fun connectionHelpers() {
        assertEquals("http://x/v1", ConnectionsLogic.normalizeUrl(" http://x/v1/ "))
        assertTrue(ConnectionsLogic.isValidPrefix("team_a"))
        assertFalse(ConnectionsLogic.isValidPrefix("my"))
        assertFalse(ConnectionsLogic.isValidPrefix("a.b"))
        assertEquals(listOf("a", "b"), ConnectionsLogic.splitList("a, b,,"))
        assertTrue(ConnectionsLogic.parseHeaders("""{"X-User": "{{USER_EMAIL}}"}""").isSuccess)
        assertTrue(ConnectionsLogic.parseHeaders("[1]").isFailure)
        val e =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "Invalid",
                errors = listOf(FieldError("apiKey", "secret_required", "x"), FieldError("baseUrl", "address_not_allowed", "y")),
            )
        val f = ConnectionsLogic.fieldErrors(e)
        assertTrue(f.getValue("key").contains("never sent to a new address"))
        assertTrue(f.containsKey("url"))
    }

    @Test
    fun modelDraftPatchesOnlyWhatChanged() {
        val d = ModelDraft.of(model)
        assertEquals(obj("{}"), d.patch(model))
        val p = d.copy(name = "Fast", temperature = "0.3", access = d.access.copy(inherit = false, everyone = true)).patch(model)
        assertEquals(JsonPrimitive("Fast"), p["name"])
        assertEquals(obj("""{"temperature": 0.3}"""), p["params"])
        assertEquals(obj("""{"everyone": "read", "grants": []}"""), p["access"])
        // back to the default access is a null
        val own = model.copy(accessInherited = false)
        assertEquals(JsonNull, ModelDraft.of(own).copy(access = AccessDraft(inherit = true, everyone = false, grants = emptyList())).patch(own)["access"])
        assertTrue(d.copy(temperature = "3").errors().containsKey("temperature"))
        assertTrue(d.copy(name = " ").errors().containsKey("name"))
    }

    @Test
    fun accessSummariesAndFilters() {
        assertEquals("Admins only (default)", ModelsLogic.accessSummary(model, "admins"))
        assertEquals("Everyone (default)", ModelsLogic.accessSummary(model, "everyone"))
        val everyone = model.copy(accessInherited = false, access = model.access?.copy(everyone = EveryoneAccess.Read))
        assertEquals("Everyone", ModelsLogic.accessSummary(everyone, "admins"))
        val off = model.copy(id = "b", name = "Other", enabled = false)
        assertEquals(listOf(off), ModelsLogic.filter(listOf(model, off), "", ModelFilter.Off))
        assertEquals(listOf(off), ModelsLogic.filter(listOf(model, off), "oth", ModelFilter.All))
        assertEquals(listOf("b", "a", "z"), ModelsLogic.mergeOrder(listOf("b", "a"), listOf("a", "z")))
        assertEquals(listOf("b", "a", "c"), ModelsLogic.move(listOf("a", "b", "c"), 1, -1))
        assertEquals("Mock LLM", ModelsLogic.sourceLabel(model))
    }

    @Test
    fun arenaForms() {
        assertEquals("blind-test", ArenaLogic.slug(" Blind test! "))
        val draft = ArenaDraft.empty().copy(id = "arena", name = "x")
        assertEquals("This id is reserved.", ArenaLogic.errors(draft, emptySet(), isNew = true)["id"])
        assertEquals("Another model already uses this id.", ArenaLogic.errors(draft.copy(id = "mock"), setOf("mock"), isNew = true)["id"])
        assertTrue(ArenaLogic.errors(draft.copy(id = "blind"), setOf("mock"), isNew = true).isEmpty())
        val create = draft.copy(id = "blind", candidates = listOf("mock")).toCreate()
        assertEquals("arena", create.kind)
        assertEquals(listOf("mock"), create.arena?.candidateModelIds)
        assertEquals(EveryoneAccess.Read, create.access?.everyone)
        assertNull(create.description)
    }
}

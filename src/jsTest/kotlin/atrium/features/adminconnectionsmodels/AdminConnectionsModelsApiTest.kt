package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiJson
import atrium.core.api.str
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Response shapes from contract/fixtures/{openai-admin,ollama-admin,configs,inference,models-workspace,evaluations}
// ("$any:int" placeholders replaced by numbers, "${port:...}" by a port).
class AdminConnectionsModelsApiTest {
    @Test
    fun decodesTheOpenAIConfig() {
        val c =
            ApiJson.decodeFromString(
                OpenAIConfig.serializer(),
                """{"ENABLE_OPENAI_API": true, "OPENAI_API_BASE_URLS": ["http://127.0.0.1:20409/v1", "http://127.0.0.1:20409/two"],
                   "OPENAI_API_KEYS": ["k0", "k1"], "OPENAI_API_CONFIGS": {"0": {"enable": true, "prefix_id": "p", "tags": [{"name": "t"}]}}}""",
            )
        assertEquals(true, c.enabled)
        val list = ConnectionsLogic.openaiList(c)
        assertEquals(2, list.size)
        assertEquals("p", list[0].prefixId)
        assertEquals(listOf("t"), list[0].tags)
        assertEquals("k1", list[1].key)
        assertTrue(list[1].enabled)
    }

    @Test
    fun aNullSwitchDecodesAsNull() {
        val c = ApiJson.decodeFromString(OpenAIConfig.serializer(), """{"ENABLE_OPENAI_API": null, "OPENAI_API_BASE_URLS": [], "OPENAI_API_KEYS": [], "OPENAI_API_CONFIGS": {}}""")
        assertNull(c.enabled)
        val o = ApiJson.decodeFromString(OllamaConfig.serializer(), """{"ENABLE_OLLAMA_API": null, "OLLAMA_BASE_URLS": ["http://127.0.0.1:1"], "OLLAMA_API_CONFIGS": {}}""")
        assertNull(o.enabled)
    }

    @Test
    fun decodesTheOllamaConfigWithItsKeyInTheConfig() {
        val c =
            ApiJson.decodeFromString(
                OllamaConfig.serializer(),
                """{"ENABLE_OLLAMA_API": true, "OLLAMA_BASE_URLS": ["http://127.0.0.1:20410", "http://127.0.0.1:1"],
                   "OLLAMA_API_CONFIGS": {"0": {"enable": true, "key": "k0"}, "1": {"prefix_id": "x"}}}""",
            )
        val list = ConnectionsLogic.ollamaList(c)
        assertEquals("k0", list[0].key)
        assertEquals("", list[1].key)
        assertEquals("x", list[1].prefixId)
        assertEquals("local", list[1].connectionType(ConnKind.Ollama))
    }

    @Test
    fun decodesConnectionOptions() {
        val o = ApiJson.decodeFromString(ConnectionsOptions.serializer(), """{"ENABLE_DIRECT_CONNECTIONS": true, "ENABLE_DIRECT_INTEGRATIONS": false, "ENABLE_BASE_MODELS_CACHE": true}""")
        assertTrue(o.directConnections)
        assertTrue(o.baseModelsCache)
        val body = ApiJson.encodeToJsonElement(ConnectionsOptions.serializer(), o.copy(directConnections = false))
        assertEquals("""{"ENABLE_DIRECT_CONNECTIONS":false,"ENABLE_DIRECT_INTEGRATIONS":false,"ENABLE_BASE_MODELS_CACHE":true}""", body.toString())
    }

    @Test
    fun decodesProviderModelsOfBothKinds() {
        val list =
            ApiJson.decodeFromString(
                ProviderModelList.serializer(),
                """{"data": [
                  {"id": "mock", "object": "model", "created": 1, "owned_by": "openai", "connection_type": "external", "name": "mock",
                   "openai": {"id": "mock"}, "provider": "", "urlIdx": 0},
                  {"id": "ol.mock:latest", "name": "ol.mock:latest", "object": "model", "created": 0, "owned_by": "ollama",
                   "ollama": {"name": "ol.mock:latest", "model": "ol.mock:latest", "connection_type": "local", "urls": [0, 2]},
                   "loaded": true, "connection_type": "local", "tags": [{"name": "t1"}]}
                ]}""",
            )
        assertEquals(0, list.data[0].urlIdx)
        val rows = ModelsLogic.merge(list.data, emptyList())
        assertEquals(ModelSource.OpenAI(0), rows[0].source)
        assertEquals(ModelSource.Ollama(listOf(0, 2)), rows[1].source)
        assertEquals(listOf("t1"), rows[1].tags)
        assertEquals("Ollama #1, #3", rows[1].sourceLabel())
    }

    @Test
    fun decodesAModelRecord() {
        val r =
            ApiJson.decodeFromString(
                ModelRecord.serializer(),
                """{"id": "mock", "user_id": "00000000-0000-0000-0000-000000000001", "base_model_id": null, "name": "Mock override",
                   "params": {"temperature": 0}, "meta": {"profile_image_url": null, "description": null, "tags": [{"name": "fast"}]},
                   "access_grants": [{"id": "a91", "resource_type": "model", "resource_id": "mock", "principal_type": "user",
                                      "principal_id": "*", "permission": "read", "created_at": 1700000000}],
                   "is_active": true, "updated_at": 1700000000, "created_at": 1700000000}""",
            )
        assertNull(r.baseModelId)
        assertEquals("Mock override", r.name)
        assertEquals(Grant("user", "*", "read"), r.accessGrants.single())
    }

    @Test
    fun decodesTheArenaConfig() {
        val c =
            ApiJson.decodeFromString(
                ArenaConfig.serializer(),
                """{"ENABLE_EVALUATION_ARENA_MODELS": false, "EVALUATION_ARENA_MODELS": [{"id": "arena-1", "name": "Arena 1",
                   "meta": {"profile_image_url": "/favicon.png", "description": "Pick", "model_ids": ["mock", "mock-reasoner"]}}]}""",
            )
        assertFalse(c.enabled)
        val a = ArenaModel.of(c.models.single())
        assertEquals("arena-1", a.id)
        assertEquals(listOf("mock", "mock-reasoner"), a.modelIds)
        assertFalse(a.everyone)
        // unknown meta keys survive an edit
        assertEquals("/favicon.png", a.copy(description = "New").toJson()["meta"]?.let { (it as kotlinx.serialization.json.JsonObject)["profile_image_url"].str })
    }
}

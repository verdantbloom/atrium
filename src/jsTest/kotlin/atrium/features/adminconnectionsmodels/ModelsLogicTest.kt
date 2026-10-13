package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiJson
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelsLogicTest {
    private fun obj(s: String) = ApiJson.parseToJsonElement(s) as JsonObject

    private val provider =
        listOf(
            ProviderModel("mock", "mock", "openai", urlIdx = 0),
            ProviderModel("mock-tools", "mock-tools", "openai", urlIdx = 0),
            ProviderModel("llama3:8b", "llama3:8b", "ollama", ollama = obj("""{"urls": [1]}""")),
        )

    private fun record(
        id: String,
        name: String = id,
        active: Boolean = true,
        meta: String = "{}",
        grants: List<Grant> = emptyList(),
        base: String? = null,
    ) = ModelRecord(id, "u1", base, name, obj("""{"temperature": 0.5}"""), obj(meta), grants, active)

    @Test
    fun mergesRowsIntoTheConnectionModels() {
        val rows =
            ModelsLogic.merge(
                provider,
                listOf(
                    record("mock-tools", "Tools", active = false, meta = """{"hidden": true, "description": "Calls tools"}"""),
                    record("gone", "Gone"),
                    record("preset", "Preset", base = "mock"),
                    record("llama3", "Llama"),
                ),
            )
        assertEquals(listOf("mock", "mock-tools", "llama3:8b", "gone"), rows.map { it.id })
        val tools = rows[1]
        assertEquals("Tools", tools.name)
        assertFalse(tools.isActive)
        assertTrue(tools.hidden)
        assertEquals("Calls tools", tools.description)
        assertTrue(tools.renamed)
        // an Ollama row named without its `:tag` applies, like on the server
        assertEquals("Llama", rows[2].name)
        assertEquals(ModelSource.Missing, rows[3].source)
        assertTrue(rows[0].isActive)
        assertFalse(rows[0].changed)
        assertEquals("Admins only", rows[0].accessSummary)
    }

    @Test
    fun accessSummaries() {
        val m = AdminModel("m", "m", ModelSource.OpenAI(0), record("m", grants = listOf(Grant("user", "*", "read"))))
        assertTrue(m.isPublic)
        assertEquals("Everyone", m.accessSummary)
        val g = m.copy(record = record("m", grants = listOf(Grant("group", "g1", "read"), Grant("user", "u2", "read"), Grant("user", "u2", "write"))))
        assertEquals("Admins and 2 more", g.accessSummary)
        assertEquals(listOf(Principal("group", "g1"), Principal("user", "u2")), ModelsLogic.principalsOf(g.grants))
    }

    @Test
    fun ordersLikeTheServer() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(ids, ModelsLogic.applyOrder(ids, emptyList(), { it }, { it }))
        assertEquals(listOf("c", "a", "b", "d"), ModelsLogic.applyOrder(ids, listOf("c", "a"), { it }, { it }))
    }

    @Test
    fun movesAndMergesOrder() {
        assertEquals(listOf("b", "a", "c"), ModelsLogic.move(listOf("a", "b", "c"), 1, -1))
        assertEquals(listOf("a", "b", "c"), ModelsLogic.move(listOf("a", "b", "c"), 0, -1))
        assertEquals(listOf("a", "c", "b"), ModelsLogic.move(listOf("a", "b", "c"), 1, 1))
        assertEquals(listOf("c", "a", "off"), ModelsLogic.mergeOrder(listOf("c", "a"), listOf("a", "off", "c")))
    }

    @Test
    fun defaultModelsAreACommaString() {
        assertEquals(listOf("mock", "mock-tools"), ModelsLogic.parseDefaults(" mock, ,mock-tools,mock"))
        assertEquals(emptyList(), ModelsLogic.parseDefaults(null))
        assertEquals("a,b", ModelsLogic.joinDefaults(listOf("a", "b", "a")))
    }

    @Test
    fun theModelsConfigIsSentBackWhole() {
        val loaded = obj("""{"DEFAULT_MODELS": null, "DEFAULT_PINNED_MODELS": "x", "MODEL_ORDER_LIST": ["b"], "DEFAULT_MODEL_METADATA": {"capabilities": {"vision": false}}, "DEFAULT_MODEL_PARAMS": {"temperature": 0.2}}""")
        val withDefaults = ModelsLogic.modelsConfigBody(loaded, defaults = listOf("mock", "mock-tools"))
        assertEquals("mock,mock-tools", withDefaults["DEFAULT_MODELS"].str)
        assertEquals("x", withDefaults["DEFAULT_PINNED_MODELS"].str)
        assertEquals(listOf("b"), ModelsLogic.orderOf(withDefaults))
        assertEquals(
            false,
            withDefaults["DEFAULT_MODEL_METADATA"]
                .obj
                ?.get("capabilities")
                ?.obj
                ?.get("vision")
                .bool,
        )
        val withOrder = ModelsLogic.modelsConfigBody(obj("{}"), order = listOf("a"))
        assertEquals(JsonNull, withOrder["DEFAULT_MODELS"])
        assertEquals(listOf("a"), ModelsLogic.orderOf(withOrder))
    }

    @Test
    fun settingsBodiesKeepUnknownKeys() {
        val m = AdminModel("mock", "mock", ModelSource.OpenAI(0), record("mock", meta = """{"hidden": true, "capabilities": {"vision": true}}"""))
        val draft = ModelDraft.of(m).copy(name = "  ", description = "Fast", hidden = false, everyone = true, principals = listOf(Principal("group", "g1")))
        val body = ModelsLogic.settingsBody(m, draft)
        assertEquals("mock", body["id"].str)
        assertEquals(JsonNull, body["base_model_id"])
        assertEquals("mock", body["name"].str)
        val meta = body["meta"].obj!!
        assertNull(meta["hidden"])
        assertEquals("Fast", meta["description"].str)
        assertEquals(true, meta["capabilities"]?.obj?.get("vision").bool)
        assertEquals(0.5, (body["params"].obj?.get("temperature") as JsonPrimitive).content.toDouble())
        val grants = body["access_grants"].arr!!.map { it.obj!!["principal_id"].str }
        assertEquals(listOf("*", "g1"), grants)
    }

    @Test
    fun aFirstChangeCreatesTheRow() {
        val m = AdminModel("mock", "Mock", ModelSource.OpenAI(0), null)
        val body = ModelsLogic.createBody(m, active = false)
        assertEquals(false, body["is_active"].bool)
        assertEquals("Mock", body["name"].str)
        assertEquals(JsonNull, body["base_model_id"])
    }

    @Test
    fun filtersRows() {
        val rows = ModelsLogic.merge(provider, listOf(record("mock-tools", "Tools", active = false)))
        assertEquals(listOf("mock-tools"), ModelsLogic.filter(rows, "tool", ModelFilter.All).map { it.id })
        assertEquals(listOf("mock-tools"), ModelsLogic.filter(rows, "", ModelFilter.Off).map { it.id })
        assertEquals(listOf("mock-tools"), ModelsLogic.filter(rows, "", ModelFilter.Changed).map { it.id })
        assertEquals(2, ModelsLogic.filter(rows, "", ModelFilter.On).size)
    }

    @Test
    fun arenaModels() {
        assertEquals("blind-test-2", ArenaLogic.slug("  Blind test #2 "))
        val a = ArenaModel("blind", "Blind", "", listOf("mock"), everyone = true)
        val json = a.toJson()
        assertEquals(
            "*",
            json["meta"]
                ?.obj
                ?.get("access_grants")
                ?.arr
                ?.single()
                ?.obj
                ?.get("principal_id")
                .str,
        )
        assertEquals(
            listOf("mock"),
            json["meta"]
                ?.obj
                ?.get("model_ids")
                ?.arr
                ?.map { it.str },
        )
        assertEquals(
            JsonNull,
            a
                .copy(modelIds = emptyList())
                .toJson()["meta"]
                ?.obj
                ?.get("model_ids"),
        )
        assertEquals(a.copy(raw = json), ArenaModel.of(json))
        assertEquals(setOf("name", "id"), ArenaLogic.errors(ArenaModel("", "", "", emptyList(), false), emptyList(), emptySet()).keys)
        assertEquals(setOf("id"), ArenaLogic.errors(a, listOf(a), emptySet()).keys)
        assertEquals(setOf("id"), ArenaLogic.errors(a.copy(id = "mock"), emptyList(), setOf("mock")).keys)
        assertEquals(1, ArenaLogic.body(listOf(a))["EVALUATION_ARENA_MODELS"]?.arr?.size)
    }
}

package atrium.features.workspacemodels

import atrium.core.api.ApiJson
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelDraftTest {
    /** A full record as `GET /api/v1/models/model` returns it (shape of contract/fixtures/models-workspace/get.json). */
    private val record =
        ApiJson.decodeFromString(
            WorkspaceModel.serializer(),
            """
            {"id": "helper", "user_id": "u1", "base_model_id": "mock", "name": "Helper",
             "params": {"system": "Be kind", "temperature": 0.5, "max_tokens": 256, "stop": ["###", "END"], "custom_thing": 7},
             "meta": {"profile_image_url": "data:image/png;base64,AAAA", "background_image_url": null, "description": "A helper",
                      "i18n": null, "capabilities": {"vision": true, "citations": false},
                      "knowledge": [{"id": "kb", "name": "Docs", "type": "collection"}],
                      "tags": [{"name": "work"}, {"name": "play"}], "suggestion_prompts": [{"content": "hi"}],
                      "toolIds": ["weather"], "defaultFeatureIds": ["web_search"], "hidden": true, "extra": {"a": 1},
                      "chat_variables_schema": {"fields": []}},
             "access_grants": [
               {"id": "g1", "resource_type": "model", "resource_id": "helper", "principal_type": "user", "principal_id": "*", "permission": "read", "created_at": 1},
               {"id": "g2", "resource_type": "model", "resource_id": "helper", "principal_type": "group", "principal_id": "grp", "permission": "read", "created_at": 1},
               {"id": "g3", "resource_type": "model", "resource_id": "helper", "principal_type": "group", "principal_id": "grp", "permission": "write", "created_at": 1},
               {"id": "g4", "resource_type": "model", "resource_id": "helper", "principal_type": "user", "principal_id": "u2", "permission": "read", "created_at": 1}],
             "is_active": false, "updated_at": 1700000000, "created_at": 1700000000, "user": null, "write_access": true}
            """.trimIndent(),
        )

    @Test
    fun idsAreSlugsOfTheName() {
        assertEquals("code-reviewer", ModelDraft.slugId("Code Reviewer"))
        assertEquals("a-b-c", ModelDraft.slugId("  a/b:c!! "))
        assertEquals("v1.2_beta", ModelDraft.slugId("v1.2_beta"))
        assertEquals("café-bot", ModelDraft.slugId("Café Bot"))
        assertEquals("", ModelDraft.slugId("!!!"))
        assertEquals(64, ModelDraft.slugId("x".repeat(100)).length)
    }

    @Test
    fun theIdFollowsTheNameUntilEdited() {
        val d = ModelDraft().withName("My Bot")
        assertEquals("my-bot", d.id)
        val edited = d.withId("custom").withName("Other name")
        assertEquals("custom", edited.id)
        assertEquals("Other name", edited.name)
    }

    @Test
    fun errorsNameEveryProblem() {
        val empty = ModelDraft().errors(creating = true)
        assertEquals(setOf("name", "id", "base"), empty.keys)
        val spaced = ModelDraft(name = "x", baseModelId = "mock").withId("a b").errors(creating = true)
        assertEquals("IDs can't contain spaces.", spaced["id"])
        val long = ModelDraft(name = "x", baseModelId = "mock").withId("x".repeat(257)).errors(creating = true)
        assertTrue(long["id"]!!.startsWith("Keep the ID under"))
        val badParam = ModelDraft(name = "x", id = "x", baseModelId = "mock", params = mapOf("temperature" to "hot")).errors(creating = true)
        assertEquals(mapOf("param.temperature" to "Enter a number."), badParam)
        // editing: the id can't change, so it isn't checked
        assertTrue(ModelDraft(name = "x", id = "", baseModelId = "mock").errors(creating = false).isEmpty())
        assertTrue(ModelDraft(name = "Ok", id = "ok", baseModelId = "mock").errors(creating = true).isEmpty())
    }

    @Test
    fun parametersAreParsedAndChecked() {
        val temp = PARAMS.first { it.key == "temperature" }
        val maxTokens = PARAMS.first { it.key == "max_tokens" }
        val stop = PARAMS.first { it.key == "stop" }
        val effort = PARAMS.first { it.key == "reasoning_effort" }
        val penalty = PARAMS.first { it.key == "frequency_penalty" }
        assertEquals(ParamValue.Ok(null), parseParam(temp, "  "))
        assertEquals(ParamValue.Ok(JsonPrimitive(0.7)), parseParam(temp, "0.7"))
        assertEquals(ParamValue.Invalid("Use 2 or less."), parseParam(temp, "2.5"))
        assertEquals(ParamValue.Invalid("Use 0 or more."), parseParam(temp, "-1"))
        assertEquals(ParamValue.Ok(JsonPrimitive(-1.5)), parseParam(penalty, "-1.5"))
        assertEquals(ParamValue.Ok(JsonPrimitive(512L)), parseParam(maxTokens, "512"))
        assertEquals(ParamValue.Invalid("Enter a whole number."), parseParam(maxTokens, "1.5"))
        assertEquals(ParamValue.Invalid("Use 1 or more."), parseParam(maxTokens, "0"))
        assertEquals(ParamValue.Invalid("Enter a number."), parseParam(maxTokens, "lots"))
        assertEquals(ParamValue.Ok(JsonArray(listOf(JsonPrimitive("###"), JsonPrimitive("END")))), parseParam(stop, "###, END,"))
        assertEquals(ParamValue.Ok(null), parseParam(stop, " , "))
        assertEquals(ParamValue.Ok(JsonPrimitive("high")), parseParam(effort, " high "))
        val calling = PARAMS.first { it.key == "function_calling" }
        assertEquals(ParamValue.Ok(JsonPrimitive("legacy")), parseParam(calling, " Legacy "))
        assertEquals(ParamValue.Invalid("Use native or legacy."), parseParam(calling, "sometimes"))
    }

    @Test
    fun aRecordBecomesADraft() {
        val d = ModelDraft.fromModel(record)
        assertEquals("helper", d.id)
        assertTrue(d.idEdited)
        assertEquals("mock", d.baseModelId)
        assertEquals("A helper", d.description)
        assertEquals("data:image/png;base64,AAAA", d.profileImageUrl)
        assertEquals(listOf("work", "play"), d.tags)
        assertEquals("Be kind", d.system)
        assertEquals(mapOf("temperature" to "0.5", "max_tokens" to "256", "stop" to "###, END"), d.params)
        assertEquals(listOf("hi"), d.suggestions)
        assertEquals(listOf("kb"), d.knowledge.map { it["id"].str })
        assertEquals(listOf("weather"), d.toolIds)
        assertEquals(true, d.capabilities["vision"])
        assertEquals(false, d.capabilities["citations"])
        assertEquals(false, d.capabilities["web_search"], "stored capabilities: missing keys are off")
        assertEquals(listOf("web_search"), d.defaultFeatures)
        assertTrue(d.hidden)
        assertFalse(d.isActive)
        assertTrue(d.isPublic)
        assertEquals(listOf(Principal("group", "grp", canEdit = true), Principal("user", "u2", canEdit = false)), d.principals)
    }

    @Test
    fun aDraftBecomesTheModelForm() {
        val form =
            ModelDraft
                .fromModel(record)
                .withCapability("web_search", true)
                .withDefaultFeature("image_generation", true) // no capability: dropped
                .copy(description = "  ", params = mapOf("temperature" to "", "top_k" to "4"), suggestions = listOf("a", " ", "b"))
                .toForm()
        assertEquals("helper", form["id"].str)
        assertEquals("mock", form["base_model_id"].str)
        assertEquals(false, form["is_active"].bool)
        val meta = form["meta"].obj!!
        assertEquals(JsonNull, meta["description"])
        assertEquals("data:image/png;base64,AAAA", meta["profile_image_url"].str)
        assertEquals(listOf("work", "play"), tagNames(meta["tags"]))
        assertEquals(listOf("a", "b"), meta["suggestion_prompts"].arr!!.map { it.obj!!["content"].str })
        assertEquals(listOf("web_search"), meta["defaultFeatureIds"].arr!!.map { it.str })
        assertEquals(true, meta["hidden"].bool)
        assertEquals(jsonObject("a" to 1), meta["extra"], "unknown meta keys are kept")
        assertNull(meta["chat_variables_schema"], "derived keys are not sent back")
        assertEquals(CAPABILITIES.size, meta["capabilities"].obj!!.size)
        val params = form["params"].obj!!
        assertEquals("Be kind", params["system"].str)
        assertNull(params["temperature"], "an emptied field uses the default")
        assertEquals(JsonPrimitive(4L), params["top_k"])
        assertEquals(JsonPrimitive(7), params["custom_thing"], "unknown params are kept")
        val grants = form["access_grants"].arr!!.map { g -> g.obj!!.let { "${it["principal_type"].str}:${it["principal_id"].str}:${it["permission"].str}" } }
        assertEquals(listOf("user:*:read", "group:grp:read", "group:grp:write", "user:u2:read"), grants)
    }

    @Test
    fun aNewDraftHasSensibleDefaults() {
        val form = ModelDraft(name = " Bot ", id = "bot", baseModelId = "mock").toForm()
        assertEquals("Bot", form["name"].str)
        assertEquals(true, form["is_active"].bool)
        assertEquals(JsonNull, form["meta"].obj!!["profile_image_url"])
        assertEquals(JsonArray(emptyList()), form["access_grants"])
        val caps = form["meta"].obj!!["capabilities"].obj!!
        assertEquals(true, caps["vision"].bool)
        assertEquals(false, caps["usage"].bool)
        assertEquals(JsonObject(emptyMap()), form["params"])
    }

    @Test
    fun turningACapabilityOffDropsItsDefaultFeature() {
        val d = ModelDraft().withDefaultFeature("web_search", true).withCapability("web_search", false)
        assertEquals(emptyList(), d.defaultFeatures)
    }

    @Test
    fun accessListEdits() {
        val d =
            ModelDraft()
                .withPrincipal(Principal("user", "u1"))
                .withPrincipal(Principal("group", "g1"))
                .withPrincipal(Principal("user", "u1", canEdit = true))
        assertEquals(listOf(Principal("group", "g1"), Principal("user", "u1", canEdit = true)), d.principals)
        assertEquals(listOf(Principal("group", "g1")), d.withoutPrincipal("user", "u1").principals)
        assertEquals(
            listOf("group:g1:read", "user:u1:read", "user:u1:write"),
            d.grants.map { "${it.principalType}:${it.principalId}:${it.permission}" },
        )
    }

    @Test
    fun aCloneIsPrivateWithANewId() {
        val c = ModelDraft.cloneOf(record)
        assertEquals("helper-copy", c.id)
        assertEquals("Helper (copy)", c.name)
        assertFalse(c.isPublic)
        assertTrue(c.principals.isEmpty())
        assertTrue(c.isActive)
        assertEquals("Be kind", c.system)
    }

    @Test
    fun hidingSendsOnlyTheHiddenFlagChange() {
        val form = hiddenForm(record, hidden = false)
        assertNull(form["access_grants"], "grants omitted: the server keeps them")
        assertEquals(false, form["meta"].obj!!["hidden"].bool)
        assertEquals("A helper", form["meta"].obj!!["description"].str)
        assertNull(form["meta"].obj!!["chat_variables_schema"])
        assertEquals(false, form["is_active"].bool)
        assertEquals("Be kind", form["params"].obj!!["system"].str)
    }

    @Test
    fun tagsAreTrimmedAndUnique() {
        assertEquals(listOf("work"), addTag(listOf("work"), " Work "))
        assertEquals(listOf("work", "play"), addTag(listOf("work"), " play "))
        assertEquals(listOf("work"), addTag(listOf("work"), "  "))
        assertEquals(listOf("a", "b"), tagNames(ApiJson.parseToJsonElement("""[{"name": "a"}, "b", {"name": ""}, 3]""")))
    }

    @Test
    fun importFilesAreChecked() {
        assertEquals(listOf("a", "b"), parseImport("""[{"id": "a", "name": "A"}, {"id": "b", "name": "B", "meta": {"x": 1}}]""").map { it["id"].str })
        assertEquals(listOf("a"), parseImport("""{"models": [{"id": "a", "name": "A"}]}""").map { it["id"].str })
        val single = parseImport("""{"id": "a", "name": "A", "meta": null}""").single()
        assertEquals(JsonObject(emptyMap()), single["meta"])
        assertEquals(JsonObject(emptyMap()), single["params"])
        assertEquals("This file isn't valid JSON.", assertFailsWith<ImportProblem> { parseImport("{nope") }.message)
        assertEquals("Expected a list of models.", assertFailsWith<ImportProblem> { parseImport("""{"x": 1}""") }.message)
        assertEquals("There are no models in this file.", assertFailsWith<ImportProblem> { parseImport("[]") }.message)
        assertEquals("Item 2 is not a model.", assertFailsWith<ImportProblem> { parseImport("""[{"id": "a", "name": "A"}, 3]""") }.message)
        assertEquals("Model 1 has no ID.", assertFailsWith<ImportProblem> { parseImport("""[{"name": "A"}]""") }.message)
        assertEquals("Model “a” has no name.", assertFailsWith<ImportProblem> { parseImport("""[{"id": "a"}]""") }.message)
    }

    @Test
    fun exportFilesAreNamedByDate() {
        assertEquals("atrium-models-2026-03-07.json", exportFileName(2026, 3, 7))
        assertEquals("atrium-models-2026-12-25.json", exportFileName(2026, 12, 25))
    }

    @Test
    fun principalsMergeReadAndWrite() {
        val grants =
            listOf(
                AccessGrant(principalType = "user", principalId = "u", permission = "write"),
                AccessGrant(principalType = "user", principalId = "u", permission = "read"),
                AccessGrant(principalType = "user", principalId = "*", permission = "read"),
            )
        assertEquals(listOf(Principal("user", "u", canEdit = true)), principalsOf(grants))
        assertEquals(emptyList(), principalsOf(emptyList()))
    }
}

package atrium.features.workspacemodels

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.EveryoneAccess
import atrium.core.server.Model
import atrium.core.server.ModelBuiltinTool
import atrium.core.server.ModelCreate
import atrium.core.server.ServerJson
import atrium.core.server.ServerJsonOut
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A custom model as atrium-server returns it (`GET /api/v1/models/research-helper`, recorded). */
internal val RECORDED_MODEL =
    """
    {"id":"research-helper","kind":"custom","name":"Research helper","description":"Finds papers","baseModelId":"mock",
     "connection":null,"otherConnections":[],"upstreamId":null,"ownedBy":null,
     "owner":{"id":"u1","name":"Admin","avatarUrl":null},"tags":["work"],"iconUrl":"/api/v1/models/research-helper/icon?v=2",
     "enabled":true,"hidden":true,"available":true,"unavailableReason":null,"overridden":false,"isDefault":false,"position":3,
     "capabilities":{"vision":true,"fileUpload":true,"fileContext":true,"webSearch":false,"imageGeneration":true,"codeInterpreter":true,
       "citations":true,"statusUpdates":true,"builtinTools":true,"usage":false,"reasoning":true,"toolCalling":true},
     "defaultFeatures":{"webSearch":false,"imageGeneration":true,"codeInterpreter":false},
     "params":{"temperature":0.3,"maxTokens":512,"topP":null,"topK":null,"minP":null,"frequencyPenalty":null,"presencePenalty":null,
       "seed":null,"stop":["###","END"],"reasoningEffort":"low","reasoningBudgetTokens":null,"functionCalling":null,"contextWindow":null,
       "keepAlive":null,"extra":{"foo":1}},
     "systemPrompt":"Be careful.","suggestions":[{"title":"Hi","subtitle":null,"prompt":"Say hi"}],
     "knowledgeIds":["k1"],"toolServerIds":["t1"],"builtinTools":["web_search","notes"],"skillIds":["s1"],
     "voice":{"voiceId":null,"blend":[{"voiceId":"af_heart","weight":0.6},{"voiceId":"bm_george","weight":0.4}],"speed":1.1},
     "access":{"everyone":"read","grants":[
       {"principalType":"group","principalId":"g1","level":"write","principal":{"id":"g1","name":"Reviewers","memberCount":3}},
       {"principalType":"user","principalId":"u2","level":"read","principal":{"id":"u2","name":"Uma","email":"uma@atrium.test"}}]},
     "accessInherited":false,"contextWindow":null,"contextWindowSource":"unknown","myAccess":"owner","arena":null,"contextWindowTokens":null,"maxOutputTokens":null,"meta":{},
     "version":4,"createdAt":"2026-10-14T07:44:04.834Z","updatedAt":"2026-10-14T07:44:04.834Z"}
    """.trimIndent()

class ModelDraftTest {
    private val model: Model = ServerJson.decodeFromString(Model.serializer(), RECORDED_MODEL)

    @Test
    fun idsAreSlugsOfTheName() {
        assertEquals("code-reviewer", ModelDraft.slugId("Code Reviewer"))
        assertEquals("a-b-c", ModelDraft.slugId("  a/b c!! "))
        assertEquals("v1.2_beta", ModelDraft.slugId("v1.2_beta"))
        assertEquals("cafe-bot", ModelDraft.slugId("Café Bot"))
        assertEquals("", ModelDraft.slugId("!!!"))
        assertEquals(64, ModelDraft.slugId("x".repeat(100)).length)
        assertNull(ModelDraft.idProblem(ModelDraft.slugId("Research helper #2")))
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
    fun idRulesFollowTheSpec() {
        assertNull(ModelDraft.idProblem("research-helper"))
        assertNull(ModelDraft.idProblem("team.llama:70b@v2+x"))
        assertNotNull(ModelDraft.idProblem(""))
        assertNotNull(ModelDraft.idProblem("a b"))
        assertNotNull(ModelDraft.idProblem("a/b"))
        assertNotNull(ModelDraft.idProblem("my.thing"))
        assertNotNull(ModelDraft.idProblem("order"))
        assertNotNull(ModelDraft.idProblem("-leading"))
        assertNotNull(ModelDraft.idProblem("x".repeat(201)))
    }

    @Test
    fun readsAStoredModel() {
        val d = ModelDraft.fromModel(model)
        assertEquals("research-helper", d.id)
        assertEquals("Research helper", d.name)
        assertEquals("mock", d.baseModelId)
        assertEquals("Finds papers", d.description)
        assertEquals(listOf("work"), d.tags)
        assertEquals("Be careful.", d.systemPrompt)
        assertEquals("0.3", d.params["temperature"])
        assertEquals("512", d.params["maxTokens"])
        assertEquals("###, END", d.params["stop"])
        assertEquals("low", d.params["reasoningEffort"])
        assertNull(d.params["topP"])
        assertEquals(JsonObject(mapOf("foo" to JsonPrimitive(1))), parseExtra(d.extra))
        assertEquals(listOf(SuggestionDraft("Hi", "Say hi", "")), d.suggestions)
        assertEquals(listOf("k1"), d.knowledgeIds)
        assertEquals(listOf("t1"), d.toolServerIds)
        assertEquals(listOf("s1"), d.skillIds)
        assertFalse(d.allBuiltins)
        assertEquals(listOf("web_search", "notes"), d.builtinTools)
        assertEquals(false, d.capabilities["webSearch"])
        assertEquals(setOf("imageGeneration"), d.defaultFeatures)
        assertEquals(VoiceMode.Blend, d.voiceMode)
        assertEquals(listOf(BlendPart("af_heart", "0.6"), BlendPart("bm_george", "0.4")), d.blend)
        assertEquals("1.1", d.speed)
        assertTrue(d.hidden)
        assertTrue(d.enabled)
        assertEquals("read", d.everyone)
        assertEquals(GrantDraft("group", "g1", "write", "Reviewers", "3 members"), d.grants[0])
        assertEquals(GrantDraft("user", "u2", "read", "Uma", "uma@atrium.test"), d.grants[1])
        assertTrue(d.errors(creating = false).isEmpty())
    }

    @Test
    fun aReaderSeesNoPromptParamsOrAccess() {
        val reader = model.copy(systemPrompt = null, params = null, access = null, myAccess = atrium.core.server.MyAccess.Read)
        val d = ModelDraft.fromModel(reader)
        assertEquals("", d.systemPrompt)
        assertTrue(d.params.isEmpty())
        assertEquals("none", d.everyone)
        assertFalse(reader.canWrite())
        assertTrue(model.canWrite())
        assertTrue(model.isOwnerLevel())
    }

    @Test
    fun aNewModelHasTheServerDefaults() {
        val create = ModelDraft().withName("Helper").copy(baseModelId = "mock").toCreate()
        assertEquals("custom", create.kind)
        assertEquals("helper", create.id)
        assertEquals(true, create.capabilities?.vision)
        assertEquals(false, create.capabilities?.usage)
        assertNull(create.builtinTools)
        assertNull(create.voice)
        assertNull(create.systemPrompt)
        assertEquals(AccessControl(EveryoneAccess.None, emptyList()), create.access)
        // Unset parameters are left out of the request, so the server keeps its defaults.
        val json = ServerJsonOut.encodeToJsonElement(ModelCreate.serializer(), create).jsonObject
        assertEquals(JsonObject(emptyMap()), json["params"])
    }

    @Test
    fun createSendsWhatWasFilledIn() {
        val d =
            ModelDraft()
                .withName("Research helper")
                .copy(
                    baseModelId = "mock",
                    systemPrompt = "Cite sources.",
                    params = mapOf("temperature" to "0.7", "stop" to "a, b", "seed" to "42", "functionCalling" to "prompt"),
                    extra = """{"repeat_penalty": 1.1}""",
                    suggestions = listOf(SuggestionDraft("Summarise", "Summarise this"), SuggestionDraft()),
                    knowledgeIds = listOf("k1"),
                    allBuiltins = false,
                    builtinTools = listOf("web_search"),
                    voiceMode = VoiceMode.Single,
                    voiceId = "af_heart",
                    speed = "1.25",
                    grants = listOf(GrantDraft("user", "u2", "write")),
                )
        assertTrue(d.errors(creating = true).isEmpty())
        val c = d.toCreate()
        assertEquals(0.7, c.params?.temperature)
        assertEquals(listOf("a", "b"), c.params?.stop)
        assertEquals(42, c.params?.seed)
        assertEquals("prompt", c.params?.functionCalling)
        assertEquals(JsonPrimitive(1.1), c.params?.extra?.get("repeat_penalty"))
        assertEquals(1, c.suggestions?.size)
        assertEquals(listOf(ModelBuiltinTool.WebSearch), c.builtinTools)
        assertEquals("af_heart", c.voice?.voiceId)
        assertEquals(1.25, c.voice?.speed)
        assertEquals(listOf(AccessGrant("user", "u2", AccessLevel.Write)), c.access?.grants)
    }

    @Test
    fun updateClearsWhatWasEmptied() {
        val d =
            ModelDraft.fromModel(model).copy(
                params = mapOf("temperature" to "", "maxTokens" to "1024"),
                extra = "",
                description = " ",
                voiceMode = VoiceMode.Default,
                speed = "",
                allBuiltins = true,
            )
        val body = d.toUpdate(withAccess = false)
        val params = body["params"]!!.jsonObject
        assertEquals(JsonNull, params["temperature"])
        assertEquals(1024, params["maxTokens"]!!.jsonPrimitive.content.toInt())
        assertEquals(JsonNull, params["stop"])
        assertEquals(JsonNull, params["extra"])
        assertEquals(JsonNull, body["description"])
        assertEquals(JsonNull, body["voice"])
        assertEquals(JsonNull, body["builtinTools"])
        assertEquals(JsonArray(listOf(JsonPrimitive("k1"))), body["knowledgeIds"])
        // Only the owner sends access.
        assertNull(body["access"])
        val owner = d.toUpdate(withAccess = true)
        assertEquals("read", owner["access"]!!.jsonObject["everyone"]!!.jsonPrimitive.content)
        assertFalse("id" in body)
        assertFalse("kind" in body)
    }

    @Test
    fun aCapabilityOffTurnsItsDefaultFeatureOff() {
        val d = ModelDraft().withDefaultFeature("webSearch", true)
        assertEquals(setOf("webSearch"), d.defaultFeatures)
        val off = d.withCapability("webSearch", false)
        assertTrue(off.defaultFeatures.isEmpty())
        // and it can't be switched on again while the capability is off (capability_off)
        assertTrue(off.withDefaultFeature("webSearch", true).defaultFeatures.isEmpty())
        assertEquals(false, off.copy(defaultFeatures = setOf("webSearch")).defaultFeaturesInput().webSearch)
    }

    @Test
    fun parametersAreChecked() {
        fun p(key: String) = PARAMS.first { it.key == key }
        assertNull(paramProblem(p("temperature"), ""))
        assertNull(paramProblem(p("temperature"), "1.5"))
        assertNotNull(paramProblem(p("temperature"), "2.5"))
        assertNotNull(paramProblem(p("temperature"), "warm"))
        assertNotNull(paramProblem(p("maxTokens"), "1.5"))
        assertNotNull(paramProblem(p("maxTokens"), "0"))
        assertNull(paramProblem(p("seed"), "-7"))
        assertNotNull(paramProblem(p("stop"), "a,b,c,d,e"))
        assertNull(paramProblem(p("reasoningEffort"), "high"))
        assertNotNull(paramProblem(p("reasoningEffort"), "max"))
        assertNotNull(paramProblem(p("reasoningBudgetTokens"), "100"))
        assertNull(paramProblem(p("keepAlive"), "5m"))
        assertNull(paramProblem(p("keepAlive"), "-1"))
        assertNotNull(paramProblem(p("keepAlive"), "five minutes"))
        val errors = ModelDraft(name = "x", id = "x", baseModelId = "mock", params = mapOf("topP" to "3")).errors(creating = true)
        assertEquals(setOf("params.topP"), errors.keys)
    }

    @Test
    fun extraMustBeAJsonObjectWithoutReservedFields() {
        assertNull(extraProblem(""))
        assertNull(extraProblem("""{"repeat_penalty": 1.1}"""))
        assertNotNull(extraProblem("[1]"))
        assertNotNull(extraProblem("{oops"))
        assertNotNull(extraProblem("""{"model": "x", "stream": false}"""))
        assertNull(parseExtra("{}"))
    }

    @Test
    fun voiceAndSpeedAreChecked() {
        assertNull(speedProblem(""))
        assertNull(speedProblem("0.5"))
        assertNull(speedProblem("2"))
        assertNotNull(speedProblem("2.5"))
        assertNotNull(speedProblem("fast"))
        assertNull(blendProblem(listOf(BlendPart("af_heart", "0.6"), BlendPart("bm_george", "0.4"))))
        assertNull(blendProblem(listOf(BlendPart("af_heart", "0.3334"), BlendPart("bm_george", "0.3333"), BlendPart("af_sky", "0.3333"))))
        assertNotNull(blendProblem(listOf(BlendPart("af_heart", "1"))))
        assertNotNull(blendProblem(listOf(BlendPart("af_heart", "0.5"), BlendPart("af_heart", "0.5"))))
        assertNotNull(blendProblem(listOf(BlendPart("af_heart", "0.5"), BlendPart("bm_george", "0.6"))))
        assertNotNull(blendProblem(listOf(BlendPart("af_heart", "0"), BlendPart("bm_george", "1"))))
        assertNotNull(blendProblem(listOf(BlendPart("af_heart", "0.5"), BlendPart("", "0.5"))))
        assertEquals(setOf("voice"), ModelDraft(name = "x", baseModelId = "m", voiceMode = VoiceMode.Single).errors(false).keys)
        // Only a speed: the listener's own voice at this speed.
        assertEquals(1.5, ModelDraft(speed = "1.5").voiceInput()?.speed)
        assertNull(ModelDraft(speed = "1.5").voiceInput()?.voiceId)
        assertNull(ModelDraft().voiceInput())
        val blend = ModelDraft.fromModel(model).voiceInput()
        assertEquals(listOf("af_heart", "bm_george"), blend?.blend?.map { it.voiceId })
        assertNull(blend?.voiceId)
        assertEquals("Heart 60 % + bm_george 40 %, 1.1×", ModelDraft.voiceSummary(model.voice, mapOf("af_heart" to "Heart")))
    }

    @Test
    fun tagsAreTrimmedAndUnique() {
        var tags = addTag(emptyList(), " work ")
        tags = addTag(tags, "WORK")
        tags = addTag(tags, "")
        tags = addTag(tags, "play,")
        assertEquals(listOf("work", "play"), tags)
        assertEquals(50, addTag(emptyList(), "x".repeat(80)).single().length)
        assertEquals(MAX_TAGS, addTag((1..MAX_TAGS).map { "t$it" }, "one more").size)
    }

    @Test
    fun suggestionsNeedATitleAndAPrompt() {
        val d = ModelDraft(name = "x", baseModelId = "m", suggestions = listOf(SuggestionDraft("Title", ""), SuggestionDraft()))
        assertEquals(setOf("suggestions[0].prompt"), d.errors(false).keys)
        assertTrue(d.copy(suggestions = listOf(SuggestionDraft())).suggestionList().isEmpty())
    }

    @Test
    fun accessComparisonIgnoresOrderAndDisplayData() {
        val a = AccessControl(EveryoneAccess.None, listOf(AccessGrant("user", "u1", AccessLevel.Read), AccessGrant("group", "g", AccessLevel.Write)))
        val b = AccessControl(EveryoneAccess.None, listOf(AccessGrant("group", "g", AccessLevel.Write, JsonObject(emptyMap())), AccessGrant("user", "u1", AccessLevel.Read)))
        assertTrue(sameAccess(a, b))
        assertFalse(sameAccess(a, a.copy(everyone = EveryoneAccess.Read)))
        assertFalse(sameAccess(a, a.copy(grants = a.grants.drop(1))))
        assertTrue(sameAccess(ModelDraft.fromModel(model).accessControl(), model.access))
    }

    @Test
    fun switchingFromAMixToOneVoiceClearsTheMix() {
        // The stored model has a blend; the merge patch must clear it, or the server sees both (422 exclusive).
        val d = ModelDraft.fromModel(model).copy(voiceMode = VoiceMode.Single, voiceId = "af_heart", speed = "")
        val voice = d.toUpdate(withAccess = false)["voice"]!!.jsonObject
        assertEquals("af_heart", voice["voiceId"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, voice["blend"])
        assertEquals(JsonNull, voice["speed"])
        val back = d.copy(voiceMode = VoiceMode.Blend).toUpdate(withAccess = false)["voice"]!!.jsonObject
        assertEquals(JsonNull, back["voiceId"])
        assertEquals(2, back["blend"]!!.jsonArray.size)
    }
}

package atrium.features.adminsettings

import atrium.core.server.ApiProblem
import atrium.core.server.FieldError
import atrium.core.server.ServerJson
import atrium.core.server.Webhook
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdminSettingsLogicTest {
    private fun obj(json: String) = ServerJson.parseToJsonElement(json) as JsonObject

    @Test
    fun pathsReadAndWriteNestedValues() {
        val o = obj("""{"tts": {"engine": "kokoro", "speed": 1.0}, "version": 3}""")
        assertEquals("kokoro", o.text(path("tts", "engine")))
        assertEquals("", o.text(path("missing", "x")))
        val o2 = o.put(path("tts", "engine"), JsonPrimitive("openai"))
        assertEquals("openai", o2.text(path("tts", "engine")))
        assertEquals("1.0", o2.text(path("tts", "speed")))
        assertEquals("kokoro", o.text(path("tts", "engine")), "the original is untouched")
        assertEquals("x", o.put(path("new", "deep"), JsonPrimitive("x")).text(path("new", "deep")))
        assertEquals(3, o.sectionVersion())
        assertEquals(0, obj("{}").sectionVersion())
    }

    @Test
    fun mergePatchSendsOnlyChangesAndLeavesTheMetaOut() {
        val original = obj("""{"a": 1, "b": {"c": "x", "d": "y"}, "list": [1, 2], "gone": "z", "version": 4, "lockedFields": []}""")
        val edited = obj("""{"a": 1, "b": {"c": "x", "d": "new"}, "list": [2], "version": 9, "lockedFields": ["a"]}""")
        assertEquals(obj("""{"b": {"d": "new"}, "list": [2], "gone": null}"""), mergePatch(original, edited))
        assertEquals(obj("{}"), mergePatch(original, original))
        // a value set to null travels as null (clears it)
        assertEquals(obj("""{"b": {"c": null}}"""), mergePatch(original, original.put(path("b", "c"), JsonNull)))
    }

    @Test
    fun lockedFieldsLockTheirChildren() {
        val s = obj("""{"lockedFields": ["channelsEnabled", "embedding"]}""").lockedFields()
        assertTrue(s.locks(path("channelsEnabled")))
        assertTrue(s.locks(path("embedding", "apiKey")))
        assertFalse(s.locks(path("embeddingX")))
        assertFalse(s.locks(path("notesEnabled")))
        // the server may name fields with the section in front
        val audio = withSectionLocks("audio", obj("""{"lockedFields": ["audio.tts.kokoro.modelDir"]}"""))
        assertTrue(audio.lockedFields().locks(path("tts", "kokoro", "modelDir")))
    }

    @Test
    fun problemsBecomeFieldErrors() {
        val e =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "Invalid",
                errors = listOf(FieldError("publicUrl", "format", "Not a URL"), FieldError("publicUrl", "x", "second"), FieldError("promptSuggestions[2].title", "length", "Too long")),
            )
        val f = e.fieldErrors()
        assertEquals("Not a URL", f["publicUrl"])
        assertEquals("Too long", f["promptSuggestions.2.title"])
        assertEquals(ConfigForm.FIX_FIELDS, saveProblemText(e))
        assertTrue(saveProblemText(ApiProblem(412, ApiProblem.VERSION_MISMATCH, "Stale")).contains("Someone else"))
    }

    @Test
    fun sectionNames() {
        assertEquals("webSearch", sectionCamel("web-search"))
        assertEquals("general", sectionCamel("general"))
    }

    @Test
    fun numberRulesAndNormalize() {
        val rules = listOf(NumberRule(path("n"), "Count", min = 1.0, max = 5.0), NumberRule(path("opt"), "Opt", empty = JsonNull))
        assertNull(checkNumber("3", rules[0]))
        assertNotNull(checkNumber("0", rules[0]))
        assertNotNull(checkNumber("2.5", rules[0]))
        assertNotNull(checkNumber("", rules[0]))
        assertNull(checkNumber("", rules[1]))
        val (out, errors) = normalize(obj("""{"n": "4", "opt": "", "list": "a, b"}"""), rules, mapOf(path("list") to ::parseList))
        assertTrue(errors.isEmpty())
        assertEquals(obj("""{"n": 4, "opt": null, "list": ["a", "b"]}"""), out)
        assertTrue(isDirty(obj("""{"n": 4}"""), obj("""{"n": "5"}"""), rules))
        assertFalse(isDirty(obj("""{"n": 4}"""), obj("""{"n": "4"}"""), rules))
    }

    @Test
    fun knobPatchClearsBlanksAndResendsMovedSecrets() {
        val original = obj("""{"openai": {"baseUrl": "https://a.example/v1", "apiKey": "********"}, "model": "m"}""")
        // blank text clears; an unmoved masked key stays out of the patch
        assertEquals(obj("""{"model": null}"""), knobPatch(original, original.put(path("model"), JsonPrimitive(""))))
        // a new address carries the mask along, so the server can refuse it (secret_required)
        val moved = original.put(path("openai", "baseUrl"), JsonPrimitive("https://b.example/v1"))
        val rule = SecretRule(path("openai", "apiKey"), listOf(path("openai", "baseUrl")))
        assertEquals(obj("""{"openai": {"baseUrl": "https://b.example/v1", "apiKey": "********"}}"""), knobPatch(original, moved, listOf(rule)))
    }

    @Test
    fun jsonFieldsParseOrExplain() {
        val d = obj("""{"wf": "{\"3\": {\"class_type\": \"KSampler\"}}", "nodes": "not json", "kept": {"a": 1}}""")
        val (out, errors) = finishJsonFields(d, listOf(path("wf") to true, path("nodes") to false, path("kept") to true))
        assertEquals("KSampler", (out.at(path("wf", "3", "class_type")) as JsonPrimitive).content)
        assertEquals("This isn't valid JSON.", errors["nodes"])
        assertEquals(obj("""{"a": 1}"""), out["kept"])
        assertEquals(JsonArray(emptyList()), parseJsonField("", wantObject = false, empty = JsonArray(emptyList())).first)
        assertNotNull(parseJsonField("[1]", wantObject = true).second)
    }

    @Test
    fun audioChecks() {
        val ok = obj("""{"tts": {"engine": "kokoro", "voice": null, "kokoro": {"espeakPath": "/usr/bin/espeak-ng"}}, "stt": {"openai": {"baseUrl": null}}}""")
        assertTrue(checkAudio(ok).isEmpty())
        val bad = obj("""{"tts": {"engine": "openai", "voice": "", "openai": {"baseUrl": "ftp://x"}, "kokoro": {"modelDir": "models"}}}""")
        val e = checkAudio(bad)
        assertNotNull(e["tts.voice"])
        assertNotNull(e["tts.openai.baseUrl"])
        assertNotNull(e["tts.kokoro.modelDir"])
        assertEquals(listOf("af_heart"), allowedVoicesOf(obj("""{"tts": {"allowedVoices": ["af_heart"]}}""")))
        val lines = kokoroStateLines(obj("""{"kokoro": {"modelFilesPresent": false, "loaded": false, "workers": 2, "onnxThreads": 7, "espeakAvailable": false, "lastError": "boom"}, "mp3EncoderAvailable": true}"""))
        assertEquals(false, lines.first().ok)
        assertEquals("boom", lines.last().detail)
    }

    @Test
    fun imageSizes() {
        assertNull(checkSize("1024x1024", optional = false))
        assertNull(checkSize("auto", optional = false))
        assertNull(checkSize("", optional = true))
        assertNotNull(checkSize("", optional = false))
        assertNotNull(checkSize("1024 x 1024", optional = false))
        assertNotNull(checkSize("32x32", optional = false))
    }

    @Test
    fun webSearchDomainsAndSecrets() {
        assertNull(checkDomains(listOf("wikipedia.org", "!pinterest.com")))
        assertNotNull(checkDomains(listOf("http://x.org")))
        val brave = WEB_SEARCH_SECRETS.first { it.secret == path("providers", "brave", "apiKey") }
        assertTrue(brave.addresses.isEmpty())
        val jina = WEB_SEARCH_SECRETS.first { it.secret == path("providers", "jina", "apiKey") }
        assertEquals(listOf(path("providers", "jina", "apiUrl")), jina.addresses)
    }

    @Test
    fun pricesBecomeNumbers() {
        val d = obj("""{"prices": [{"model": "gpt-4o*", "inputPerMillion": "2.5", "outputPerMillion": "", "cachedInputPerMillion": "", "perUnit": "0"}, {"model": "", "inputPerMillion": "", "outputPerMillion": "", "cachedInputPerMillion": "", "perUnit": ""}, {"model": "", "inputPerMillion": "-1", "outputPerMillion": "", "cachedInputPerMillion": "", "perUnit": ""}]}""")
        val (out, errors) = finishPrices(d)
        val rows = out["prices"] as JsonArray
        assertEquals(2, rows.size, "the empty row is dropped")
        val first = rows[0] as JsonObject
        assertEquals("gpt-4o*", first["model"].str)
        assertEquals(2.5, first["inputPerMillion"].strOrNumber?.toDouble())
        assertEquals(0.0, first["outputPerMillion"].strOrNumber?.toDouble())
        assertEquals(JsonNull, first["cachedInputPerMillion"])
        assertEquals(0.0, first["perUnit"].strOrNumber?.toDouble())
        assertNotNull(errors["prices.1.model"])
        assertNotNull(errors["prices.1.inputPerMillion"])
        assertEquals("1.23 USD", money(1_234_000, "USD"))
        assertEquals("–", money(null, "USD"))
    }

    @Test
    fun webhookEventsAndEdits() {
        assertEquals(listOf("*"), toggleEvent(listOf("user.created"), "*", true))
        assertEquals(listOf("config.updated", "user.*"), toggleEvent(listOf("user.created", "config.updated"), "user.*", true))
        assertEquals(listOf("user.created"), toggleEvent(listOf("user.created", "x"), "x", false))
        assertNotNull(checkWebhook(WebhookDraft(url = "nope"))["url"])
        assertNotNull(checkWebhook(WebhookDraft(url = "https://a.example", events = emptyList()))["events"])
        val w =
            ServerJson.decodeFromString(
                Webhook.serializer(),
                """{"id":"w1","name":"Dir","url":"https://a.example/h","events":["*"],"enabled":true,"secret":null,"disabledReason":null,"consecutiveFailures":0,"lastDeliveryAt":null,"lastDeliveryStatus":null,"createdBy":null,"version":2,"createdAt":"2026-10-14T00:00:00Z","updatedAt":"2026-10-14T00:00:00Z"}""",
            )
        val (u, clear) = w.toDraft().copy(name = "", enabled = false).toUpdate(w)
        assertEquals(setOf("name"), clear)
        assertEquals(false, u.enabled)
        assertNull(u.url)
    }

    @Test
    fun settingsFilesAndPassphrases() {
        assertTrue(parseSettingsFile("""{"format": "atrium.settings.v1", "sections": {}}""").isSuccess)
        assertTrue(parseSettingsFile("""{"format": "other"}""").isFailure)
        assertTrue(parseSettingsFile("not json").isFailure)
        assertTrue(isEncrypted(obj("""{"encrypted": true}""")))
        assertNull(checkPassphrase(""))
        assertNotNull(checkPassphrase("short"))
        assertNull(checkPassphrase("twelve chars"))
        val wrong = ApiProblem(422, ApiProblem.VALIDATION_FAILED, "Invalid", errors = listOf(FieldError("passphrase", "wrong_passphrase", "Wrong")))
        assertEquals("The passphrase doesn't open this file.", importProblemText(wrong))
    }

    @Test
    fun auditHelpers() {
        assertEquals(listOf("section: general", "changedKeys: notesEnabled, channelsEnabled"), auditDetails(obj("""{"section": "general", "changedKeys": ["notesEnabled", "channelsEnabled"]}""")))
        assertNull(dayToIso("2026-13-99x", false))
        assertNotNull(dayToIso("2026-10-14", true))
    }

    @Test
    fun generalAndInterfaceChecks() {
        assertTrue(checkGeneral(obj("""{"instanceName": "Atrium", "publicUrl": "https://chat.example.com", "defaultLocale": "de-CH"}""")).isEmpty())
        val e = checkGeneral(obj("""{"instanceName": "", "publicUrl": "ftp://x", "defaultLocale": "not a tag"}"""))
        assertEquals(setOf("instanceName", "publicUrl", "defaultLocale"), e.keys)
        val many = (1..21).map { PromptSuggestion("t$it", null, "p") }
        assertNotNull(checkSuggestions(many)["promptSuggestions"])
        val errs = checkSuggestions(listOf(PromptSuggestion("", null, "x".repeat(4001))))
        assertNotNull(errs["promptSuggestions.0.title"])
        assertNotNull(errs["promptSuggestions.0.prompt"])
    }

    @Test
    fun bannerChecks() {
        assertNotNull(checkBanner(BannerDraft())["content"])
        assertTrue(checkBanner(BannerDraft(title = "Maintenance tonight")).isEmpty())
        assertNotNull(checkBanner(BannerDraft(content = "x", startsAt = "2026-10-14T10:00", endsAt = "2026-10-14T09:00"))["endsAt"])
        val (u, clear) = BannerDraft(id = "b", content = "x").toUpdate()
        assertEquals(setOf("title", "startsAt", "endsAt"), clear)
        assertEquals("x", u.content)
        assertEquals("", isoToLocalInput(null))
        assertNull(localInputToIso("soon"))
    }

    @Test
    fun signInChecks() {
        assertEquals("7 days", describeDuration(604_800))
        assertEquals("90 minutes", describeDuration(5_400))
        val bad = checkAuth(obj("""{"sessionTtlSeconds": 7200, "sessionAbsoluteMaxTtlSeconds": 3600, "adminContactEmail": null}"""))
        assertNotNull(bad["sessionAbsoluteMaxTtlSeconds"])
        val original = obj("""{"enabled": true, "host": "ldap.example.com", "port": 636, "tlsMode": "ldaps", "bindPassword": "********", "searchBase": "dc=example"}""")
        assertFalse(ldapSecretMoved(original, original))
        assertTrue(ldapSecretMoved(original, original.put(path("host"), JsonPrimitive("evil.example.com"))))
        assertNotNull(checkLdap(original, original.put(path("searchBase"), JsonPrimitive("")))["searchBase"])
    }
}

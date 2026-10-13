package atrium.features.adminsettings

import atrium.core.api.ApiJson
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

class DraftTest {
    private fun obj(json: String) = ApiJson.parseToJsonElement(json) as JsonObject

    @Test
    fun readsAndWritesNestedPaths() {
        val o = obj("""{"web": {"WEB_SEARCH_ENGINE": "", "WEB_SEARCH_RESULT_COUNT": 3}, "TOP_K": 3}""")
        assertEquals("3", o.text(path("web", "WEB_SEARCH_RESULT_COUNT")))
        assertEquals("", o.text(path("missing", "x")))
        val o2 = o.put(path("web", "WEB_SEARCH_ENGINE"), JsonPrimitive("searxng"))
        assertEquals("searxng", o2.text(path("web", "WEB_SEARCH_ENGINE")))
        // siblings are kept, the original is untouched
        assertEquals("3", o2.text(path("web", "WEB_SEARCH_RESULT_COUNT")))
        assertEquals("", o.text(path("web", "WEB_SEARCH_ENGINE")))
        assertEquals("x", o.put(path("new", "deep"), JsonPrimitive("x")).text(path("new", "deep")))
    }

    @Test
    fun flagsAcceptBooleansAndTrueStrings() {
        val o = obj("""{"a": true, "b": "true", "c": false, "d": null}""")
        assertTrue(o.flag(path("a")))
        assertTrue(o.flag(path("b")))
        assertFalse(o.flag(path("c")))
        assertFalse(o.flag(path("d")))
        assertFalse(o.flag(path("missing")))
    }

    @Test
    fun numberRules() {
        val topK = NumberRule(path("TOP_K"), "Results", min = 1.0)
        assertNull(checkNumber("5", topK))
        assertEquals("Results is required.", checkNumber("", topK))
        assertEquals("Enter a whole number.", checkNumber("2.5", topK))
        assertEquals("Enter a whole number.", checkNumber("five", topK))
        assertEquals("Must be 1 or more.", checkNumber("0", topK))
        val weight = NumberRule(path("W"), "Weight", min = 0.0, max = 1.0, integer = false)
        assertNull(checkNumber("0.25", weight))
        assertEquals("Must be 1 or less.", checkNumber("1.5", weight))
        val size = NumberRule(path("S"), "Size", min = 0.0, exclusiveMin = true, integer = false, empty = JsonNull)
        assertNull(checkNumber("", size))
        assertEquals("Must be more than 0.", checkNumber("0", size))
        assertEquals(JsonNull, numberJson(" ", size))
        assertEquals(JsonPrimitive(7L), numberJson(" 7 ", topK))
        assertEquals(JsonPrimitive(0.5), numberJson("0.5", weight))
    }

    @Test
    fun normalizeConvertsTypedNumbersAndLists() {
        val rules = listOf(NumberRule(path("CHUNK_SIZE"), "Chunk size", min = 1.0), NumberRule(path("FILE_MAX_COUNT"), "Files", min = 1.0, empty = JsonNull))
        val lists: ListRules = mapOf(path("ALLOWED_FILE_EXTENSIONS") to ::parseExtensions)
        val draft =
            obj("""{"CHUNK_SIZE": "800", "FILE_MAX_COUNT": "", "ALLOWED_FILE_EXTENSIONS": ".PDF, txt,,md", "TOP_K": 3}""")
        val (n, errors) = normalize(draft, rules, lists)
        assertTrue(errors.isEmpty())
        assertEquals(JsonPrimitive(800L), n["CHUNK_SIZE"])
        assertEquals(JsonNull, n["FILE_MAX_COUNT"])
        assertEquals(JsonArray(listOf(JsonPrimitive("pdf"), JsonPrimitive("txt"), JsonPrimitive("md"))), n["ALLOWED_FILE_EXTENSIONS"])
        assertEquals(JsonPrimitive(3), n["TOP_K"])
        val (_, bad) = normalize(obj("""{"CHUNK_SIZE": "lots"}"""), rules)
        assertEquals(mapOf("CHUNK_SIZE" to "Enter a whole number."), bad)
    }

    @Test
    fun dirtyOnlyWhenSomethingWouldChange() {
        val rules = listOf(NumberRule(path("TOP_K"), "Results", min = 1.0))
        val original = obj("""{"TOP_K": 3, "X": "a"}""")
        assertFalse(isDirty(original, original, rules))
        // retyping the same number is not a change
        assertFalse(isDirty(original, original.put(path("TOP_K"), JsonPrimitive("3")), rules))
        assertTrue(isDirty(original, original.put(path("TOP_K"), JsonPrimitive("4")), rules))
        // an invalid value counts as a change (saving shows the error)
        assertTrue(isDirty(original, original.put(path("TOP_K"), JsonPrimitive("")), rules))
        assertFalse(isDirty(null, original, rules))
        assertEquals(setOf("X"), changedKeys(original, original.put(path("X"), JsonPrimitive("b"))))
    }

    @Test
    fun listParsing() {
        assertEquals(listOf("pdf", "docx"), parseExtensions(" .pdf  docx, PDF "))
        assertEquals(listOf("a.com", "!b.org"), parseList("a.com, !b.org ,, "))
        assertEquals("en, de", obj("""{"L": ["en", "de"]}""").listText(path("L")))
    }

    @Test
    fun jwtExpiryFollowsTheServerPattern() {
        for (ok in listOf("4w", "-1", "0", "30m", "1.5h", "100ms", "2d", "10s", "-5m")) assertNull(checkJwtExpiry(ok), ok)
        for (bad in listOf("", "4 weeks", "w", "4x", "1h30m", "never")) assertNotNull(checkJwtExpiry(bad), bad)
        assertEquals("Sign-ins last 4 weeks.", describeJwtExpiry("4w"))
        assertEquals("Sign-ins last 1 hour.", describeJwtExpiry("1h"))
        assertEquals("Sign-ins never expire.", describeJwtExpiry("-1"))
        assertNull(describeJwtExpiry("soon"))
    }

    @Test
    fun urls() {
        assertNull(checkUrl(""))
        assertNotNull(checkUrl("", optional = false))
        assertNull(checkUrl("http://127.0.0.1:21411/v1"))
        assertNull(checkUrl("https://hooks.example.com/x?y=1"))
        assertNotNull(checkUrl("hooks.example.com"))
        assertNotNull(checkUrl("ftp://example.com"))
        assertNotNull(checkUrl("http://"))
    }

    @Test
    fun imageSizeMatchesTheServerRules() {
        // contract/fixtures/images/config.json: "auto" needs a gpt-image model, "512" and "512 x 512" are rejected
        assertNotNull(checkImageSize("auto", "dall-e-3"))
        assertNull(checkImageSize("auto", "gpt-image-1"))
        assertNotNull(checkImageSize("512", "gpt-image-1"))
        assertNotNull(checkImageSize("512 x 512", "gpt-image-1"))
        assertNull(checkImageSize("1024x768", "dall-e-3"))
        assertNull(checkImageSize("", "dall-e-3"))
    }

    @Test
    fun chunkOverlap() {
        assertNull(checkOverlap("1000", "100"))
        assertNotNull(checkOverlap("100", "100"))
        assertNotNull(checkOverlap("100", "200"))
        assertNull(checkOverlap("x", "200"))
    }
}

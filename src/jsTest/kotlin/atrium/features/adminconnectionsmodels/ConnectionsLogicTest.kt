package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionsLogicTest {
    private fun conn(
        url: String,
        key: String = "",
        cfg: String = "{}",
    ) = Connection(url, key, ApiJson.parseToJsonElement(cfg) as JsonObject)

    @Test
    fun removingAConnectionReindexesTheConfigs() {
        val list = listOf(conn("http://a/v1", "ka", """{"prefix_id": "a"}"""), conn("http://b/v1", "kb"), conn("http://c/v1", "kc", """{"enable": false}"""))
        val form = ConnectionsLogic.openaiForm(true, ConnectionsLogic.remove(list, 0))
        assertEquals(listOf("http://b/v1", "http://c/v1"), form.urls)
        assertEquals(listOf("kb", "kc"), form.keys)
        assertEquals(setOf("0", "1"), form.configs.keys)
        assertEquals(
            false,
            form.configs["1"]
                .obj
                ?.get("enable")
                .bool,
        )
        assertNull(form.configs["0"].obj?.get("prefix_id"))
    }

    @Test
    fun upsertAddsOrReplaces() {
        val list = listOf(conn("http://a"), conn("http://b"))
        assertEquals(3, ConnectionsLogic.upsert(list, null, conn("http://c")).size)
        assertEquals("http://z", ConnectionsLogic.upsert(list, 1, conn("http://z"))[1].url)
        assertEquals(listOf("http://a", "http://b"), list.map { it.url })
    }

    @Test
    fun ollamaKeysGoIntoTheConfig() {
        val form = ConnectionsLogic.ollamaForm(false, listOf(conn("http://o:11434", "secret", """{"key": "old", "prefix_id": "x"}"""), conn("http://p", "", """{"key": "gone"}""")))
        assertEquals(false, form.enabled)
        assertEquals(
            "secret",
            form.configs["0"]
                .obj
                ?.get("key")
                .str,
        )
        assertEquals(
            "x",
            form.configs["0"]
                .obj
                ?.get("prefix_id")
                .str,
        )
        assertNull(form.configs["1"].obj?.get("key"))
    }

    @Test
    fun aDraftKeepsUnknownKeysAndDropsEmptyOnes() {
        val base = ApiJson.parseToJsonElement("""{"custom": 1, "prefix_id": "old", "tags": [{"name": "x"}]}""") as JsonObject
        val draft = ConnectionDraft(url = " https://api.example.com/v1/ ", key = " sk ", prefixId = "", tags = "a, b,, a", modelIds = "m1\nm2", headers = """{"X-Team": "blue", "X-N": 5}""")
        val c = draft.toConnection(ConnKind.OpenAI, base)
        assertEquals("https://api.example.com/v1", c.url)
        assertEquals("sk", c.key)
        assertEquals(1, (c.config["custom"] as JsonPrimitive).content.toInt())
        assertNull(c.config["prefix_id"])
        assertEquals(listOf("a", "b"), c.tags)
        assertEquals(listOf("m1", "m2"), c.modelIds)
        assertEquals("blue", c.headers?.get("X-Team").str)
        assertEquals("bearer", c.config["auth_type"].str)
        assertTrue(c.enabled)
    }

    @Test
    fun noKeyIsStoredWithoutBearerSignIn() {
        val c = ConnectionDraft(url = "http://x/v1", key = "sk", authType = "none").toConnection(ConnKind.OpenAI)
        assertEquals("", c.key)
        assertEquals("none", c.authType)
    }

    @Test
    fun azureSettingsRoundTrip() {
        val c = ConnectionDraft(url = "https://az.example.com", key = "k", azure = true, apiVersion = "2024-10-21").toConnection(ConnKind.OpenAI)
        assertTrue(c.azure)
        val back = ConnectionDraft.of(ConnKind.OpenAI, c)
        assertTrue(back.azure)
        assertEquals("2024-10-21", back.apiVersion)
        val off = back.copy(azure = false).toConnection(ConnKind.OpenAI, c.config)
        assertFalse(off.azure)
        assertNull(off.config["api_version"])
    }

    @Test
    fun ollamaDraftsHaveNoSignInFields() {
        val c = ConnectionDraft.empty(ConnKind.Ollama).copy(url = "http://localhost:11434", key = "k").toConnection(ConnKind.Ollama)
        assertNull(c.config["auth_type"])
        assertEquals("local", c.connectionType(ConnKind.Ollama))
        assertEquals("k", c.key)
    }

    @Test
    fun validatesTheForm() {
        assertEquals(setOf("url"), ConnectionDraft().errors().keys)
        assertEquals(setOf("url"), ConnectionDraft(url = "ftp://x").errors().keys)
        assertEquals(setOf("prefix", "headers"), ConnectionDraft(url = "http://x", prefixId = "a b", headers = "[1]").errors().keys)
        assertTrue(ConnectionDraft(url = "https://x.example/v1", prefixId = "work").errors().isEmpty())
        assertTrue(ConnectionsLogic.parseHeaders("""{"a": {"b": 1}}""").isFailure)
        assertNull(ConnectionsLogic.parseHeaders("  ").getOrThrow())
    }

    @Test
    fun displayNamesDropTheScheme() {
        assertEquals("api.example.com/v1", ConnectionsLogic.displayName("https://api.example.com/v1/"))
        assertEquals("localhost:11434", ConnectionsLogic.displayName("http://localhost:11434"))
    }

    @Test
    fun checkResults() {
        val ok = ConnectionsLogic.checkResult(ConnKind.OpenAI, ApiJson.parseToJsonElement("""{"object": "list", "data": [{"id": "echo-a"}, {"id": "echo-b", "name": null}]}"""))
        assertEquals(CheckResult.Ok(listOf("echo-a", "echo-b"), null), ok)
        assertEquals("Connected. 2 models.", (ok as CheckResult.Ok).summary(ConnKind.OpenAI))
        val azure = ConnectionsLogic.checkResult(ConnKind.OpenAI, ApiJson.parseToJsonElement("""{"data": ["dep-1"], "object": "list"}"""))
        assertEquals(listOf("dep-1"), (azure as CheckResult.Ok).models)
        val anthropicError = ConnectionsLogic.checkResult(ConnKind.OpenAI, ApiJson.parseToJsonElement("""{"object": "list", "data": [], "error": "External Error: bad key"}"""))
        assertIs<CheckResult.Failed>(anthropicError)
        val ollama = ConnectionsLogic.checkResult(ConnKind.Ollama, ApiJson.parseToJsonElement("""{"version": "0.12.0"}"""))
        assertEquals("Connected to Ollama 0.12.0.", (ollama as CheckResult.Ok).summary(ConnKind.Ollama))
        assertIs<CheckResult.Failed>(ConnectionsLogic.checkResult(ConnKind.OpenAI, ApiJson.parseToJsonElement("\"plain ok\"")))
    }

    @Test
    fun errorsAreInOurWords() {
        val body = ApiJson.parseToJsonElement("""{"detail": "Server: Server Connection Error"}""")
        assertEquals("Couldn't reach a server at this address.", ConnectionsLogic.errorText(ApiError(500, ApiError.detailOf(body, ""), body)))
        val upstream = ApiJson.parseToJsonElement("""{"error": {"message": "invalid api key", "code": 401}}""")
        assertEquals("The server refused the request (invalid api key).", ConnectionsLogic.errorText(ApiError(401, ApiError.detailOf(upstream, ""), upstream)))
        assertEquals("The server answered 400: nope", ConnectionsLogic.errorText(ApiError(400, "nope")))
    }

    @Test
    fun configsKeyedByUrlAreRead() {
        val c = OpenAIConfig(true, listOf("http://a/v1"), listOf("k"), ApiJson.parseToJsonElement("""{"http://a/v1": {"prefix_id": "legacy"}}""") as JsonObject)
        assertEquals("legacy", ConnectionsLogic.openaiList(c).single().prefixId)
        val form = ConnectionsLogic.openaiForm(true, ConnectionsLogic.openaiList(c))
        assertEquals(
            "legacy",
            form.configs["0"]
                .obj
                ?.get("prefix_id")
                .str,
        )
        assertNull(
            form.configs["0"]
                .obj
                ?.get("tags")
                .arr,
        )
    }
}

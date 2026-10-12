package atrium.features.promptstools

import atrium.core.api.ApiJson
import atrium.core.api.SessionUser
import atrium.core.api.arr
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun grant(
    type: String,
    id: String,
    perm: String = "read",
) = Grant(principalType = type, principalId = id, permission = perm)

/** Shapes from contract/fixtures/{prompts,skills,tools-registry,mcp,configs}. */
class PromptsToolsModelsTest {
    @Test
    fun pagedPromptList() {
        val json =
            """{"items":[{"id":"70000000-0000-0000-0000-000000000001","command":"mine","user_id":"u2","name":"B mine",
            "content":"Content of B mine","data":{},"meta":{},"tags":["writing","email"],"is_active":true,"version_id":null,
            "created_at":1700010000,"updated_at":1700010500,"access_grants":[],
            "user":{"id":"u2","name":"User","role":"user","email":"user@example.com"},"write_access":true},
            {"id":"70000000-0000-0000-0000-000000000005","command":"public","user_id":"u1","name":"E public","content":"x",
            "data":{},"meta":{},"tags":["writ%"],"is_active":true,"version_id":null,"created_at":1700010400,"updated_at":1700010450,
            "access_grants":[{"id":"a9","resource_type":"prompt","resource_id":"70000000-0000-0000-0000-000000000005",
            "principal_type":"user","principal_id":"*","permission":"read","created_at":1700000000}],
            "user":{"id":"u1","name":"Admin","role":"admin","email":"admin@example.com"},"write_access":false}],"total":5}"""
        val page = ApiJson.decodeFromString(Paged.serializer(Prompt.serializer()), json)
        assertEquals(5, page.total)
        assertEquals(2, page.items.size)
        assertEquals("mine", page.items[0].command)
        assertEquals(listOf("writing", "email"), page.items[0].tags)
        assertEquals(true, page.items[0].writeAccess)
        assertEquals(false, page.items[1].writeAccess)
        assertEquals("Admin", page.items[1].user?.name)
        assertTrue(AccessLogic.isPublic(page.items[1].accessGrants))
    }

    @Test
    fun promptCreateResponseAndHistory() {
        val created =
            """{"id":"p1","command":"summarize","user_id":"u1","name":"Summarize","content":"Summarize {{CLIPBOARD}}",
            "data":{},"meta":{},"tags":[],"is_active":true,"version_id":"v1","created_at":1,"updated_at":2,"access_grants":[]}"""
        val p = ApiJson.decodeFromString(Prompt.serializer(), created)
        assertEquals("v1", p.versionId)
        assertNull(p.writeAccess)
        val history =
            """[{"id":"v3","prompt_id":"p1","parent_id":"v2","snapshot":{"name":"Greeting v3","content":"Hello v3\nline two",
            "command":"greet","data":{},"meta":{},"tags":[],"access_grants":[]},"user_id":"u1","commit_message":null,
            "created_at":1700010200,"user":{"id":"u1","name":"Admin","role":"admin","email":"admin@example.com"}}]"""
        val versions = ApiJson.decodeFromString(ListSerializer(PromptVersion.serializer()), history)
        assertEquals("greet", versions[0].snapshot?.command)
        assertEquals("Hello v3\nline two", versions[0].snapshot?.content)
        assertNull(versions[0].commitMessage)
        assertEquals("Admin", versions[0].user?.name)
    }

    @Test
    fun skillShapes() {
        val created =
            """{"id":"code-review","user_id":"u1","name":"Code Review","description":"Reviews code.",
            "meta":{"i18n":null,"tags":["dev"]},"is_active":true,"access_grants":[],"updated_at":1,"created_at":1}"""
        val s = ApiJson.decodeFromString(Skill.serializer(), created)
        assertEquals(listOf("dev"), s.tags)
        assertNull(s.content)
        val nullTags = """{"id":"ok_1","user_id":"u1","name":"Ok","description":null,"meta":{"i18n":{"de":{"name":"Gut"}},"tags":null},"is_active":false,"access_grants":[]}"""
        val s2 = ApiJson.decodeFromString(Skill.serializer(), nullTags)
        assertEquals(emptyList(), s2.tags)
        assertFalse(s2.isActive)
    }

    @Test
    fun toolEntries() {
        val json =
            """[{"id":"server:weather","user_id":"server:weather","name":"Weather API","meta":{"i18n":null,
            "description":"Forecasts and alerts","manifest":{},"has_user_valves":false},"access_grants":[],"updated_at":1,
            "created_at":1,"user":null},{"id":"server:mcp:mcp-o","user_id":"server:mcp:mcp-o","name":"OAuth MCP","meta":{"i18n":null,
            "description":"","manifest":{},"has_user_valves":false},"access_grants":[],"updated_at":1,"created_at":1,"user":null,
            "authenticated":false}]"""
        val tools = ApiJson.decodeFromString(ListSerializer(ToolEntry.serializer()), json)
        assertFalse(tools[0].isMcp)
        assertEquals("Forecasts and alerts", tools[0].description)
        assertTrue(tools[1].isMcp)
        assertNull(tools[1].description)
        assertEquals(false, tools[1].authenticated)
    }

    @Test
    fun storedPythonTools() {
        val json =
            """[{"id":"other_tool","user_id":"u3","name":"Other tool","content":"class Tools:\n    pass\n","specs":[],
            "meta":{"i18n":null,"description":null,"manifest":null,"has_user_valves":false},"access_grants":[],"updated_at":1700005300,"created_at":1700005300}]"""
        val tools = ApiJson.decodeFromString(ListSerializer(StoredTool.serializer()), json)
        assertEquals("Other tool", tools[0].name)
        assertNull(tools[0].description)
    }
}

class AccessLogicTest {
    @Test
    fun roundTripWithEditors() {
        val grants =
            listOf(
                grant("user", "*"),
                grant("group", "g1"),
                grant("group", "g1", "write"),
                grant("user", "u3"),
            )
        val v = AccessLogic.fromGrants(grants)
        assertTrue(v.public)
        assertEquals(listOf(Principal("group", "g1", true), Principal("user", "u3", false)), v.principals)
        assertTrue(AccessLogic.sameGrants(grants, AccessLogic.toGrants(v)))
    }

    @Test
    fun editAlwaysSendsReadToo() {
        val v = AccessValue(principals = listOf(Principal("group", "g1", canEdit = true)))
        assertEquals(listOf(grant("group", "g1"), grant("group", "g1", "write")), AccessLogic.toGrants(v))
        // a stored write-only grant shows as an editor and is saved with read
        assertEquals(listOf(Principal("group", "g2", true)), AccessLogic.fromGrants(listOf(grant("group", "g2", "write"))).principals)
    }

    @Test
    fun addRemoveSetEdit() {
        var v = AccessValue()
        v = AccessLogic.add(v, Principal("user", "u1"))
        v = AccessLogic.add(v, Principal("user", "u1"))
        assertEquals(1, v.principals.size)
        v = AccessLogic.setEdit(v, Principal("user", "u1"), true)
        assertTrue(v.principals[0].canEdit)
        v = AccessLogic.remove(v, Principal("user", "u1"))
        assertTrue(v.principals.isEmpty())
        assertEquals(emptyList(), AccessLogic.toGrants(v))
    }

    @Test
    fun summaries() {
        assertEquals("Private", AccessLogic.summary(emptyList()))
        assertEquals("Everyone", AccessLogic.summary(listOf(grant("user", "*"))))
        assertEquals(
            "2 groups, 1 person",
            AccessLogic.summary(listOf(grant("group", "a"), grant("group", "b"), grant("group", "b", "write"), grant("user", "u"))),
        )
        assertEquals("Everyone, 2 people", AccessLogic.summary(listOf(grant("user", "*"), grant("user", "a"), grant("user", "b"))))
    }

    @Test
    fun sameGrantsIgnoresIdsAndOrder() {
        val a = listOf(Grant(id = "x", principalType = "user", principalId = "u", permission = "read"), grant("group", "g"))
        val b = listOf(grant("group", "g"), grant("user", "u"))
        assertTrue(AccessLogic.sameGrants(a, b))
        assertFalse(AccessLogic.sameGrants(a, b + grant("user", "u", "write")))
    }

    @Test
    fun rulesFromPermissions() {
        val admin = SessionUser(id = "a", role = "admin")
        assertEquals(SharingRules(true, true, true, true), AccessLogic.rules(admin, "prompts"))
        val perms =
            jsonObject(
                "sharing" to mapOf("prompts" to true, "public_prompts" to false, "skills" to false),
                "access_grants" to mapOf("allow_users" to false),
            )
        val user = SessionUser(id = "u", role = "user", permissions = perms)
        assertEquals(SharingRules(canShare = true, allowPublic = false, allowUsers = false, allowGroups = true), AccessLogic.rules(user, "prompts"))
        assertFalse(AccessLogic.rules(user, "skills").canShare)
        val bare = SessionUser(id = "u", role = "user")
        assertEquals(SharingRules(false, false, true, true), AccessLogic.rules(bare, "tools"))
    }

    @Test
    fun createPermission() {
        assertTrue(canCreate(SessionUser(id = "a", role = "admin"), "prompts"))
        assertFalse(canCreate(SessionUser(id = "u", role = "user"), "prompts"))
        val importOnly = SessionUser(id = "u", role = "user", permissions = jsonObject("workspace" to mapOf("prompts_import" to true)))
        assertTrue(canCreate(importOnly, "prompts"))
        assertFalse(canCreate(importOnly, "skills"))
    }
}

class PromptLogicTest {
    @Test
    fun commandFromName() {
        assertEquals("weekly-report", PromptLogic.commandFrom("Weekly report!"))
        assertEquals("summarize", PromptLogic.commandFrom("  Summarize  "))
        assertEquals("a_b-c", PromptLogic.commandFrom("a_b c"))
        assertEquals("", PromptLogic.commandFrom("ÜÜ"))
        assertEquals(PromptLogic.MAX_COMMAND, PromptLogic.commandFrom("x".repeat(100)).length)
    }

    @Test
    fun commandValidation() {
        assertEquals("summarize", PromptLogic.normalizeCommand(" /summarize "))
        assertNull(PromptLogic.commandError("summarize"))
        assertNull(PromptLogic.commandError("team.notes_v2-x"))
        assertNotNull(PromptLogic.commandError(""))
        assertNotNull(PromptLogic.commandError("two words"))
        assertNotNull(PromptLogic.commandError("a/b"))
        assertNotNull(PromptLogic.commandError("-lead"))
        assertNotNull(PromptLogic.commandError("x".repeat(65)))
    }

    @Test
    fun variablesInOrder() {
        val vars = PromptLogic.variables("Hi {{USER_NAME}}, about {{ topic }} on {{CURRENT_DATE}} and {{topic}} {{}}")
        assertEquals(listOf("USER_NAME", "topic", "CURRENT_DATE"), vars.map { it.name })
        assertEquals(listOf(true, false, true), vars.map { it.auto })
        assertEquals(emptyList(), PromptLogic.variables("plain text"))
    }

    @Test
    fun tags() {
        assertEquals(listOf("a", "b"), TagLogic.parse(" a, ,b,"))
        assertEquals(listOf("Writing", "email"), TagLogic.add(listOf("Writing"), "writing, email"))
    }

    @Test
    fun skillIds() {
        assertEquals("code-review", SkillLogic.idFrom("Code Review"))
        assertEquals("ok_1", SkillLogic.idFrom("Ok_1"))
        assertEquals("n", SkillLogic.idFrom("Ünï"))
        assertNull(SkillLogic.idError("code-review"))
        assertNotNull(SkillLogic.idError(""))
        assertNotNull(SkillLogic.idError("a/b"))
        assertNotNull(SkillLogic.idError("Upper"))
    }
}

class ToolServerLogicTest {
    private val stored =
        ApiJson.parseToJsonElement(
            """{"url":"http://127.0.0.1:9/tool","path":"openapi.json","type":"openapi","auth_type":"bearer",
            "forward_cookies":false,"headers":null,"key":"tool-key","config":{"enable":true,"access_grants":[],"extra":1},
            "info":{"id":"fake","name":"Fake tools","description":"d","oauth_server_url":"keep"},"spec_type":"url"}""",
        ) as JsonObject

    @Test
    fun formRoundTripKeepsUnknownKeys() {
        val form = ToolServerLogic.toForm(stored)
        assertEquals("openapi", form.type)
        assertEquals("bearer", form.authType)
        assertEquals("tool-key", form.key)
        assertEquals("fake", form.id)
        assertTrue(form.enabled)
        val out = ToolServerLogic.apply(form.copy(name = "Renamed", enabled = false, grants = listOf(grant("user", "*"))), stored)
        assertEquals(JsonPrimitive(false), out["forward_cookies"])
        assertEquals("keep", out["info"].obj?.get("oauth_server_url").str)
        assertEquals("Renamed", out["info"].obj?.get("name").str)
        assertEquals(JsonPrimitive(false), out["config"].obj?.get("enable"))
        assertEquals(JsonPrimitive(1), out["config"].obj?.get("extra"))
        assertEquals(
            1,
            out["config"]
                .obj
                ?.get("access_grants")
                .arr
                ?.size,
        )
        assertEquals("server:fake", ToolServerLogic.toolId(out))
    }

    @Test
    fun mcpConnection() {
        val form = ToolServerForm(type = "mcp", url = "http://x/mcp", path = "ignored", authType = "none", key = "secret", id = "m1", name = "M")
        val out = ToolServerLogic.apply(form, null)
        assertEquals("mcp", out["type"].str)
        assertEquals("", out["path"].str)
        assertEquals("", out["key"].str)
        assertNull(out["spec_type"])
        assertEquals("server:mcp:m1", ToolServerLogic.toolId(out))
        assertFalse(ToolServerLogic.isEnabled(ToolServerLogic.withEnabled(out, false)))
    }

    @Test
    fun validation() {
        val ok = ToolServerForm(url = "https://x", name = "X", id = "x", authType = "none")
        assertEquals(emptyMap(), ToolServerLogic.errors(ok, emptyList()))
        val bad = ToolServerForm(url = "x.com", name = "", id = "a b", authType = "bearer", headers = "[1]")
        assertEquals(setOf("url", "name", "id", "key", "headers"), ToolServerLogic.errors(bad, emptyList()).keys)
        assertEquals(setOf("id"), ToolServerLogic.errors(ok.copy(id = "fake"), listOf(stored)).keys)
        // the same id on an MCP server is a different tool id
        assertEquals(emptyMap(), ToolServerLogic.errors(ok.copy(id = "fake", type = "mcp"), listOf(stored)))
    }

    @Test
    fun headers() {
        assertNull(ToolServerLogic.parseHeaders("  ").getOrThrow())
        assertEquals(JsonPrimitive("a"), ToolServerLogic.parseHeaders("""{"X-Team":"a"}""").getOrThrow()?.get("X-Team"))
        assertTrue(ToolServerLogic.parseHeaders("""{"X-Num":5}""").isSuccess)
        assertTrue(ToolServerLogic.parseHeaders("""{"X":{"a":1}}""").isFailure)
        assertTrue(ToolServerLogic.parseHeaders("nope").isFailure)
        val form = ToolServerLogic.toForm(JsonObject(stored + ("headers" to jsonObject("X-Team" to "a"))))
        assertEquals(
            "a",
            ToolServerLogic
                .parseHeaders(form.headers)
                .getOrThrow()
                ?.get("X-Team")
                .str,
        )
    }

    @Test
    fun authChoicesKeepUnknownTypes() {
        assertEquals(ToolServerLogic.AUTH_CHOICES, ToolServerLogic.authChoices("bearer"))
        assertEquals("OAuth 2.1", ToolServerLogic.authChoices("oauth_2.1").last().label)
        assertEquals("OAuth 2.1", ToolServerLogic.authLabel("oauth_2.1"))
    }

    @Test
    fun toolsFromMcpVerify() {
        val result =
            ApiJson.parseToJsonElement(
                """{"status":true,"specs":[{"name":"add","description":"Add two numbers","parameters":{}},
                {"name":"now","description":null,"parameters":{"type":"object","properties":{}}}]}""",
            )
        assertEquals(listOf(ToolSpec("add", "Add two numbers"), ToolSpec("now", null)), ToolServerLogic.toolsFrom(result))
        assertNull(ToolServerLogic.specTitle(result))
    }

    @Test
    fun toolsFromOpenApiSpec() {
        val spec =
            ApiJson.parseToJsonElement(
                """{"openapi":"3.1.0","info":{"title":"Fake tools","version":"1.0.0"},"paths":{
                "/echo":{"post":{"operationId":"echo","summary":"Echo text"}},
                "/forecast/{city}":{"summary":"not an op","parameters":[],"get":{"description":"Forecast"},"delete":{"operationId":"drop"}}}}""",
            )
        assertEquals(
            listOf(ToolSpec("echo", "Echo text"), ToolSpec("get /forecast/{city}", "Forecast"), ToolSpec("drop", null)),
            ToolServerLogic.toolsFrom(spec),
        )
        assertEquals("Fake tools 1.0.0", ToolServerLogic.specTitle(spec))
    }

    @Test
    fun displayNames() {
        assertEquals("Fake tools", ToolServerLogic.displayName(stored))
        assertEquals("http://u", ToolServerLogic.displayName(jsonObject("url" to "http://u")))
        assertEquals("weather-api", ToolServerLogic.idFrom("Weather API"))
        assertEquals("Private", AccessLogic.summary(ToolServerLogic.grants(stored)))
    }
}

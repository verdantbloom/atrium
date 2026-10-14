package atrium.features.promptstools

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.EveryoneAccess
import atrium.core.server.ServerJson
import atrium.core.server.ToolServerAuthType
import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerExport
import atrium.core.server.ToolServerImportResult
import atrium.core.server.ToolServerKind
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessAndToolsTest {
    @Test
    fun sharingRulesFromPermissionKeys() {
        assertEquals(SharingRules(true, true, true, true), AccessLogic.rules(me(admin = true), "tools"))
        val defaults =
            me(mapOf("sharing.prompts" to true, "sharing.with_users" to true, "sharing.with_groups" to true, "sharing.prompts_public" to false))
        assertEquals(SharingRules(canShare = true, allowPublic = false, allowUsers = true, allowGroups = true), AccessLogic.rules(defaults, "prompts"))
        assertEquals(SharingRules(false, false, false, false), AccessLogic.rules(defaults, "tools"))
        val noGroups = me(mapOf("sharing.tools" to true, "sharing.with_users" to true))
        assertEquals(SharingRules(canShare = true, allowPublic = false, allowUsers = true, allowGroups = false), AccessLogic.rules(noGroups, "tools"))
    }

    @Test
    fun toolServersAreSharedReadOnly() {
        // TOOL-4: grants and everyone may only be `read`.
        val v = AccessValue(EveryoneAccess.Write, listOf(Principal("group", "g1", "Support", AccessLevel.Write)))
        val c = AccessLogic.toControl(v, readOnly = true)
        assertEquals(EveryoneAccess.Read, c.everyone)
        assertEquals(AccessLevel.Read, c.grants.single().level)
        assertEquals(
            AccessLevel.Write,
            AccessLogic
                .toControl(v)
                .grants
                .single()
                .level,
        )
    }

    @Test
    fun sameAccessIgnoresOrderAndDisplayData() {
        val a = AccessControl(EveryoneAccess.None, listOf(AccessGrant("user", "u1", AccessLevel.Read), AccessGrant("group", "g1", AccessLevel.Write)))
        val b = AccessControl(EveryoneAccess.None, listOf(AccessGrant("group", "g1", AccessLevel.Write, JsonObject(emptyMap())), AccessGrant("user", "u1", AccessLevel.Read)))
        assertTrue(AccessLogic.same(a, b))
        assertTrue(AccessLogic.same(null, AccessLogic.PRIVATE))
        assertFalse(AccessLogic.same(a, a.copy(everyone = EveryoneAccess.Read)))
    }

    @Test
    fun accessProblemsLandOnTheirGrant() {
        // PROMPT-11 / permissions.md §4.3: `access.everyone` and `access.grants[i]` with `not_allowed`.
        val sent = AccessControl(EveryoneAccess.Read, listOf(AccessGrant("user", "u1", AccessLevel.Read), AccessGrant("group", "g9", AccessLevel.Read)))
        val errs =
            AccessLogic.errors(
                mapOf("access.everyone" to "Not allowed", "access.grants[1]" to "Not a member", "name" to "x"),
                sent,
            )
        assertEquals(mapOf("everyone" to "Not allowed", "group:g9" to "Not a member"), errs)
    }

    @Test
    fun whoMayCreateToolServers() {
        // features/tools.md rule 3 and TOOL-2.
        assertTrue(Rights.createToolServers(me(admin = true)))
        val keys = mapOf("workspace.tools" to true, "features.personal_tool_servers" to true)
        assertFalse(Rights.createToolServers(me(keys)))
        assertTrue(Rights.createToolServers(me(keys, mapOf("personal_tool_servers" to true))))
        assertFalse(Rights.createToolServers(me(mapOf("workspace.tools" to true), mapOf("personal_tool_servers" to true))))
        assertFalse(Rights.importPrompts(me(mapOf("workspace.prompts_import" to true))))
        assertTrue(Rights.importPrompts(me(mapOf("workspace.prompts_import" to true, "workspace.prompts" to true))))
    }

    @Test
    fun formFromStoredServerAndBack() {
        val f = ToolServerForm.of(toolServer())
        assertEquals(ToolServerKind.Openapi, f.kind)
        assertEquals(ToolServerAuthType.ApiKey, f.authType)
        assertTrue(f.apiKeyStored)
        assertEquals("", f.apiKey)
        assertEquals("X-Api-Key", f.headerName)
        assertEquals(listOf(HeaderRow("X-User", "{{USER_EMAIL}}")), f.headers)
        assertEquals("12", f.timeout)
        assertTrue(f.filterOn)
        val input = f.configInput(admin = true)
        assertEquals("********", input.auth?.apiKey, "the stored key travels as the mask")
        assertEquals(true, input.local)
        assertNull(f.configInput(admin = false).local, "only admins send local")
        assertEquals("openapi.json", input.openapi?.specUrl)
        assertNull(input.mcp)
        assertEquals(listOf("listTickets"), input.toolFilter)
    }

    @Test
    fun secretValues() {
        assertEquals("new", ToolServerLogic.secret("new", stored = true))
        assertEquals(ToolServerLogic.MASK, ToolServerLogic.secret(" ", stored = true))
        assertNull(ToolServerLogic.secret("", stored = false))
    }

    @Test
    fun validationUsesServerFieldNames() {
        val errs =
            ToolServerForm(
                kind = ToolServerKind.Openapi,
                baseUrl = "ftp://x",
                authType = ToolServerAuthType.ApiKey,
                headers = listOf(HeaderRow("Bad Header", "v")),
                timeout = "0",
                specInline = true,
            ).validate()
        assertEquals(
            setOf("name", "config.baseUrl", "config.openapi.inlineSpec", "config.auth.apiKey", "config.headers", "config.timeoutSeconds"),
            errs.keys,
        )
        val static = ToolServerForm(name = "A", baseUrl = "https://h/mcp", authType = ToolServerAuthType.Oauth2, clientRegistration = "static")
        assertEquals(setOf("config.auth.clientId", "config.auth.authorizationServerUrl"), static.validate().keys)
        assertNotNull(ToolServerLogic.headerNameError("Cookie"))
    }

    @Test
    fun patchSendsOnlyChangesWithExplicitNulls() {
        val original = ToolServerForm.of(toolServer())
        assertNull(ToolServerPatch.body(original, original, admin = true, access = null))
        val edited = original.copy(headers = emptyList(), filterOn = false, timeout = "", description = "Tickets API")
        val body = ToolServerPatch.body(original, edited, admin = true, access = null)!!
        val config = body.obj("config")
        assertEquals(JsonNull, config.obj("headers")["X-User"], "a removed header is sent as null")
        assertEquals(JsonNull, config["toolFilter"], "every tool: toolFilter null")
        assertEquals(JsonNull, config["timeoutSeconds"])
        assertEquals("Tickets API", body["description"]?.jsonPrimitive?.content)
        assertNull(config["auth"], "auth unchanged")
        assertNull(config["baseUrl"])
        assertNull(body["name"])
    }

    @Test
    fun aNewAddressNeedsTheKeyAgain() {
        val original = ToolServerForm.of(toolServer())
        // Without a new key the mask is not sent at all (the server keeps it and refuses with secret_required).
        val moved = ToolServerPatch.body(original, original.copy(baseUrl = "https://other.example/api"), admin = true, access = null)!!
        assertEquals("https://other.example/api", moved.obj("config")["baseUrl"]?.jsonPrimitive?.content)
        assertNull(moved.obj("config")["auth"])
        val retyped = ToolServerPatch.body(original, original.copy(baseUrl = "https://other.example/api", apiKey = "k2"), admin = true, access = null)!!
        assertEquals(
            "k2",
            retyped
                .obj("config")
                .obj("auth")["apiKey"]
                ?.jsonPrimitive
                ?.content,
        )
    }

    @Test
    fun aNewSignInTypeSendsTheWholeAuth() {
        val original = ToolServerForm.of(toolServer())
        val edited = original.copy(authType = ToolServerAuthType.Oauth2, scopes = "tickets.read")
        val auth = ToolServerPatch.body(original, edited, admin = true, access = null)!!.obj("config").obj("auth")
        assertEquals("oauth2", auth["type"]?.jsonPrimitive?.content)
        assertEquals("dynamic", auth["clientRegistration"]?.jsonPrimitive?.content)
        assertEquals("tickets.read", auth["scopes"].toString().trim('[', ']', '"'))
        assertNull(auth["apiKey"])
    }

    @Test
    fun accessChangesGoWhole() {
        val original = ToolServerForm.of(toolServer())
        val access = AccessControl(EveryoneAccess.None, listOf(AccessGrant("group", "g1", AccessLevel.Read)))
        val body = ToolServerPatch.body(original, original, admin = true, access = access)!!
        assertEquals("none", body.obj("access")["everyone"]?.jsonPrimitive?.content)
        assertEquals(setOf("access"), body.keys)
    }

    @Test
    fun jsonMergePatchDiff() {
        val a = ServerJson.parseToJsonElement("""{"a":1,"b":{"c":2,"d":3},"e":[1,2],"f":null}""")
        val b = ServerJson.parseToJsonElement("""{"a":1,"b":{"c":2},"e":[1],"g":"x"}""")
        assertEquals(ServerJson.parseToJsonElement("""{"b":{"d":null},"e":[1],"g":"x"}"""), JsonDiff.diff(a, b))
        assertNull(JsonDiff.diff(a, a))
    }

    @Test
    fun readersGetNoConfig() {
        // TOOL-5: config and access are null below owner level.
        val s = toolServer(READER_SERVER_JSON)
        assertNull(s.config)
        assertFalse(ToolServerLogic.isOwner(s))
        assertEquals("Sign-in needed", ToolServerLogic.signInLabel(s.signIn))
        assertEquals("Not checked yet", ToolServerLogic.statusLabel(s.status))
        assertEquals("Desk", ToolServerForm.of(s).name)
    }

    @Test
    fun checkHeadlines() {
        fun result(json: String) = ServerJson.decodeFromString(ToolServerCheckResult.serializer(), json)
        val mcp =
            result(
                """{"ok":true,"durationMs":39,"error":null,"signInRequired":false,"server":{"name":"Ticket desk","version":"1.2.0",""" +
                    """"protocolVersion":"2025-06-18","instructions":null},"spec":null,"tools":[{"name":"a","toolId":"server:x/a","title":null,""" +
                    """"description":null,"inputSchema":{},"method":null,"path":null,"enabled":true,"confirm":false},{"name":"b",""" +
                    """"toolId":"server:x/b","title":null,"description":null,"inputSchema":{},"method":null,"path":null,"enabled":true,""" +
                    """"confirm":false}],"skippedOperations":[],"oauth":null}""",
            )
        assertEquals("Connected to Ticket desk. It offers 2 tools.", ToolServerLogic.checkHeadline(mcp, "x"))
        val failed =
            result(
                """{"ok":false,"durationMs":5,"error":{"code":"invalid_spec","message":"Swagger 2.0 is not supported; use OpenAPI 3.0 or 3.1.",""" +
                    """"httpStatus":null},"signInRequired":false,"server":null,"spec":null,"tools":[],"skippedOperations":[],"oauth":null}""",
            )
        assertEquals("Couldn't connect: Swagger 2.0 is not supported; use OpenAPI 3.0 or 3.1.", ToolServerLogic.checkHeadline(failed, "x"))
        val oauth =
            result(
                """{"ok":true,"durationMs":21,"error":null,"signInRequired":true,"server":null,"spec":null,"tools":[],"skippedOperations":[],""" +
                    """"oauth":{"issuer":"http://as","scopesSupported":[],"registration":"dynamic","resource":"http://r/mcp"}}""",
            )
        assertTrue(ToolServerLogic.checkHeadline(oauth, "Desk").startsWith("Found Desk. Sign-in needed"))
    }

    @Test
    fun oauthReturnFromTheCallback() {
        // MCP-9 / MCP-10: the callback redirects with toolServerOauth=connected|error and a reason.
        fun q(vararg p: Pair<String, String>): (String) -> String? = { k -> p.toMap()[k] }
        assertNull(OAuthReturn.parse(q("x" to "1")))
        val ok = OAuthReturn.parse(q("toolServerOauth" to "connected", "toolServerId" to "s1"))!!
        assertTrue(ok.connected)
        assertEquals("s1", ok.toolServerId)
        assertEquals("Signed in to Desk.", ok.message("Desk"))
        val bad = OAuthReturn.parse(q("toolServerOauth" to "error", "toolServerId" to "s1", "reason" to "session_mismatch"))!!
        assertFalse(bad.connected)
        assertTrue(bad.message("Desk").startsWith("Couldn't sign in to Desk: it finished in another account's session"))
        assertTrue(OAuthReturn(false, null, "weird").message(null).contains("(weird)"))
    }

    @Test
    fun importReportShowsTheIdMap() {
        // TOOL-27: new ids for every server; api_key servers come in turned off.
        val export =
            ServerJson.decodeFromString(
                ToolServerExport.serializer(),
                """{"format":"atrium.tool_servers.v1","items":[{"id":"old-1","name":"Tickets","kind":"openapi","enabled":true,""" +
                    """"config":{"baseUrl":"https://h/api","auth":{"type":"api_key","apiKey":null}}},{"id":"old-2","name":"Desk",""" +
                    """"kind":"mcp","enabled":true,"config":{"baseUrl":"https://h/mcp"}}]}""",
            )
        val created1 = toolServer().copy(id = "new-1", enabled = false)
        val created2 = toolServer(READER_SERVER_JSON).copy(id = "new-2")
        val lines = ToolServerFiles.report(export, ToolServerImportResult(listOf(created1, created2), mapOf("old-1" to "new-1", "old-2" to "new-2")))
        assertEquals("Imported 2 tool servers.", lines[0])
        assertTrue(lines[1].startsWith("Tickets: old-1 → new-1 (turned off"))
        assertEquals("Desk: old-2 → new-2", lines[2])
        assertTrue(ToolServerFiles.parse("""{"format":"atrium.prompts.v1","items":[]}""").isFailure)
    }

    @Test
    fun documentEncodesConfigWithoutUnsetFields() {
        val doc = ToolServerForm(name = "Desk", baseUrl = "https://h/mcp").document(admin = false)
        val config = doc["config"]!!.jsonObject
        assertEquals("streamable_http", config.obj("mcp")["transport"]?.jsonPrimitive?.content)
        assertNull(config["local"])
        assertNull(config["openapi"])
        assertEquals(JsonNull, doc["description"])
        assertEquals(JsonPrimitive("none"), config.obj("confirmTools")["mode"])
    }
}

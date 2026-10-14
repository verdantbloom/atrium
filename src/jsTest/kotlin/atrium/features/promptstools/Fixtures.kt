package atrium.features.promptstools

import atrium.core.server.Me
import atrium.core.server.Prompt
import atrium.core.server.ServerJson
import atrium.core.server.ToolServer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

// Answers recorded from atrium-server (e2e backend, 2026-10-14), trimmed to one item each.

const val PROMPT_JSON =
    """{"id":"01a1395e-f074-729d-9c78-af33df33a91b","command":"standup","name":"Standup","content":"v2 text","tags":["team"],""" +
        """"active":true,"owner":{"id":"01a1395e-ac03-70f0-ae98-a7f470a9b33e","name":"Admin","avatarUrl":null},""" +
        """"access":{"everyone":"none","grants":[{"principalType":"group","principalId":"g1","level":"write","principal":""" +
        """{"id":"g1","name":"Support","memberCount":3}}]},"myAccess":"owner","liveVersionId":"01a1395e-f08d-72f3-9f61-cd44f1b08a5a",""" +
        """"version":2,"createdAt":"2026-10-14T07:44:45.684Z","updatedAt":"2026-10-14T07:44:45.709Z"}"""

const val TOOL_SERVER_JSON =
    """{"id":"01a13960-012e-73e7-b920-1f7ffb1ad328","name":"Tickets","description":null,"kind":"openapi","enabled":true,""" +
        """"status":"ready","lastCheckedAt":"2026-10-14T07:45:55.559Z","lastError":null,"toolCount":4,"authType":"api_key",""" +
        """"signIn":"not_needed","needsSignIn":false,"config":{"baseUrl":"http://127.0.0.1:40467/api","local":true,""" +
        """"openapi":{"specUrl":"openapi.json","inlineSpec":null,"inlineSpecBytes":null},"mcp":null,"auth":{"type":"api_key",""" +
        """"apiKey":"********","headerName":"X-Api-Key","audience":null,"clientRegistration":null,"clientId":null,"clientSecret":null,""" +
        """"scopes":[],"authorizationServerUrl":null},"headers":{"X-User":"{{USER_EMAIL}}"},"timeoutSeconds":12,""" +
        """"toolFilter":["listTickets"],"confirmTools":{"mode":"none","tools":[]}},"owner":{"id":"u-admin","name":"Admin",""" +
        """"avatarUrl":null},"access":{"everyone":"read","grants":[]},"myAccess":"owner","version":3,""" +
        """"createdAt":"2026-10-14T07:45:55.400Z","updatedAt":"2026-10-14T07:45:55.600Z"}"""

const val READER_SERVER_JSON =
    """{"id":"01a13960-0281-71d5-936e-689c899a92d6","name":"Desk","description":"Support tickets","kind":"mcp","enabled":true,""" +
        """"status":"unknown","lastCheckedAt":null,"lastError":null,"toolCount":null,"authType":"oauth2","signIn":"needed",""" +
        """"needsSignIn":true,"config":null,"owner":{"id":"u-admin","name":"Admin","avatarUrl":null},"access":null,""" +
        """"myAccess":"read","version":1,"createdAt":"2026-10-14T07:45:55.900Z","updatedAt":"2026-10-14T07:45:55.900Z"}"""

fun prompt(json: String = PROMPT_JSON): Prompt = ServerJson.decodeFromString(Prompt.serializer(), json)

fun toolServer(json: String = TOOL_SERVER_JSON): ToolServer = ServerJson.decodeFromString(ToolServer.serializer(), json)

/** A `/me` answer with [permissions] and [features] (role user unless [admin]). */
fun me(
    permissions: Map<String, Boolean> = emptyMap(),
    features: Map<String, Boolean> = emptyMap(),
    admin: Boolean = false,
): Me {
    val obj =
        buildJsonObject {
            put("id", "u-1")
            put("email", "ann@atrium.test")
            put("name", "Ann")
            put("avatarUrl", null as String?)
            put("role", if (admin) "admin" else "user")
            put("pending", false)
            put("locale", null as String?)
            put("source", "local")
            put("groups", kotlinx.serialization.json.JsonArray(emptyList()))
            put("permissions", JsonObject(permissions.mapValues { JsonPrimitive(it.value) }))
            put("features", JsonObject(features.mapValues { JsonPrimitive(it.value) }))
            put("canChangePassword", true)
            put("canCreateApiKeys", false)
            put("pendingNotice", null as String?)
            put("authMethod", "password")
            put("sessionId", null as String?)
            put("lastActiveAt", null as String?)
            put("createdAt", "2026-10-14T07:00:00Z")
            put("updatedAt", "2026-10-14T07:00:00Z")
        }
    return ServerJson.decodeFromJsonElement(Me.serializer(), obj)
}

fun JsonObject.obj(key: String): JsonObject = this[key]!!.jsonObject

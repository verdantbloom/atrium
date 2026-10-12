package atrium.features.promptstools

import atrium.core.api.ApiJson
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/** How the server signs in to a tool server (`auth_type`). */
data class AuthChoice(
    val key: String,
    val label: String,
    val needsKey: Boolean = false,
)

/** The editable part of one tool server connection (`TOOL_SERVER_CONNECTIONS[i]`). */
data class ToolServerForm(
    val type: String = ToolServerLogic.OPENAPI,
    val url: String = "",
    val path: String = "openapi.json",
    val authType: String = "none",
    val key: String = "",
    val headers: String = "",
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val grants: List<Grant> = emptyList(),
    /** `url` (fetch the spec) or `json` (a spec stored in the connection, which this form leaves as it is). */
    val specType: String = "url",
)

/** One tool a server offers, from a connection check. */
data class ToolSpec(
    val name: String,
    val description: String?,
)

object ToolServerLogic {
    const val OPENAPI = "openapi"
    const val MCP = "mcp"

    private val ID_RE = Regex("^[A-Za-z0-9_-]+$")
    private val METHODS = listOf("get", "post", "put", "patch", "delete", "head", "options")

    val AUTH_CHOICES =
        listOf(
            AuthChoice("none", "None"),
            AuthChoice("bearer", "API key", needsKey = true),
            AuthChoice("session", "The user's Atrium session"),
            AuthChoice("system_oauth", "The user's single sign-on token"),
        )

    private val OTHER_AUTH = mapOf("oauth_2.1" to "OAuth 2.1", "oauth_2.1_static" to "OAuth 2.1 (static client)")

    /** The choices for a form: ours, plus the stored type when it's one this screen can't set up (kept as is). */
    fun authChoices(current: String): List<AuthChoice> =
        if (AUTH_CHOICES.any { it.key == current }) {
            AUTH_CHOICES
        } else {
            AUTH_CHOICES + AuthChoice(current, OTHER_AUTH[current] ?: current)
        }

    fun authLabel(key: String): String = AUTH_CHOICES.firstOrNull { it.key == key }?.label ?: OTHER_AUTH[key] ?: key

    fun typeOf(conn: JsonObject): String = if (conn["type"].str == MCP) MCP else OPENAPI

    fun info(conn: JsonObject): JsonObject = conn["info"].obj ?: JsonObject(emptyMap())

    fun config(conn: JsonObject): JsonObject = conn["config"].obj ?: JsonObject(emptyMap())

    fun isEnabled(conn: JsonObject): Boolean = config(conn)["enable"].bool == true

    fun displayName(conn: JsonObject): String {
        val i = info(conn)
        return i["name"].str?.takeIf { it.isNotBlank() }
            ?: i["id"].str?.takeIf { it.isNotBlank() }
            ?: conn["url"].str?.takeIf { it.isNotBlank() }
            ?: "Tool server"
    }

    /** The id under which `GET /api/v1/tools/` lists the server (and chats send it in `tool_ids`). */
    fun toolId(conn: JsonObject): String? {
        val id = info(conn)["id"].str?.takeIf { it.isNotBlank() } ?: return null
        return if (typeOf(conn) == MCP) "server:mcp:$id" else "server:$id"
    }

    fun grants(conn: JsonObject): List<Grant> =
        config(conn)["access_grants"]
            .arr
            ?.mapNotNull { el ->
                runCatching { ApiJson.decodeFromJsonElement<Grant>(el) }.getOrNull()
            }.orEmpty()

    fun toForm(conn: JsonObject): ToolServerForm {
        val i = info(conn)
        val headers = conn["headers"]
        return ToolServerForm(
            type = typeOf(conn),
            url = conn["url"].str.orEmpty(),
            path = conn["path"].str ?: if (typeOf(conn) == MCP) "" else "openapi.json",
            authType = conn["auth_type"].str ?: "bearer",
            key = conn["key"].str.orEmpty(),
            headers = if (headers is JsonObject && headers.isNotEmpty()) prettyJson(headers) else "",
            id = i["id"].str.orEmpty(),
            name = i["name"].str.orEmpty(),
            description = i["description"].str.orEmpty(),
            enabled = isEnabled(conn),
            grants = grants(conn),
            specType = conn["spec_type"].str ?: "url",
        )
    }

    /** The headers field as an object, or an error message. Blank means none. */
    fun parseHeaders(text: String): Result<JsonObject?> {
        if (text.isBlank()) return Result.success(null)
        val el =
            try {
                ApiJson.parseToJsonElement(text)
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("Headers must be a JSON object, like {\"X-Team\": \"docs\"}."))
            }
        val obj = el as? JsonObject ?: return Result.failure(IllegalArgumentException("Headers must be a JSON object."))
        if (obj.values.any { it !is JsonPrimitive || it is JsonNull }) {
            return Result.failure(IllegalArgumentException("Each header value must be text."))
        }
        return Result.success(obj)
    }

    /** Field → message for what can't be saved. */
    fun errors(
        form: ToolServerForm,
        others: List<JsonObject>,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val url = form.url.trim()
        if (form.specType == "url") {
            if (url.isEmpty()) {
                out["url"] = "Enter the server's address."
            } else if (!(url.startsWith("http://") || url.startsWith("https://"))) {
                out["url"] = "The address starts with http:// or https://."
            }
        }
        if (form.name.isBlank()) out["name"] = "Give the server a name."
        val id = form.id.trim()
        if (id.isEmpty()) {
            out["id"] = "Give the server an id."
        } else if (!ID_RE.matches(id)) {
            out["id"] = "Use letters, numbers, dashes and underscores."
        } else if (others.any { typeOf(it) == form.type && info(it)["id"].str == id }) {
            out["id"] = "Another server already uses this id."
        }
        if (AUTH_CHOICES.firstOrNull { it.key == form.authType }?.needsKey == true && form.key.isBlank()) {
            out["key"] = "Enter the API key."
        }
        parseHeaders(form.headers).exceptionOrNull()?.let { out["headers"] = it.message ?: "Invalid headers." }
        return out
    }

    /** An id suggested from the name: "Weather API" → `weather-api`. */
    fun idFrom(name: String): String =
        name
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "-")
            .trim('-')
            .take(48)

    /** [original] with the form's values; keys this form doesn't edit are kept. */
    fun apply(
        form: ToolServerForm,
        original: JsonObject?,
    ): JsonObject {
        val base = LinkedHashMap(original ?: JsonObject(emptyMap()))
        base["type"] = JsonPrimitive(form.type)
        base["url"] = JsonPrimitive(form.url.trim())
        base["path"] = JsonPrimitive(if (form.type == MCP) "" else form.path.trim().ifEmpty { "openapi.json" })
        base["auth_type"] = JsonPrimitive(form.authType)
        base["key"] = JsonPrimitive(if (AUTH_CHOICES.firstOrNull { it.key == form.authType }?.needsKey == true) form.key.trim() else "")
        base["headers"] = parseHeaders(form.headers).getOrNull() ?: JsonNull
        if (form.type == OPENAPI) base["spec_type"] = JsonPrimitive(form.specType) else base.remove("spec_type")
        val config = LinkedHashMap(original?.let { config(it) } ?: JsonObject(emptyMap()))
        config["enable"] = JsonPrimitive(form.enabled)
        config["access_grants"] = grantsArray(form.grants)
        config.remove("access_control")
        base["config"] = JsonObject(config)
        val info = LinkedHashMap(original?.let { info(it) } ?: JsonObject(emptyMap()))
        info["id"] = JsonPrimitive(form.id.trim())
        info["name"] = JsonPrimitive(form.name.trim())
        info["description"] = JsonPrimitive(form.description.trim())
        base["info"] = JsonObject(info)
        return JsonObject(base)
    }

    fun withEnabled(
        conn: JsonObject,
        enabled: Boolean,
    ): JsonObject {
        val config = LinkedHashMap(config(conn))
        config["enable"] = JsonPrimitive(enabled)
        return JsonObject(conn + ("config" to JsonObject(config)))
    }

    private fun grantsArray(grants: List<Grant>): JsonArray =
        JsonArray(
            grants.map {
                JsonObject(
                    mapOf(
                        "principal_type" to JsonPrimitive(it.principalType),
                        "principal_id" to JsonPrimitive(it.principalId),
                        "permission" to JsonPrimitive(it.permission),
                    ),
                )
            },
        )

    /** The tools found by a connection check: MCP `{specs: [...]}`, or the operations of an OpenAPI spec. */
    fun toolsFrom(result: JsonElement): List<ToolSpec> {
        val obj = result.obj ?: return emptyList()
        obj["specs"].arr?.let { specs ->
            return specs.mapNotNull { s ->
                val name = s.obj?.get("name").str ?: return@mapNotNull null
                ToolSpec(
                    name,
                    s.obj
                        ?.get("description")
                        .str
                        ?.takeIf { it.isNotBlank() },
                )
            }
        }
        val paths = obj["paths"].obj ?: return emptyList()
        val out = mutableListOf<ToolSpec>()
        for ((path, item) in paths) {
            val ops = item.obj ?: continue
            for (method in METHODS) {
                val op = ops[method].obj ?: continue
                val name = op["operationId"].str?.takeIf { it.isNotBlank() } ?: "$method $path"
                val description = (op["summary"].str ?: op["description"].str)?.takeIf { it.isNotBlank() }
                out += ToolSpec(name, description)
            }
        }
        return out
    }

    /** "Weather API 1.0.0" from an OpenAPI spec's `info`, for the check result. */
    fun specTitle(result: JsonElement): String? {
        val i = result.obj?.get("info").obj ?: return null
        val title = i["title"].str ?: return null
        return listOfNotNull(title, i["version"].str).joinToString(" ")
    }

    private fun prettyJson(obj: JsonObject): String =
        obj.entries.joinToString(",\n", "{\n", "\n}") { (k, v) -> "  ${JsonPrimitive(k)}: $v" }
}

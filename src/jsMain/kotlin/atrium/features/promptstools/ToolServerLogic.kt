package atrium.features.promptstools

import atrium.core.server.AccessControl
import atrium.core.server.MyAccess
import atrium.core.server.ServerJson
import atrium.core.server.ServerJsonOut
import atrium.core.server.ToolServer
import atrium.core.server.ToolServerAuthInput
import atrium.core.server.ToolServerAuthType
import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerConfigInput
import atrium.core.server.ToolServerConfirmTools
import atrium.core.server.ToolServerCreate
import atrium.core.server.ToolServerExport
import atrium.core.server.ToolServerImportResult
import atrium.core.server.ToolServerKind
import atrium.core.server.ToolServerMcp
import atrium.core.server.ToolServerOpenApiInput
import atrium.core.server.ToolServerSignIn
import atrium.core.server.ToolServerStatus
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One extra header in the editor. */
data class HeaderRow(
    val name: String = "",
    val value: String = "",
)

/** Labels and rules of tool servers (features/tools.md). */
object ToolServerLogic {
    /** A stored secret as the API shows it; sending it back keeps the stored value (`SecretValue`). */
    const val MASK = "********"
    const val DEFAULT_SPEC_URL = "openapi.json"

    val CONFIRM_MODES = listOf("none", "all", "listed")
    val TRANSPORTS = listOf("streamable_http", "sse")
    private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]{1,100}$")
    private val REFUSED_HEADERS = setOf("host", "content-length", "transfer-encoding", "connection", "cookie")

    fun kindLabel(kind: ToolServerKind): String =
        when (kind) {
            ToolServerKind.Openapi -> "OpenAPI"
            ToolServerKind.Mcp -> "MCP"
            else -> kind.value
        }

    fun statusLabel(status: ToolServerStatus): String =
        when (status) {
            ToolServerStatus.Off -> "Off"
            ToolServerStatus.Unknown -> "Not checked yet"
            ToolServerStatus.Ready -> "Ready"
            ToolServerStatus.NotLoading -> "Not loading"
            else -> status.value
        }

    /** The caller's sign-in state as a label, or null when no sign-in is involved. */
    fun signInLabel(signIn: ToolServerSignIn): String? =
        when (signIn) {
            ToolServerSignIn.Needed -> "Sign-in needed"
            ToolServerSignIn.Connected -> "Signed in"
            ToolServerSignIn.SsoTokenMissing -> "Single sign-on needed"
            else -> null
        }

    fun authLabel(type: ToolServerAuthType): String =
        when (type) {
            ToolServerAuthType.None -> "None"
            ToolServerAuthType.ApiKey -> "API key"
            ToolServerAuthType.AtriumIdentity -> "Atrium identity (a signed assertion of the user)"
            ToolServerAuthType.UserOauthToken -> "The user's single sign-on token"
            ToolServerAuthType.Oauth2 -> "OAuth 2.1 (each person signs in)"
            else -> type.value
        }

    fun transportLabel(t: String): String = if (t == "sse") "HTTP + SSE (older servers)" else "Streamable HTTP"

    fun confirmLabel(mode: String): String =
        when (mode) {
            "all" -> "Before every call"
            "listed" -> "Before calls to the checked tools"
            else -> "Never"
        }

    fun isOwner(s: ToolServer): Boolean = s.myAccess == MyAccess.Owner

    /** What a stored secret field sends: the typed value, else the mask when one is stored, else nothing. */
    fun secret(
        typed: String,
        stored: Boolean,
    ): String? = typed.takeIf { it.isNotBlank() } ?: MASK.takeIf { stored }

    /** Scopes typed with spaces or commas. */
    fun scopes(text: String): List<String> = text.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.distinct()

    /** Why [name] can't be a header name, or null. */
    fun headerNameError(name: String): String? =
        when {
            !HEADER_NAME.matches(name) -> "\"$name\" isn't a valid header name."
            name.lowercase() in REFUSED_HEADERS -> "The header $name can't be set."
            else -> null
        }

    /** The one-line outcome of a check: "Connected to Ticket desk. It offers 12 tools." */
    fun checkHeadline(
        r: ToolServerCheckResult,
        fallbackName: String,
    ): String {
        val name = r.server?.name?.takeIf { it.isNotBlank() } ?: r.spec?.title?.takeIf { it.isNotBlank() } ?: fallbackName
        return when {
            !r.ok -> {
                "Couldn't connect: ${r.error?.message ?: "the check failed."}"
            }

            r.signInRequired && r.tools.isEmpty() -> {
                "Found $name. Sign-in needed: each person signs in to see its tools."
            }

            else -> {
                val n = r.tools.size
                "Connected to $name. It offers $n ${if (n == 1) "tool" else "tools"}."
            }
        }
    }
}

/** The tool server editor's values. */
data class ToolServerForm(
    val kind: ToolServerKind = ToolServerKind.Mcp,
    val name: String = "",
    val description: String = "",
    val baseUrl: String = "",
    val local: Boolean = false,
    /** OpenAPI: the document is pasted (`inlineSpec`) instead of loaded from [specUrl]. */
    val specInline: Boolean = false,
    val specUrl: String = ToolServerLogic.DEFAULT_SPEC_URL,
    val inlineSpec: String = "",
    val transport: String = "streamable_http",
    val authType: ToolServerAuthType = ToolServerAuthType.None,
    /** A newly typed key; empty keeps the stored one ([apiKeyStored]). */
    val apiKey: String = "",
    val apiKeyStored: Boolean = false,
    val headerName: String = "",
    val audience: String = "",
    val clientRegistration: String = "dynamic",
    val clientId: String = "",
    val clientSecret: String = "",
    val clientSecretStored: Boolean = false,
    val scopes: String = "",
    val authorizationServerUrl: String = "",
    val headers: List<HeaderRow> = emptyList(),
    val timeout: String = "",
    /** Offer only [filter] to models (`toolFilter`); else every tool. */
    val filterOn: Boolean = false,
    val filter: List<String> = emptyList(),
    val confirmMode: String = "none",
    val confirmTools: List<String> = emptyList(),
    val access: AccessValue = AccessValue(),
) {
    val isOpenApi: Boolean get() = kind == ToolServerKind.Openapi

    companion object {
        /** The form of a stored server (needs `config`: the caller owns it). */
        fun of(s: ToolServer): ToolServerForm {
            val c = s.config ?: return ToolServerForm(kind = s.kind, name = s.name, description = s.description.orEmpty())
            val a = c.auth
            return ToolServerForm(
                kind = s.kind,
                name = s.name,
                description = s.description.orEmpty(),
                baseUrl = c.baseUrl,
                local = c.local,
                specInline = c.openapi?.specUrl == null && (c.openapi?.inlineSpec != null || c.openapi?.inlineSpecBytes != null),
                specUrl = c.openapi?.specUrl ?: ToolServerLogic.DEFAULT_SPEC_URL,
                inlineSpec = c.openapi?.inlineSpec.orEmpty(),
                transport = c.mcp?.transport ?: "streamable_http",
                authType = a.type,
                apiKeyStored = a.apiKey != null,
                headerName = a.headerName.orEmpty(),
                audience = a.audience.orEmpty(),
                clientRegistration = a.clientRegistration ?: "dynamic",
                clientId = a.clientId.orEmpty(),
                clientSecretStored = a.clientSecret != null,
                scopes = a.scopes.joinToString(" "),
                authorizationServerUrl = a.authorizationServerUrl.orEmpty(),
                headers = c.headers.map { (k, v) -> HeaderRow(k, v) },
                timeout = c.timeoutSeconds?.toString().orEmpty(),
                filterOn = c.toolFilter != null,
                filter = c.toolFilter.orEmpty(),
                confirmMode = c.confirmTools.mode,
                confirmTools = c.confirmTools.tools,
                access = AccessLogic.fromControl(s.access),
            )
        }
    }

    /** Problems found before sending, by the server's field names (`config.baseUrl`, `config.auth.apiKey`, ...). */
    fun validate(): Map<String, String> {
        val e = LinkedHashMap<String, String>()
        if (name.isBlank()) {
            e["name"] = "Give the server a name."
        } else if (name.trim().length > 100) {
            e["name"] = "Keep the name to 100 characters."
        }
        if (description.length > 1000) e["description"] = "Keep the description to 1000 characters."
        val url = baseUrl.trim()
        if (url.isEmpty()) {
            e["config.baseUrl"] = "Enter the server's address."
        } else if (!Regex("^https?://[^\\s/?#@]+", RegexOption.IGNORE_CASE).containsMatchIn(url)) {
            e["config.baseUrl"] = "Use an http:// or https:// address."
        }
        if (isOpenApi) {
            if (specInline && inlineSpec.isBlank()) e["config.openapi.inlineSpec"] = "Paste the OpenAPI document."
            if (!specInline && specUrl.isBlank()) e["config.openapi.specUrl"] = "Enter where the document is, or paste it."
        }
        when (authType) {
            ToolServerAuthType.ApiKey -> {
                if (apiKey.isBlank() && !apiKeyStored) e["config.auth.apiKey"] = "Enter the API key."
                if (headerName.isNotBlank()) ToolServerLogic.headerNameError(headerName.trim())?.let { e["config.auth.headerName"] = it }
            }

            ToolServerAuthType.Oauth2 -> {
                if (clientRegistration == "static") {
                    if (clientId.isBlank()) e["config.auth.clientId"] = "Enter the client id you got from the provider."
                    if (authorizationServerUrl.isBlank()) {
                        e["config.auth.authorizationServerUrl"] = "Enter the authorization server (the issuer) of this client."
                    }
                }
            }

            else -> {}
        }
        val named = headers.filter { it.name.isNotBlank() || it.value.isNotBlank() }
        for (h in named) {
            val problem = if (h.name.isBlank()) "Give every header a name." else ToolServerLogic.headerNameError(h.name.trim())
            if (problem != null) {
                e["config.headers"] = problem
                break
            }
        }
        if (named.map { it.name.trim().lowercase() }.let { it.size != it.toSet().size } && "config.headers" !in e) {
            e["config.headers"] = "Each header can be set once."
        }
        if (timeout.isNotBlank() && timeout.trim().toIntOrNull()?.let { it in 1..600 } != true) {
            e["config.timeoutSeconds"] = "Use a whole number of seconds from 1 to 600, or leave it empty."
        }
        return e
    }

    fun authInput(): ToolServerAuthInput =
        when (authType) {
            ToolServerAuthType.ApiKey -> {
                ToolServerAuthInput(
                    authType,
                    apiKey = ToolServerLogic.secret(apiKey.trim(), apiKeyStored),
                    headerName = headerName.trim().ifEmpty { null },
                )
            }

            ToolServerAuthType.AtriumIdentity -> {
                ToolServerAuthInput(authType, audience = audience.trim().ifEmpty { null })
            }

            ToolServerAuthType.Oauth2 -> {
                val static = clientRegistration == "static"
                ToolServerAuthInput(
                    authType,
                    clientRegistration = clientRegistration,
                    clientId = clientId.trim().ifEmpty { null }.takeIf { static },
                    clientSecret = if (static) ToolServerLogic.secret(clientSecret.trim(), clientSecretStored) else null,
                    scopes = ToolServerLogic.scopes(scopes),
                    authorizationServerUrl = authorizationServerUrl.trim().ifEmpty { null },
                )
            }

            else -> {
                ToolServerAuthInput(authType)
            }
        }

    /** The connection settings as the API takes them; `local` only for admins (others may not send `true`). */
    fun configInput(admin: Boolean): ToolServerConfigInput =
        ToolServerConfigInput(
            baseUrl = baseUrl.trim(),
            local = local.takeIf { admin },
            openapi =
                if (!isOpenApi) {
                    null
                } else if (specInline) {
                    ToolServerOpenApiInput(inlineSpec = inlineSpec)
                } else {
                    ToolServerOpenApiInput(specUrl = specUrl.trim())
                },
            mcp = if (isOpenApi) null else ToolServerMcp(transport),
            auth = authInput(),
            headers = headers.filter { it.name.isNotBlank() }.associate { it.name.trim() to it.value },
            timeoutSeconds = timeout.trim().toIntOrNull(),
            toolFilter = filter.distinct().takeIf { filterOn },
            confirmTools = ToolServerConfirmTools(confirmMode, if (confirmMode == "listed") confirmTools.distinct() else emptyList()),
        )

    fun toCreate(
        admin: Boolean,
        access: AccessControl?,
    ): ToolServerCreate =
        ToolServerCreate(
            name = name.trim(),
            description = description.trim().ifEmpty { null },
            kind = kind,
            config = configInput(admin),
            access = access?.takeUnless { AccessLogic.same(it, AccessLogic.PRIVATE) },
        )

    /** `{name, description, config}` as JSON, for [ToolServerPatch]. */
    fun document(admin: Boolean): JsonObject =
        JsonObject(
            mapOf(
                "name" to JsonPrimitive(name.trim()),
                "description" to (description.trim().ifEmpty { null }?.let { JsonPrimitive(it) } ?: JsonNull),
                "config" to ServerJsonOut.encodeToJsonElement(ToolServerConfigInput.serializer(), configInput(admin)),
            ),
        )
}

/**
 * The body of `PATCH /tool-servers/{id}` (a JSON merge patch, RFC 7396): only what the editor changed, with explicit
 * `null` for cleared fields (a removed header, "all tools", the default timeout). A new sign-in type replaces the
 * whole `auth` object, as the server does.
 */
object ToolServerPatch {
    fun body(
        original: ToolServerForm,
        edited: ToolServerForm,
        admin: Boolean,
        access: AccessControl?,
    ): JsonObject? {
        val before = original.document(admin)
        val after = edited.document(admin)
        var diff = (JsonDiff.diff(before, after) as? JsonObject) ?: JsonObject(emptyMap())
        if (original.authType != edited.authType) {
            val config = (diff["config"] as? JsonObject).orEmpty()
            val auth = (after["config"] as JsonObject)["auth"] ?: JsonNull
            diff = JsonObject(diff + ("config" to JsonObject(config + ("auth" to auth))))
        }
        if (access != null) {
            diff = JsonObject(diff + ("access" to ServerJsonOut.encodeToJsonElement(AccessControl.serializer(), access)))
        }
        return diff.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject?.orEmpty(): Map<String, JsonElement> = this ?: emptyMap()
}

/** The RFC 7396 merge patch that turns one JSON document into another. */
object JsonDiff {
    /** The patch from [old] to [new], or null when they are equal. Absent and `null` are the same. */
    fun diff(
        old: JsonElement?,
        new: JsonElement?,
    ): JsonElement? {
        val o = old.takeUnless { it == JsonNull }
        val n = new.takeUnless { it == JsonNull }
        if (o == n) return null
        if (n == null) return JsonNull
        if (o !is JsonObject || n !is JsonObject) return n
        val out = LinkedHashMap<String, JsonElement>()
        for (key in n.keys + o.keys) {
            if (key in out) continue
            diff(o[key], n[key])?.let { out[key] = it }
        }
        return if (out.isEmpty()) null else JsonObject(out)
    }
}

/** How the server's OAuth callback came back to the tools page (`?toolServerOauth=connected&toolServerId=…`). */
data class OAuthReturn(
    val connected: Boolean,
    val toolServerId: String?,
    val reason: String?,
) {
    companion object {
        const val PARAM = "toolServerOauth"

        /** The return in a location's query ([query] reads one parameter), or null when there is none. */
        fun parse(query: (String) -> String?): OAuthReturn? {
            val outcome = query(PARAM) ?: return null
            return OAuthReturn(
                connected = outcome == "connected",
                toolServerId = query("toolServerId")?.takeIf { it.isNotBlank() },
                reason = query("reason")?.takeIf { it.isNotBlank() },
            )
        }

        fun reasonText(reason: String?): String =
            when (reason) {
                "access_denied" -> "the sign-in was declined."
                "expired" -> "it took too long. Start again."
                "session_mismatch" -> "it finished in another account's session. Sign in again from this account."
                "issuer_mismatch" -> "the authorization server didn't match the one the sign-in started with."
                "token_exchange_failed" -> "the authorization server didn't hand out a token."
                "upstream_error" -> "the authorization server answered with an error."
                null -> "something went wrong."
                else -> "something went wrong ($reason)."
            }
    }

    /** "Signed in to Ticket desk." / "Couldn't sign in to Ticket desk: the sign-in was declined." */
    fun message(serverName: String?): String {
        val name = serverName ?: "the tool server"
        return if (connected) "Signed in to $name." else "Couldn't sign in to $name: ${reasonText(reason)}"
    }
}

/** Reading an export file for import (`atrium.tool_servers.v1`) and describing the outcome. */
object ToolServerFiles {
    const val FORMAT = "atrium.tool_servers.v1"

    fun parse(text: String): Result<ToolServerExport> =
        runCatching {
            val export =
                try {
                    ServerJson.decodeFromString(ToolServerExport.serializer(), text)
                } catch (e: Throwable) {
                    throw IllegalArgumentException("This isn't a tool servers export file (JSON in the format $FORMAT).")
                }
            require(export.format == FORMAT) { "This file has the format \"${export.format}\"; tool servers import needs $FORMAT." }
            require(export.items.isNotEmpty()) { "The file has no tool servers." }
            export
        }

    /**
     * The lines that tell what an import did: how many were created, each exported id with its new id (`idMap`), and
     * the servers stored turned off because their sign-in needs a secret the file can't carry.
     */
    fun report(
        sent: ToolServerExport,
        result: ToolServerImportResult,
    ): List<String> {
        val n = result.items.size
        val lines = mutableListOf(if (n == 1) "Imported 1 tool server." else "Imported $n tool servers.")
        val byId = result.items.associateBy { it.id }
        for (item in sent.items) {
            val newId = result.idMap[item.id] ?: continue
            val created = byId[newId]
            val off = created != null && !created.enabled && item.enabled != false
            lines += "${item.name}: ${item.id} → $newId" + if (off) " (turned off: enter its secret, then turn it on)" else ""
        }
        return lines
    }
}

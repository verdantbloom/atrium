package atrium.features.adminconnectionsmodels

import atrium.core.server.ApiProblem
import atrium.core.server.Connection
import atrium.core.server.ConnectionAuth
import atrium.core.server.ConnectionAuthType
import atrium.core.server.ConnectionAzure
import atrium.core.server.ConnectionCheckModel
import atrium.core.server.ConnectionCheckRequest
import atrium.core.server.ConnectionCheckResult
import atrium.core.server.ConnectionCreate
import atrium.core.server.ConnectionKind
import atrium.core.server.ConnectionStatus
import atrium.core.server.ConnectionTimeoutsInput
import atrium.core.server.ModelsSettings
import atrium.core.server.ModelsSettingsUpdate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What the page says about each connection kind (`ConnectionKind`). */
object Kinds {
    val all = listOf(ConnectionKind.Openai, ConnectionKind.OpenaiResponses, ConnectionKind.Ollama, ConnectionKind.Anthropic)

    fun label(kind: ConnectionKind): String =
        when (kind) {
            ConnectionKind.Openai -> "OpenAI-compatible"
            ConnectionKind.OpenaiResponses -> "OpenAI Responses"
            ConnectionKind.Ollama -> "Ollama"
            ConnectionKind.Anthropic -> "Anthropic"
            else -> kind.value
        }

    fun description(kind: ConnectionKind): String =
        when (kind) {
            ConnectionKind.Openai -> {
                "OpenAI and every server that speaks its chat API: " +
                    "vLLM, LM Studio, llama.cpp, OpenRouter, Azure OpenAI."
            }

            ConnectionKind.OpenaiResponses -> {
                "OpenAI's Responses API."
            }

            ConnectionKind.Ollama -> {
                "Ollama servers on your machines or network."
            }

            ConnectionKind.Anthropic -> {
                "Anthropic's Messages API (Claude models)."
            }

            else -> {
                ""
            }
        }

    fun urlPlaceholder(kind: ConnectionKind): String =
        when (kind) {
            ConnectionKind.Ollama -> "http://localhost:11434"
            ConnectionKind.Anthropic -> "https://api.anthropic.com"
            else -> "https://api.openai.com/v1"
        }

    fun urlHint(kind: ConnectionKind): String =
        when (kind) {
            ConnectionKind.Ollama -> "Where the Ollama server listens."
            ConnectionKind.Anthropic -> "The API's address, without /v1."
            else -> "The API's base URL, usually ending in /v1."
        }

    /** The kind's master switch in the models settings. */
    fun isOn(
        settings: ModelsSettings,
        kind: ConnectionKind,
    ): Boolean =
        when (kind) {
            ConnectionKind.Openai -> settings.openaiEnabled
            ConnectionKind.OpenaiResponses -> settings.responsesEnabled
            ConnectionKind.Ollama -> settings.ollamaEnabled
            ConnectionKind.Anthropic -> settings.anthropicEnabled
            else -> true
        }

    /** The settings field of the kind's master switch (for `lockedFields`). */
    fun settingKey(kind: ConnectionKind): String =
        when (kind) {
            ConnectionKind.OpenaiResponses -> "responsesEnabled"
            else -> "${kind.value}Enabled"
        }

    fun switchPatch(
        kind: ConnectionKind,
        on: Boolean,
    ): ModelsSettingsUpdate =
        when (kind) {
            ConnectionKind.Openai -> ModelsSettingsUpdate(openaiEnabled = on)
            ConnectionKind.OpenaiResponses -> ModelsSettingsUpdate(responsesEnabled = on)
            ConnectionKind.Ollama -> ModelsSettingsUpdate(ollamaEnabled = on)
            else -> ModelsSettingsUpdate(anthropicEnabled = on)
        }
}

/** How a connection signs in upstream (`ConnectionAuthType`). */
object AuthTypes {
    val all =
        listOf(ConnectionAuthType.ApiKey, ConnectionAuthType.None, ConnectionAuthType.AtriumIdentity, ConnectionAuthType.UserOauthToken)

    fun label(type: String): String =
        when (type) {
            "api_key" -> "API key"
            "none" -> "None"
            "atrium_identity" -> "Atrium identity token"
            "user_oauth_token" -> "The person's sign-in token"
            else -> type
        }

    fun hint(type: String): String =
        when (type) {
            "api_key" -> "The key is stored encrypted and never shown again."
            "none" -> "The server needs no credentials."
            "atrium_identity" -> "Each request carries a short-lived token signed by Atrium for the person who sends it."
            "user_oauth_token" -> "Each request carries the token of the identity provider the person signed in with."
            else -> ""
        }

    /** Auth types that use the stored key (`user_oauth_token` uses it for model list reads, if set). */
    fun usesKey(type: String) = type == "api_key" || type == "user_oauth_token"
}

object ConnectionsLogic {
    /** A short name for an address: host and path, without the scheme. */
    fun displayUrl(url: String): String {
        val trimmed = url.trim().removeSuffix("/")
        return trimmed.substringAfter("://", trimmed).ifEmpty { url }
    }

    /** Trim spaces and trailing slashes, as the server does (rule 2). */
    fun normalizeUrl(url: String): String = url.trim().trimEnd('/')

    /** `http(s)://host...`: anything else can't be a connection. */
    fun isValidUrl(url: String): Boolean = Regex("^https?://[^\\s/]+.*$", RegexOption.IGNORE_CASE).matches(url.trim())

    /** `ConnectionPrefix`: letters, digits, `_` and `-` (no dots or slashes), at most 32, not `my`. */
    fun isValidPrefix(prefix: String): Boolean =
        Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$").matches(prefix) && !prefix.equals("my", ignoreCase = true)

    /** Split a comma/newline separated list (model ids, tags), trimmed, without blanks or duplicates. */
    fun splitList(text: String): List<String> =
        text
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * Extra headers typed as a JSON object of text (or number) values. Blank = none, otherwise the headers or an
     * error message.
     */
    fun parseHeaders(text: String): Result<Map<String, String>> {
        if (text.isBlank()) return Result.success(emptyMap())
        val bad = IllegalArgumentException("Headers must be a JSON object, like {\"X-Team\": \"blue\"}.")
        val parsed =
            try {
                Json.parseToJsonElement(text)
            } catch (_: Throwable) {
                return Result.failure(bad)
            }
        val obj = parsed as? JsonObject ?: return Result.failure(bad)
        val out = LinkedHashMap<String, String>()
        for ((k, v) in obj) {
            val p = v as? JsonPrimitive
            if (p == null || p is JsonNull) return Result.failure(IllegalArgumentException("Each header value must be text or a number."))
            out[k] = p.content
        }
        return Result.success(out)
    }

    fun headersText(headers: Map<String, String>): String =
        if (headers.isEmpty()) "" else JsonObject(headers.mapValues { JsonPrimitive(it.value) }).toString()

    /** Seconds as typed ("" = use the setting) to milliseconds; null for blank, failure for anything else. */
    fun parseSeconds(text: String): Result<Int?> {
        if (text.isBlank()) return Result.success(null)
        val v =
            text.trim().replace(',', '.').toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("Enter a number of seconds."))
        if (v <= 0) return Result.failure(IllegalArgumentException("Enter a number of seconds above 0."))
        return Result.success((v * 1000).toInt())
    }

    fun secondsText(ms: Int?): String {
        if (ms == null) return ""
        return if (ms % 1000 == 0) (ms / 1000).toString() else (ms / 1000.0).toString()
    }

    /** Status of a connection, in a few words, with how it should look. */
    fun statusLabel(c: Connection): Pair<String, String> =
        when (c.status) {
            ConnectionStatus.Off -> "Off" to "warn"
            ConnectionStatus.Paused -> "Paused" to "muted"
            ConnectionStatus.NoModels -> "No models" to "danger"
            ConnectionStatus.Ready -> (c.modelCount?.let { if (it == 1) "1 model" else "$it models" } ?: "Ready") to "ok"
            else -> c.status.value to "muted"
        }

    /** What a check found, in one line. */
    fun checkSummary(
        r: ConnectionCheckResult,
        kind: ConnectionKind,
    ): String {
        if (!r.ok) {
            val why = r.error?.let { reasonLabel(it.reason) + (it.upstreamStatus?.let { s -> " (HTTP $s)" } ?: "") } ?: "Failed"
            return "Couldn't connect: $why. ${r.error?.message ?: ""}".trim()
        }
        val n = r.modelCount
        val offered = r.models.count { it.offered && it.skipped == null }
        val count =
            when (n) {
                0 -> "it lists no models"
                1 -> "1 model"
                else -> "$n models"
            }
        val head = if (kind == ConnectionKind.Ollama && r.version != null) "Connected to Ollama ${r.version}" else "Connected"
        val extra = if (n > 0 && offered != n) " ($offered offered)" else ""
        return if (n == 0) "$head, but $count." else "$head. $count$extra."
    }

    fun reasonLabel(reason: String): String =
        when (reason) {
            "unreachable" -> "nothing answers at this address"
            "timeout" -> "no answer in time"
            "address_not_allowed" -> "the address is not allowed"
            "tls_failed" -> "the secure connection failed"
            "refused" -> "the provider refused the credentials"
            "rejected" -> "the provider rejected the request"
            "upstream_status" -> "the provider answered with an error"
            "invalid_response" -> "the answer is not a model list"
            else -> reason
        }

    /** A model a check found, with why it isn't offered (if it isn't). */
    fun checkNote(m: ConnectionCheckModel): String? =
        when {
            m.skipped != null -> "skipped: ${m.skipped}"
            m.shadowedBy?.startsWith("connection:") == true -> "served by an earlier connection"
            m.shadowedBy?.startsWith("model:") == true -> "an Atrium model uses this id"
            !m.listed -> "not listed by the provider"
            !m.offered -> "not offered"
            else -> null
        }

    /**
     * The form field a server field problem belongs to (`baseUrl` → `url`, `timeouts.idleTimeoutMs` →
     * `timeouts`).
     */
    fun formField(serverField: String): String {
        val head = serverField.substringBefore('.').substringBefore('[')
        return when (head) {
            "baseUrl" -> "url"
            "apiKey" -> "key"
            "modelAllowlist" -> "allowlist"
            "azure" -> "apiVersion"
            "auth" -> "auth"
            else -> head
        }
    }

    /** Field problems of a `422` by form field (first message each), with the server's wording. */
    fun fieldErrors(e: ApiProblem): Map<String, String> =
        buildMap {
            for (err in e.errors) {
                val f = formField(err.field)
                if (f !in this) {
                    put(
                        f,
                        when (err.code) {
                            "secret_required" -> "Enter the key again: a stored key is never sent to a new address."
                            "address_not_allowed" -> "This address is not allowed. A local address needs the kind \"Local\"."
                            else -> err.message.replaceFirstChar { it.uppercase() }
                        },
                    )
                }
            }
        }
}

/** The connection form's state (text as typed). */
data class ConnectionDraft(
    val kind: ConnectionKind = ConnectionKind.Openai,
    val name: String = "",
    val url: String = "",
    val authType: String = "api_key",
    /** The key as typed, or [MASK] for the stored one (unchanged). */
    val key: String = "",
    val locality: String = "external",
    val prefix: String = "",
    val allowlist: String = "",
    val tags: String = "",
    val headers: String = "",
    val enabled: Boolean = true,
    val azure: Boolean = false,
    val apiVersion: String = "",
    val connectTimeout: String = "",
    val firstTokenTimeout: String = "",
    val idleTimeout: String = "",
) {
    val keyUsed: Boolean get() = AuthTypes.usesKey(authType)

    /** The key to send: the typed one, the mask (keep the stored key), or null (none). */
    val keyValue: String? get() = key.trim().takeIf { keyUsed && it.isNotEmpty() }

    /** The stored key is still masked while the address changed: the server will ask for the key again. */
    fun needsKeyAgain(original: Connection?): Boolean =
        original != null && keyValue == MASK && ConnectionsLogic.normalizeUrl(url) != original.baseUrl

    /** Field errors (empty = valid). */
    fun errors(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (name.isBlank()) out["name"] = "Give the connection a name."
        if (url.isBlank()) {
            out["url"] = "Enter the server's address."
        } else if (!ConnectionsLogic.isValidUrl(url)) {
            out["url"] = "Use an address that starts with http:// or https://."
        }
        if (authType == "api_key" && keyValue == null) out["key"] = "Enter the API key."
        if (prefix.isNotBlank() && !ConnectionsLogic.isValidPrefix(prefix.trim())) {
            out["prefix"] = "Letters, digits, - and _ only (no dots, spaces or slashes), at most 32, not \"my\"."
        }
        ConnectionsLogic.parseHeaders(headers).exceptionOrNull()?.let { out["headers"] = it.message ?: "Not valid JSON." }
        if (azure && kind == ConnectionKind.Openai) {
            if (apiVersion.isBlank()) out["apiVersion"] = "Azure needs an API version."
            if (ConnectionsLogic.splitList(allowlist).isEmpty()) out["allowlist"] = "List the deployment names for Azure."
        }
        for (t in listOf(connectTimeout, firstTokenTimeout, idleTimeout)) {
            ConnectionsLogic.parseSeconds(t).exceptionOrNull()?.let { out["timeouts"] = it.message ?: "Enter a number." }
        }
        return out
    }

    private fun azureValue(): ConnectionAzure? = if (azure && kind == ConnectionKind.Openai) ConnectionAzure(apiVersion.trim()) else null

    private fun timeoutsInput() =
        ConnectionTimeoutsInput(
            ConnectionsLogic.parseSeconds(connectTimeout).getOrNull(),
            ConnectionsLogic.parseSeconds(firstTokenTimeout).getOrNull(),
            ConnectionsLogic.parseSeconds(idleTimeout).getOrNull(),
        )

    /** `POST /connections`. */
    fun toCreate(): ConnectionCreate =
        ConnectionCreate(
            kind = kind,
            name = name.trim(),
            baseUrl = ConnectionsLogic.normalizeUrl(url),
            auth = ConnectionAuth(ConnectionAuthType(authType)),
            apiKey = keyValue,
            prefix = prefix.trim().ifEmpty { null },
            locality = locality,
            modelAllowlist = ConnectionsLogic.splitList(allowlist),
            tags = ConnectionsLogic.splitList(tags),
            headers = ConnectionsLogic.parseHeaders(headers).getOrNull().orEmpty(),
            enabled = enabled,
            azure = azureValue(),
            timeouts = timeoutsInput().takeIf { it != ConnectionTimeoutsInput() },
        )

    /** `POST /connections/check` with these values (the stored key of [original] when it is still masked). */
    fun toCheck(original: Connection?): ConnectionCheckRequest =
        ConnectionCheckRequest(
            connectionId = original?.id,
            kind = kind,
            baseUrl = ConnectionsLogic.normalizeUrl(url),
            auth = ConnectionAuth(ConnectionAuthType(authType)),
            apiKey = keyValue,
            prefix = prefix.trim().ifEmpty { null },
            locality = locality,
            modelAllowlist = ConnectionsLogic.splitList(allowlist),
            headers = ConnectionsLogic.parseHeaders(headers).getOrNull().orEmpty(),
            azure = azureValue(),
        )

    /** The editable fields as the server stores them, for [ConnectionsLogic] merge patches. */
    fun editable(): JsonObject {
        val t = timeoutsInput()
        return editableJson(
            name = name.trim(),
            baseUrl = ConnectionsLogic.normalizeUrl(url),
            authType = authType,
            apiKey = keyValue,
            prefix = prefix.trim().ifEmpty { null },
            locality = locality,
            allowlist = ConnectionsLogic.splitList(allowlist),
            tags = ConnectionsLogic.splitList(tags),
            headers = ConnectionsLogic.parseHeaders(headers).getOrNull().orEmpty(),
            enabled = enabled,
            azure = azureValue(),
            timeouts = listOf(t.connectTimeoutMs, t.firstTokenTimeoutMs, t.idleTimeoutMs),
        )
    }

    /**
     * The `PATCH /connections/{id}` merge patch from [original] to this draft (empty = nothing changed). The server
     * replaces `headers` whole, so changed headers are sent whole. A new address goes with the key field as it is,
     * the mask included, so the server can refuse to send the stored key there (`secret_required`, rule 5).
     */
    fun patch(original: Connection): JsonObject {
        val p = patchReplacingWhole(editableOf(original), editable(), setOf("headers"))
        val key = keyValue
        return if ("baseUrl" in p && key != null && "apiKey" !in p) JsonObject(p + ("apiKey" to JsonPrimitive(key))) else p
    }

    companion object {
        fun empty(kind: ConnectionKind = ConnectionKind.Openai) =
            ConnectionDraft(
                kind = kind,
                locality = if (kind == ConnectionKind.Ollama) "local" else "external",
                authType = if (kind == ConnectionKind.Ollama) "none" else "api_key",
            )

        fun of(c: Connection) =
            ConnectionDraft(
                kind = c.kind,
                name = c.name,
                url = c.baseUrl,
                authType = c.auth.type.value,
                key = c.apiKey ?: "",
                locality = c.locality,
                prefix = c.prefix ?: "",
                allowlist = c.modelAllowlist.joinToString(", "),
                tags = c.tags.joinToString(", "),
                headers = ConnectionsLogic.headersText(c.headers),
                enabled = c.enabled,
                azure = c.azure != null,
                apiVersion = c.azure?.apiVersion ?: "",
                connectTimeout = ConnectionsLogic.secondsText(c.timeouts.connectTimeoutMs),
                firstTokenTimeout = ConnectionsLogic.secondsText(c.timeouts.firstTokenTimeoutMs),
                idleTimeout = ConnectionsLogic.secondsText(c.timeouts.idleTimeoutMs),
            )

        fun editableOf(c: Connection): JsonObject =
            editableJson(
                name = c.name,
                baseUrl = c.baseUrl,
                authType = c.auth.type.value,
                apiKey = c.apiKey,
                prefix = c.prefix,
                locality = c.locality,
                allowlist = c.modelAllowlist,
                tags = c.tags,
                headers = c.headers,
                enabled = c.enabled,
                azure = c.azure,
                timeouts = listOf(c.timeouts.connectTimeoutMs, c.timeouts.firstTokenTimeoutMs, c.timeouts.idleTimeoutMs),
            )

        private fun editableJson(
            name: String,
            baseUrl: String,
            authType: String,
            apiKey: String?,
            prefix: String?,
            locality: String,
            allowlist: List<String>,
            tags: List<String>,
            headers: Map<String, String>,
            enabled: Boolean,
            azure: ConnectionAzure?,
            timeouts: List<Int?>,
        ): JsonObject {
            fun str(v: String?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull

            fun num(v: Int?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull
            return JsonObject(
                linkedMapOf(
                    "name" to str(name),
                    "baseUrl" to str(baseUrl),
                    "auth" to JsonObject(mapOf("type" to JsonPrimitive(authType))),
                    "apiKey" to str(apiKey),
                    "prefix" to str(prefix),
                    "locality" to str(locality),
                    "modelAllowlist" to JsonArray(allowlist.map(::JsonPrimitive)),
                    "tags" to JsonArray(tags.map(::JsonPrimitive)),
                    "headers" to JsonObject(headers.mapValues { JsonPrimitive(it.value) }),
                    "enabled" to JsonPrimitive(enabled),
                    "azure" to (azure?.let { JsonObject(mapOf("apiVersion" to JsonPrimitive(it.apiVersion))) } ?: JsonNull),
                    "timeouts" to
                        JsonObject(
                            linkedMapOf(
                                "connectTimeoutMs" to num(timeouts[0]),
                                "firstTokenTimeoutMs" to num(timeouts[1]),
                                "idleTimeoutMs" to num(timeouts[2]),
                            ),
                        ),
                ),
            )
        }
    }
}

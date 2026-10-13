package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.EmptyBody
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.api.strOrNumber
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The two kinds of connection the server stores. */
enum class ConnKind(
    val label: String,
) {
    OpenAI("OpenAI-compatible"),
    Ollama("Ollama"),
}

/**
 * One connection as the page shows it. The server keeps connections as parallel lists (URLs, keys) plus a config
 * object per index; [config] is that object as stored, so keys Atrium doesn't edit survive a save.
 */
data class Connection(
    val url: String,
    val key: String,
    val config: JsonObject,
) {
    val enabled: Boolean get() = config["enable"].bool ?: true
    val prefixId: String? get() = config["prefix_id"].str?.trim()?.takeIf { it.isNotEmpty() }
    val tags: List<String> get() = config["tags"].arr?.mapNotNull { it.obj?.get("name").str ?: it.str }.orEmpty()
    val modelIds: List<String> get() = config["model_ids"].arr?.mapNotNull { it.str }.orEmpty()
    val authType: String get() = config["auth_type"].str ?: "bearer"
    val azure: Boolean get() = config["azure"].bool == true || config["provider"].str == "azure"
    val headers: JsonObject? get() = config["headers"].obj?.takeIf { it.isNotEmpty() }

    fun connectionType(kind: ConnKind): String = config["connection_type"].str ?: if (kind == ConnKind.Ollama) "local" else "external"
}

/** Both connection lists and their on/off switches, as loaded. */
data class ConnectionsState(
    val openaiEnabled: Boolean,
    val openai: List<Connection>,
    val ollamaEnabled: Boolean,
    val ollama: List<Connection>,
)

object ConnectionsLogic {
    /** The config stored for index [i] (older servers keyed configs by URL). */
    private fun configAt(
        configs: JsonObject,
        i: Int,
        url: String,
    ): JsonObject = configs[i.toString()].obj ?: configs[url].obj ?: EmptyBody

    fun openaiList(c: OpenAIConfig): List<Connection> =
        c.urls.mapIndexed { i, url -> Connection(url, c.keys.getOrNull(i) ?: "", configAt(c.configs, i, url)) }

    fun ollamaList(c: OllamaConfig): List<Connection> =
        c.urls.mapIndexed { i, url ->
            val cfg = configAt(c.configs, i, url)
            Connection(url, cfg["key"].str ?: "", cfg)
        }

    private fun indexed(list: List<Connection>): JsonObject = JsonObject(list.withIndex().associate { (i, c) -> i.toString() to c.config })

    /** The `POST /openai/config/update` body for [list] (keys padded to the URLs, configs re-indexed). */
    fun openaiForm(
        enabled: Boolean,
        list: List<Connection>,
    ): OpenAIConfig = OpenAIConfig(enabled, list.map { it.url }, list.map { it.key }, indexed(list))

    /** The `POST /ollama/config/update` body; an Ollama key is stored in the connection's config. */
    fun ollamaForm(
        enabled: Boolean,
        list: List<Connection>,
    ): OllamaConfig =
        OllamaConfig(
            enabled,
            list.map { it.url },
            indexed(
                list.map { c ->
                    c.copy(
                        config =
                            JsonObject(
                                if (c.key.isBlank()) {
                                    c.config - "key"
                                } else {
                                    c.config +
                                        ("key" to JsonPrimitive(c.key))
                                },
                            ),
                    )
                },
            ),
        )

    /** [list] with [index] replaced by [conn] (or [conn] added when [index] is null). */
    fun upsert(
        list: List<Connection>,
        index: Int?,
        conn: Connection,
    ): List<Connection> =
        if (index == null ||
            index !in list.indices
        ) {
            list + conn
        } else {
            list.mapIndexed { i, c -> if (i == index) conn else c }
        }

    fun remove(
        list: List<Connection>,
        index: Int,
    ): List<Connection> = list.filterIndexed { i, _ -> i != index }

    fun withEnabled(
        conn: Connection,
        on: Boolean,
    ): Connection = conn.copy(config = JsonObject(conn.config + ("enable" to JsonPrimitive(on))))

    /** A short name for a connection: host and path, without the scheme. */
    fun displayName(url: String): String {
        val trimmed = url.trim().removeSuffix("/")
        val noScheme = trimmed.substringAfter("://", trimmed)
        return noScheme.ifEmpty { url }
    }

    /** Trim spaces and trailing slashes; the server appends paths (`/models`, `/api/tags`) to the base URL. */
    fun normalizeUrl(url: String): String = url.trim().trimEnd('/')

    /** `http(s)://host...`: anything else can't be a connection. */
    fun isValidUrl(url: String): Boolean = Regex("^https?://[^\\s/]+.*$", RegexOption.IGNORE_CASE).matches(url.trim())

    /** Split a comma/newline separated list (model ids, tags), trimmed, without blanks or duplicates. */
    fun splitList(text: String): List<String> =
        text
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * Extra headers typed as a JSON object. Blank = none (null), otherwise an object of string/number values, or an
     * error message.
     */
    fun parseHeaders(text: String): Result<JsonObject?> {
        if (text.isBlank()) return Result.success(null)
        val parsed =
            try {
                ApiJson.parseToJsonElement(text)
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("Headers must be a JSON object, like {\"X-Team\": \"blue\"}."))
            }
        val obj =
            parsed as? JsonObject
                ?: return Result.failure(IllegalArgumentException("Headers must be a JSON object, like {\"X-Team\": \"blue\"}."))
        if (obj.values.any { (it as? JsonPrimitive)?.strOrNumber == null }) {
            return Result.failure(IllegalArgumentException("Each header value must be text or a number."))
        }
        return Result.success(obj.takeIf { it.isNotEmpty() })
    }

    /**
     * What a check of the connection found: the ids of the models an OpenAI-compatible server lists (objects with
     * `id`, or plain strings for Azure deployments), or Ollama's version.
     */
    fun checkResult(
        kind: ConnKind,
        response: JsonElement,
    ): CheckResult {
        if (kind == ConnKind.Ollama) {
            val version = response.obj?.get("version").str
            return CheckResult.Ok(emptyList(), version)
        }
        val obj = response.obj
        obj?.get("error")?.let { err ->
            val msg = err.str ?: err.obj?.get("message").str ?: err.toString()
            return CheckResult.Failed(msg)
        }
        val list = (obj?.get("data") ?: response) as? JsonArray ?: return CheckResult.Failed("The server's answer doesn't list any models.")
        val ids = list.mapNotNull { it.obj?.get("id").str ?: it.str }
        return CheckResult.Ok(ids, null)
    }

    /**
     * An error from a check or a save, in our words. The server reports unreachable hosts with a generic "Server
     * Connection Error" (prefixed by its own name), and passes upstream errors through with their status.
     */
    fun errorText(e: Throwable): String {
        if (e !is ApiError) return e.message ?: "Something went wrong."
        val detail = e.detail.trim()
        return when {
            e.status == 0 -> detail
            detail.endsWith("Server Connection Error") -> "Couldn't reach a server at this address."
            e.status == 401 || e.status == 403 -> "The server refused the request ($detail)."
            e.status >= 500 && detail.isEmpty() -> "The server answered with an error (${e.status})."
            e.status == 422 -> "The server rejected the settings: $detail"
            else -> "The server answered ${e.status}: $detail"
        }
    }
}

/** The outcome of "Check connection". */
sealed interface CheckResult {
    data class Ok(
        val models: List<String>,
        val version: String?,
    ) : CheckResult {
        fun summary(kind: ConnKind): String =
            if (kind == ConnKind.Ollama) {
                "Connected" + (version?.let { " to Ollama $it." } ?: ".")
            } else {
                when (models.size) {
                    0 -> "Connected, but the server lists no models."
                    1 -> "Connected. 1 model."
                    else -> "Connected. ${models.size} models."
                }
            }
    }

    data class Failed(
        val message: String,
    ) : CheckResult
}

/** Sign-in choices for an OpenAI-compatible connection (`auth_type`). */
val AUTH_TYPES =
    listOf(
        "bearer" to "API key",
        "none" to "None",
        "session" to "The person's Atrium session",
    )

/** The connection form's state. */
data class ConnectionDraft(
    val url: String = "",
    val key: String = "",
    val authType: String = "bearer",
    val prefixId: String = "",
    val connectionType: String = "external",
    val modelIds: String = "",
    val tags: String = "",
    val headers: String = "",
    val enabled: Boolean = true,
    val azure: Boolean = false,
    val apiVersion: String = "",
) {
    /** Field errors (empty = valid). */
    fun errors(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (url.isBlank()) {
            out["url"] = "Enter the server's address."
        } else if (!ConnectionsLogic.isValidUrl(url)) {
            out["url"] = "Use an address that starts with http:// or https://."
        }
        if (prefixId.isNotBlank() && prefixId.trim().any { it.isWhitespace() || it == '/' }) out["prefix"] = "No spaces or slashes."
        ConnectionsLogic.parseHeaders(headers).exceptionOrNull()?.let { out["headers"] = it.message ?: "Not valid JSON." }
        return out
    }

    /** The connection to store. Keys of [base] that the form doesn't edit are kept. */
    fun toConnection(
        kind: ConnKind,
        base: JsonObject = EmptyBody,
    ): Connection {
        val cfg = base.toMutableMap()

        fun put(
            k: String,
            v: JsonElement?,
        ) {
            if (v == null) cfg.remove(k) else cfg[k] = v
        }
        put("enable", JsonPrimitive(enabled))
        put("prefix_id", prefixId.trim().takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
        put("connection_type", JsonPrimitive(connectionType))
        put(
            "model_ids",
            ConnectionsLogic.splitList(modelIds).takeIf { it.isNotEmpty() }?.let { ids ->
                JsonArray(ids.map(::JsonPrimitive))
            },
        )
        put(
            "tags",
            ConnectionsLogic.splitList(tags).takeIf { it.isNotEmpty() }?.let { t ->
                JsonArray(
                    t.map {
                        JsonObject(
                            mapOf("name" to JsonPrimitive(it)),
                        )
                    },
                )
            },
        )
        put("headers", ConnectionsLogic.parseHeaders(headers).getOrNull())
        if (kind == ConnKind.OpenAI) {
            put("auth_type", JsonPrimitive(authType))
            put("azure", if (azure) JsonPrimitive(true) else null)
            put("api_version", apiVersion.trim().takeIf { azure && it.isNotEmpty() }?.let(::JsonPrimitive))
            if (!azure && cfg["provider"].str == "azure") cfg.remove("provider")
        }
        val key = if (kind == ConnKind.OpenAI && authType != "bearer") "" else key.trim()
        return Connection(ConnectionsLogic.normalizeUrl(url), key, JsonObject(cfg))
    }

    companion object {
        fun empty(kind: ConnKind) = ConnectionDraft(connectionType = if (kind == ConnKind.Ollama) "local" else "external")

        fun of(
            kind: ConnKind,
            c: Connection,
        ) = ConnectionDraft(
            url = c.url,
            key = c.key,
            authType = c.authType,
            prefixId = c.prefixId ?: "",
            connectionType = c.connectionType(kind),
            modelIds = c.modelIds.joinToString(", "),
            tags = c.tags.joinToString(", "),
            headers = c.headers?.toString() ?: "",
            enabled = c.enabled,
            azure = c.azure,
            apiVersion = c.config["api_version"].str ?: "",
        )
    }
}

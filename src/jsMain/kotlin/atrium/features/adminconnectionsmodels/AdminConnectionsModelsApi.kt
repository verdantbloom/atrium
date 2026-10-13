package atrium.features.adminconnectionsmodels

import atrium.core.api.Api
import atrium.core.api.ApiJson
import atrium.core.api.EmptyBody
import atrium.core.api.ModelTag
import atrium.core.api.jsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Endpoints of the admin side of the `openai`, `ollama`, `models`, `configs` (connections, models) and `evaluations`
// (arena) modules. Shapes from contract/fixtures/{openai-admin,ollama-admin,models-workspace,configs,evaluations}.

/** `GET /openai/config` / `POST /openai/config/update` (`OpenAIConfigForm`). */
@Serializable
data class OpenAIConfig(
    @SerialName("ENABLE_OPENAI_API") val enabled: Boolean? = null,
    @SerialName("OPENAI_API_BASE_URLS") val urls: List<String> = emptyList(),
    @SerialName("OPENAI_API_KEYS") val keys: List<String> = emptyList(),
    @SerialName("OPENAI_API_CONFIGS") val configs: JsonObject = EmptyBody,
)

/** `GET /ollama/config` / `POST /ollama/config/update` (`OllamaConfigForm`). The key lives in each config. */
@Serializable
data class OllamaConfig(
    @SerialName("ENABLE_OLLAMA_API") val enabled: Boolean? = null,
    @SerialName("OLLAMA_BASE_URLS") val urls: List<String> = emptyList(),
    @SerialName("OLLAMA_API_CONFIGS") val configs: JsonObject = EmptyBody,
)

/** `GET|POST /api/v1/configs/connections` (`ConnectionsConfigForm`). */
@Serializable
data class ConnectionsOptions(
    @SerialName("ENABLE_DIRECT_CONNECTIONS") val directConnections: Boolean = false,
    @SerialName("ENABLE_DIRECT_INTEGRATIONS") val directIntegrations: Boolean = false,
    @SerialName("ENABLE_BASE_MODELS_CACHE") val baseModelsCache: Boolean = false,
)

/** `GET /api/models/base` row: a model as a connection lists it (OpenAI or Ollama), before any admin changes. */
@Serializable
data class ProviderModel(
    val id: String,
    val name: String? = null,
    @SerialName("owned_by") val ownedBy: String? = null,
    @SerialName("connection_type") val connectionType: String? = null,
    val urlIdx: Int? = null,
    val ollama: JsonObject? = null,
    val tags: List<ModelTag> = emptyList(),
)

@Serializable
data class ProviderModelList(
    val data: List<ProviderModel> = emptyList(),
)

/** One access grant of a model row (`AccessGrantModel`). */
@Serializable
data class Grant(
    @SerialName("principal_type") val principalType: String,
    @SerialName("principal_id") val principalId: String,
    val permission: String,
)

/** A `model` table row (`ModelModel`): for connection models, the admin's changes (name, on/off, meta, access). */
@Serializable
data class ModelRecord(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("base_model_id") val baseModelId: String? = null,
    val name: String = id,
    val params: JsonObject = EmptyBody,
    val meta: JsonObject = EmptyBody,
    @SerialName("access_grants") val accessGrants: List<Grant> = emptyList(),
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("updated_at") val updatedAt: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

/** `GET /api/v1/groups/` row (only what the access picker needs). */
@Serializable
data class GroupRow(
    val id: String,
    val name: String = "",
    @SerialName("member_count") val memberCount: Int? = null,
)

/** `GET /api/v1/users/search` row. */
@Serializable
data class UserRow(
    val id: String,
    val name: String = "",
    val email: String? = null,
)

@Serializable
data class UserSearch(
    val users: List<UserRow> = emptyList(),
    val total: Int? = null,
)

object ConnectionsApi {
    suspend fun openai(): OpenAIConfig = Api.get("/openai/config")

    suspend fun saveOpenai(config: OpenAIConfig): OpenAIConfig = Api.post("/openai/config/update", config)

    suspend fun ollama(): OllamaConfig = Api.get("/ollama/config")

    suspend fun saveOllama(config: OllamaConfig): OllamaConfig = Api.post("/ollama/config/update", config)

    suspend fun options(): ConnectionsOptions = Api.get("/api/v1/configs/connections")

    suspend fun saveOptions(options: ConnectionsOptions): ConnectionsOptions = Api.post("/api/v1/configs/connections", options)

    /** `POST /openai/verify`: the connection's raw model list (or the upstream's error, passed through). */
    suspend fun verifyOpenai(
        url: String,
        key: String,
        config: JsonObject,
    ): JsonElement = Api.json("POST", "/openai/verify", jsonObject("url" to url, "key" to key, "config" to config))

    /** `POST /ollama/verify`: `{"version": "..."}`. */
    suspend fun verifyOllama(
        url: String,
        key: String,
    ): JsonElement = Api.json("POST", "/ollama/verify", jsonObject("url" to url, "key" to key.ifBlank { null }))

    /** Every model the connections offer right now (`GET /api/models/base`, admin). */
    suspend fun providerModels(): List<ProviderModel> = Api.get<ProviderModelList>("/api/models/base").data
}

object AdminModelsApi {
    /** Rows of connection models the admin changed (`base_model_id` is null), including turned-off ones. */
    suspend fun records(): List<ModelRecord> = Api.get("/api/v1/models/base")

    suspend fun create(body: JsonObject): ModelRecord = Api.post("/api/v1/models/create", body)

    suspend fun update(body: JsonObject): ModelRecord = Api.post("/api/v1/models/model/update", body)

    suspend fun toggle(id: String): ModelRecord =
        Api.decode(
            ModelRecord.serializer(),
            "POST",
            "/api/v1/models/model/toggle",
            null,
            mapOf("id" to id),
        )

    suspend fun delete(id: String): Boolean = Api.post("/api/v1/models/model/delete", jsonObject("id" to id))

    /** `GET /api/v1/configs/models`: kept as an object because a POST without the optional dicts nulls them. */
    suspend fun modelsConfig(): JsonObject = Api.get("/api/v1/configs/models")

    suspend fun saveModelsConfig(config: JsonObject): JsonObject = Api.post("/api/v1/configs/models", config)

    suspend fun arena(): ArenaConfig = Api.get("/api/v1/evaluations/config")

    suspend fun saveArena(body: JsonObject): ArenaConfig = Api.post("/api/v1/evaluations/config", body)

    suspend fun groups(): List<GroupRow> = Api.get("/api/v1/groups/")

    suspend fun searchUsers(query: String): List<UserRow> =
        Api.get<UserSearch>("/api/v1/users/search", mapOf("query" to query.trim())).users

    suspend fun userInfo(id: String): UserRow = Api.get("/api/v1/users/$id/info")
}

/** `GET|POST /api/v1/evaluations/config`. */
@Serializable
data class ArenaConfig(
    @SerialName("ENABLE_EVALUATION_ARENA_MODELS") val enabled: Boolean = true,
    @SerialName("EVALUATION_ARENA_MODELS") val models: List<JsonObject> = emptyList(),
)

/** A list of JSON objects as a [JsonArray] (request bodies). */
internal fun List<JsonObject>.toJsonArray(): JsonArray = JsonArray(this)

/** Encode a [Grant] list for a request body. */
internal fun List<Grant>.toJson(): JsonElement =
    ApiJson.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(Grant.serializer()), this)

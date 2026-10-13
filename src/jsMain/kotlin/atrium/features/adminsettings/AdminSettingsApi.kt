package atrium.features.adminsettings

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.Banner
import atrium.core.api.jsonObject
import kotlinx.coroutines.await
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** One event webhook (`GET /api/events/webhooks`). `events: null` / `["*"]` = every event. */
@Serializable
data class EventWebhook(
    val id: String = "",
    val name: String? = null,
    val url: String = "",
    val enabled: Boolean = true,
    val events: List<String>? = null,
    val targets: List<JsonObject>? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,
)

/** A default prompt suggestion (`POST /api/v1/configs/suggestions`): a title in two lines and the prompt text. */
@Serializable
data class PromptSuggestion(
    val title: List<String> = emptyList(),
    val content: String = "",
)

@Serializable
data class SuggestionsForm(
    val suggestions: List<PromptSuggestion>,
)

@Serializable
data class BannersForm(
    val banners: List<Banner>,
)

/** `{"total": n, "success": n}` and similar result objects are read as JSON. */
object AdminSettingsApi {
    // General / authentication
    suspend fun adminConfig(): JsonObject = Api.get("/api/v1/auths/admin/config")

    suspend fun saveAdminConfig(body: JsonObject): JsonObject = Api.post("/api/v1/auths/admin/config", body)

    suspend fun ldap(): JsonObject = Api.get("/api/v1/auths/admin/config/ldap")

    suspend fun saveLdap(enable: Boolean): JsonObject = Api.post("/api/v1/auths/admin/config/ldap", jsonObject("enable_ldap" to enable))

    suspend fun ldapServer(): JsonObject = Api.get("/api/v1/auths/admin/config/ldap/server")

    suspend fun saveLdapServer(body: JsonObject): JsonObject = Api.post("/api/v1/auths/admin/config/ldap/server", body)

    suspend fun oauth(): JsonObject = Api.get("/api/v1/auths/admin/config/oauth")

    suspend fun saveOauth(body: JsonObject): JsonObject = Api.post("/api/v1/auths/admin/config/oauth", body)

    suspend fun webhooks(): List<EventWebhook> = Api.get("/api/events/webhooks")

    suspend fun createWebhook(body: JsonObject): EventWebhook = Api.post("/api/events/webhooks", body)

    suspend fun updateWebhook(
        id: String,
        body: JsonObject,
    ): EventWebhook = Api.put("/api/events/webhooks/$id", body)

    suspend fun deleteWebhook(id: String): JsonElement = Api.delete("/api/events/webhooks/$id")

    // Documents and web search
    suspend fun retrieval(): JsonObject = Api.get("/api/v1/retrieval/config")

    suspend fun saveRetrieval(body: JsonObject): JsonObject = Api.post("/api/v1/retrieval/config/update", body)

    suspend fun embedding(): JsonObject = Api.get("/api/v1/retrieval/embedding")

    suspend fun saveEmbedding(body: JsonObject): JsonObject = Api.post("/api/v1/retrieval/embedding/update", body)

    suspend fun reindexKnowledge(): Boolean = Api.post("/api/v1/knowledge/reindex")

    // Audio, images, code
    suspend fun audio(): JsonObject = Api.get("/api/v1/audio/config")

    suspend fun saveAudio(body: JsonObject): JsonObject = Api.post("/api/v1/audio/config/update", body)

    suspend fun voices(): JsonObject = Api.get("/api/v1/audio/voices")

    suspend fun images(): JsonObject = Api.get("/api/v1/images/config")

    suspend fun saveImages(body: JsonObject): JsonObject = Api.post("/api/v1/images/config/update", body)

    suspend fun codeExecution(): JsonObject = Api.get("/api/v1/configs/code_execution")

    suspend fun saveCodeExecution(body: JsonObject): JsonObject = Api.post("/api/v1/configs/code_execution", body)

    // Interface
    suspend fun banners(): List<Banner> = Api.get("/api/v1/configs/banners")

    suspend fun saveBanners(banners: List<Banner>): List<Banner> = Api.post("/api/v1/configs/banners", BannersForm(banners))

    suspend fun saveSuggestions(items: List<PromptSuggestion>): JsonObject = Api.post("/api/v1/configs/suggestions", SuggestionsForm(items))

    // Database
    suspend fun exportConfig(): JsonObject = Api.get("/api/v1/configs/export")

    suspend fun importConfig(config: JsonObject): JsonObject = Api.post("/api/v1/configs/import", jsonObject("config" to config))

    /** The SQLite database file as a `Blob`. */
    suspend fun downloadDatabase(): dynamic =
        Api
            .send("GET", "/api/v1/utils/db/download", accept = "application/octet-stream")
            .blob()
            .await()
}

/** Turn the server's suggestions value (`/api/config`) into our model; anything unexpected is skipped. */
fun suggestionsOf(value: JsonElement?): List<PromptSuggestion> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        runCatching {
            atrium.core.api.ApiJson
                .decodeFromJsonElement(PromptSuggestion.serializer(), o)
        }.getOrNull()
    }

/** "Not allowed" errors read the same everywhere on these screens. */
fun ApiError.isDenied(): Boolean = status == 401 || status == 403

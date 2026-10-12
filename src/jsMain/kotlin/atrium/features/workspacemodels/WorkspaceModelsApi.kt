package atrium.features.workspacemodels

import atrium.core.api.Api
import atrium.core.api.jsonObject
import atrium.core.api.str
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Endpoints of the `models` module (workspace models) plus the lookups the editor needs (groups, users, knowledge,
// tools). Shapes from contract/fixtures/models-workspace/*.json and contract/fixtures/access/*.json.

/** A workspace model record (`ModelModel`, plus `user` and `write_access` on list/get responses). */
@Serializable
data class WorkspaceModel(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("base_model_id") val baseModelId: String? = null,
    val name: String = id,
    /** Empty for readers: the server strips the parameters of models the caller can't edit. */
    val params: JsonObject? = null,
    val meta: JsonObject? = null,
    @SerialName("access_grants") val accessGrants: List<AccessGrant> = emptyList(),
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("updated_at") val updatedAt: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    val user: ModelOwner? = null,
    @SerialName("write_access") val writeAccess: Boolean? = null,
)

@Serializable
data class ModelOwner(
    val id: String,
    val name: String = "",
    val role: String? = null,
    val email: String? = null,
)

/** `GET /api/v1/models/list`: one page (30 rows) and the total. */
@Serializable
data class ModelListPage(
    val items: List<WorkspaceModel> = emptyList(),
    val total: Int = 0,
)

/** A stored grant (`AccessGrantModel`); requests send only the principal and the permission. */
@Serializable
data class AccessGrant(
    val id: String? = null,
    @SerialName("principal_type") val principalType: String,
    @SerialName("principal_id") val principalId: String,
    val permission: String = "read",
)

/** `GET /api/v1/groups/` row (`GroupResponse`). */
@Serializable
data class GroupItem(
    val id: String,
    val name: String = "",
    val description: String? = null,
    @SerialName("member_count") val memberCount: Int? = null,
)

/** `GET /api/v1/users/search` → `{users, total}`. */
@Serializable
data class UserSearchPage(
    val users: List<UserHit> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class UserHit(
    val id: String,
    val name: String = "",
    val email: String? = null,
    val role: String? = null,
)

/** `GET /api/v1/knowledge/` → `{items, total}`. */
@Serializable
data class KnowledgePage(
    val items: List<KnowledgeItem> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class KnowledgeItem(
    val id: String,
    val name: String = "",
    val description: String? = null,
)

/** `GET /api/v1/tools/` row (`ToolUserResponse`). */
@Serializable
data class ToolItem(
    val id: String,
    val name: String = id,
    val meta: JsonObject? = null,
)

/** List filters (`view_option`): every model I can see, mine, or shared with me. */
enum class ModelView(
    val query: String?,
    val label: String,
) {
    All(null, "All models"),
    Mine("created", "Created by me"),
    Shared("shared", "Shared with me"),
}

/** List order (`order_by` + `direction`). */
enum class ModelOrder(
    val orderBy: String,
    val direction: String,
    val label: String,
) {
    Updated("updated_at", "desc", "Last updated"),
    Created("created_at", "desc", "Newest first"),
    Name("name", "asc", "Name A–Z"),
}

object WorkspaceModelsApi {
    const val PAGE_SIZE = 30

    suspend fun list(
        query: String,
        view: ModelView,
        tag: String?,
        order: ModelOrder,
        page: Int,
    ): ModelListPage =
        Api.get(
            "/api/v1/models/list",
            mapOf(
                "query" to query.trim().ifEmpty { null },
                "view_option" to view.query,
                "tag" to tag,
                "order_by" to order.orderBy,
                "direction" to order.direction,
                "page" to page,
            ),
        )

    /** Tags of the models the user can see, sorted. */
    suspend fun tags(): List<String> = Api.get("/api/v1/models/tags")

    /** One model; `params` is empty when the caller may only read it. 404 unknown, 401 no access. */
    suspend fun get(id: String): WorkspaceModel = Api.get("/api/v1/models/model", mapOf("id" to id))

    suspend fun create(form: JsonObject): WorkspaceModel = Api.post("/api/v1/models/create", form)

    /**
     * Replace a model. Omitted `access_grants` keep the stored ones; omitted `meta.profile_image_url` keeps the
     * picture; `is_active` defaults to on, so callers send it.
     */
    suspend fun update(form: JsonObject): WorkspaceModel = Api.post("/api/v1/models/model/update", form)

    /** Turn a model on or off (`is_active`). */
    suspend fun toggle(id: String): WorkspaceModel =
        Api.decode(
            WorkspaceModel.serializer(),
            "POST",
            "/api/v1/models/model/toggle",
            null,
            mapOf("id" to id),
        )

    suspend fun delete(id: String): Boolean = Api.post("/api/v1/models/model/delete", jsonObject("id" to id))

    suspend fun updateAccess(
        id: String,
        grants: List<AccessGrant>,
    ): WorkspaceModel = Api.post("/api/v1/models/model/access/update", jsonObject("id" to id, "access_grants" to grantsJson(grants)))

    /** Every model the caller may edit (or the given ones) as import-ready JSON objects. */
    suspend fun export(ids: List<String> = emptyList()): JsonArray {
        val path =
            if (ids.isEmpty()) {
                "/api/v1/models/export"
            } else {
                "/api/v1/models/export?" +
                    ids.joinToString("&") { "ids=" + encodeURIComponent(it) }
            }
        return Api.json("GET", path) as? JsonArray ?: JsonArray(emptyList())
    }

    suspend fun import(models: List<JsonObject>): JsonElement =
        Api.json(
            "POST",
            "/api/v1/models/import",
            jsonObject("models" to JsonArray(models)),
        )

    /** Admins get every group; other users the groups they are in. */
    suspend fun groups(): List<GroupItem> = Api.get("/api/v1/groups/")

    suspend fun searchUsers(query: String): UserSearchPage =
        Api.get("/api/v1/users/search", mapOf("query" to query.trim().ifEmpty { null }))

    suspend fun userInfo(id: String): UserHit = Api.get("/api/v1/users/$id/info")

    suspend fun knowledge(): KnowledgePage = Api.get("/api/v1/knowledge/")

    suspend fun tools(): List<ToolItem> = Api.get("/api/v1/tools/")

    /**
     * The model's picture URL, or null when it has none. Lists leave pictures out, so this reads the model record.
     * (The image endpoint is no help: without a picture it redirects to an icon this server doesn't have.)
     */
    suspend fun picture(id: String): String? =
        get(id)
            .meta
            ?.get("profile_image_url")
            .str
            ?.takeIf { it.isNotBlank() && !it.startsWith("/static/") }
}

fun grantsJson(grants: List<AccessGrant>): JsonArray =
    JsonArray(
        grants.map { jsonObject("principal_type" to it.principalType, "principal_id" to it.principalId, "permission" to it.permission) },
    )

internal external fun encodeURIComponent(s: String): String

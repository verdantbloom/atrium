package atrium.features.adminusersgroups

import atrium.core.api.Api
import atrium.core.api.Chat
import atrium.core.api.jsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Shapes from contract/fixtures/users/*.json, access/*.json (groups) and chats-rest/list_user.json; the add-user
// form and response from the backend's auths module (`AddUserForm`, `SigninResponse`).

/** A row of `GET /api/v1/users/` (`UserGroupIdsListResponse.users`). */
@Serializable
data class AdminUser(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String = "pending",
    @SerialName("profile_image_url") val profileImageUrl: String? = null,
    /** Epoch seconds. */
    @SerialName("last_active_at") val lastActiveAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("group_ids") val groupIds: List<String> = emptyList(),
)

@Serializable
data class AdminUserPage(
    val users: List<AdminUser> = emptyList(),
    val total: Int = 0,
)

/** A row of `GET /api/v1/users/all` (`UserInfoResponse`): enough for role counts. */
@Serializable
data class UserInfo(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String = "pending",
)

@Serializable
data class UserInfoPage(
    val users: List<UserInfo> = emptyList(),
    val total: Int = 0,
)

/** `GroupResponse` (`GET /api/v1/groups/`, create, update, members add/remove). */
@Serializable
data class Group(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val description: String = "",
    val data: JsonObject? = null,
    val meta: JsonObject? = null,
    /** Only what the group grants (partial tree); null for a new group. */
    val permissions: JsonObject? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,
    @SerialName("member_count") val memberCount: Int = 0,
)

/** `POST /api/v1/auths/add` body. */
@Serializable
data class AddUserForm(
    val name: String,
    val email: String,
    val password: String,
    val role: String,
)

/** `POST /api/v1/auths/add` response (`SigninResponse`). */
@Serializable
data class AddedUser(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String = "",
)

/** A row of `GET /api/v1/chats/list/user/{id}` (`ChatTitleIdResponse`). */
@Serializable
data class UserChat(
    val id: String,
    val title: String = "",
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    val archived: Boolean = false,
)

/** The endpoints of the users, groups and default-permissions admin screens. */
object AdminApi {
    /** One page (30 rows) of users. [orderBy] is a column or `group_id:<id>` (members first with `desc`). */
    suspend fun users(
        query: String = "",
        orderBy: String? = null,
        direction: String? = null,
        page: Int = 1,
    ): AdminUserPage =
        Api.get(
            "/api/v1/users/",
            mapOf(
                "query" to query.trim().ifEmpty { null },
                "order_by" to orderBy,
                "direction" to direction,
                "page" to page,
            ),
        )

    suspend fun allUsers(): UserInfoPage = Api.get("/api/v1/users/all")

    /** Changes only the fields in [fields] (`name`, `email`, `role`, `password`). */
    suspend fun updateUser(
        id: String,
        fields: JsonObject,
    ): AdminUser = Api.post("/api/v1/users/$id/update", fields)

    suspend fun deleteUser(id: String): Boolean = Api.delete("/api/v1/users/$id")

    suspend fun addUser(form: AddUserForm): AddedUser = Api.post("/api/v1/auths/add", form)

    suspend fun userChats(
        userId: String,
        query: String = "",
        page: Int = 1,
    ): List<UserChat> =
        Api.get(
            "/api/v1/chats/list/user/$userId",
            mapOf("query" to query.trim().ifEmpty { null }, "page" to page),
        )

    suspend fun chat(id: String): Chat = Api.get("/api/v1/chats/$id")

    suspend fun groups(): List<Group> = Api.get("/api/v1/groups/")

    suspend fun group(id: String): Group = Api.get("/api/v1/groups/id/$id")

    suspend fun createGroup(
        name: String,
        description: String,
    ): Group = Api.post("/api/v1/groups/create", jsonObject("name" to name, "description" to description))

    /** Name, description and the permission tree; the group's `data` is left as it is. */
    suspend fun updateGroup(
        id: String,
        name: String,
        description: String,
        permissions: JsonObject?,
    ): Group =
        Api.post(
            "/api/v1/groups/id/$id/update",
            if (permissions == null) {
                jsonObject("name" to name, "description" to description)
            } else {
                jsonObject("name" to name, "description" to description, "permissions" to permissions)
            },
        )

    suspend fun deleteGroup(id: String): Boolean = Api.delete("/api/v1/groups/id/$id/delete")

    suspend fun addMembers(
        id: String,
        userIds: List<String>,
    ): Group = Api.post("/api/v1/groups/id/$id/users/add", jsonObject("user_ids" to userIds))

    suspend fun removeMembers(
        id: String,
        userIds: List<String>,
    ): Group = Api.post("/api/v1/groups/id/$id/users/remove", jsonObject("user_ids" to userIds))

    /** The complete default tree (missing sections and keys filled by the server). */
    suspend fun defaultPermissions(): JsonObject = Api.get("/api/v1/users/default/permissions")

    /** The server's built-in defaults (what "Reset" restores). */
    suspend fun builtinPermissions(): JsonObject = Api.get("/api/v1/users/default/permissions/defaults")

    /** Replaces the default tree; every section must be present. */
    suspend fun saveDefaultPermissions(tree: JsonObject): JsonElement = Api.post("/api/v1/users/default/permissions", tree)
}

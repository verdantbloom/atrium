package atrium.features.share

import atrium.core.api.Api
import atrium.core.api.Chat
import atrium.core.api.jsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

// Shapes from contract/fixtures/chats-rest/{share,shared_list,clone_shared,access,unshare_all}.json and
// contract/fixtures/users/all.json.

/** A row of `GET /api/v1/chats/shared` (`SharedChatResponse`): [id] and [chatId] are the original chat. */
@Serializable
data class SharedChatItem(
    val id: String,
    @SerialName("chat_id") val chatId: String = id,
    val title: String = "",
    @SerialName("share_id") val shareId: String,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
)

/** One access grant of a share (`GET /api/v1/chats/shared/{id}/access`). Wildcard ids are `*`. */
@Serializable
data class AccessGrant(
    val id: String? = null,
    @SerialName("principal_type") val principalType: String,
    @SerialName("principal_id") val principalId: String,
    val permission: String = "read",
)

/** A user from `GET /api/v1/users/search` or `/api/v1/users/{id}/info`. */
@Serializable
data class ShareUser(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String? = null,
)

@Serializable
data class ShareUserList(
    val users: List<ShareUser> = emptyList(),
    val total: Int = 0,
)

/** Sort keys of the shared list (`order_by`). */
enum class SharedOrder(
    val key: String,
    val label: String,
    val direction: String,
) {
    Updated("updated_at", "Last updated", "desc"),
    Created("created_at", "Newest first", "desc"),
    Title("title", "Title A–Z", "asc"),
}

object ShareApi {
    /** Rows per page of `GET /shared` (fixed by the server). */
    const val PAGE_SIZE = 60

    /** Create the link, or re-snapshot the chat into the existing one (same share id). */
    suspend fun share(chatId: String): Chat = Api.post("/api/v1/chats/$chatId/share")

    /** Delete the link (and its access grants). `true` also when the chat was not shared. */
    suspend fun unshare(chatId: String): Boolean = Api.delete("/api/v1/chats/$chatId/share")

    /** Delete every link of the signed-in user. */
    suspend fun unshareAll(): Boolean = Api.delete("/api/v1/chats/share/all")

    suspend fun list(
        page: Int = 1,
        query: String? = null,
        order: SharedOrder = SharedOrder.Updated,
    ): List<SharedChatItem> =
        Api.get(
            "/api/v1/chats/shared",
            mapOf(
                "page" to page,
                "query" to query?.trim()?.ifEmpty { null },
                "order_by" to order.key,
                "direction" to order.direction,
            ),
        )

    /** The snapshot behind a link. Works signed out for links open to anyone. */
    suspend fun snapshot(shareId: String): Chat = Api.get("/api/v1/chats/share/$shareId")

    /** Copy a shared chat into the signed-in user's chats ("Clone of <title>"). */
    suspend fun cloneShared(shareId: String): Chat = Api.post("/api/v1/chats/$shareId/clone/shared")

    suspend fun access(chatId: String): List<AccessGrant> = Api.get("/api/v1/chats/shared/$chatId/access")

    /** Replace the grants; the server silently drops the ones the user may not hand out. */
    suspend fun updateAccess(
        chatId: String,
        grants: List<AccessGrant>,
    ): Chat = Api.post("/api/v1/chats/shared/$chatId/access/update", jsonObject("access_grants" to grantsJson(grants)))

    suspend fun searchUsers(query: String): List<ShareUser> =
        Api.get<ShareUserList>("/api/v1/users/search", mapOf("query" to query.trim(), "order_by" to "name", "direction" to "asc")).users

    suspend fun userInfo(id: String): ShareUser = Api.get("/api/v1/users/$id/info")

    private fun grantsJson(grants: List<AccessGrant>): JsonElement =
        JsonArray(
            grants.map {
                jsonObject("principal_type" to it.principalType, "principal_id" to it.principalId, "permission" to it.permission)
            },
        )
}

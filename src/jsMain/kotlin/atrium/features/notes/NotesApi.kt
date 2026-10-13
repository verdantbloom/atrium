package atrium.features.notes

import atrium.core.api.Api
import atrium.core.api.jsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** The owner shown with list and search rows (`user`). */
@Serializable
data class NoteOwner(
    val id: String = "",
    val name: String = "",
    val role: String = "",
    val email: String = "",
)

/** One access grant on a note (`access_grants[]`). `principal_id` `*` with type `user` means everyone signed in. */
@Serializable
data class AccessGrant(
    val id: String? = null,
    @SerialName("principal_type") val principalType: String = "",
    @SerialName("principal_id") val principalId: String = "",
    val permission: String = "",
)

/**
 * A note as the server returns it. List rows (`GET /notes/`, `/notes/pinned`) carry `user` and a truncated `data`;
 * the full model (`GET /notes/<id>`, create, update, pin) carries `user_id`, `meta`, `access_grants` and, on `GET`,
 * `write_access`. Timestamps are nanoseconds.
 */
@Serializable
data class Note(
    val id: String,
    val title: String = "",
    val data: JsonElement? = null,
    val meta: JsonElement? = null,
    @SerialName("user_id") val userId: String? = null,
    val user: NoteOwner? = null,
    @SerialName("is_pinned") val isPinned: Boolean = false,
    @SerialName("access_grants") val accessGrants: List<AccessGrant>? = null,
    @SerialName("write_access") val writeAccess: Boolean? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
) {
    val ownerId: String? get() = userId ?: user?.id
}

/** `GET /notes/search`. */
@Serializable
data class NoteSearchResult(
    val items: List<Note> = emptyList(),
    val total: Int = 0,
)

/** A user from `GET /users/search` or `/users/<id>/info`. */
@Serializable
data class NoteUserInfo(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String = "",
)

@Serializable
data class NoteUserList(
    val users: List<NoteUserInfo> = emptyList(),
    val total: Int = 0,
)

/** A group from `GET /groups/` or `/groups/id/<id>/info`. */
@Serializable
data class NoteGroup(
    val id: String,
    val name: String = "",
    val description: String = "",
    @SerialName("member_count") val memberCount: Long? = null,
)

/** Which notes a search covers (`view_option`). */
enum class NoteScope(
    val label: String,
    val viewOption: String?,
) {
    All("All", null),
    Mine("Created by me", "created"),
    Shared("Shared with me", "shared"),
}

/** The notes endpoints (`/api/v1/notes`) plus the user and group lookups the access dialog needs. */
object NotesApi {
    /** Page size of the list and search endpoints. */
    const val PAGE_SIZE = 60

    private const val BASE = "/api/v1/notes"

    suspend fun list(page: Int = 1): List<Note> = Api.get("$BASE/", query = mapOf("page" to page))

    suspend fun pinned(): List<Note> = Api.get("$BASE/pinned")

    /** Every note the user may read (`permission=read`), newest first. */
    suspend fun search(
        query: String,
        scope: NoteScope,
        page: Int = 1,
    ): NoteSearchResult =
        Api.get(
            "$BASE/search",
            query =
                mapOf(
                    "query" to query.trim().ifEmpty { null },
                    "view_option" to scope.viewOption,
                    "permission" to "read",
                    "page" to page,
                ),
        )

    suspend fun get(id: String): Note = Api.get("$BASE/$id")

    suspend fun create(
        title: String,
        markdown: String = "",
    ): Note = Api.post("$BASE/create", jsonObject("title" to title, "data" to NotesLogic.contentData(markdown)))

    /** Rename only: data, meta and grants stay as they are. */
    suspend fun rename(
        id: String,
        title: String,
    ): Note = Api.post("$BASE/$id/update", jsonObject("title" to title))

    /** Save title and content in one request (the fallback when the live session can't save). */
    suspend fun save(
        id: String,
        title: String,
        markdown: String,
    ): Note = Api.post("$BASE/$id/update", jsonObject("title" to title, "data" to NotesLogic.contentData(markdown)))

    /** Toggle the caller's pin. */
    suspend fun togglePin(id: String): Note = Api.post("$BASE/$id/pin")

    suspend fun delete(id: String): Boolean = Api.delete("$BASE/$id/delete")

    /** Replace the note's grants (the server drops the ones the caller may not give). */
    suspend fun updateAccess(
        id: String,
        grants: List<AccessGrant>,
    ): Note =
        Api.post(
            "$BASE/$id/access/update",
            JsonObject(
                mapOf(
                    "access_grants" to
                        JsonArray(
                            grants.map {
                                jsonObject(
                                    "principal_type" to it.principalType,
                                    "principal_id" to it.principalId,
                                    "permission" to it.permission,
                                )
                            },
                        ),
                ),
            ),
        )

    suspend fun searchUsers(query: String): NoteUserList =
        Api.get("/api/v1/users/search", query = mapOf("query" to query.trim().ifEmpty { null }, "order_by" to "name", "direction" to "asc"))

    suspend fun userInfo(id: String): NoteUserInfo = Api.get("/api/v1/users/$id/info")

    /** Groups the caller may share with. */
    suspend fun groups(): List<NoteGroup> = Api.get("/api/v1/groups/", query = mapOf("share" to true))

    suspend fun groupInfo(id: String): NoteGroup = Api.get("/api/v1/groups/id/$id/info")
}

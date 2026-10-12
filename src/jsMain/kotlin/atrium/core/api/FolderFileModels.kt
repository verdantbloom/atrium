package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** `GET /api/v1/folders/` row (contract/fixtures/folders/crud.json). */
@Serializable
data class FolderListItem(
    val id: String,
    val name: String,
    val meta: JsonObject? = null,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("is_expanded") val isExpanded: Boolean = false,
    @SerialName("unread_count") val unreadCount: Int = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

/** A full folder (`GET /api/v1/folders/{id}`, `POST /api/v1/folders/`). */
@Serializable
data class Folder(
    val id: String,
    val name: String,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("user_id") val userId: String? = null,
    val items: JsonElement? = null,
    val meta: JsonObject? = null,
    /** `{system_prompt, files}` */
    val data: JsonObject? = null,
    @SerialName("is_expanded") val isExpanded: Boolean = false,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("write_access") val writeAccess: Boolean? = null,
)

/** `POST /api/v1/folders/` body (the server rejects unknown fields). */
@Serializable
data class FolderForm(
    val name: String,
    @SerialName("parent_id") val parentId: String? = null,
    val data: JsonObject? = null,
    val meta: JsonObject? = null,
)

/** An uploaded file (`FileModelResponse`; contract/fixtures/files/upload.json). */
@Serializable
data class FileItem(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    val hash: String? = null,
    val filename: String = "",
    val data: JsonObject? = null,
    val meta: FileMeta = FileMeta(),
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class FileMeta(
    val name: String? = null,
    @SerialName("content_type") val contentType: String? = null,
    val size: Long? = null,
    @SerialName("collection_name") val collectionName: String? = null,
)

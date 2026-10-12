package atrium.features.images

import atrium.core.api.Api
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Shapes from contract/fixtures/images/{generations,edit,models,config}.json and files/{list,upload}.json.

/** One image of `POST /api/v1/images/generations` or `/edit`: a stored file. */
@Serializable
data class GeneratedImage(
    val id: String? = null,
    val url: String,
    val name: String? = null,
    @SerialName("content_type") val contentType: String? = null,
)

/** `CreateImageForm`. Null fields are left out, so the server's configured size and count apply. */
@Serializable
data class CreateImageForm(
    val prompt: String,
    val n: Int? = null,
    val size: String? = null,
    @SerialName("negative_prompt") val negativePrompt: String? = null,
)

/** `EditImageForm`. [image] is a data URL, a file id or a `/api/v1/files/<id>/content` path (or a list of them). */
@Serializable
data class EditImageForm(
    val image: JsonElement,
    val prompt: String,
    val n: Int? = null,
    val size: String? = null,
)

/** A row of `GET /api/v1/images/models` (`null` for an engine without a list). */
@Serializable
data class ImageModelOption(
    val id: String,
    val name: String = id,
)

/** A file of `GET /api/v1/files/` (`content=false`). Generated images keep their request in `meta.data`. */
@Serializable
data class StoredFile(
    val id: String,
    val filename: String = "",
    val meta: StoredFileMeta = StoredFileMeta(),
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class StoredFileMeta(
    val name: String? = null,
    @SerialName("content_type") val contentType: String? = null,
    val size: Long? = null,
    /** The upstream request of a generated image (engine-specific). */
    val data: JsonObject? = null,
)

@Serializable
data class StoredFilePage(
    val items: List<StoredFile> = emptyList(),
    val total: Int = 0,
)

object ImagesApi {
    /** Files per page of `GET /api/v1/files/` (fixed by the server). */
    const val FILES_PAGE_SIZE = 50

    suspend fun generate(form: CreateImageForm): List<GeneratedImage> = Api.post("/api/v1/images/generations", form)

    suspend fun edit(form: EditImageForm): List<GeneratedImage> = Api.post("/api/v1/images/edit", form)

    suspend fun models(): List<ImageModelOption>? = Api.get("/api/v1/images/models")

    /** The image settings (admins only): engines, models, sizes, and whether editing is on. */
    suspend fun adminConfig(): JsonObject = Api.get("/api/v1/images/config")

    suspend fun files(page: Int): StoredFilePage = Api.get("/api/v1/files/", mapOf("page" to page, "content" to false))

    suspend fun delete(fileId: String): JsonElement = Api.delete("/api/v1/files/$fileId")
}

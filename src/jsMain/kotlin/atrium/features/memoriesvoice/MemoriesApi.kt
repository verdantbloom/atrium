package atrium.features.memoriesvoice

import atrium.core.api.Api
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One stored memory (`MemoryModel`, contract/fixtures/memories/crud.json). */
@Serializable
data class Memory(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    /** `user` (about the person) or `context` (anything else worth remembering). */
    val type: String = MemoryType.CONTEXT,
    /** Optional slash-separated grouping (`people/sam`); the server cleans it. */
    val path: String? = null,
    val content: String = "",
    val meta: JsonObject? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
) {
    /** How it was made: `manual` (added here) or by the model during a chat. */
    val createdBy: String? get() = (meta?.get("created_by") as? JsonPrimitive)?.takeIf { it.isString }?.content
}

object MemoryType {
    const val USER = "user"
    const val CONTEXT = "context"
}

/** `POST /api/v1/memories/add` (`AddMemoryForm`); a blank [path] is left out. */
@Serializable
data class AddMemoryForm(
    val content: String,
    val type: String = MemoryType.CONTEXT,
    val path: String? = null,
)

/** The memories endpoints (`routers/memories.py`). Every call is 404 when the server has memories off, 403 without the permission. */
object MemoriesApi {
    suspend fun list(): List<Memory> = Api.get("/api/v1/memories/")

    suspend fun add(form: AddMemoryForm): Memory = Api.post("/api/v1/memories/add", form)

    /**
     * `POST /api/v1/memories/{id}/update` (`MemoryUpdateModel`). Sends every field: an empty `path` clears it on the
     * server, a missing one would keep it.
     */
    suspend fun update(
        id: String,
        content: String,
        type: String,
        path: String,
    ): Memory =
        Api.post(
            "/api/v1/memories/$id/update",
            JsonObject(mapOf("content" to JsonPrimitive(content), "type" to JsonPrimitive(type), "path" to JsonPrimitive(path))),
        )

    /** `true` when deleted, `false` when the id is unknown (or someone else's). */
    suspend fun delete(id: String): Boolean = Api.delete("/api/v1/memories/$id")

    suspend fun deleteAll(): Boolean = Api.delete("/api/v1/memories/delete/user")
}

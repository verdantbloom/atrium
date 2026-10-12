package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** `GET /api/models` → `{data: [...]}` (contract/fixtures/inference/models.json). */
@Serializable
data class ModelList(
    val data: List<Model> = emptyList(),
)

/** One model the user can chat with: a connection model, a workspace model (preset) or the arena. */
@Serializable
data class Model(
    val id: String,
    val name: String = id,
    @SerialName("owned_by") val ownedBy: String? = null,
    @SerialName("connection_type") val connectionType: String? = null,
    val created: Long? = null,
    val info: ModelInfo? = null,
    val urlIdx: Int? = null,
    val arena: Boolean = false,
    val preset: Boolean = false,
    val direct: Boolean = false,
    val tags: List<ModelTag> = emptyList(),
    /** The upstream `/models` entry (OpenAI connections) and Ollama details. */
    val openai: JsonObject? = null,
    val ollama: JsonObject? = null,
    val actions: List<JsonObject> = emptyList(),
    val filters: List<JsonObject> = emptyList(),
) {
    val description: String? get() = info?.meta?.description
    val capabilities: JsonObject? get() = info?.meta?.capabilities
    val isHidden: Boolean get() = info?.meta?.hidden == true
}

@Serializable
data class ModelTag(
    val name: String,
)

/** A workspace model's record (`info` of [Model]; also `ModelModel` of `/api/v1/models/...`). */
@Serializable
data class ModelInfo(
    val id: String? = null,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("base_model_id") val baseModelId: String? = null,
    val name: String? = null,
    val meta: ModelMeta? = null,
    val params: JsonObject? = null,
    @SerialName("is_active") val isActive: Boolean? = null,
    @SerialName("updated_at") val updatedAt: Long? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

@Serializable
data class ModelMeta(
    val description: String? = null,
    @SerialName("profile_image_url") val profileImageUrl: String? = null,
    val capabilities: JsonObject? = null,
    @SerialName("suggestion_prompts") val suggestionPrompts: List<JsonObject>? = null,
    val tags: List<ModelTag>? = null,
    val hidden: Boolean? = null,
    val knowledge: List<JsonObject>? = null,
    val toolIds: List<String>? = null,
)

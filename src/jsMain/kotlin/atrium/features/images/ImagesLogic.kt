package atrium.features.images

import atrium.core.api.ApiError
import atrium.core.api.AppConfig
import atrium.core.api.ChatMessage
import atrium.core.api.Model
import atrium.core.api.SessionUser
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.path
import atrium.core.api.str
import atrium.core.seams.ComposerFile
import kotlinx.serialization.json.JsonObject

// Pure image logic (no DOM): unit-tested in src/jsTest/kotlin/atrium/features/images.

/** Whether the signed-in user can create images. */
enum class Availability {
    /** The server has image creation switched off. */
    Off,

    /** On, but this account lacks the `features.image_generation` permission. */
    NotAllowed,
    On,
}

object ImagesLogic {
    /** The completion feature flag the composer toggle sets. */
    const val FEATURE = "image_generation"

    /** The file name the server gives every generated or edited image. */
    const val GENERATED_NAME = "generated-image.png"

    /** Size choices on the images page ("" = the server's configured size). */
    val SIZES = listOf("", "256x256", "512x512", "1024x1024", "1024x1536", "1536x1024")

    /** How many images one request may ask for. */
    val COUNTS = listOf(1, 2, 3, 4)

    fun availability(
        config: AppConfig?,
        user: SessionUser?,
    ): Availability =
        when {
            user == null || config?.features?.enableImageGeneration != true -> Availability.Off
            !user.can("features", FEATURE) -> Availability.NotAllowed
            else -> Availability.On
        }

    /** The composer offers the toggle when images are available and the model doesn't say it can't make them. */
    fun toggleOffered(
        config: AppConfig?,
        user: SessionUser?,
        model: Model?,
    ): Boolean = availability(config, user) == Availability.On && model?.capabilities?.get(FEATURE).bool != false

    /** With the toggle on and an image attached, the server edits that image instead of drawing a new one. */
    fun editsAttachment(files: List<ComposerFile>): Boolean = files.any { it.type == "image" && it.status == ComposerFile.Status.Ready }

    /** Whether any of [messages] carries an image (the server edits the latest images of a chat when editing is on). */
    fun hasImages(messages: List<ChatMessage>): Boolean =
        messages.any { m ->
            m.files.orEmpty().any { f ->
                val o = f.obj ?: return@any false
                o["type"].str == "image" || o["content_type"].str?.startsWith("image/") == true
            }
        }

    /** The file id of a stored-file URL (`/api/v1/files/<id>/content`, optionally with a host or query). */
    fun fileIdOf(url: String): String? {
        val m = FILE_URL.find(url) ?: return null
        return m.groupValues[1]
    }

    private val FILE_URL = Regex("""/api/v1/files/([^/?#]+)/content(?:[?#].*)?$""")

    /** A generated image: the server's fixed name, stored as an image. */
    fun isGenerated(file: StoredFile): Boolean =
        file.filename == GENERATED_NAME && (file.meta.contentType ?: "image/png").startsWith("image/")

    /**
     * The prompt a generated image was made from, read from the upstream request the server keeps in `meta.data`:
     * `prompt` (OpenAI, Automatic1111), `instances.prompt` (Imagen) or the first text part (Gemini).
     */
    fun promptOf(data: JsonObject?): String? {
        if (data == null) return null
        data["prompt"].str?.let { return it.ifBlank { null } }
        data.path("instances", "prompt").str?.let { return it.ifBlank { null } }
        val parts =
            data["contents"]
                .arr
                ?.firstOrNull()
                .obj
                ?.get("parts")
                .arr
        return parts
            ?.firstNotNullOfOrNull { it.obj?.get("text").str }
            ?.ifBlank { null }
    }

    /** A download file name: `atrium-<words of the prompt>[-n].png`. */
    fun downloadName(
        prompt: String?,
        index: Int = 0,
        contentType: String? = null,
    ): String {
        val slug =
            prompt
                .orEmpty()
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .take(40)
                .trimEnd('-')
        val ext =
            when (contentType?.lowercase()?.substringBefore(';')?.trim()) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> "png"
            }
        val base = if (slug.isEmpty()) "atrium-image" else "atrium-$slug"
        return if (index > 0) "$base-${index + 1}.$ext" else "$base.$ext"
    }

    /** The next index of a viewer over [count] images, wrapping around. */
    fun step(
        index: Int,
        delta: Int,
        count: Int,
    ): Int = if (count <= 0) 0 else ((index + delta) % count + count) % count

    /** `256x256`-style sizes (the server rejects other shapes or crashes on them). */
    fun validSize(size: String): Boolean = size.isEmpty() || Regex("""^\d{1,5}x\d{1,5}$""").matches(size)

    /** What a failed request means for the person, in our words where the server's are unhelpful. */
    fun errorText(
        e: ApiError,
        edit: Boolean,
    ): String =
        when {
            e.status == 403 && edit -> {
                "Editing images is switched off, or your account isn't allowed to. Ask an admin."
            }

            e.status == 403 -> {
                "Your account isn't allowed to create images. Ask an admin."
            }

            e.status == 404 && edit -> {
                "That image is gone or isn't yours. Pick another one."
            }

            e.detail == "Something went wrong :/" -> {
                "The image service failed. Try again, or ask an admin to check the image settings."
            }

            e.detail.startsWith("[ERROR: ") && e.detail.endsWith("]") -> {
                "The image service answered: " + e.detail.removePrefix("[ERROR: ").removeSuffix("]")
            }

            else -> {
                e.detail
            }
        }

    /** One line about the image setup for admins: `OpenAI · gpt-image-1 · 512x512`. */
    fun engineSummary(config: JsonObject): String {
        val engine = config["IMAGE_GENERATION_ENGINE"].str.orEmpty()
        val name =
            when (engine) {
                "openai" -> "OpenAI"
                "gemini" -> "Gemini"
                "comfyui" -> "ComfyUI"
                "automatic1111" -> "Automatic1111"
                "" -> "No engine"
                else -> engine
            }
        val model = config["IMAGE_GENERATION_MODEL"].str?.ifBlank { null } ?: "default model"
        val size = config["IMAGE_SIZE"].str?.ifBlank { null }
        val steps = config["IMAGE_STEPS"].long?.takeIf { engine == "comfyui" || engine == "automatic1111" }
        return listOfNotNull(name, model, size, steps?.let { "$it steps" }).joinToString(" · ")
    }

    fun editEnabled(config: JsonObject): Boolean = config["ENABLE_IMAGE_EDIT"].bool == true

    fun generationEnabled(config: JsonObject): Boolean = config["ENABLE_IMAGE_GENERATION"].bool == true
}

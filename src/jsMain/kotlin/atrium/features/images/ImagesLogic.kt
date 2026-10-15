package atrium.features.images

import atrium.core.realtime.ImageJobChangedData
import atrium.core.server.ApiProblem
import atrium.core.server.Image
import atrium.core.server.ImageEngine
import atrium.core.server.ImageJob
import atrium.core.server.ImageJobCreate
import atrium.core.server.ImageMode
import atrium.core.server.JobStatus
import atrium.core.server.Problem

// Pure image logic (no DOM, no requests): unit-tested in src/jsTest/kotlin/atrium/features/images.

/** Whether one image feature (creating or editing) can be used. */
enum class Availability {
    /** The instance feature is off (`image_generation` / `image_edit`). */
    Off,

    /** On, but this account lacks `features.image_generation` / `features.image_edit`. */
    NotAllowed,
    On,
}

/** One choice of the size menu. [value] "" is the configured size; [ImagesLogic.CUSTOM] shows a text field. */
data class SizeChoice(
    val value: String,
    val label: String,
)

/** What the create / edit form holds. */
data class ImageForm(
    val mode: ImageMode = ImageMode.Generate,
    val prompt: String = "",
    val negativePrompt: String = "",
    /** A [SizeChoice.value]. */
    val size: String = "",
    val customSize: String = "",
    val n: Int = 1,
    val sourceImageIds: List<String> = emptyList(),
    val sourceFileIds: List<String> = emptyList(),
)

object ImagesLogic {
    const val FEATURE_GENERATE = "image_generation"
    const val FEATURE_EDIT = "image_edit"
    const val PERM_GENERATE = "features.image_generation"
    const val PERM_EDIT = "features.image_edit"

    /** `prompt` and `negativePrompt` limit (characters after trimming). */
    const val MAX_PROMPT = 4000

    /** Images per job. */
    const val MAX_N = 4

    /** Sources of one edit (images and files together). */
    const val MAX_SOURCES = 4

    /** Unfinished jobs a user may have (`409 images.queue_full` beyond). */
    const val MAX_UNFINISHED = 10

    /** Largest source file the server accepts (20 MB, `ImagesConfig.maxSourceBytes`). */
    const val MAX_SOURCE_BYTES = 20L * 1024 * 1024

    /** The size choice that shows a text field. */
    const val CUSTOM = "custom"

    /** Media types the server accepts as sources (by content; the browser's type is a first check). */
    val SOURCE_TYPES = listOf("image/png", "image/jpeg", "image/webp", "image/gif")

    private val COMMON_SIZES = listOf("256x256", "512x512", "1024x1024", "1024x1536", "1536x1024")
    private val SIZE = Regex("""^([1-9][0-9]{1,3})x([1-9][0-9]{1,3})$""")
    private val FILE_URL = Regex("""/api/v1/files/([^/?#]+)/content(?:[?#].*)?$""")

    fun availability(
        enabled: Boolean,
        allowed: Boolean,
    ): Availability =
        when {
            !enabled -> Availability.Off
            !allowed -> Availability.NotAllowed
            else -> Availability.On
        }

    /** From the signed-in user's feature flags and permission keys (`Me.features`, `Me.permissions`). */
    fun availability(
        features: Map<String, Boolean>?,
        permissions: Map<String, Boolean>?,
        edit: Boolean,
    ): Availability =
        availability(
            features?.get(if (edit) FEATURE_EDIT else FEATURE_GENERATE) == true,
            permissions?.get(if (edit) PERM_EDIT else PERM_GENERATE) == true,
        )

    /** The size menu: the configured default first, common sizes, `auto` when the engine takes it, and custom. */
    fun sizeChoices(
        defaultSize: String?,
        autoSize: Boolean,
        edit: Boolean,
    ): List<SizeChoice> {
        val first =
            when {
                defaultSize != null -> SizeChoice("", "Default (${sizeLabel(defaultSize)})")
                edit -> SizeChoice("", "Same as the source")
                else -> SizeChoice("", "Default")
            }
        return listOf(first) +
            COMMON_SIZES.map { SizeChoice(it, sizeLabel(it)) } +
            listOfNotNull(SizeChoice("auto", "Let the service choose").takeIf { autoSize }) +
            SizeChoice(CUSTOM, "Custom…")
    }

    fun sizeLabel(size: String): String = if (size == "auto") "automatic" else size.replace("x", " × ")

    /** Why [size] (`WxH` or `auto`) can't be sent, or null. The server checks the same (rule 2). */
    fun sizeError(
        size: String,
        autoAllowed: Boolean,
    ): String? {
        val s = size.trim()
        if (s.isEmpty()) return "Enter a size like 1024x1024."
        if (s == "auto") return if (autoAllowed) null else "This image service can't choose the size itself. Enter one like 1024x1024."
        val m = SIZE.matchEntire(s) ?: return "Write the size as width x height in pixels, like 1024x1024."
        val (w, h) = m.destructured
        if (w.toInt() !in 64..4096 || h.toInt() !in 64..4096) return "Each side must be between 64 and 4096 pixels."
        return null
    }

    /** The size to send: null for the configured one. */
    fun resolveSize(form: ImageForm): String? =
        when (form.size) {
            "" -> null
            CUSTOM -> form.customSize.trim()
            else -> form.size
        }

    fun nError(
        n: Int,
        maxN: Int = MAX_N,
    ): String? = if (n in 1..maxN) null else "Choose between 1 and $maxN images."

    fun promptError(
        prompt: String,
        edit: Boolean,
        max: Int = MAX_PROMPT,
    ): String? {
        val p = prompt.trim()
        return when {
            p.isEmpty() -> if (edit) "Say what should change." else "Describe the image first."
            p.length > max -> "Keep it under $max characters (now ${p.length})."
            else -> null
        }
    }

    /** Problems with [form], by field (`prompt`, `negativePrompt`, `size`, `n`, `source`); empty when it can be sent. */
    fun validate(
        form: ImageForm,
        autoAllowed: Boolean,
        maxN: Int = MAX_N,
    ): Map<String, String> {
        val edit = form.mode == ImageMode.Edit
        val errors = LinkedHashMap<String, String>()
        if (edit) {
            val sources = form.sourceImageIds.size + form.sourceFileIds.size
            if (sources == 0) errors["source"] = "Choose the image to change first."
            if (sources > MAX_SOURCES) errors["source"] = "Choose at most $MAX_SOURCES images."
        }
        promptError(form.prompt, edit)?.let { errors["prompt"] = it }
        if (form.negativePrompt.trim().length > MAX_PROMPT) errors["negativePrompt"] = "Keep it under $MAX_PROMPT characters."
        resolveSize(form)?.let { s -> sizeError(s, autoAllowed)?.let { errors["size"] = it } }
        nError(form.n, maxN)?.let { errors["n"] = it }
        return errors
    }

    /** The request for a valid [form]. */
    fun request(form: ImageForm): ImageJobCreate {
        val edit = form.mode == ImageMode.Edit
        return ImageJobCreate(
            mode = form.mode,
            prompt = form.prompt.trim(),
            negativePrompt =
                form.negativePrompt
                    .trim()
                    .ifEmpty { null }
                    .takeIf { !edit },
            size = resolveSize(form),
            n = form.n,
            sourceImageIds = form.sourceImageIds.takeIf { edit && it.isNotEmpty() },
            sourceFileIds = form.sourceFileIds.takeIf { edit && it.isNotEmpty() },
        )
    }

    // ------------------------------------------------------------------------------------------- jobs

    private val FINISHED = setOf(JobStatus.Succeeded, JobStatus.Failed, JobStatus.Cancelled)

    fun isFinished(status: JobStatus): Boolean = status in FINISHED

    /** How far along the lifecycle `queued` → `running` → finished a status is: it only moves forward. */
    private fun stage(status: JobStatus): Int =
        when {
            isFinished(status) -> 2
            status == JobStatus.Running -> 1
            else -> 0
        }

    /** A job just created (or fetched) goes first; a job already there is replaced (see [replace]). */
    fun add(
        jobs: List<ImageJob>,
        job: ImageJob,
    ): List<ImageJob> = if (jobs.any { it.id == job.id }) replace(jobs, job) else listOf(job) + jobs

    /**
     * The fetched [job] replaces the one with its id. A job is never put back to an earlier state by an older answer
     * (a fetch, or the create answer, that started before the last event).
     */
    fun replace(
        jobs: List<ImageJob>,
        job: ImageJob,
    ): List<ImageJob> =
        jobs.map { old ->
            when {
                old.id != job.id -> old
                stage(job.status) < stage(old.status) -> old
                isFinished(old.status) && old.images.isNotEmpty() && job.images.isEmpty() && job.status == old.status -> old
                else -> job
            }
        }

    /**
     * Apply an `image_job.changed` event to the tracked [jobs]. Returns the new list and whether the job should be
     * fetched (it finished: its images or error are only in `GET /image-jobs/{id}`). Events of untracked jobs (chat
     * jobs, other tabs) change nothing here. Events can arrive out of order (the server may publish a job's "queued"
     * after its "running"): an event that would move the job back is ignored.
     */
    fun apply(
        jobs: List<ImageJob>,
        event: ImageJobChangedData,
    ): Pair<List<ImageJob>, Boolean> {
        val current = jobs.firstOrNull { it.id == event.imageJobId } ?: return jobs to false
        val status = JobStatus(event.status)
        if (isFinished(current.status) || stage(status) < stage(current.status)) return jobs to false
        val updated = jobs.map { if (it.id == current.id) it.copy(status = status) else it }
        return updated to isFinished(status)
    }

    /**
     * The created [job] added with the events that arrived before the create answer did ([early], oldest first: a
     * job can start, or even finish, while its `POST` answer is on the way). Second: the result should be fetched.
     */
    fun addWithEarly(
        jobs: List<ImageJob>,
        job: ImageJob,
        early: List<ImageJobChangedData>,
    ): Pair<List<ImageJob>, Boolean> {
        var list = add(jobs, job)
        var fetch = false
        for (e in early) {
            val (next, f) = apply(list, e)
            list = next
            fetch = fetch || f
        }
        return list to fetch
    }

    fun unfinished(jobs: List<ImageJob>): List<ImageJob> = jobs.filterNot { isFinished(it.status) }

    // ------------------------------------------------------------------------------------------- gallery

    /** Newest first; equal times by id, newest first (as `GET /images` orders them). */
    private val NEWEST_FIRST = compareByDescending<Image> { it.createdAt }.thenByDescending { it.id }

    /** [incoming] (a finished job's images, a page) merged into the [current] gallery: every image once, newest first. */
    fun mergeGallery(
        current: List<Image>,
        incoming: List<Image>,
    ): List<Image> = (incoming + current).distinctBy { it.id }.sortedWith(NEWEST_FIRST)

    /** The jobs' images without [imageId] (deleted). */
    fun withoutImage(
        jobs: List<ImageJob>,
        imageId: String,
    ): List<ImageJob> =
        jobs.map { j ->
            if (j.images.any { it.id == imageId }) j.copy(images = j.images.filterNot { it.id == imageId }) else j
        }

    // ------------------------------------------------------------------------------------------- words

    /** What a refused request means for the person (problem codes of `createImageJob` / `cancelImageJob`). */
    fun errorText(
        e: ApiProblem,
        edit: Boolean,
    ): String =
        when {
            e.status == 403 && edit -> {
                if (e.code == ApiProblem.FEATURE_DISABLED) {
                    "You can't edit images: editing is switched off on this server."
                } else {
                    "You can't edit images. Ask an admin for access."
                }
            }

            e.status == 403 && e.code == ApiProblem.FEATURE_DISABLED -> {
                "Image creation is switched off on this server."
            }

            e.status == 403 -> {
                "You can't create images. Ask an admin for access."
            }

            e.code == "images.queue_full" -> {
                "You already have $MAX_UNFINISHED images in the works. Wait for some to finish, or cancel one."
            }

            e.code == "images.job_finished" -> {
                "That job has already finished."
            }

            e.status == 404 && edit -> {
                "An image you chose is gone or isn't yours. Pick another one."
            }

            e.code == ApiProblem.RATE_LIMITED -> {
                "You're creating images too quickly." + (e.retryAfterSeconds?.let { " Try again in $it s." } ?: " Try again shortly.")
            }

            e.code == ApiProblem.VALIDATION_FAILED -> {
                e.errors.firstOrNull()?.message ?: e.text
            }

            else -> {
                e.text
            }
        }

    /** Why a job failed (`ImageJob.error`). */
    fun jobErrorText(error: Problem?): String {
        val detail = error?.detail?.takeIf { it.isNotBlank() }
        return when (error?.code) {
            "images.empty_result" -> "The image service sent nothing back. Try again, or change the description."
            ApiProblem.UPSTREAM_TIMEOUT -> "The image service took too long to answer."
            ApiProblem.UPSTREAM_ERROR -> "The image service failed" + (detail?.let { ": $it" } ?: ".")
            "images.source_unreadable" -> "A source image couldn't be read" + (detail?.let { ": $it" } ?: ".")
            "images.engine_not_configured" -> "The image service isn't set up yet. Ask an admin."
            ApiProblem.FEATURE_DISABLED -> "Image creation is switched off on this server."
            ApiProblem.PERMISSION_DENIED -> "Your account isn't allowed to do this."
            else -> detail ?: error?.title ?: "The image couldn't be created."
        }
    }

    /** One line about the image setup, for admins: `OpenAI · dall-e-2 · 512 × 512`. */
    fun engineSummary(
        engine: ImageEngine?,
        model: String?,
        size: String?,
    ): String {
        val name =
            when (engine) {
                null -> return ""
                ImageEngine.Openai -> "OpenAI"
                ImageEngine.Gemini -> "Gemini"
                ImageEngine.Comfyui -> "ComfyUI"
                ImageEngine.Automatic1111 -> "Automatic1111"
                else -> engine.value
            }
        return listOfNotNull(name, model?.ifBlank { null } ?: "default model", size?.let { sizeLabel(it) }).joinToString(" · ")
    }

    /** The file id of a stored-file URL (`/api/v1/files/<id>/content`, optionally with a host or query). */
    fun fileIdOf(url: String): String? = FILE_URL.find(url)?.groupValues?.get(1)

    /** A download file name: `atrium-<words of the prompt>[-n].png`. */
    fun downloadName(
        prompt: String?,
        index: Int = 0,
        mediaType: String? = null,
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
            when (mediaType?.lowercase()?.substringBefore(';')?.trim()) {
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

    /** Whether a picked file can be a source (type and size); the reason when not. */
    fun sourceFileError(
        type: String,
        sizeBytes: Double,
        maxBytes: Long = MAX_SOURCE_BYTES,
    ): String? =
        when {
            type !in SOURCE_TYPES -> "That isn't a picture the image service can change. Choose a PNG, JPEG, WebP or GIF file."
            sizeBytes > maxBytes -> "That picture is too big. The limit is ${maxBytes / (1024 * 1024)} MB."
            else -> null
        }
}

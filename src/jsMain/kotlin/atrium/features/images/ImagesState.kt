package atrium.features.images

import atrium.core.js.browser
import atrium.core.realtime.ImageJobChangedData
import atrium.core.server.ApiProblem
import atrium.core.server.FilePurpose
import atrium.core.server.Image
import atrium.core.server.ImageJob
import atrium.core.server.ImageJobCreate
import atrium.core.server.ImageMode
import atrium.core.server.ImagesConfig
import atrium.core.server.JobStatus
import atrium.core.server.Pager
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import web.blob.Blob

/** The image to change in the edit form: one of my images, or a file I uploaded. */
data class EditSource(
    /** A gallery image (`sourceImageIds`). */
    val imageId: String? = null,
    /** An uploaded file (`sourceFileIds`), once the upload finished. */
    val fileId: String? = null,
    val name: String,
    /** What the form shows (the image's content URL, or a local object URL while uploading). */
    val previewUrl: String? = null,
    val uploading: Boolean = false,
    val progress: Double? = null,
)

/** The images page's forms; kept while the person goes elsewhere (and filled by "Edit" from a viewer). */
data class ImagesDraft(
    val tab: ImageMode = ImageMode.Generate,
    val create: ImageForm = ImageForm(mode = ImageMode.Generate),
    val edit: ImageForm = ImageForm(mode = ImageMode.Edit),
    val source: EditSource? = null,
)

object ImagesDraftStore : Store<ImagesDraft>(ImagesDraft()) {
    private var upload: Job? = null

    fun createForm(transform: (ImageForm) -> ImageForm) = update { it.copy(create = transform(it.create)) }

    fun editForm(transform: (ImageForm) -> ImageForm) = update { it.copy(edit = transform(it.edit)) }

    /** Start editing one of my images on the images page. */
    fun startEdit(image: Image) {
        dropUpload()
        update {
            it.copy(
                tab = ImageMode.Edit,
                source = EditSource(imageId = image.id, name = image.revisedPrompt ?: image.prompt, previewUrl = image.contentUrl),
            )
        }
    }

    /** Upload [file] (`POST /files`, purpose `image_input`) as the edit source. */
    fun uploadSource(file: Blob) {
        dropUpload()
        val name = file.asDynamic().name?.unsafeCast<String>() ?: "image"
        val preview = browser.URL.createObjectURL(file).unsafeCast<String>()
        update { it.copy(source = EditSource(name = name, previewUrl = preview, uploading = true, progress = 0.0)) }
        upload =
            AppScope.launch {
                try {
                    val result =
                        Server.files.uploadFile(file, fileName = name, purpose = FilePurpose.ImageInput, onProgress = { p ->
                            update { d -> d.copy(source = d.source?.takeIf { it.uploading }?.copy(progress = p.fraction) ?: d.source) }
                        })
                    update { d ->
                        if (d.source?.previewUrl !=
                            preview
                        ) {
                            d
                        } else {
                            d.copy(source = d.source.copy(fileId = result.id, uploading = false, progress = 1.0))
                        }
                    }
                } catch (e: ApiProblem) {
                    update { d -> if (d.source?.previewUrl == preview) d.copy(source = null) else d }
                    toast(
                        when {
                            e.status == 413 -> "That picture is too big to upload."
                            e.status == 403 -> "You can't upload files. Ask an admin for access."
                            else -> "Couldn't upload the picture: ${e.text}"
                        },
                        ToastKind.Error,
                    )
                }
            }
    }

    fun clearSource() {
        dropUpload()
        update { it.copy(source = null) }
    }

    private fun dropUpload() {
        upload?.cancel()
        upload = null
        value.source
            ?.previewUrl
            ?.takeIf { it.startsWith("blob:") }
            ?.let { browser.URL.revokeObjectURL(it) }
    }

    fun reset() {
        dropUpload()
        set(ImagesDraft())
    }
}

/** `GET /images/config`: what is on and allowed, default sizes, limits (and, for admins, the engine). */
object ImagesConfigStore : Store<ImagesConfigState>(ImagesConfigState()) {
    private var loading: Job? = null

    fun reload() {
        loading?.cancel()
        loading =
            AppScope.launch {
                try {
                    set(ImagesConfigState(Server.images.getImagesConfig()))
                } catch (e: ApiProblem) {
                    set(value.copy(error = e))
                }
            }
    }

    fun reset() {
        loading?.cancel()
        set(ImagesConfigState())
    }
}

data class ImagesConfigState(
    val config: ImagesConfig? = null,
    val error: ApiProblem? = null,
)

/** "Your images": `GET /images`, newest first, a page at a time. */
val ImagesGallery = Pager<Image>({ cursor -> Server.images.listImages(cursor = cursor, limit = 24) }, key = { it.id })

/**
 * The jobs started on the images page in this session, newest first ("Latest images"), followed live through
 * `image_job.changed` and fetched again after a reconnect. Finished jobs of chats (or other tabs) add their images to
 * the gallery.
 */
object ImageJobs : Store<List<ImageJob>>(emptyList()) {
    /** Events of jobs not (yet) in the list, by job id, oldest first: they can beat the create answer. */
    private val early = LinkedHashMap<String, MutableList<ImageJobChangedData>>()

    /** Create a job; it goes first in the list. Throws the server's problem. */
    suspend fun start(request: ImageJobCreate): ImageJob {
        val job = Server.images.createImageJob(request)
        val (next, fetch) = ImagesLogic.addWithEarly(value, job, early.remove(job.id).orEmpty())
        set(next)
        if (fetch) AppScope.launch { fetch(job.id, tracked = true) }
        return job
    }

    fun onEvent(event: ImageJobChangedData) {
        val (next, fetch) = ImagesLogic.apply(value, event)
        set(next)
        val tracked = value.any { it.id == event.imageJobId }
        if (!tracked) {
            early.getOrPut(event.imageJobId) { mutableListOf() } += event
            while (early.size > 50) early.remove(early.keys.first())
        }
        if (fetch || (!tracked && event.status == JobStatus.Succeeded.value && event.imageIds.isNotEmpty())) {
            AppScope.launch { fetch(event.imageJobId, tracked) }
        }
    }

    private suspend fun fetch(
        id: String,
        tracked: Boolean,
    ) {
        try {
            val job = Server.images.getImageJob(id)
            if (tracked) update { ImagesLogic.replace(it, job) }
            if (job.status == JobStatus.Succeeded && ImagesGallery.value.loaded) {
                ImagesGallery.edit { ImagesLogic.mergeGallery(it, job.images) }
            }
        } catch (_: ApiProblem) {
            // Gone (purged, or the account changed): the next reload shows the truth.
        }
    }

    /** After a reconnect (events are not replayed): fetch the unfinished jobs again and reload the gallery. */
    fun refresh() {
        val open = ImagesLogic.unfinished(value)
        AppScope.launch {
            for (job in open) fetch(job.id, tracked = true)
            if (ImagesGallery.value.loaded) ImagesGallery.reload()
        }
    }

    /** Cancel a queued or running job (`409 images.job_finished` when it just finished: we show how it ended). */
    suspend fun cancel(id: String) {
        try {
            val job = Server.images.cancelImageJob(id)
            update { ImagesLogic.replace(it, job) }
        } catch (e: ApiProblem) {
            if (e.code == "images.job_finished") {
                fetch(id, tracked = true)
                toast("That job had already finished.", ToastKind.Info)
            } else {
                toast(ImagesLogic.errorText(e, edit = false), ToastKind.Error)
            }
        }
    }

    /** Forget a deleted image in the jobs shown. */
    fun dropImage(imageId: String) = update { ImagesLogic.withoutImage(it, imageId) }

    fun reset() {
        early.clear()
        set(emptyList())
    }
}

package atrium.features.composer

import atrium.core.api.ApiError
import atrium.core.api.FileItem
import atrium.core.api.double
import atrium.core.api.long
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.chat.newId
import atrium.core.config.Config
import atrium.core.js.browser
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerFile
import atrium.core.state.AppScope
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Uploads the composer's attachments: one job per file (upload with progress, then waiting for the server to read
 * documents), tracked by the file's local id so it can be cancelled when the user removes the file.
 */
object Attachments {
    private val jobs = mutableMapOf<String, Job>()

    /** The browser `File`s by local id, kept for "Try again". */
    private val sources = mutableMapOf<String, dynamic>()

    /** Whether the user may attach files (`permissions.chat.file_upload`). */
    fun allowed(): Boolean = Session.user?.can("chat", "file_upload") ?: false

    /** Attach browser `File`s (from the file input, a drop or a paste). */
    fun attach(
        controller: ComposerController,
        files: List<dynamic>,
    ) {
        if (files.isEmpty()) return
        if (!allowed()) {
            toast("You don't have permission to attach files.", ToastKind.Error)
            return
        }
        val limits = Config.value?.file
        val checked =
            ComposerLogic.checkFiles(
                files.map { ComposerLogic.Candidate(it.name.unsafeCast<String>(), it.size.unsafeCast<Double>().toLong()) },
                alreadyAttached = controller.value.files.size,
                maxSizeMb = limits?.get("max_size").double,
                maxCount = limits?.get("max_count").long?.toInt(),
            )
        checked.errors.forEach { toast(it, ToastKind.Error) }
        for (i in checked.accepted) start(controller, files[i])
    }

    private fun start(
        controller: ComposerController,
        file: dynamic,
    ) {
        val name = file.name.unsafeCast<String>()
        val image = ComposerLogic.isImage(file.type.unsafeCast<String?>(), name)
        val localId = newId()
        val preview: String? = if (image) browser.URL.createObjectURL(file).unsafeCast<String>() else null
        sources[localId] = file
        controller.addFile(
            ComposerFile(
                localId = localId,
                name = name,
                size = file.size.unsafeCast<Double>().toLong(),
                type = if (image) "image" else "file",
                url = preview,
            ),
        )
        run(controller, localId, file, image)
    }

    private fun run(
        controller: ComposerController,
        localId: String,
        file: dynamic,
        image: Boolean,
    ) {
        UploadProgress.put(localId, UploadPhase())
        jobs[localId] =
            AppScope.launch {
                try {
                    val item = uploadFile(file, process = !image) { UploadProgress.put(localId, UploadPhase(it)) }
                    controller.updateFile(localId) { it.copy(fileId = item.id) }
                    if (!image && item.data?.get("status").str != "completed") {
                        UploadProgress.put(localId, UploadPhase(1.0, processing = true))
                        val (status, error) = ComposerApi.processStatus(item.id)
                        if (status == "failed") {
                            fail(controller, localId, error ?: "Couldn't read this file.")
                            return@launch
                        }
                    }
                    ready(controller, localId, item, image)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    fail(controller, localId, e.detail)
                } finally {
                    UploadProgress.drop(localId)
                    jobs.remove(localId)
                }
            }
    }

    private fun ready(
        controller: ComposerController,
        localId: String,
        item: FileItem,
        image: Boolean,
    ) {
        sources.remove(localId)
        controller.updateFile(localId) {
            it.copy(
                status = ComposerFile.Status.Ready,
                fileId = item.id,
                error = null,
                record = ComposerLogic.fileRecord(item, image),
            )
        }
    }

    private fun fail(
        controller: ComposerController,
        localId: String,
        message: String,
    ) = controller.updateFile(localId) { it.copy(status = ComposerFile.Status.Failed, error = message) }

    /** Upload a failed file again. */
    fun retry(
        controller: ComposerController,
        localId: String,
    ) {
        val file = sources[localId] ?: return
        val entry = controller.value.files.firstOrNull { it.localId == localId } ?: return
        controller.updateFile(localId) { it.copy(status = ComposerFile.Status.Uploading, error = null) }
        run(controller, localId, file, entry.type == "image")
    }

    /** Attach a file the server already has (chosen with `#`). */
    fun attachExisting(
        controller: ComposerController,
        item: FileItem,
    ) {
        if (controller.value.files.any { it.fileId == item.id }) return
        val name = item.meta.name ?: item.filename
        val image = ComposerLogic.isImage(item.meta.contentType, name)
        controller.addFile(
            ComposerFile(
                localId = newId(),
                name = name,
                size = item.meta.size ?: 0,
                type = if (image) "image" else "file",
                fileId = item.id,
                url = if (image) "/api/v1/files/${item.id}/content" else null,
                status = ComposerFile.Status.Ready,
                record = ComposerLogic.fileRecord(item, image),
            ),
        )
    }

    /** Remove an attachment (cancels its upload). */
    fun remove(
        controller: ComposerController,
        file: ComposerFile,
    ) {
        jobs.remove(file.localId)?.cancel()
        sources.remove(file.localId)
        UploadProgress.drop(file.localId)
        file.url?.takeIf { it.startsWith("blob:") }?.let { browser.URL.revokeObjectURL(it) }
        controller.removeFile(file.localId)
    }

    /** Files from a `DataTransfer` (drop or paste). */
    fun filesOf(transfer: dynamic): List<dynamic> {
        val list = transfer?.files ?: return emptyList()
        val n = list.length.unsafeCast<Int?>() ?: 0
        return (0 until n).map { list[it] }
    }

    /** Whether a drag carries files (not text or links). */
    fun dragHasFiles(event: dynamic): Boolean {
        val types = event.dataTransfer?.types ?: return false
        val n = types.length.unsafeCast<Int?>() ?: 0
        return (0 until n).any { types[it] == "Files" }
    }

    internal fun knowledgeIds(controller: ComposerController): Set<String> =
        controller.value.options.knowledge
            .mapNotNull { it["id"].str }
            .toSet()
}

package atrium.features.composer

import atrium.core.conversation.DraftAttachment
import atrium.core.conversation.DraftController
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.File
import atrium.core.server.FileAttachment
import atrium.core.server.FilePurpose
import atrium.core.server.FileStatus
import atrium.core.server.Ids
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.KnowledgeBase
import atrium.core.server.Server
import atrium.core.server.WebPageAttachment
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import atrium.core.ui.toastError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import web.blob.Blob

/**
 * The composer's attachments: uploads with progress (`POST /files`, one job per file, cancelled when the file is
 * removed), the server reading documents afterwards ([FileReading]), "Try again", and attaching what the server
 * already has (a file, a knowledge base, a web page).
 */
object Attachments {
    private val jobs = mutableMapOf<String, Job>()

    /** The browser `File`s by local id, kept for "Try again". */
    private val sources = mutableMapOf<String, Blob>()

    /** Whether the user may attach files (`chat.file_upload`). */
    fun allowed(): Boolean = Auth.can("chat.file_upload")

    /** Whether the user may attach web pages by address (`chat.web_upload`). */
    fun pagesAllowed(): Boolean = Auth.can("chat.web_upload")

    /** Attach browser `File`s (from the file input, a drop or a paste). */
    fun attach(
        controller: DraftController,
        files: List<Blob>,
    ) {
        if (files.isEmpty()) return
        if (!allowed()) {
            toast("You don't have permission to attach files.", ToastKind.Error)
            return
        }
        val limits = Auth.instance?.limits
        val checked =
            ComposerLogic.checkFiles(
                files.map { ComposerLogic.Candidate(nameOf(it), it.asDynamic().size.unsafeCast<Double>()) },
                alreadyAttached = controller.value.attachments.size,
                maxBytes = limits?.maxUploadBytes?.toDouble(),
                maxCount = limits?.maxFilesPerMessage,
                allowedExtensions = limits?.allowedExtensions.orEmpty(),
            )
        checked.errors.forEach { toast(it, ToastKind.Error) }
        for (i in checked.accepted) start(controller, files[i])
    }

    private fun nameOf(file: Blob): String = (file.asDynamic().name as String?)?.ifBlank { null } ?: "pasted-file"

    private fun start(
        controller: DraftController,
        file: Blob,
    ) {
        val name = nameOf(file)
        val type = (file.asDynamic().type as String?).orEmpty()
        val image = ComposerLogic.isImage(type, name)
        val localId = Ids.uuid7()
        val preview = if (image) browser.URL.createObjectURL(file).unsafeCast<String>() else null
        sources[localId] = file
        controller.update {
            it.copy(
                attachments =
                    it.attachments +
                        DraftAttachment(
                            localId = localId,
                            name = name,
                            sizeBytes = file.asDynamic().size.unsafeCast<Double>(),
                            mediaType = type,
                            status = DraftAttachment.Status.Uploading,
                            progress = 0.0,
                            previewUrl = preview,
                        ),
            )
        }
        run(controller, localId, file, name, image)
    }

    private fun run(
        controller: DraftController,
        localId: String,
        file: Blob,
        name: String,
        image: Boolean,
    ) {
        jobs[localId] =
            AppScope.launch {
                try {
                    val result =
                        Server.files.uploadFile(
                            file,
                            fileName = name,
                            purpose = if (image) FilePurpose.ImageInput else FilePurpose.ChatAttachment,
                            onProgress = { p -> controller.edit(localId) { it.copy(progress = p.fraction) } },
                        )
                    sources.remove(localId)
                    FileReading.track(result.id, result.status, result.error?.message)
                    controller.edit(localId) {
                        it.copy(
                            status = DraftAttachment.Status.Ready,
                            progress = 1.0,
                            error = null,
                            name = result.name,
                            mediaType = result.mediaType,
                            sizeBytes = result.sizeBytes.toDouble(),
                            attachment =
                                FileAttachment(
                                    fileId = result.id,
                                    name = result.name,
                                    mediaType = result.mediaType,
                                    sizeBytes = result.sizeBytes,
                                ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiProblem) {
                    controller.edit(localId) { it.copy(status = DraftAttachment.Status.Failed, error = e) }
                } finally {
                    jobs.remove(localId)
                }
            }
    }

    /** Upload a failed file again, or ask the server to read a failed document again. */
    fun retry(
        controller: DraftController,
        localId: String,
    ) {
        val entry = controller.value.attachments.firstOrNull { it.localId == localId } ?: return
        val fileId = (entry.attachment as? FileAttachment)?.fileId
        if (fileId != null) {
            AppScope.launch {
                try {
                    val f = Server.files.reprocessFile(fileId)
                    FileReading.track(fileId, f.status)
                } catch (e: ApiProblem) {
                    toastError(e)
                }
            }
            return
        }
        val file = sources[localId] ?: return
        controller.edit(localId) { it.copy(status = DraftAttachment.Status.Uploading, error = null, progress = 0.0) }
        run(controller, localId, file, entry.name, entry.isImage)
    }

    /** Attach a file the server already has (chosen with `#`). */
    fun attachFile(
        controller: DraftController,
        f: File,
    ) {
        if (controller.value.attachments.any { (it.attachment as? FileAttachment)?.fileId == f.id }) return
        FileReading.track(f.id, f.status, f.error?.message)
        val id =
            controller.attach(
                FileAttachment(fileId = f.id, name = f.name, mediaType = f.mediaType, sizeBytes = f.sizeBytes),
                f.name,
            )
        controller.edit(id) { it.copy(mediaType = f.mediaType, sizeBytes = f.sizeBytes.toDouble()) }
    }

    /** Attach a whole knowledge base (chosen with `#`). */
    fun attachKnowledge(
        controller: DraftController,
        kb: KnowledgeBase,
    ) {
        if (controller.value.attachments.any { (it.attachment as? KnowledgeAttachment)?.knowledgeBaseId == kb.id }) return
        controller.attach(KnowledgeAttachment(knowledgeBaseId = kb.id, name = kb.name), kb.name)
    }

    /** Attach a web page by its address: the server reads it when the message is sent. */
    fun attachPage(
        controller: DraftController,
        url: String,
    ) {
        if (controller.value.attachments.any { (it.attachment as? WebPageAttachment)?.url == url }) return
        controller.attach(WebPageAttachment(url = url), url)
    }

    /** Remove an attachment (cancels its upload). */
    fun remove(
        controller: DraftController,
        localId: String,
    ) {
        jobs.remove(localId)?.cancel()
        sources.remove(localId)
        val entry = controller.value.attachments.firstOrNull { it.localId == localId }
        (entry?.attachment as? FileAttachment)?.let { FileReading.forget(it.fileId) }
        controller.remove(localId)
    }

    /** The documents the server is still reading (sending waits for them). */
    fun reading(
        attachments: List<DraftAttachment>,
        reading: Map<String, Reading>,
    ): Boolean =
        attachments.any { a ->
            val id = (a.attachment as? FileAttachment)?.fileId ?: return@any false
            val s = reading[id]?.status ?: return@any false
            s == FileStatus.Pending || s == FileStatus.Processing
        }

    /** Files from a `DataTransfer` (drop or paste) or a file input. */
    fun filesOf(transfer: dynamic): List<Blob> {
        val list = transfer?.files ?: return emptyList()
        val n = list.length.unsafeCast<Int?>() ?: 0
        return (0 until n).map { list[it].unsafeCast<Blob>() }
    }

    /** Whether a drag carries files (not text or links). */
    fun dragHasFiles(event: dynamic): Boolean {
        val types = event.dataTransfer?.types ?: return false
        val n = types.length.unsafeCast<Int?>() ?: 0
        return (0 until n).any { types[it] == "Files" }
    }
}

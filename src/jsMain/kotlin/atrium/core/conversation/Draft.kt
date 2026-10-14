package atrium.core.conversation

import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.Attachment
import atrium.core.server.ChatFeatures
import atrium.core.server.FileAttachment
import atrium.core.server.FilePurpose
import atrium.core.server.Ids
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import web.blob.Blob

/** Something attached in the composer: an upload in progress, or a ready [Attachment]. */
data class DraftAttachment(
    /** Local id (stable while uploading). */
    val localId: String,
    val name: String,
    val sizeBytes: Double = 0.0,
    /** `image/png`, `application/pdf`, ... (from the browser, then the server). */
    val mediaType: String = "",
    val status: Status = Status.Ready,
    /** Upload progress 0..1 while [Status.Uploading]. */
    val progress: Double? = null,
    val error: ApiProblem? = null,
    /** What is sent with the message once ready (`FileAttachment`, `KnowledgeAttachment`, `NoteAttachment`, ...). */
    val attachment: Attachment? = null,
    /** A preview URL (an object URL for local images). */
    val previewUrl: String? = null,
) {
    enum class Status { Uploading, Ready, Failed }

    val isImage: Boolean get() = mediaType.startsWith("image/")
}

/**
 * The message being written: text, attachments and per-message switches. Maps 1:1 onto `SendMessageRequest`
 * (`content`, `attachments`, `features`, `toolIds`).
 */
data class Draft(
    val text: String = "",
    val attachments: List<DraftAttachment> = emptyList(),
    /** `webSearch`, `imageGeneration`, `codeInterpreter`, `memory` (streaming.md §5.5); null = the model's default. */
    val features: ChatFeatures = ChatFeatures(),
    /** Tool server tools and built-in tool ids chosen for this message (`toolIds`). */
    val toolIds: List<String> = emptyList(),
) {
    val uploading: Boolean get() = attachments.any { it.status == DraftAttachment.Status.Uploading }
    val ready: List<Attachment> get() = attachments.filter { it.status == DraftAttachment.Status.Ready }.mapNotNull { it.attachment }
    val canSend: Boolean get() = (text.isNotBlank() || ready.isNotEmpty()) && !uploading
}

/**
 * The composer's state, shared by the composer and its extensions (attach, voice, knowledge picker, tool toggles).
 * The conversation view owns one per chat.
 */
class DraftController : Store<Draft>(Draft()) {
    private val uploads = mutableMapOf<String, Job>()

    fun setText(text: String) = update { it.copy(text = text) }

    /** Add at the end (dictation, prompt snippets), separated by a space. */
    fun append(text: String) = update { s -> s.copy(text = if (s.text.isBlank()) text else s.text.trimEnd() + " " + text) }

    /** Add a ready attachment (a knowledge base, a note, a web page, an existing file). */
    fun attach(
        attachment: Attachment,
        name: String,
    ): String {
        val id = Ids.uuid7()
        update { it.copy(attachments = it.attachments + DraftAttachment(id, name, attachment = attachment)) }
        return id
    }

    /**
     * Upload [file] (`POST /files`, purpose `chat_attachment`, with progress) and attach it when done. Returns the
     * local id.
     */
    fun upload(
        file: Blob,
        name: String,
    ): String {
        val localId = Ids.uuid7()
        val type = file.asDynamic().type?.unsafeCast<String>() ?: ""
        val preview = if (type.startsWith("image/")) browser.URL.createObjectURL(file).unsafeCast<String>() else null
        update {
            it.copy(
                attachments =
                    it.attachments +
                        DraftAttachment(
                            localId,
                            name,
                            file.asDynamic().size.unsafeCast<Double>(),
                            type,
                            DraftAttachment.Status.Uploading,
                            0.0,
                            previewUrl = preview,
                        ),
            )
        }
        uploads[localId] =
            AppScope.launch {
                try {
                    val result =
                        Server.files.uploadFile(file, fileName = name, purpose = FilePurpose.ChatAttachment, onProgress = { p ->
                            edit(localId) { it.copy(progress = p.fraction) }
                        })
                    edit(localId) {
                        it.copy(
                            status = DraftAttachment.Status.Ready,
                            progress = 1.0,
                            mediaType = result.mediaType,
                            name = result.name,
                            attachment =
                                FileAttachment(
                                    fileId = result.id,
                                    name = result.name,
                                    mediaType = result.mediaType,
                                    sizeBytes = result.sizeBytes,
                                ),
                        )
                    }
                } catch (e: ApiProblem) {
                    edit(localId) { it.copy(status = DraftAttachment.Status.Failed, error = e) }
                } finally {
                    uploads.remove(localId)
                }
            }
        return localId
    }

    fun edit(
        localId: String,
        transform: (DraftAttachment) -> DraftAttachment,
    ) = update { s -> s.copy(attachments = s.attachments.map { if (it.localId == localId) transform(it) else it }) }

    /** Remove an attachment (cancels its upload). */
    fun remove(localId: String) {
        uploads.remove(localId)?.cancel()
        value.attachments
            .firstOrNull { it.localId == localId }
            ?.previewUrl
            ?.let { browser.URL.revokeObjectURL(it) }
        update { s -> s.copy(attachments = s.attachments.filterNot { it.localId == localId }) }
    }

    fun setFeatures(transform: (ChatFeatures) -> ChatFeatures) = update { it.copy(features = transform(it.features)) }

    fun setToolIds(ids: List<String>) = update { it.copy(toolIds = ids) }

    /** After sending: clear the text and attachments, keep the switches and tools. */
    fun clearMessage() = update { it.copy(text = "", attachments = emptyList()) }
}

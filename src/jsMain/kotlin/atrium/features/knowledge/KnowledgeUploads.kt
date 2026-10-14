package atrium.features.knowledge

import atrium.core.server.ApiProblem
import atrium.core.server.FilePurpose
import atrium.core.server.FileUploadResult
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import web.blob.Blob

enum class UploadState { Queued, Uploading, Failed }

/** A file on its way into a knowledge base. Finished uploads leave the queue; failed ones stay until dismissed. */
data class UploadItem(
    val key: String,
    val kbId: String,
    val folderId: String?,
    val name: String,
    val sizeBytes: Double,
    val state: UploadState = UploadState.Queued,
    /** 0..1 while uploading (null when the browser does not know the total). */
    val progress: Double? = 0.0,
    val error: String? = null,
    val errorCode: String? = null,
    /** A stored file that did not end up in the base (an orphan "Dismiss" deletes). */
    val orphanFileId: String? = null,
)

/** How an upload ended: linked into the base (with the server's answer), or failed. */
sealed interface UploadOutcome {
    data class Linked(
        val result: FileUploadResult,
    ) : UploadOutcome

    data class Failed(
        val code: String?,
    ) : UploadOutcome
}

/** What to upload: the browser file, its name and the folder of the base it goes to. */
class UploadRequest(
    val blob: Blob,
    val name: String,
    val folderId: String?,
)

/**
 * Upload queue for knowledge bases (Rule 12): at most [limit] uploads at a time through
 * `POST /files` with `knowledgeBaseId` and `folderId` (store, link and queue indexing in one request). A file counts as
 * done once the answer carries its `knowledgeLink`; a duplicate (`409 knowledge.duplicate_file`) or any other problem
 * stays in the queue with its message until retried or dismissed. "Dismiss" deletes a stored file that was not linked.
 */
open class UploadQueue(
    private val upload: suspend (kbId: String, req: UploadRequest, onProgress: (Double?) -> Unit) -> FileUploadResult,
    private val deleteFile: suspend (fileId: String) -> Unit,
    private val limit: Int = KnowledgeLogic.PARALLEL_UPLOADS,
) : Store<List<UploadItem>>(emptyList()) {
    private val requests = HashMap<String, UploadRequest>()
    private val outcomes = HashMap<String, CompletableDeferred<UploadOutcome>>()
    private val jobs = HashMap<String, Job>()
    private var seq = 0

    /** Bumped when an upload lands (a file was linked): file lists of that base refetch. */
    val landed = Store(0)

    fun of(kbId: String): List<UploadItem> = value.filter { it.kbId == kbId }

    /** Uploads of [kbId] still queued or running. */
    fun inFlight(kbId: String): Int = value.count { it.kbId == kbId && it.state != UploadState.Failed }

    fun enqueue(
        kbId: String,
        files: List<UploadRequest>,
    ): List<String> {
        val items =
            files.map { f ->
                val key = "u${++seq}"
                requests[key] = f
                outcomes[key] = CompletableDeferred()
                UploadItem(
                    key,
                    kbId,
                    f.folderId,
                    f.name,
                    f.blob
                        .asDynamic()
                        .size
                        .unsafeCast<Double?>() ?: 0.0,
                )
            }
        update { it + items }
        pump()
        return items.map { it.key }
    }

    /** Wait until every key has landed or failed. */
    suspend fun await(keys: List<String>): Map<String, UploadOutcome> =
        keys.associateWith { key -> outcomes[key]?.await() ?: UploadOutcome.Failed(null) }

    fun retry(key: String) {
        val item = value.firstOrNull { it.key == key && it.state == UploadState.Failed } ?: return
        if (requests[key] == null) return
        discardOrphan(item)
        outcomes[key] = CompletableDeferred()
        patch(key) { it.copy(state = UploadState.Queued, progress = 0.0, error = null, errorCode = null, orphanFileId = null) }
        pump()
    }

    /** Drop an item (cancelling its upload); a stored but unlinked file is deleted. */
    fun dismiss(key: String) {
        val item = value.firstOrNull { it.key == key } ?: return
        jobs.remove(key)?.cancel()
        discardOrphan(item)
        outcomes.remove(key)?.complete(UploadOutcome.Failed(item.errorCode))
        requests.remove(key)
        update { list -> list.filterNot { it.key == key } }
        pump()
    }

    /** Signed out: forget everything. */
    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        requests.clear()
        outcomes.values.forEach { it.complete(UploadOutcome.Failed(null)) }
        outcomes.clear()
        set(emptyList())
    }

    private fun patch(
        key: String,
        transform: (UploadItem) -> UploadItem,
    ) = update { list -> list.map { if (it.key == key) transform(it) else it } }

    private fun pump() {
        val running = value.count { it.state == UploadState.Uploading }
        val next = value.filter { it.state == UploadState.Queued }.take((limit - running).coerceAtLeast(0))
        for (item in next) {
            patch(item.key) { it.copy(state = UploadState.Uploading, progress = 0.0) }
            jobs[item.key] = AppScope.launch { run(item) }
        }
    }

    private suspend fun run(item: UploadItem) {
        val req = requests[item.key] ?: return
        try {
            val result = upload(item.kbId, req) { p -> patch(item.key) { it.copy(progress = p) } }
            if (result.knowledgeLink != null) {
                finish(item.key, UploadOutcome.Linked(result))
            } else {
                fail(item.key, "Uploaded, but it wasn't added to this knowledge base.", null, result.id)
            }
        } catch (e: ApiProblem) {
            fail(item.key, KnowledgeLogic.message(e), e.code, null)
        }
    }

    private fun fail(
        key: String,
        error: String,
        code: String?,
        orphan: String?,
    ) {
        jobs.remove(key)
        patch(key) { it.copy(state = UploadState.Failed, error = error, errorCode = code, orphanFileId = orphan, progress = null) }
        outcomes[key]?.complete(UploadOutcome.Failed(code))
        pump()
    }

    private fun finish(
        key: String,
        outcome: UploadOutcome,
    ) {
        jobs.remove(key)
        requests.remove(key)
        update { list -> list.filterNot { it.key == key } }
        outcomes[key]?.complete(outcome)
        landed.update { it + 1 }
        pump()
    }

    private fun discardOrphan(item: UploadItem) {
        val id = item.orphanFileId ?: return
        AppScope.launch {
            try {
                deleteFile(id)
            } catch (_: ApiProblem) {
                // Already gone, or not ours to delete: nothing left to clean up.
            }
        }
    }
}

/** The app's upload queue (Atrium API v1). */
object KnowledgeUploads : UploadQueue(
    upload = { kbId, req, onProgress ->
        Server.files.uploadFile(
            req.blob,
            fileName = req.name,
            purpose = FilePurpose.Knowledge,
            knowledgeBaseId = kbId,
            folderId = req.folderId,
            onProgress = { p -> onProgress(p.fraction) },
        )
    },
    deleteFile = { id -> Server.files.deleteFile(id) },
)

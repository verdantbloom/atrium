package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.api.FilesApi
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class UploadState { Queued, Uploading, Processing, Failed }

/** A file on its way into a knowledge base. */
data class UploadItem(
    val key: String,
    val kbId: String,
    val dirId: String?,
    val name: String,
    val size: Long,
    val state: UploadState = UploadState.Queued,
    /** 0..1 while uploading. */
    val progress: Double = 0.0,
    val fileId: String? = null,
    val error: String? = null,
)

/** Bumped whenever the files of a base change from here (an upload landed): pages reload their file list. */
object KnowledgeChanges : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * The upload queue. Files upload three at a time with `metadata.knowledge_id`, so the server processes them and links
 * them to the base itself; the queue then polls `/process/status` until each is linked or failed. Items stay here
 * only while they are in flight or failed (so a failure can be retried or dismissed); finished ones leave.
 */
object KnowledgeUploads : Store<List<UploadItem>>(emptyList()) {
    private const val PARALLEL = 3

    /** Polls of a `completed` file that isn't in the base yet before giving up (about 20 s). */
    private const val LINK_TRIES = 8
    private val blobs = HashMap<String, dynamic>()

    /** One outcome per queued file (true = linked), created at enqueue so a late [await] still sees it. */
    private val outcomes = HashMap<String, CompletableDeferred<Boolean>>()
    private val jobs = HashMap<String, Job>()
    private var seq = 0

    fun of(kbId: String): List<UploadItem> = value.filter { it.kbId == kbId }

    /** Queue files for [kbId] ([dirId] null = the root). Returns their keys. */
    fun enqueue(
        kbId: String,
        dirId: String?,
        files: List<PickedFile>,
    ): List<String> {
        val items =
            files.map { f ->
                val key = "u${++seq}"
                blobs[key] = f.file
                outcomes[key] = CompletableDeferred()
                UploadItem(key, kbId, dirId, f.name, f.size)
            }
        update { it + items }
        pump()
        return items.map { it.key }
    }

    /** Wait until every key has landed (true) or failed (false). */
    suspend fun await(keys: List<String>): Map<String, Boolean> = keys.associateWith { key -> outcomes[key]?.await() ?: false }

    fun retry(key: String) {
        val item = value.firstOrNull { it.key == key && it.state == UploadState.Failed } ?: return
        discardServerFile(item)
        outcomes[key] = CompletableDeferred()
        patch(key) { it.copy(state = UploadState.Queued, progress = 0.0, error = null, fileId = null) }
        pump()
    }

    fun dismiss(key: String) {
        val item = value.firstOrNull { it.key == key } ?: return
        jobs.remove(key)?.cancel()
        discardServerFile(item)
        finish(key, ok = false)
    }

    /** Signed out: forget everything. */
    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        blobs.clear()
        outcomes.values.forEach { it.complete(false) }
        outcomes.clear()
        set(emptyList())
    }

    private fun patch(
        key: String,
        transform: (UploadItem) -> UploadItem,
    ) = update { list -> list.map { if (it.key == key) transform(it) else it } }

    private fun pump() {
        val running = value.count { it.state == UploadState.Uploading }
        val next = value.filter { it.state == UploadState.Queued }.take((PARALLEL - running).coerceAtLeast(0))
        for (item in next) {
            patch(item.key) { it.copy(state = UploadState.Uploading) }
            jobs[item.key] = AppScope.launch { run(item) }
        }
    }

    private suspend fun run(item: UploadItem) {
        val blob = blobs[item.key]
        try {
            val stored =
                KnowledgeApi.upload(blob, item.name, item.kbId, item.dirId) { p ->
                    patch(item.key) { it.copy(progress = p) }
                }
            patch(item.key) { it.copy(state = UploadState.Processing, progress = 1.0, fileId = stored.id) }
            pump()
            watch(item.key, stored.id)
        } catch (e: ApiError) {
            fail(item.key, KnowledgeLogic.message(e))
            pump()
        }
    }

    /**
     * Poll the processing status until the file is linked to the base or has failed. The server reads the file, marks
     * it `completed`, then processes it again for the base (where it can still fail, e.g. as a duplicate) and links
     * it: so `completed` only counts once the file shows up in the base.
     */
    private suspend fun watch(
        key: String,
        fileId: String,
    ) {
        val item = value.firstOrNull { it.key == key } ?: return
        var wait = 400L
        var errors = 0
        var unlinked = 0
        while (true) {
            delay(wait)
            wait = (wait * 3 / 2).coerceAtMost(3000)
            val status =
                try {
                    KnowledgeApi.fileStatus(fileId).status.also { errors = 0 }
                } catch (e: ApiError) {
                    if (++errors >= 5) {
                        fail(key, KnowledgeLogic.message(e))
                        return
                    }
                    continue
                }
            when (status) {
                "completed" -> {
                    val linked =
                        try {
                            KnowledgeApi.files(item.kbId, null, item.name, KbSort.Updated, 1).items.any { it.id == fileId }
                        } catch (_: ApiError) {
                            false
                        }
                    if (linked) {
                        finish(key, ok = true)
                        KnowledgeChanges.bump()
                        return
                    }
                    if (++unlinked >= LINK_TRIES) {
                        fail(key, "Uploaded, but it wasn't added to this knowledge base.")
                        return
                    }
                }

                "failed" -> {
                    val reason =
                        try {
                            KnowledgeApi.file(fileId).error
                        } catch (_: ApiError) {
                            null
                        }
                    fail(key, reason?.let { KnowledgeLogic.stripStatus(it) } ?: "Couldn't read this file.")
                    return
                }
            }
        }
    }

    private fun fail(
        key: String,
        error: String,
    ) {
        jobs.remove(key)
        patch(key) { it.copy(state = UploadState.Failed, error = error) }
        outcomes[key]?.complete(false)
    }

    private fun finish(
        key: String,
        ok: Boolean,
    ) {
        jobs.remove(key)
        blobs.remove(key)
        update { list -> list.filterNot { it.key == key } }
        outcomes[key]?.complete(ok)
    }

    /** A failed upload left a stored file behind that no base uses: delete it (best effort). */
    private fun discardServerFile(item: UploadItem) {
        val id = item.fileId ?: return
        if (item.state != UploadState.Failed) return
        AppScope.launch {
            try {
                FilesApi.delete(id)
            } catch (_: ApiError) {
            }
        }
    }
}

/**
 * Turns folder paths (`docs/api`, relative to a starting folder) into directory ids of a base, creating the
 * directories that don't exist yet. One resolver per batch: it caches what it has seen.
 */
class FolderResolver(
    private val kbId: String,
    baseId: String?,
    known: Map<String, String> = emptyMap(),
) {
    private val ids =
        HashMap<String, String?>().apply {
            put("", baseId)
            putAll(known)
        }
    private val children = HashMap<String?, List<KbDirectory>>()

    suspend fun resolve(path: String): String? {
        if (ids.containsKey(path)) return ids[path]
        val (parentPath, name) = KnowledgeLogic.splitLast(path)
        val parentId = resolve(parentPath)
        val siblings =
            children.getOrPut(parentId) {
                KnowledgeApi.files(kbId, parentId ?: "", "", KbSort.Name, 1).directories
            }
        val dir =
            siblings.firstOrNull { it.name == name }
                ?: KnowledgeApi.createDir(kbId, name, parentId).also { children[parentId] = siblings + it }
        ids[path] = dir.id
        return dir.id
    }
}

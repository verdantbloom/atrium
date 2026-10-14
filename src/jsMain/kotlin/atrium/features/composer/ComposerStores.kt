package atrium.features.composer

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.File
import atrium.core.server.FileStatus
import atrium.core.server.Paging
import atrium.core.server.Prompt
import atrium.core.server.Server
import atrium.core.server.ToolCatalogEntry
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import web.storage.localStorage
import kotlin.js.Date

/** Recently chosen models (this browser, per user). */
object RecentModels : Store<List<String>>(emptyList()) {
    private fun key(): String? = Auth.me?.id?.let { "atrium.composer.recent.$it" }

    fun load() {
        val k = key() ?: return set(emptyList())
        val raw = localStorage.getItem(k)
        set(raw?.split('\n')?.filter { it.isNotBlank() }.orEmpty())
    }

    fun push(id: String) {
        val next = ComposerLogic.pushRecent(value, id)
        set(next)
        key()?.let { localStorage.setItem(it, next.joinToString("\n")) }
    }
}

/** A list loaded from the server on demand and kept for a short while. */
open class CachedList<T>(
    private val maxAgeMs: Double = 30_000.0,
    private val loader: suspend () -> List<T>,
) : Store<CachedList.State<T>>(State()) {
    data class State<T>(
        val items: List<T>? = null,
        val loading: Boolean = false,
        val error: String? = null,
        val loadedAt: Double = 0.0,
    )

    /** Load if never loaded or older than the max age. */
    suspend fun refresh(force: Boolean = false) {
        val s = value
        if (s.loading) return
        if (!force && s.items != null && Date.now() - s.loadedAt < maxAgeMs) return
        update { it.copy(loading = true, error = null) }
        try {
            val items = loader()
            set(State(items = items, loadedAt = Date.now()))
        } catch (e: ApiProblem) {
            update { it.copy(loading = false, error = e.text) }
        }
    }

    fun clear() = set(State())
}

/** The prompts the user can insert with `/` (every page, live ones only). */
object PromptCache : CachedList<Prompt>(loader = {
    Paging.all { c -> Server.prompts.listPrompts(cursor = c, limit = 200, active = true) }.filter { it.active }
})

/** The user's recent uploads, for `#`. */
object FileCache : CachedList<File>(loader = { Server.files.listFiles(limit = 50).items })

/** The tools the user may turn on with the chosen model (`GET /tools?modelId=`), refreshed when the model changes. */
object ToolCache : Store<ToolCache.State>(State()) {
    data class State(
        val modelId: String? = null,
        val items: List<ToolCatalogEntry>? = null,
        val loading: Boolean = false,
        val error: String? = null,
        val loadedAt: Double = 0.0,
    )

    private var job: Job? = null

    fun refresh(
        modelId: String?,
        force: Boolean = false,
    ) {
        val s = value
        if (!force && s.modelId == modelId && s.items != null && Date.now() - s.loadedAt < 120_000.0) return
        if (s.loading && s.modelId == modelId) return
        job?.cancel()
        set(s.copy(modelId = modelId, loading = true, error = null, items = if (s.modelId == modelId) s.items else null))
        job =
            AppScope.launch {
                try {
                    val items = Server.tools.listTools(modelId = modelId).items
                    set(State(modelId, items, loadedAt = Date.now()))
                } catch (e: ApiProblem) {
                    update { it.copy(loading = false, error = e.text) }
                }
            }
    }

    fun clear() {
        job?.cancel()
        set(State())
    }
}

/** Where the server is with reading an attached document (files.md: `pending` → `processing` → `ready`/`failed`). */
data class Reading(
    val status: FileStatus,
    val error: String? = null,
)

/**
 * The reading status of files attached in the composer, by file id: from the upload's answer, then `file.changed`
 * (user topic), with a slow poll of `GET /files/{id}` as a fallback while the socket is down.
 */
object FileReading : Store<Map<String, Reading>>(emptyMap()) {
    private val polls = mutableMapOf<String, Job>()
    private var off: (() -> Unit)? = null

    fun start() {
        off?.invoke()
        off =
            Realtime.on(RealtimeEvents.FileChanged) { data, _ ->
                if (data.fileId in value) {
                    val status = data.status?.let { FileStatus(it) } ?: return@on
                    put(data.fileId, Reading(status, errorText(data.error)))
                }
            }
    }

    /** Track [fileId], which the upload answered with [status]. */
    fun track(
        fileId: String,
        status: FileStatus,
        error: String? = null,
    ) {
        put(fileId, Reading(status, error))
        if (!done(status) && fileId !in polls) {
            polls[fileId] =
                AppScope.launch {
                    var wait = 1500L
                    while (value[fileId]?.let { !done(it.status) } == true) {
                        delay(wait)
                        wait = (wait * 2).coerceAtMost(8000)
                        try {
                            val f = Server.files.getFile(fileId)
                            put(fileId, Reading(f.status, f.error?.message))
                        } catch (e: ApiProblem) {
                            if (e.isNotFound) put(fileId, Reading(FileStatus.Failed, e.text))
                        }
                    }
                    polls.remove(fileId)
                }
        }
    }

    private fun put(
        id: String,
        r: Reading,
    ) = update { it + (id to r) }

    fun forget(fileId: String) {
        polls.remove(fileId)?.cancel()
        update { it - fileId }
    }

    fun clear() {
        off?.invoke()
        off = null
        polls.values.forEach { it.cancel() }
        polls.clear()
        set(emptyMap())
    }

    fun done(status: FileStatus): Boolean = status == FileStatus.Ready || status == FileStatus.Failed

    private fun errorText(e: kotlinx.serialization.json.JsonElement?): String? =
        when (e) {
            is JsonPrimitive -> e.contentOrNull
            is JsonObject -> (e["message"] as? JsonPrimitive)?.contentOrNull
            else -> null
        }
}

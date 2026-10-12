package atrium.features.composer

import atrium.core.api.ApiError
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonOf
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.state.Store
import web.storage.localStorage
import kotlin.js.Date

/** The user's composer preferences, read from the server-side settings (`ui.*`). */
data class ComposerPrefsState(
    val loaded: Boolean = false,
    /** `ui.ctrlEnterToSend`: Enter adds a line, Ctrl/⌘+Enter sends. */
    val ctrlEnterToSend: Boolean = false,
    /** `ui.models`: the user's default model(s) for new chats. */
    val defaultModels: List<String> = emptyList(),
    /** `ui.temporaryChatByDefault`. */
    val temporaryByDefault: Boolean = false,
)

object ComposerPrefs : Store<ComposerPrefsState>(ComposerPrefsState()) {
    suspend fun load() {
        val ui =
            try {
                ComposerApi.settings()["ui"].obj
            } catch (_: ApiError) {
                null
            }
        set(
            ComposerPrefsState(
                loaded = true,
                ctrlEnterToSend = ui?.get("ctrlEnterToSend").bool == true,
                defaultModels =
                    ui
                        ?.get("models")
                        .arr
                        ?.mapNotNull { it.str }
                        .orEmpty(),
                temporaryByDefault = ui?.get("temporaryChatByDefault").bool == true,
            ),
        )
    }

    /** Save [ids] as the default models for new chats. */
    suspend fun saveDefaultModels(ids: List<String>) {
        ComposerApi.saveUiSettings(mapOf("models" to jsonOf(ids)))
        update { it.copy(defaultModels = ids) }
    }

    fun reset() = set(ComposerPrefsState())
}

/** Recently chosen models (this browser, per user). */
object RecentModels : Store<List<String>>(emptyList()) {
    private fun key(): String? = Session.user?.id?.let { "atrium.composer.recent.$it" }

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
        } catch (e: ApiError) {
            update { it.copy(loading = false, error = e.detail) }
        }
    }

    fun clear() = set(State())
}

object PromptCache : CachedList<PromptItem>(loader = { ComposerApi.prompts() })

object FileCache : CachedList<atrium.core.api.FileItem>(loader = { ComposerApi.files() })

object ToolCache : CachedList<ToolItem>(maxAgeMs = 120_000.0, loader = { ComposerApi.tools() })

/** Upload progress of the composer's attachments, by local id (0..1), and whether the server is reading them. */
data class UploadPhase(
    val progress: Double = 0.0,
    val processing: Boolean = false,
)

object UploadProgress : Store<Map<String, UploadPhase>>(emptyMap()) {
    fun put(
        localId: String,
        phase: UploadPhase,
    ) = update { it + (localId to phase) }

    fun drop(localId: String) = update { it - localId }
}

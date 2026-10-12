package atrium.features.composer

import atrium.core.api.ApiError
import atrium.core.api.bool
import atrium.core.api.jsonOf
import atrium.core.auth.Session
import atrium.core.settings.UserSettings
import atrium.core.settings.UserSettingsState
import atrium.core.state.Store
import web.storage.localStorage
import kotlin.js.Date

/** The user's composer preferences: the server-side settings (`ui.*`) as the shared [UserSettings] store has them. */
data class ComposerPrefsState(
    val loaded: Boolean = false,
    /** `ui.ctrlEnterToSend`: Enter adds a line, Ctrl/⌘+Enter sends. */
    val ctrlEnterToSend: Boolean = false,
    /** `ui.models`: the user's default model(s) for new chats. */
    val defaultModels: List<String> = emptyList(),
    /** `ui.temporaryChatByDefault`. */
    val temporaryByDefault: Boolean = false,
)

/**
 * Follows [UserSettings] (loaded at sign-in, changed at once by the settings dialog), so a change made in Settings
 * applies to an open composer without a reload.
 */
object ComposerPrefs : Store<ComposerPrefsState>(ComposerPrefsState()) {
    private var unsubscribe: (() -> Unit)? = null

    fun start() {
        unsubscribe?.invoke()
        unsubscribe = UserSettings.subscribe(::follow)
        follow(UserSettings.value)
    }

    private fun follow(settings: UserSettingsState) {
        if (!settings.loaded) return
        val ui = settings.ui
        set(
            ComposerPrefsState(
                loaded = true,
                ctrlEnterToSend = ui[UserSettings.CTRL_ENTER_TO_SEND].bool == true,
                defaultModels = UserSettings.defaultModelsOf(ui),
                temporaryByDefault = ui["temporaryChatByDefault"].bool == true,
            ),
        )
    }

    /** Save [ids] as the default models for new chats. */
    suspend fun saveDefaultModels(ids: List<String>) = UserSettings.save(mapOf(UserSettings.MODELS to jsonOf(ids)))

    fun reset() {
        unsubscribe?.invoke()
        unsubscribe = null
        set(ComposerPrefsState())
    }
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

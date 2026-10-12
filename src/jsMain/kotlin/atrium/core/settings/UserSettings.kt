package atrium.core.settings

import atrium.core.api.ApiError
import atrium.core.api.UsersApi
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.state.Store
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

data class UserSettingsState(
    /** The `ui` part of `GET /api/v1/users/user/settings` with unsaved changes applied on top. */
    val ui: JsonObject = JsonObject(emptyMap()),
    /** Loaded from the server for the signed-in user. */
    val loaded: Boolean = false,
)

/**
 * The signed-in user's preferences (`/api/v1/users/user/settings`, the `ui` object), loaded after sign-in.
 *
 * Read the typed values ([defaultModels], [sendWithCtrlEnter], [systemPrompt], [notificationSound]) or `useStore`
 * to react to changes. [save] applies a change at once and then stores it; the settings feature owns the screens.
 */
object UserSettings : Store<UserSettingsState>(UserSettingsState()) {
    /** Keys of `ui` (the server's names). */
    const val MODELS = "models"
    const val CTRL_ENTER_TO_SEND = "ctrlEnterToSend"
    const val NOTIFICATION_SOUND = "notificationSound"
    const val SYSTEM = "system"
    const val LANGUAGE = "language"

    private var server: JsonObject = JsonObject(emptyMap())
    private val pending = mutableListOf<Map<String, JsonElement?>>()
    private val saving = Mutex()

    suspend fun load() {
        val ui = UsersApi.settings()?.get("ui").obj ?: JsonObject(emptyMap())
        server = ui
        set(UserSettingsState(pending.fold(ui, ::applyPatch), loaded = true))
    }

    fun clear() {
        server = JsonObject(emptyMap())
        pending.clear()
        set(UserSettingsState())
    }

    /**
     * Change `ui` keys (a null value resets the key to its default). The change shows at once; it is undone if the
     * server refuses it. Throws [ApiError] on failure, also when the server silently drops a key the user may not set.
     */
    suspend fun save(patch: Map<String, JsonElement?>) {
        pending += patch
        set(value.copy(ui = applyPatch(value.ui, patch)))
        try {
            saving.withLock {
                val body = JsonObject(mapOf("ui" to JsonObject(patch.mapValues { it.value ?: JsonNull })))
                val saved = UsersApi.updateSettings(body)["ui"].obj ?: JsonObject(emptyMap())
                server = saved
                pending.remove(patch)
                set(value.copy(ui = pending.fold(saved, ::applyPatch)))
                val refused = refusedKeys(patch, saved)
                if (refused.isNotEmpty()) throw ApiError(403, "You don't have permission to change this setting.")
            }
        } catch (e: ApiError) {
            if (pending.remove(patch)) set(value.copy(ui = pending.fold(server, ::applyPatch)))
            throw e
        }
    }

    val ui: JsonObject get() = value.ui

    /** The user's default model ids (empty: use the server's default). */
    val defaultModels: List<String> get() = defaultModelsOf(ui)

    /** Ctrl/⌘+Enter sends and Enter adds a line (default: Enter sends). */
    val sendWithCtrlEnter: Boolean get() = ui[CTRL_ENTER_TO_SEND].bool == true

    /** Play a sound when a reply finishes in the background (default on). */
    val notificationSound: Boolean get() = ui[NOTIFICATION_SOUND].bool ?: true

    /** The system prompt for every chat ("" = none). */
    val systemPrompt: String get() = ui[SYSTEM].str.orEmpty()

    /**
     * Whether a key press in a message box sends: Enter, or only Ctrl/⌘+Enter when [ctrlEnter] is set. Shift+Enter
     * and keys that finish an IME composition never send.
     */
    fun isSendKey(
        key: String,
        shift: Boolean,
        mod: Boolean,
        composing: Boolean,
        ctrlEnter: Boolean = sendWithCtrlEnter,
    ): Boolean = key == "Enter" && !shift && !composing && (mod || !ctrlEnter)

    fun defaultModelsOf(ui: JsonObject): List<String> = ui[MODELS].arr?.mapNotNull { it.str?.takeIf(String::isNotEmpty) }.orEmpty()

    /** [ui] with [patch] applied: null values remove the key (as the server does). */
    fun applyPatch(
        ui: JsonObject,
        patch: Map<String, JsonElement?>,
    ): JsonObject {
        val next = LinkedHashMap(ui)
        for ((k, v) in patch) if (v == null || v is JsonNull) next.remove(k) else next[k] = v
        return JsonObject(next)
    }

    /** Keys of [patch] the server did not store (it drops keys the user lacks the permission for). */
    fun refusedKeys(
        patch: Map<String, JsonElement?>,
        saved: JsonObject,
    ): List<String> = patch.filter { (k, v) -> v != null && v !is JsonNull && saved[k] != v }.keys.toList()
}

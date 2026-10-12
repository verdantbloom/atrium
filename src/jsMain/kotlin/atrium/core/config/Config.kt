package atrium.core.config

import atrium.core.api.AppConfig
import atrium.core.api.ConfigApi
import atrium.core.api.Model
import atrium.core.api.ModelsApi
import atrium.core.settings.UserSettings
import atrium.core.state.Store

/**
 * `/api/config`: loaded at startup (anonymous shape) and again after sign-in (full shape).
 * Read with `useStore(Config)`; `Config.value` is null until the first load.
 */
object Config : Store<AppConfig?>(null) {
    suspend fun load(): AppConfig = ConfigApi.config().also { set(it) }

    val features get() = value?.features
}

/**
 * The models the signed-in user can chat with (`GET /api/models`), loaded after sign-in.
 * Hidden models are kept here; pickers filter them with `!it.isHidden`.
 */
object Models : Store<List<Model>>(emptyList()) {
    suspend fun load(refresh: Boolean = false): List<Model> = ModelsApi.list(refresh).also { set(it) }

    fun byId(id: String?): Model? = value.firstOrNull { it.id == id }

    /** The user's default models (settings), else the configured ones (`default_models`), else the first visible model. */
    fun defaultIds(): List<String> {
        val own = UserSettings.defaultModels.filter { id -> value.any { it.id == id } }
        if (own.isNotEmpty()) return own
        val configured =
            Config.value
                ?.defaultModels
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { id -> id.isNotEmpty() && value.any { it.id == id } }
                .orEmpty()
        if (configured.isNotEmpty()) return configured
        return listOfNotNull(value.firstOrNull { !it.isHidden && !it.arena }?.id ?: value.firstOrNull()?.id)
    }
}

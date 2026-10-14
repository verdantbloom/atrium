package atrium.core.session

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Model
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class ModelCatalogState(
    /** The models the signed-in user may chat with (`GET /models`: enabled, visible, available), in the server's order. */
    val models: List<Model> = emptyList(),
    val loaded: Boolean = false,
    val error: ApiProblem? = null,
)

/**
 * The chat models of the signed-in user, shared by every model picker. Loaded by the shell after sign-in and
 * reloaded on `models.changed` (instance and user topics). Workspace and admin pages that need hidden, disabled or
 * unavailable models call `Server.models.listModels(...)` themselves.
 */
object ModelCatalog : Store<ModelCatalogState>(ModelCatalogState()) {
    private var job: Job? = null

    init {
        Realtime.on(RealtimeEvents.ModelsChanged) { _, _ -> if (value.loaded) reload() }
    }

    fun reload() {
        job?.cancel()
        job = AppScope.launch { load() }
    }

    suspend fun load() {
        try {
            val models = Paging.all { Server.models.listModels(cursor = it, limit = 200) }
            set(ModelCatalogState(models, loaded = true))
        } catch (e: ApiProblem) {
            update { it.copy(loaded = true, error = e) }
        }
    }

    fun clear() {
        job?.cancel()
        set(ModelCatalogState())
    }

    fun byId(id: String?): Model? = value.models.firstOrNull { it.id == id }

    /** The ids a new chat starts with: the user's `defaultModelIds`, else the server's default, else the first model. */
    fun defaultIds(): List<String> {
        val models = value.models
        val mine =
            MySettings.value
                ?.defaultModelIds
                .orEmpty()
                .filter { id -> models.any { it.id == id } }
        if (mine.isNotEmpty()) return mine
        return listOfNotNull((models.firstOrNull { it.isDefault } ?: models.firstOrNull())?.id)
    }
}

package atrium.features.workspacemodels

import atrium.app.Seams
import atrium.core.api.ApiError
import atrium.core.api.SessionUser
import atrium.core.config.Models
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.js.Date

private val PrettyJson = Json { prettyPrint = true }

/** What the signed-in user may do in this workspace section (admins may do everything). */
data class ModelPerms(
    val create: Boolean,
    val import: Boolean,
    val export: Boolean,
    val sharePublic: Boolean,
    val shareUsers: Boolean,
    val shareGroups: Boolean,
) {
    companion object {
        fun of(user: SessionUser?): ModelPerms {
            if (user == null) return ModelPerms(false, false, false, false, false, false)
            return ModelPerms(
                create = user.can("workspace", "models"),
                import = user.can("workspace", "models_import"),
                export = user.can("workspace", "models_export"),
                sharePublic = user.can("sharing", "public_models"),
                shareUsers = user.can("access_grants", "allow_users"),
                shareGroups = user.can("access_grants", "allow_groups"),
            )
        }
    }
}

/** The text to show for a failed call. */
fun errorText(e: Throwable): String =
    when (e) {
        is ApiError -> e.detail
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    }

/** Re-read `/api/models` so the chat's model picker shows the change. */
fun refreshPicker() {
    AppScope.launch { runCatching { Models.load() } }
}

/** Whether [id] can be picked for a chat right now (switched on and visible to the user). */
fun usableInChat(id: String): Boolean = Models.byId(id) != null

/** Open a new chat with [id] selected. */
fun chatWith(id: String) {
    Seams.chatStore.selectModels(listOf(id))
    Nav.go("/")
}

/** Download [ids] (or every model the user may edit) as an import-ready JSON file. */
suspend fun downloadModels(ids: List<String> = emptyList()): Int {
    val models = WorkspaceModelsApi.export(ids)
    val now = Date()
    val name =
        if (ids.size == 1) {
            "atrium-model-${ModelDraft.slugId(ids[0]).ifEmpty { "model" }}.json"
        } else {
            exportFileName(now.getFullYear(), now.getMonth() + 1, now.getDate())
        }
    downloadJson(name, PrettyJson.encodeToString(JsonElement.serializer(), models))
    return models.size
}

/** In-app path of a model's editor (ids may contain `/`). */
fun editorPath(id: String): String = "/workspace/models/edit/" + encodeURIComponent(id)

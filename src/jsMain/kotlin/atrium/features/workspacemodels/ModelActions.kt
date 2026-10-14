package atrium.features.workspacemodels

import atrium.app.Seams
import atrium.core.nav.Nav
import atrium.core.server.Model
import atrium.core.server.MyAccess
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import kotlin.js.Date

/** What the signed-in user may do in this section (permissions.md §2; admins have every key). */
data class ModelPerms(
    val create: Boolean,
    val import: Boolean,
    val export: Boolean,
    val sharePublic: Boolean,
    val shareUsers: Boolean,
    val shareGroups: Boolean,
) {
    companion object {
        fun current(): ModelPerms =
            ModelPerms(
                create = Auth.can("workspace.models"),
                import = Auth.can("workspace.models") && Auth.can("workspace.models_import"),
                export = Auth.can("workspace.models_export"),
                sharePublic = Auth.can("sharing.models_public"),
                shareUsers = Auth.can("sharing.models") && Auth.can("sharing.with_users"),
                shareGroups = Auth.can("sharing.models") && Auth.can("sharing.with_groups"),
            )
    }
}

fun Model.canWrite(): Boolean = myAccess == MyAccess.Write || myAccess == MyAccess.Owner

fun Model.isOwnerLevel(): Boolean = myAccess == MyAccess.Owner

/** Reload the chat's model picker after a change (it also follows `models.changed` by itself). */
fun refreshPicker() = ModelCatalog.reload()

/** The model can be picked for a chat right now (enabled, available, usable by the user). */
fun usableInChat(id: String): Boolean = ModelCatalog.byId(id) != null

/** Open a new chat with [id] selected. */
fun chatWith(id: String) {
    val store = Seams.conversationStore
    // A new, empty conversation first, so selecting the model does not change the chat that was open.
    store.open(null)
    store.selectModels(listOf(id))
    Nav.go("/")
}

/** Download [ids] (or every model the user owns) as an `atrium.models.v1` file. Returns how many models it holds. */
suspend fun downloadModels(ids: List<String> = emptyList()): Int {
    val export =
        if (ids.isEmpty()) {
            Server.models.exportModels()
        } else {
            Server.models.exportModels(scope = "writable", ids = ids)
        }
    val now = Date()
    downloadExport(exportFileName(now.getFullYear(), now.getMonth() + 1, now.getDate()), export)
    return export.items.size
}

/** In-app path of a model's editor (ids may contain `/`). */
fun editorPath(id: String): String = "/workspace/models/edit/" + encodeURIComponent(id)

internal external fun encodeURIComponent(s: String): String

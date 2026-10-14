package atrium.features.workspacemodels

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `workspace-models`: custom models (agents) built on a base model, on Atrium API v1 (features/models.md
 * rules 19–28): list with search, tags, ownership and order; create and edit (prompt, parameters, capabilities,
 * knowledge, tools, skills, voice, access); hide, turn off, clone, export, import, delete. The chat's model picker
 * ([atrium.core.session.ModelCatalog]) follows `models.changed`; saving also reloads it.
 */
object WorkspaceModelsFeature : Feature {
    override val id = "workspace-models"
    override val usesServerApi = true

    private const val PERMISSION = "workspace.models"

    override val routes =
        listOf(
            // Models shared with a person are theirs to use (and edit, with a write grant) without the right to create.
            RouteDef("/workspace/models", "Models", ModelsListPage),
            // Without `workspace.models` the editor itself explains that the person can't create models.
            RouteDef("/workspace/models/new", "New model", ModelEditorPage, inPalette = false),
            RouteDef("/workspace/models/edit/:id", "Model", ModelEditorPage, inPalette = false),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "workspace-models",
                "Models",
                IconName.Bot,
                "/workspace/models",
                SidebarSection.Workspace,
                order = 10,
            ),
        )

    override val commands =
        listOf(
            Command(
                "workspace-models.new",
                "New model",
                { Nav.go("/workspace/models/new") },
                IconName.Bot,
                keywords = listOf("custom model", "assistant", "agent"),
                permission = PERMISSION,
            ),
        )

    override fun onSignedOut() {
        ModelListFilters.set(ModelFilters())
    }
}

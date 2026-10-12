package atrium.features.workspacemodels

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `workspace-models`: custom models (presets) built on a base model: list with search, tags and filters;
 * create, edit, clone, hide, turn off, delete; import and export JSON; access control. Saving refreshes the global
 * model list, so the chat's model picker shows the change.
 */
object WorkspaceModelsFeature : Feature {
    override val id = "workspace-models"

    override val routes =
        listOf(
            RouteDef("/workspace/models", "Models", ModelsListPage),
            RouteDef("/workspace/models/new", "New model", ModelEditorPage, inPalette = false),
            RouteDef("/workspace/models/edit/:id", "Model", ModelEditorPage, inPalette = false),
            RouteDef("/workspace/models/:id", "Model", ModelEditorPage, inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("workspace-models", "Models", IconName.Bot, "/workspace/models", SidebarSection.Workspace, order = 10))

    override val commands =
        listOf(
            Command(
                "workspace-models.new",
                "New model",
                { Nav.go("/workspace/models/new") },
                IconName.Bot,
                keywords = listOf("custom model", "assistant", "agent", "preset"),
                visible = { ModelPerms.of(it).create },
            ),
        )
}

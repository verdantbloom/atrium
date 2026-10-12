package atrium.features.workspacemodels

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoonPage

/**
 * Feature `workspace-models`: Workspace models: custom models (presets) built on base models.
 *
 * STUB written by the foundation. The `workspace-models` task replaces this body (and adds files in this package).
 */
object WorkspaceModelsFeature : Feature {
    override val id = "workspace-models"

    override val routes =
        listOf(
            RouteDef("/workspace/models", "Models", comingSoonPage("Models")),
            RouteDef("/workspace/models/:id", "Model", comingSoonPage("Models"), inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("workspace-models", "Models", IconName.Bot, "/workspace/models", SidebarSection.Workspace, order = 10))
}

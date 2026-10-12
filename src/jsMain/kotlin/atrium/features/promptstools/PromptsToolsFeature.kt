package atrium.features.promptstools

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoonPage

/**
 * Feature `prompts-tools`: Workspace prompts and tools (OpenAPI / MCP tool servers).
 *
 * STUB written by the foundation. The `prompts-tools` task replaces this body (and adds files in this package).
 */
object PromptsToolsFeature : Feature {
    override val id = "prompts-tools"

    override val routes =
        listOf(
            RouteDef("/workspace/prompts", "Prompts", comingSoonPage("Prompts")),
            RouteDef("/workspace/tools", "Tools", comingSoonPage("Tools")),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry("prompts", "Prompts", IconName.Prompt, "/workspace/prompts", SidebarSection.Workspace, order = 30),
            SidebarEntry("tools", "Tools", IconName.Plug, "/workspace/tools", SidebarSection.Workspace, order = 40),
        )
}

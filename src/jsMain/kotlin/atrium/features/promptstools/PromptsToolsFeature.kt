package atrium.features.promptstools

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `prompts-tools`: Workspace → Prompts (saved prompts for the composer's `/` list, with versions and
 * access) and Tools (OpenAPI and MCP tool servers; stored Python tools are
 * listed as unsupported). The server sends no socket events for these resources, so pages load on open.
 */
object PromptsToolsFeature : Feature {
    override val id = "prompts-tools"

    override val routes =
        listOf(
            RouteDef("/workspace/prompts", "Prompts", PromptsPage),
            RouteDef("/workspace/prompts/new", "New prompt", NewPromptPage, inPalette = false),
            RouteDef("/workspace/prompts/:id", "Prompt", EditPromptPage, inPalette = false),
            RouteDef("/workspace/tools", "Tools", ToolsPage),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry("prompts", "Prompts", IconName.Prompt, "/workspace/prompts", SidebarSection.Workspace, order = 30),
            SidebarEntry("tools", "Tools", IconName.Plug, "/workspace/tools", SidebarSection.Workspace, order = 40),
        )

    override val commands =
        listOf(
            Command(
                "prompts.new",
                "New prompt",
                { Nav.go("/workspace/prompts/new") },
                IconName.Plus,
                keywords = listOf("slash", "command"),
                visible = { canCreate(it, "prompts") },
            ),
        )
}

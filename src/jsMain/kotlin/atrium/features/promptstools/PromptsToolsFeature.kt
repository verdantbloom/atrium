package atrium.features.promptstools

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `prompts-tools`: Workspace › Prompts (texts for the composer's `/` list, with versions, sharing, export and
 * import) and Workspace › Tools (OpenAPI and MCP tool servers: add, check, share, sign in with OAuth, export and
 * import). Both lists are open to everyone: people see what is shared with them; creating needs permissions.
 */
object PromptsToolsFeature : Feature {
    override val id = "prompts-tools"
    override val usesServerApi = true

    override val routes =
        listOf(
            RouteDef("/workspace/prompts", "Prompts", PromptsPage),
            RouteDef("/workspace/prompts/new", "New prompt", NewPromptPage, inPalette = false, permission = "workspace.prompts"),
            RouteDef("/workspace/prompts/:id", "Prompt", EditPromptPage, inPalette = false),
            RouteDef("/workspace/tools", "Tools", ToolsPage),
            // Admins may always add servers; others need `workspace.tools` (and the feature, checked by the page).
            RouteDef("/workspace/tools/new", "Add tool server", NewToolServerPage, inPalette = false, permission = "workspace.tools"),
            RouteDef("/workspace/tools/:id", "Tool server", EditToolServerPage, inPalette = false),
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
                permission = "workspace.prompts",
            ),
            Command(
                "tools.new",
                "Add tool server",
                { Nav.go("/workspace/tools/new") },
                IconName.Plus,
                keywords = listOf("mcp", "openapi", "tools"),
                show = { Rights.createToolServers(it) },
            ),
        )
}

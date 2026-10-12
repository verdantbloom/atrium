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
 * access), Skills (instructions models can load), and Tools (OpenAPI and MCP tool servers; stored Python tools are
 * listed as unsupported). The server sends no socket events for these resources, so pages load on open.
 */
object PromptsToolsFeature : Feature {
    override val id = "prompts-tools"

    override val routes =
        listOf(
            RouteDef("/workspace/prompts", "Prompts", PromptsPage),
            RouteDef("/workspace/prompts/new", "New prompt", NewPromptPage, inPalette = false),
            RouteDef("/workspace/prompts/:id", "Prompt", EditPromptPage, inPalette = false),
            RouteDef("/workspace/skills", "Skills", SkillsPage),
            RouteDef("/workspace/skills/new", "New skill", NewSkillPage, inPalette = false),
            RouteDef("/workspace/skills/:id", "Skill", EditSkillPage, inPalette = false),
            RouteDef("/workspace/tools", "Tools", ToolsPage),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry("prompts", "Prompts", IconName.Prompt, "/workspace/prompts", SidebarSection.Workspace, order = 30),
            SidebarEntry("tools", "Tools", IconName.Plug, "/workspace/tools", SidebarSection.Workspace, order = 40),
            SidebarEntry("skills", "Skills", IconName.Spark, "/workspace/skills", SidebarSection.Workspace, order = 45),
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
            Command(
                "skills.new",
                "New skill",
                { Nav.go("/workspace/skills/new") },
                IconName.Plus,
                visible = { canCreate(it, "skills") },
            ),
        )
}

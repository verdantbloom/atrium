package atrium.features.skills

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `skills`: Workspace › Skills (instructions in the Agent Skills format that models load when a chat needs
 * them) on Atrium API v1: list and search, import a skill folder or zip, view (instructions as Markdown, files),
 * create and edit, turn on and off, export, files, sharing, delete. The server sends no events for skills: pages
 * load when they open.
 */
object SkillsFeature : Feature {
    override val id = "skills"
    override val usesServerApi = true

    override val routes =
        listOf(
            RouteDef("/workspace/skills", "Skills", SkillsListPage),
            // Without `workspace.skills` the page itself says that the person can't create skills.
            RouteDef("/workspace/skills/new", "New skill", NewSkillPage, inPalette = false),
            RouteDef("/workspace/skills/:id", "Skill", SkillPage, inPalette = false),
            RouteDef("/workspace/skills/:id/edit", "Edit skill", EditSkillPage, inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("skills", "Skills", IconName.Spark, "/workspace/skills", SidebarSection.Workspace, order = 45))

    override val commands =
        listOf(
            Command(
                "skills.new",
                "New skill",
                { Nav.go("/workspace/skills/new") },
                IconName.Plus,
                listOf("skill", "instructions"),
                permission = SkillsLogic.PERM_SKILLS,
            ),
            Command(
                "skills.import",
                "Import a skill",
                {
                    SkillsImport.open()
                    Nav.go("/workspace/skills")
                },
                IconName.Upload,
                listOf("skill", "zip", "folder"),
                permission = SkillsLogic.PERM_IMPORT,
                show = { me: Me -> me.permissions[SkillsLogic.PERM_SKILLS] == true },
            ),
        )

    override fun onSignedIn(me: Me) = SkillsImport.close()

    override fun onSignedOut() = SkillsImport.close()
}

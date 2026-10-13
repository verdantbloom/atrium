package atrium.features.adminsettings

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `admin-settings`: Admin › Settings. One page with a section per area (general, authentication, documents,
 * web search, audio, images, code execution, interface, database), each a form over the server's admin config
 * endpoints. See [AdminSettingsPage].
 */
object AdminSettingsFeature : Feature {
    override val id = "admin-settings"

    override val adminTabs =
        listOf(
            AdminTab("settings", "Settings", IconName.Sliders, AdminSettingsPage, order = 50),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-settings", "Settings", IconName.Sliders, "/admin/settings", SidebarSection.Admin, order = 30))

    override val commands =
        SECTIONS.map { s ->
            Command(
                "admin-settings.${s.id}",
                "Admin settings: ${s.label}",
                { Nav.go(sectionPath(s.id)) },
                IconName.Sliders,
                keywords = listOf("admin", "server", "settings") + s.keywords,
                visible = { it.isAdmin },
            )
        }
}

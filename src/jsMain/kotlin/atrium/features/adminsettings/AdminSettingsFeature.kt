package atrium.features.adminsettings

import atrium.app.AdminTab
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoon

/**
 * Feature `admin-settings`: Admin: general settings, authentication, documents, web search, audio, images, interface.
 *
 * STUB written by the foundation. The `admin-settings` task replaces this body (and adds files in this package).
 */
object AdminSettingsFeature : Feature {
    override val id = "admin-settings"

    override val adminTabs =
        listOf(
            AdminTab("settings", "Settings", IconName.Sliders, comingSoon("Admin settings"), order = 50),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-settings", "Settings", IconName.Sliders, "/admin/settings", SidebarSection.Admin, order = 30))
}

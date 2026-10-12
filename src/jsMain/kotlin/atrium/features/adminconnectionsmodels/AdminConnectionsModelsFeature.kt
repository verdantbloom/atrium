package atrium.features.adminconnectionsmodels

import atrium.app.AdminTab
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoon

/**
 * Feature `admin-connections-models`: Admin: OpenAI/Ollama connections and the model list (enable, order, defaults).
 *
 * STUB written by the foundation. The `admin-connections-models` task replaces this body (and adds files in this package).
 */
object AdminConnectionsModelsFeature : Feature {
    override val id = "admin-connections-models"

    override val adminTabs =
        listOf(
            AdminTab("connections", "Connections", IconName.Link, comingSoon("Connections"), order = 30),
            AdminTab("models", "Models", IconName.Bot, comingSoon("Admin models"), order = 40),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-connections", "Connections", IconName.Link, "/admin/connections", SidebarSection.Admin, order = 20))
}

package atrium.features.adminconnectionsmodels

import atrium.app.AdminTab
import atrium.app.Feature
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName

/**
 * Feature `admin-connections-models`: Admin → Connections (OpenAI-compatible and Ollama connections, connection
 * options) and Admin → Models (every connection model: on/off, name, visibility, access, reset; the picker's order,
 * default models for new chats, arena models). Every change reloads the app's model list, so the model pickers show
 * it at once.
 */
object AdminConnectionsModelsFeature : Feature {
    override val id = "admin-connections-models"
    override val usesServerApi = true

    override val adminTabs =
        listOf(
            AdminTab("connections", "Connections", IconName.Link, ConnectionsPage, order = 30),
            AdminTab("models", "Models", IconName.Bot, ModelsPage, order = 40),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("admin-connections", "Connections", IconName.Link, "/admin/connections", SidebarSection.Admin, order = 20))
}

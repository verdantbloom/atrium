package atrium.features.automations

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `automations`: scheduled prompts (spec `features/automations.md`). The list, the editor (prompt, model,
 * tools, knowledge, an RRULE schedule with a live preview, time zone, delivery to a chat and notifications), turning
 * them on and off, run now, and the run history with links to the chats. Everything needs the instance feature
 * `automations` and the permission `features.automations`; automations are personal.
 */
object AutomationsFeature : Feature {
    override val id = "automations"
    override val usesServerApi = true

    private const val FEATURE = "automations"
    private const val PERMISSION = "features.automations"

    override val routes =
        listOf(
            RouteDef("/automations", "Automations", AutomationsListPage, feature = FEATURE, permission = PERMISSION),
            RouteDef(
                "/automations/new",
                "New automation",
                NewAutomationPage,
                inPalette = false,
                feature = FEATURE,
                permission = PERMISSION,
            ),
            RouteDef("/automations/:id", "Automation", AutomationDetailPage, inPalette = false, feature = FEATURE, permission = PERMISSION),
            RouteDef(
                "/automations/:id/edit",
                "Edit automation",
                EditAutomationPage,
                inPalette = false,
                feature = FEATURE,
                permission = PERMISSION,
            ),
        )

    /** Admin › Automations: the limits (per person, minimum interval, pausing, time limit, history). */
    override val adminTabs =
        listOf(AdminTab("automations", "Automations", IconName.Clock, AutomationsAdminTab, order = 60, feature = FEATURE))

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "automations",
                "Automations",
                IconName.Clock,
                "/automations",
                SidebarSection.Main,
                order = 50,
                feature = FEATURE,
                permission = PERMISSION,
            ),
        )

    override val commands =
        listOf(
            Command(
                "automations.new",
                "New automation",
                { Nav.go("/automations/new") },
                IconName.Plus,
                keywords = listOf("schedule", "scheduled prompt", "recurring", "cron"),
                feature = FEATURE,
                permission = PERMISSION,
            ),
        )
}

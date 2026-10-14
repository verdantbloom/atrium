package atrium.features.telemetry

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.core.nav.Nav
import atrium.core.ui.IconName

/**
 * Feature `telemetry`: usage (spec `features/telemetry.md`): Admin › Usage (totals, usage over time split by model,
 * user, group, connection, kind or source, top lists, live activity, raw records, CSV export; filters and date
 * ranges scoping every view) and Settings › My usage (`/me/usage`, while the instance feature `my_usage` is on).
 * Charts are our own SVG components. Prices and the switches live in Admin › Settings › Usage (admin-settings).
 */
object TelemetryFeature : Feature {
    override val id = "telemetry"
    override val usesServerApi = true

    override val adminTabs = listOf(AdminTab("usage", "Usage", IconName.Chart, UsageAdminTab, order = 60))

    override val settingsTabs =
        listOf(SettingsTab("usage", "My usage", IconName.Chart, MyUsageTab, order = 60, feature = "my_usage"))

    override val commands =
        listOf(
            Command(
                "telemetry.dashboard",
                "Usage dashboard",
                { Nav.go("/admin/usage") },
                IconName.Chart,
                listOf("tokens", "cost", "analytics"),
                show = { it.role == atrium.core.server.UserRole.Admin },
            ),
            Command(
                "telemetry.activity",
                "Live activity",
                { Nav.go("/admin/usage/activity") },
                IconName.Users,
                listOf("online", "usage"),
                show = { it.role == atrium.core.server.UserRole.Admin },
            ),
        )

    override fun onSignedOut() {
        UsageFilterStore.set(UsageFilters())
    }
}

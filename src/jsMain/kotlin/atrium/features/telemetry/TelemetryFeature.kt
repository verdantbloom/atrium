package atrium.features.telemetry

import atrium.app.Feature

/**
 * Feature `telemetry`: usage (spec `features/telemetry.md`): the admin dashboards (summary, time series,
 * breakdowns, records, live activity, prices, export) and the user's own usage (settings tab).
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object TelemetryFeature : Feature {
    override val id = "telemetry"
    override val usesServerApi = false
}

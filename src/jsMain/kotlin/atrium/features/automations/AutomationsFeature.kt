package atrium.features.automations

import atrium.app.Feature

/**
 * Feature `automations`: scheduled prompts (spec `features/automations.md`): the automations page, schedules,
 * runs and their history.
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object AutomationsFeature : Feature {
    override val id = "automations"
    override val usesServerApi = false
}

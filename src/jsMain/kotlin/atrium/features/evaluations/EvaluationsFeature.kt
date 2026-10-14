package atrium.features.evaluations

import atrium.app.Feature

/**
 * Feature `evaluations`: reply ratings (spec `features/evaluations.md`): thumbs up or down with reasons on
 * replies (a reply action), the arena reveal, and the admin ratings list, leaderboard and export.
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object EvaluationsFeature : Feature {
    override val id = "evaluations"
    override val usesServerApi = false
}

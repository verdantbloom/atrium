package atrium.features.evaluations

import atrium.app.AdminTab
import atrium.app.Command
import atrium.app.Feature
import atrium.core.conversation.ReplyAction
import atrium.core.nav.Nav
import atrium.core.server.Me
import atrium.core.server.UserRole
import atrium.core.ui.IconName

/**
 * Feature `evaluations`: reply ratings (spec `features/evaluations.md`): thumbs up or down with reasons, tags and a
 * comment on replies (a reply action), the arena reveal (features/models.md, rules 42–43), and Admin › Evaluations:
 * the Elo leaderboard with a confidence interval per model, every rating with its snapshot, ratings by tag, export
 * and deletion.
 */
object EvaluationsFeature : Feature {
    override val id = "evaluations"
    override val usesServerApi = true

    override val replyActions = listOf(ReplyAction("evaluations.rate", RateAction, order = 20))

    override val adminTabs = listOf(AdminTab("evaluations", "Evaluations", IconName.Star, EvaluationsAdmin, order = 45))

    override val commands =
        listOf(
            Command(
                "evaluations.leaderboard",
                "Model leaderboard",
                { Nav.go(AdminPlace.href(AdminPlace.LEADERBOARD)) },
                IconName.Star,
                listOf("evaluations", "ratings", "arena", "elo"),
                show = { it.role == UserRole.Admin },
            ),
            Command(
                "evaluations.ratings",
                "Reply ratings",
                { Nav.go(AdminPlace.href(AdminPlace.RATINGS)) },
                IconName.Star,
                listOf("evaluations", "feedback", "thumbs"),
                show = { it.role == UserRole.Admin },
            ),
        )

    override fun onSignedIn(me: Me) {
        Ratings.start()
    }

    override fun onSignedOut() {
        Ratings.stop()
        Filters.set(AdminFilters())
    }
}

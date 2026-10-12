package atrium.features

import atrium.app.RouteProps
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import react.FC
import react.Props

// Placeholder bodies for feature stubs. Feature tasks stop using these when they implement their screens.

/** A "coming soon" panel (settings and admin tabs). */
fun comingSoon(what: String): FC<Props> =
    FC("ComingSoon") {
        EmptyState {
            icon = IconName.Spark
            title = "$what: coming soon"
            body = "This part of Atrium isn't built yet."
        }
    }

/** A "coming soon" page (routes). */
fun comingSoonPage(what: String): FC<RouteProps> =
    FC("ComingSoonPage") {
        EmptyState {
            icon = IconName.Spark
            title = "$what: coming soon"
            body = "This part of Atrium isn't built yet."
        }
    }

package atrium.features.share

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.features.comingSoonPage

/**
 * Feature `share`: Shared chats: the share dialog and the public /s/<id> view.
 *
 * STUB written by the foundation. The `share` task replaces this body (and adds files in this package).
 */
object ShareFeature : Feature {
    override val id = "share"

    override val routes =
        listOf(
            RouteDef("/s/:id", "Shared chat", comingSoonPage("Shared chats"), inPalette = false),
        )
}

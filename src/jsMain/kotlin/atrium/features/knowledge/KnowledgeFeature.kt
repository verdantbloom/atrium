package atrium.features.knowledge

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoonPage

/**
 * Feature `knowledge`: Knowledge bases: collections, files, and the composer's knowledge picker.
 *
 * STUB written by the foundation. The `knowledge` task replaces this body (and adds files in this package).
 */
object KnowledgeFeature : Feature {
    override val id = "knowledge"

    override val routes =
        listOf(
            RouteDef("/workspace/knowledge", "Knowledge", comingSoonPage("Knowledge")),
            RouteDef("/workspace/knowledge/:id", "Knowledge", comingSoonPage("Knowledge"), inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("knowledge", "Knowledge", IconName.Book, "/workspace/knowledge", SidebarSection.Workspace, order = 20))
}

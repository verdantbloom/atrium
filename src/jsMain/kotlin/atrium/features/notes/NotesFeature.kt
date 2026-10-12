package atrium.features.notes

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoonPage

/**
 * Feature `notes`: Notes: list, editor (CodeMirror + Yjs collaboration).
 *
 * STUB written by the foundation. The `notes` task replaces this body (and adds files in this package).
 */
object NotesFeature : Feature {
    override val id = "notes"

    override val routes =
        listOf(
            RouteDef("/notes", "Notes", comingSoonPage("Notes")),
            RouteDef("/notes/:id", "Note", comingSoonPage("Notes"), inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("notes", "Notes", IconName.Note, "/notes", SidebarSection.Main, order = 20))
}

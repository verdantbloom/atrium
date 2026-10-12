package atrium.features.sidebar

import atrium.app.Feature
import atrium.core.seams.SidebarSlots

/**
 * Feature `sidebar`: The sidebar's chat lists: search, pinned, folders/projects, history. Implements the SidebarSlots seam.
 *
 * STUB written by the foundation. The `sidebar` task replaces this body (and adds files in this package).
 */
object SidebarFeature : Feature {
    override val id = "sidebar"

    // Until this feature provides its own, the sidebar shows DefaultSidebarSlots (recent chats).
    override val sidebarSlots: SidebarSlots? = null
}

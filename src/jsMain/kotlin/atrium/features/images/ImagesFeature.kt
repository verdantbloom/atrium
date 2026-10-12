package atrium.features.images

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.ui.IconName
import atrium.features.comingSoonPage

/**
 * Feature `images`: Image generation: the images page and the composer's image toggle.
 *
 * STUB written by the foundation. The `images` task replaces this body (and adds files in this package).
 */
object ImagesFeature : Feature {
    override val id = "images"

    override val routes =
        listOf(RouteDef("/images", "Images", comingSoonPage("Images")))

    override val sidebarEntries =
        listOf(SidebarEntry("images", "Images", IconName.Image, "/images", SidebarSection.Main, order = 30))
}

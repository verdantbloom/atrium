package atrium.features.images

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.api.SessionUser
import atrium.core.nav.Nav
import atrium.core.seams.ComposerExtension
import atrium.core.seams.ComposerSlot
import atrium.core.seams.MessageImagesRenderer
import atrium.core.socket.Socket
import atrium.core.ui.IconName

/**
 * Feature `images`: image creation. The `/images` page (create, edit, your images), the composer's image toggle
 * (`features.image_generation`; with a picture attached the server edits it), and how images in replies are shown
 * (tiles with download and copy, and a viewer).
 */
object ImagesFeature : Feature {
    override val id = "images"

    override val routes =
        listOf(RouteDef("/images", "Images", ImagesPage))

    override val sidebarEntries =
        listOf(SidebarEntry("images", "Images", IconName.Image, "/images", SidebarSection.Main, order = 30))

    override val commands =
        listOf(
            Command(
                "images.create",
                "Create an image",
                {
                    ImagesStore.update { it.copy(mode = ImagesMode.Create) }
                    Nav.go("/images")
                },
                IconName.Image,
                listOf("picture", "draw", "generate"),
            ),
            Command(
                "images.edit",
                "Edit an image",
                {
                    ImagesStore.update { it.copy(mode = ImagesMode.Edit) }
                    Nav.go("/images")
                },
                IconName.Pencil,
                listOf("picture", "change"),
            ),
        )

    override val composerExtensions =
        listOf(
            ComposerExtension("images.chip", ComposerSlot.Below, ImageChip, order = 20),
            ComposerExtension("images.button", ComposerSlot.Trailing, ImageButton, order = 20),
            ComposerExtension("images.note", ComposerSlot.Above, ImageNote, order = 20),
        )

    override val messageImages: MessageImagesRenderer = MessageImageGallery

    private var unsubscribe: (() -> Unit)? = null

    override fun onSessionStart(user: SessionUser) {
        ImagesStore.reset()
        unsubscribe?.invoke()
        // A reply that brings images (generated in a chat) adds to "Your images".
        unsubscribe =
            Socket.onEvent { call ->
                if (call.type == "files" || call.type == "chat:message:files") ImagesSignal.bump()
            }
    }

    override fun onSessionEnd() {
        unsubscribe?.invoke()
        unsubscribe = null
        ImagesStore.reset()
    }
}

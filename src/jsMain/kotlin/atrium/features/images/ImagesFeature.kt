package atrium.features.images

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.ReplyImagesView
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.seams.ComposerSlot
import atrium.core.server.ImageMode
import atrium.core.server.Me
import atrium.core.ui.IconName

/** Creating or editing is available to [me] (feature on and permission held). */
private fun usable(me: Me): Boolean =
    ImagesLogic.availability(me.features, me.permissions, edit = false) == Availability.On ||
        ImagesLogic.availability(me.features, me.permissions, edit = true) == Availability.On

/**
 * Feature `images`: image creation on Atrium API v1. The `/images` page (create and edit as background jobs followed
 * through `image_job.changed`, "Latest images", "Your images"), the composer's "Create image" switch
 * (`features.imageGeneration`; with a picture attached the server edits it), and how images in replies are shown
 * (tiles with download and copy, a viewer, a placeholder for deleted ones).
 */
object ImagesFeature : Feature {
    override val id = "images"
    override val usesServerApi = true

    override val routes =
        listOf(RouteDef("/images", "Images", ImagesPage))

    override val sidebarEntries =
        listOf(SidebarEntry("images", "Images", IconName.Image, "/images", SidebarSection.Main, order = 30, show = ::usable))

    override val commands =
        listOf(
            Command(
                "images.create",
                "Create an image",
                {
                    ImagesDraftStore.update { it.copy(tab = ImageMode.Generate) }
                    Nav.go("/images")
                },
                IconName.Image,
                listOf("picture", "draw", "generate"),
                feature = ImagesLogic.FEATURE_GENERATE,
                permission = ImagesLogic.PERM_GENERATE,
            ),
            Command(
                "images.edit",
                "Edit an image",
                {
                    ImagesDraftStore.update { it.copy(tab = ImageMode.Edit) }
                    Nav.go("/images")
                },
                IconName.Pencil,
                listOf("picture", "change"),
                feature = ImagesLogic.FEATURE_EDIT,
                permission = ImagesLogic.PERM_EDIT,
            ),
        )

    override val draftExtensions =
        listOf(
            DraftExtension("images.chip", ComposerSlot.Below, ImageChip, order = 20),
            DraftExtension("images.button", ComposerSlot.Trailing, ImageButton, order = 20),
            DraftExtension("images.note", ComposerSlot.Above, ImageNote, order = 20),
        )

    override val replyImages: ReplyImagesView = ReplyImages

    private var unsubscribe: List<() -> Unit> = emptyList()

    override fun onSignedIn(me: Me) {
        reset()
        unsubscribe =
            listOf(
                Realtime.on(RealtimeEvents.ImageJobChanged) { data, _ -> ImageJobs.onEvent(data) },
                Realtime.onReconnect { ImageJobs.refresh() },
            )
    }

    override fun onSignedOut() = reset()

    private fun reset() {
        unsubscribe.forEach { it() }
        unsubscribe = emptyList()
        ImageJobs.reset()
        ImagesDraftStore.reset()
        ImagesConfigStore.reset()
        ImagesGallery.set(atrium.core.server.PagerState())
    }
}

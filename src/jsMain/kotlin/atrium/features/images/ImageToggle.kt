package atrium.features.images

import atrium.app.Seams
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.seams.ComposerExtensionProps
import atrium.core.seams.ComposerPlacement
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Tag
import atrium.core.ui.cx
import atrium.core.ui.role
import react.FC
import react.dom.html.ReactHTML.div
import react.useEffect

/** Whether the composer should offer the image toggle now (server, permission, model). */
private fun useOffered(): Boolean {
    val config = useStore(Config)
    val user = useStore(Session).user
    useStore(Models)
    val chatModels = useStoreSelect(Seams.chatStore.state) { it.models }
    val model = Models.byId(chatModels.firstOrNull() ?: Models.defaultIds().firstOrNull())
    return ImagesLogic.toggleOffered(config, user, model)
}

/** The centred composer's "Create image" chip (under the box, with the other tool chips). */
val ImageChip =
    FC<ComposerExtensionProps>("ImageChip") { props ->
        val offered = useOffered()
        val on = useStoreSelect(props.controller) { ImagesLogic.FEATURE in it.options.features }
        if (!offered || props.placement != ComposerPlacement.Centered) return@FC
        Chip {
            label = "Create image"
            icon = IconName.Image
            pressed = on
            testId = "images-toggle"
            onClick = { props.controller.toggleFeature(ImagesLogic.FEATURE) }
        }
    }

/** The docked composer's image switch (an icon button before send). */
val ImageButton =
    FC<ComposerExtensionProps>("ImageButton") { props ->
        val offered = useOffered()
        val on = useStoreSelect(props.controller) { ImagesLogic.FEATURE in it.options.features }
        if (!offered || props.placement != ComposerPlacement.Docked) return@FC
        IconButton {
            icon = IconName.Image
            label = if (on) "Image creation on" else "Create an image"
            pressed = on
            extraClass = "images-composer-btn"
            testId = "images-toggle"
            disabled = props.streaming
            onClick = { props.controller.toggleFeature(ImagesLogic.FEATURE) }
        }
    }

/** Above the box while the toggle is on: says whether the reply will draw a new image or edit the attached one. */
val ImageNote =
    FC<ComposerExtensionProps>("ImageNote") { props ->
        val offered = useOffered()
        val state = useStore(props.controller)
        val on = ImagesLogic.FEATURE in state.options.features
        val chatHasImages = useStoreSelect(Seams.chatStore.state) { st -> ImagesLogic.hasImages(st.messages) }
        // Drop the flag when images stop being offered (another model, the server switched them off). This slot
        // renders in both placements, so the check lives here.
        useEffect(offered, on) {
            if (!offered && on) props.controller.setFeature(ImagesLogic.FEATURE, false)
        }
        if (!offered || !on) return@FC
        val editing = ImagesLogic.editsAttachment(state.files)
        div {
            className = cx("images-composer-note")
            role = role("status")
            asDynamic()["data-testid"] = "images-note"
            Tag {
                icon = if (editing) IconName.Pencil else IconName.Image
                +(if (editing) "Edit image" else "Create image")
            }
            div {
                className = cx("images-composer-note-text")
                +(
                    when {
                        editing -> "The attached image will be changed as your message describes."
                        chatHasImages -> "Your message will draw a new image, or change the last one here if editing is on."
                        else -> "Your message will be turned into an image. Attach a picture to change it instead."
                    }
                )
            }
            IconButton {
                icon = IconName.Close
                label = "Turn image creation off"
                size = atrium.core.ui.ButtonSize.Sm
                testId = "images-note-off"
                onClick = { props.controller.setFeature(ImagesLogic.FEATURE, false) }
            }
        }
    }

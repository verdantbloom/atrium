package atrium.features.images

import atrium.app.Seams
import atrium.core.conversation.ComposerPlacement
import atrium.core.conversation.DraftExtensionProps
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.ButtonSize
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import atrium.core.ui.role
import react.FC
import react.dom.html.ReactHTML.div
import react.useEffect

/**
 * Whether the composer offers "Create image" now: the `image_generation` feature and permission, and a model that
 * doesn't say it can't (capability `imageGeneration`).
 */
private fun useOffered(): Boolean {
    val me = useStore(Auth).me
    useStore(ModelCatalog)
    val chatModels = useStoreSelect(Seams.conversationStore.state) { it.models }
    val modelId = chatModels.firstOrNull() ?: ModelCatalog.defaultIds().firstOrNull()
    val model = ModelCatalog.byId(modelId)
    return ImagesLogic.availability(me?.features, me?.permissions, edit = false) == Availability.On &&
        model?.capabilities?.imageGeneration != false
}

private fun toggle(props: DraftExtensionProps) {
    props.controller.setFeatures { it.copy(imageGeneration = if (it.imageGeneration == true) null else true) }
}

/** The centred composer's "Create image" chip (under the box, with the other switches). */
val ImageChip =
    FC<DraftExtensionProps>("ImageChip") { props ->
        val offered = useOffered()
        val on = useStoreSelect(props.controller) { it.features.imageGeneration == true }
        if (!offered || props.placement != ComposerPlacement.Centered) return@FC
        Chip {
            label = "Create image"
            icon = IconName.Image
            pressed = on
            testId = "images-toggle"
            onClick = { toggle(props) }
        }
    }

/** The docked composer's image switch (an icon button before send). */
val ImageButton =
    FC<DraftExtensionProps>("ImageButton") { props ->
        val offered = useOffered()
        val on = useStoreSelect(props.controller) { it.features.imageGeneration == true }
        if (!offered || props.placement != ComposerPlacement.Docked) return@FC
        IconButton {
            icon = IconName.Image
            label = "Create image"
            pressed = on
            extraClass = "images-composer-btn"
            testId = "images-toggle"
            disabled = props.streaming
            onClick = { toggle(props) }
        }
    }

/** Above the box while "Create image" is on: says whether the reply draws a new picture or changes the attached one. */
val ImageNote =
    FC<DraftExtensionProps>("ImageNote") { props ->
        val offered = useOffered()
        val me = useStore(Auth).me
        val draft = useStore(props.controller)
        val on = draft.features.imageGeneration == true
        // Drop the switch when images stop being offered (another model, the server switched them off). This slot
        // renders in both placements, so the check lives here.
        useEffect(offered, on) {
            if (!offered && on) props.controller.setFeatures { it.copy(imageGeneration = null) }
        }
        if (!offered || !on) return@FC
        val editing = draft.attachments.any { it.isImage }
        val canEdit = ImagesLogic.availability(me?.features, me?.permissions, edit = true) == Availability.On
        div {
            className = cx("images-composer-note")
            role = role("status")
            asDynamic()["data-testid"] = "images-note"
            Tag {
                icon = if (editing) IconName.Pencil else IconName.Image
                tone = if (editing && !canEdit) TagTone.Warn else null
                +(if (editing) "Edit image" else "Create image")
            }
            div {
                className = cx("images-composer-note-text")
                +(
                    when {
                        editing && !canEdit -> "You can't edit images. Remove the picture to create a new one instead."
                        editing -> "The attached picture will be changed as your message describes."
                        else -> "Your message will be turned into a picture. Attach one to change it instead."
                    }
                )
            }
            IconButton {
                icon = IconName.Close
                label = "Turn image creation off"
                size = ButtonSize.Sm
                testId = "images-note-off"
                onClick = { props.controller.setFeatures { it.copy(imageGeneration = null) } }
            }
        }
    }

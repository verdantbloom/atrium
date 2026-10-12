package atrium.features.images

import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.nav.Nav
import atrium.core.seams.MessageImage
import atrium.core.seams.MessageImagesProps
import atrium.core.seams.MessageImagesRenderer
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.figcaption
import react.dom.html.ReactHTML.figure
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

external interface ImageTileProps : Props {
    var image: MessageImage
    var index: Int

    /** The prompt it was made from (shown under the picture and used for the download name). */
    var prompt: String?
    var onOpen: () -> Unit

    /** Start editing this image (the images page). */
    var onEdit: (() -> Unit)?
    var onDelete: (() -> Unit)?
}

/** A thumbnail that opens the viewer, with download and copy (and edit/delete where given) under it. */
val ImageTile =
    FC<ImageTileProps>("ImageTile") { props ->
        val image = props.image
        val fallback = image.name ?: "Image ${props.index + 1}"
        div {
            className = cx("images-tile")
            asDynamic()["data-testid"] = "images-tile"
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("images-tile-open")
                ariaLabel = "Open ${props.prompt ?: fallback}"
                asDynamic()["data-testid"] = "images-open"
                onClick = { props.onOpen() }
                img {
                    className = cx("images-tile-img")
                    src = image.url
                    alt = props.prompt ?: fallback
                    asDynamic().loading = "lazy"
                }
            }
            props.prompt?.let { text ->
                p {
                    className = cx("images-tile-prompt")
                    title = text
                    +text
                }
            }
            div {
                className = cx("images-tile-actions")
                IconButton {
                    icon = IconName.Download
                    label = "Download"
                    size = ButtonSize.Sm
                    testId = "images-download"
                    onClick = { AppScope.launch { ImageActions.download(image.url, ImagesLogic.downloadName(props.prompt, props.index)) } }
                }
                IconButton {
                    icon = IconName.Copy
                    label = "Copy image"
                    size = ButtonSize.Sm
                    testId = "images-copy"
                    onClick = { AppScope.launch { ImageActions.copy(image.url) } }
                }
                props.onEdit?.let { edit ->
                    IconButton {
                        icon = IconName.Pencil
                        label = "Edit image"
                        size = ButtonSize.Sm
                        testId = "images-edit"
                        onClick = { edit() }
                    }
                }
                props.onDelete?.let { delete ->
                    IconButton {
                        icon = IconName.Trash
                        label = "Delete image"
                        size = ButtonSize.Sm
                        testId = "images-delete"
                        extraClass = "images-danger"
                        onClick = { delete() }
                    }
                }
            }
        }
    }

external interface ImageViewerProps : Props {
    var images: List<MessageImage>

    /** The image shown; null = closed. */
    var index: Int?
    var onIndex: (Int) -> Unit
    var onClose: () -> Unit

    /** Prompts by image (same order), when known. */
    var prompts: List<String?>?
}

/** The lightbox: one image at full size, arrows (and ← →) to move, download, copy, open in a tab, edit. */
val ImageViewer =
    FC<ImageViewerProps>("ImageViewer") { props ->
        val user = useStore(Session).user
        val config = useStore(Config)
        val count = props.images.size
        val index = props.index?.coerceIn(0, (count - 1).coerceAtLeast(0))
        val open = index != null && count > 0

        useEffect(open, index, count) {
            if (!open || count < 2) return@useEffect
            listenDocument("keydown") { e ->
                val tag = (e.target?.tagName as? String)?.lowercase()
                if (tag == "input" || tag == "textarea" || tag == "select") return@listenDocument
                when (e.key) {
                    "ArrowRight" -> props.onIndex(ImagesLogic.step(index, 1, count))
                    "ArrowLeft" -> props.onIndex(ImagesLogic.step(index, -1, count))
                }
            }
        }

        if (!open) return@FC
        val image = props.images[index]
        val prompt = props.prompts?.getOrNull(index)
        val canEdit = ImagesLogic.availability(config, user) == Availability.On
        Modal {
            this.open = true
            title = if (count > 1) "Image ${index + 1} of $count" else "Image"
            wide = true
            testId = "images-viewer"
            onClose = props.onClose
            figure {
                className = cx("images-viewer")
                div {
                    className = cx("images-viewer-stage")
                    if (count > 1) {
                        IconButton {
                            icon = IconName.Left
                            label = "Previous image"
                            extraClass = "images-viewer-nav"
                            testId = "images-viewer-prev"
                            onClick = { props.onIndex(ImagesLogic.step(index, -1, count)) }
                        }
                    }
                    img {
                        key = react.Key(image.url)
                        className = cx("images-viewer-img")
                        src = image.url
                        alt = prompt ?: image.name ?: "Image ${index + 1}"
                        asDynamic()["data-testid"] = "images-viewer-img"
                    }
                    if (count > 1) {
                        IconButton {
                            icon = IconName.Right
                            label = "Next image"
                            extraClass = "images-viewer-nav"
                            testId = "images-viewer-next"
                            onClick = { props.onIndex(ImagesLogic.step(index, 1, count)) }
                        }
                    }
                }
                (prompt ?: image.name)?.let { caption ->
                    figcaption {
                        className = cx("images-viewer-caption")
                        +caption
                    }
                }
                div {
                    className = cx("images-viewer-actions")
                    Button {
                        variant = ButtonVariant.Ghost
                        icon = IconName.External
                        testId = "images-viewer-open"
                        onClick = { ImageActions.open(image.url) }
                        +"Open in new tab"
                    }
                    if (canEdit) {
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Pencil
                            testId = "images-viewer-edit"
                            onClick = {
                                ImagesStore.startEdit(image.copy(name = prompt ?: image.name))
                                props.onClose()
                                Nav.go("/images")
                            }
                            +"Edit"
                        }
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Copy
                        testId = "images-viewer-copy"
                        onClick = { AppScope.launch { ImageActions.copy(image.url) } }
                        +"Copy"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Download
                        testId = "images-viewer-download"
                        onClick = { AppScope.launch { ImageActions.download(image.url, ImagesLogic.downloadName(prompt, index)) } }
                        +"Download"
                    }
                }
            }
        }
    }

/** The `messageImages` seam: a reply's images as tiles that open the viewer. */
val MessageImageGallery: MessageImagesRenderer =
    FC("MessageImageGallery") { props: MessageImagesProps ->
        val (open, setOpen) = useState<Int?>(null)
        val images = props.images
        if (images.isEmpty()) return@FC
        ul {
            className = cx("images-gallery", "images-gallery--message")
            ariaLabel = if (images.size == 1) "Image" else "${images.size} images"
            for ((i, image) in images.withIndex()) {
                li {
                    key = react.Key("${image.url}-$i")
                    className = cx("images-gallery-item")
                    ImageTile {
                        this.image = image
                        index = i
                        onOpen = { setOpen(i) }
                    }
                }
            }
        }
        ImageViewer {
            this.images = images
            index = open
            onIndex = { setOpen(it) }
            onClose = { setOpen(null) }
        }
    }

package atrium.features.images

import atrium.core.conversation.ReplyImagesProps
import atrium.core.conversation.ReplyImagesView
import atrium.core.server.Image
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
import atrium.core.ui.role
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
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

/** An image as tiles and the viewer show it: a stored file, and what is known about how it was made. */
data class ShownImage(
    val url: String,
    /** The description it was made from. */
    val prompt: String? = null,
    /** The description actually sent, when the server or the engine rewrote it. */
    val revisedPrompt: String? = null,
    val mediaType: String? = null,
    /** The gallery record, when it is one of my images (edit, delete). */
    val image: Image? = null,
    /** A file name, used for the alt text when there is no prompt. */
    val name: String? = null,
) {
    val label: String? get() = prompt ?: name

    companion object {
        fun of(image: Image) = ShownImage(image.contentUrl, image.prompt, image.revisedPrompt, image.mediaType, image)
    }
}

external interface ImageTileProps : Props {
    var item: ShownImage
    var index: Int
    var onOpen: () -> Unit

    /** Start editing this image (my images). */
    var onEdit: (() -> Unit)?
    var onDelete: (() -> Unit)?

    /** The prompt is shown elsewhere (a job's heading): leave it out under the picture. */
    var hidePrompt: Boolean?
}

/** A thumbnail that opens the viewer, with download and copy (and edit / delete where given) under it. */
val ImageTile =
    FC<ImageTileProps>("ImageTile") { props ->
        val item = props.item
        val (broken, setBroken) = useState(false)
        val altText = item.label ?: "Image ${props.index + 1}"
        div {
            className = cx("images-tile", "images-tile--broken".takeIf { broken })
            asDynamic()["data-testid"] = "images-tile"
            if (broken) {
                // Deleted (the content answers 404): a placeholder instead of a broken picture.
                div {
                    className = cx("images-tile-gone")
                    role = role("img")
                    ariaLabel = "Image deleted"
                    asDynamic()["data-testid"] = "images-gone"
                    Icon { name = IconName.Image }
                    span { +"Image deleted" }
                }
            } else {
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("images-tile-open")
                    ariaLabel = "Open image: $altText"
                    asDynamic()["data-testid"] = "images-open"
                    onClick = { props.onOpen() }
                    img {
                        className = cx("images-tile-img")
                        src = item.url
                        alt = altText
                        asDynamic().loading = "lazy"
                        onError = { setBroken(true) }
                    }
                }
            }
            item.prompt?.takeIf { props.hidePrompt != true }?.let { text ->
                p {
                    className = cx("images-tile-prompt")
                    title = text
                    +text
                }
            }
            item.revisedPrompt?.takeIf { it != item.prompt }?.let { text ->
                p {
                    className = cx("images-tile-revised")
                    title = text
                    asDynamic()["data-testid"] = "images-revised"
                    span {
                        className = cx("images-tile-revised-label")
                        +"Sent as: "
                    }
                    +text
                }
            }
            if (!broken) {
                div {
                    className = cx("images-tile-actions")
                    IconButton {
                        icon = IconName.Download
                        label = "Download"
                        size = ButtonSize.Sm
                        testId = "images-download"
                        onClick = {
                            AppScope.launch {
                                ImageActions.download(
                                    item.url,
                                    ImagesLogic.downloadName(item.prompt, props.index, item.mediaType),
                                )
                            }
                        }
                    }
                    IconButton {
                        icon = IconName.Copy
                        label = "Copy image"
                        size = ButtonSize.Sm
                        testId = "images-copy"
                        onClick = { AppScope.launch { ImageActions.copy(item.url) } }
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
    }

external interface ImageViewerProps : Props {
    var items: List<ShownImage>

    /** The image shown; null = closed. */
    var index: Int?
    var onIndex: (Int) -> Unit
    var onClose: () -> Unit

    /** Edit the image shown (only offered for my images while editing is available). */
    var onEdit: ((ShownImage) -> Unit)?
}

/** The lightbox: one image at full size, arrows (and ← →) to move, download, copy, open in a tab, edit. */
val ImageViewer =
    FC<ImageViewerProps>("ImageViewer") { props ->
        val count = props.items.size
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
        val item = props.items[index]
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
                        key = react.Key(item.url)
                        className = cx("images-viewer-img")
                        src = item.url
                        alt = item.label ?: "Image ${index + 1}"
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
                if (item.prompt != null || item.revisedPrompt != null) {
                    figcaption {
                        className = cx("images-viewer-caption")
                        item.prompt?.let { p { +it } }
                        item.revisedPrompt?.takeIf { it != item.prompt }?.let { text ->
                            p {
                                className = cx("images-viewer-revised")
                                asDynamic()["data-testid"] = "images-viewer-revised"
                                span {
                                    className = cx("images-tile-revised-label")
                                    +"Sent as: "
                                }
                                +text
                            }
                        }
                    }
                }
                div {
                    className = cx("images-viewer-actions")
                    Button {
                        variant = ButtonVariant.Ghost
                        icon = IconName.External
                        testId = "images-viewer-open"
                        onClick = { ImageActions.open(item.url) }
                        +"Open in new tab"
                    }
                    val edit = props.onEdit
                    if (edit != null && item.image != null) {
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Pencil
                            testId = "images-viewer-edit"
                            onClick = { edit(item) }
                            +"Edit"
                        }
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Copy
                        testId = "images-viewer-copy"
                        onClick = { AppScope.launch { ImageActions.copy(item.url) } }
                        +"Copy"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Download
                        testId = "images-viewer-download"
                        onClick = {
                            AppScope.launch {
                                ImageActions.download(
                                    item.url,
                                    ImagesLogic.downloadName(item.prompt, index, item.mediaType),
                                )
                            }
                        }
                        +"Download"
                    }
                }
            }
        }
    }

/** The `replyImages` seam: a reply's images as tiles (download, copy) that open the viewer; deleted ones as a placeholder. */
val ReplyImages: ReplyImagesView =
    FC("ReplyImages") { props: ReplyImagesProps ->
        val (open, setOpen) = useState<Int?>(null)
        val items = props.images.map { ShownImage(it.url, name = it.name) }
        if (items.isEmpty()) return@FC
        ul {
            className = cx("images-gallery", "images-gallery--message")
            ariaLabel = if (items.size == 1) "Image" else "${items.size} images"
            asDynamic()["data-testid"] = "reply-images"
            for ((i, item) in items.withIndex()) {
                li {
                    key = react.Key("${item.url}-$i")
                    className = cx("images-gallery-item")
                    ImageTile {
                        this.item = item
                        index = i
                        onOpen = { setOpen(i) }
                    }
                }
            }
        }
        ImageViewer {
            this.items = items
            index = open
            onIndex = { setOpen(it) }
            onClose = { setOpen(null) }
        }
    }

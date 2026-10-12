package atrium.core.seams

import atrium.core.api.ChatMessage
import react.FC
import react.Props

/** One image of a message (an attachment or a generated image), already checked to be safe to load. */
data class MessageImage(
    val url: String,
    /** File name or alt text, if known. */
    val name: String? = null,
    /** Server file id, when the image is a stored file (`/api/v1/files/<id>/content`). */
    val fileId: String? = null,
)

/**
 * SEAM: how the images of a message are drawn (thumbnails, open in a viewer, download, copy). Implemented by the
 * `images` feature (`Feature.messageImages`); the message renderer calls `Seams.messageImages` when one is
 * registered and draws plain `<img>` tags otherwise.
 */
external interface MessageImagesProps : Props {
    var images: List<MessageImage>
    var message: ChatMessage
}

typealias MessageImagesRenderer = FC<MessageImagesProps>

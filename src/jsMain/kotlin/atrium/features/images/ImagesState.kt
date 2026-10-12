package atrium.features.images

import atrium.core.seams.MessageImage
import atrium.core.state.Store

enum class ImagesMode { Create, Edit }

/** The images page's draft; kept while the person goes elsewhere (and filled by "Edit" from a chat image). */
data class ImagesDraft(
    val mode: ImagesMode = ImagesMode.Create,
    val prompt: String = "",
    val size: String = "",
    val count: Int = 1,
    val leaveOut: String = "",
    val editPrompt: String = "",
    /** The image to edit: a stored image or a local file read as a data URL. */
    val source: MessageImage? = null,
    /** The latest results, newest request first. */
    val latest: List<MessageImage> = emptyList(),
    /** The prompt the latest results came from. */
    val latestPrompt: String? = null,
)

object ImagesStore : Store<ImagesDraft>(ImagesDraft()) {
    /** Start editing [image] on the images page. */
    fun startEdit(image: MessageImage) = update { it.copy(mode = ImagesMode.Edit, source = image) }

    fun reset() = set(ImagesDraft())
}

/** Bumped when images may have been added or removed elsewhere (a chat reply, another tab): galleries reload. */
object ImagesSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

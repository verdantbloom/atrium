package atrium.features.settingsaccount

import atrium.core.js.browser
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

// Browser file plumbing for the settings screens: preparing a profile picture before it is uploaded.

/** A picked image is too big or not an image (the message is shown to the user). */
class ImageProblem(
    message: String,
) : Exception(message)

/** The server's upload limit (features/auth.md rule 22) and the side of the square we send. */
const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
private const val MAX_DECODE_BYTES = 25 * 1024 * 1024
const val PROFILE_IMAGE_SIZE = 512

/**
 * A square profile picture from a picked image file: centre-cropped and scaled to [PROFILE_IMAGE_SIZE] px, as a WebP
 * (or PNG) `Blob`. The server crops and scales again to 256 px and strips metadata; cropping here keeps uploads small
 * and shows the user what they get.
 */
suspend fun profileImageBlob(file: dynamic): dynamic {
    val type = (file.type as? String).orEmpty()
    if (!type.startsWith("image/")) throw ImageProblem("Choose an image file (PNG, JPEG, GIF or WebP).")
    if ((file.size as Number).toDouble() > MAX_DECODE_BYTES) throw ImageProblem("That image is too large. Choose one under 25 MB.")
    val url = browser.URL.createObjectURL(file)
    try {
        val img = loadImage(url as String)
        val w = (img.naturalWidth as Number).toInt()
        val h = (img.naturalHeight as Number).toInt()
        if (w <= 0 || h <= 0) throw ImageProblem("This image can't be read.")
        val crop = cropSquare(w, h)
        val side = minOf(PROFILE_IMAGE_SIZE, crop.side)
        val canvas = browser.document.createElement("canvas")
        canvas.width = side
        canvas.height = side
        val ctx = canvas.getContext("2d")
        ctx.imageSmoothingQuality = "high"
        ctx.drawImage(img, crop.x, crop.y, crop.side, crop.side, 0, 0, side, side)
        val blob = toBlob(canvas, "image/webp") ?: toBlob(canvas, "image/png") ?: throw ImageProblem("This image can't be read.")
        if ((blob.size as Number).toDouble() > MAX_AVATAR_BYTES) throw ImageProblem("That image is too large. Choose one under 5 MB.")
        return blob
    } finally {
        browser.URL.revokeObjectURL(url)
    }
}

/** The centred square of a [width] × [height] image. */
data class SquareCrop(
    val x: Int,
    val y: Int,
    val side: Int,
)

fun cropSquare(
    width: Int,
    height: Int,
): SquareCrop {
    val side = minOf(width, height)
    return SquareCrop(max(0, ((width - side) / 2.0).roundToInt()), max(0, ((height - side) / 2.0).roundToInt()), side)
}

private suspend fun toBlob(
    canvas: dynamic,
    type: String,
): dynamic =
    suspendCancellableCoroutine { cont ->
        canvas.toBlob({ b: dynamic -> cont.resume(if (b != null && b.type == type) b else null) }, type, 0.9)
    }

private suspend fun loadImage(url: String): dynamic =
    suspendCancellableCoroutine { cont ->
        val img = js("new Image()")
        img.onload = { cont.resume(img) }
        img.onerror = { cont.resumeWithException(ImageProblem("This image can't be read. Try a PNG or JPEG file.")) }
        img.src = url
    }

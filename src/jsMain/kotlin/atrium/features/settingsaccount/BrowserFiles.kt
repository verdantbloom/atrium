package atrium.features.settingsaccount

import atrium.core.js.browser
import kotlinx.coroutines.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.Promise
import kotlin.math.max
import kotlin.math.roundToInt

// Browser file plumbing for the settings screens: downloads, reading picked files, resizing a profile picture.

/** Save [text] as a file named [fileName] (a download). */
fun downloadText(
    fileName: String,
    text: String,
    type: String = "application/json",
) {
    val document = browser.document
    val blob = js("new Blob([text], { type: type })")
    val url = browser.URL.createObjectURL(blob)
    val a = document.createElement("a")
    a.href = url
    a.download = fileName
    a.style.display = "none"
    document.body.appendChild(a)
    a.click()
    a.remove()
    browser.setTimeout({ browser.URL.revokeObjectURL(url) }, 1000)
}

/** The text of a picked `File`. */
suspend fun readText(file: dynamic): String = file.text().unsafeCast<Promise<String>>().await()

/** A picked image is too big or not an image (the message is shown to the user). */
class ImageProblem(
    message: String,
) : Exception(message)

/** Largest file we try to decode, and the stored picture's side in pixels. */
private const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
const val PROFILE_IMAGE_SIZE = 256

/**
 * A square profile picture from a picked image file: centre-cropped and scaled to [PROFILE_IMAGE_SIZE] px, as a
 * `data:image/webp` (or PNG) URL small enough to store on the user.
 */
suspend fun profileImageDataUrl(file: dynamic): String {
    val type = (file.type as? String).orEmpty()
    if (!type.startsWith("image/")) throw ImageProblem("Choose an image file (PNG, JPEG, GIF or WebP).")
    if ((file.size as Number).toDouble() > MAX_IMAGE_BYTES) throw ImageProblem("That image is too large. Choose one under 15 MB.")
    val url = browser.URL.createObjectURL(file)
    try {
        val img = loadImage(url as String)
        val w = (img.naturalWidth as Number).toInt()
        val h = (img.naturalHeight as Number).toInt()
        if (w <= 0 || h <= 0) throw ImageProblem("This image can't be read.")
        val crop = cropSquare(w, h)
        val canvas = browser.document.createElement("canvas")
        canvas.width = PROFILE_IMAGE_SIZE
        canvas.height = PROFILE_IMAGE_SIZE
        val ctx = canvas.getContext("2d")
        ctx.imageSmoothingQuality = "high"
        ctx.drawImage(img, crop.x, crop.y, crop.side, crop.side, 0, 0, PROFILE_IMAGE_SIZE, PROFILE_IMAGE_SIZE)
        val webp = canvas.toDataURL("image/webp", 0.9) as String
        return if (webp.startsWith("data:image/webp")) webp else canvas.toDataURL("image/png") as String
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

private suspend fun loadImage(url: String): dynamic =
    suspendCancellableCoroutine { cont ->
        val img = js("new Image()")
        img.onload = { cont.resume(img) }
        img.onerror = { cont.resumeWithException(ImageProblem("This image can't be read. Try a PNG or JPEG file.")) }
        img.src = url
    }

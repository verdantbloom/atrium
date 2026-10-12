package atrium.features.workspacemodels

import atrium.core.js.browser
import kotlinx.coroutines.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.Promise

// Browser file plumbing for the models screens: JSON downloads, reading a picked file, a model picture.

/** Save [text] as a download named [fileName]. */
fun downloadJson(
    fileName: String,
    text: String,
) {
    val document = browser.document
    val blob = js("new Blob([text], { type: 'application/json' })")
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
suspend fun readFileText(file: dynamic): String = file.text().unsafeCast<Promise<String>>().await()

/** A picked picture can't be used (the message is shown to the user). */
class PictureProblem(
    message: String,
) : Exception(message)

private const val MAX_PICTURE_BYTES = 15 * 1024 * 1024

/** Side of the stored picture in pixels. */
const val PICTURE_SIZE = 256

/** A picked image, centre-cropped to a square and scaled to [PICTURE_SIZE] px, as a `data:` URL (WebP, else PNG). */
suspend fun pictureDataUrl(file: dynamic): String {
    val type = (file.type as? String).orEmpty()
    if (!type.startsWith("image/")) throw PictureProblem("Choose an image file (PNG, JPEG, GIF or WebP).")
    if ((file.size as Number).toDouble() > MAX_PICTURE_BYTES) throw PictureProblem("That image is too large. Choose one under 15 MB.")
    val url = browser.URL.createObjectURL(file) as String
    try {
        val img = loadImage(url)
        val w = (img.naturalWidth as Number).toInt()
        val h = (img.naturalHeight as Number).toInt()
        if (w <= 0 || h <= 0) throw PictureProblem("This image can't be read.")
        val side = minOf(w, h)
        val canvas = browser.document.createElement("canvas")
        canvas.width = PICTURE_SIZE
        canvas.height = PICTURE_SIZE
        val ctx = canvas.getContext("2d")
        ctx.imageSmoothingQuality = "high"
        ctx.drawImage(img, (w - side) / 2, (h - side) / 2, side, side, 0, 0, PICTURE_SIZE, PICTURE_SIZE)
        val webp = canvas.toDataURL("image/webp", 0.9) as String
        return if (webp.startsWith("data:image/webp")) webp else canvas.toDataURL("image/png") as String
    } finally {
        browser.URL.revokeObjectURL(url)
    }
}

private suspend fun loadImage(url: String): dynamic =
    suspendCancellableCoroutine { cont ->
        val img = js("new Image()")
        img.onload = { cont.resume(img) }
        img.onerror = { cont.resumeWithException(PictureProblem("This image can't be read. Try a PNG or JPEG file.")) }
        img.src = url
    }

package atrium.features.images

import atrium.core.js.Clipboard
import atrium.core.js.Downloads
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlin.js.Promise

/** Download, copy and open an image stored on the server (`/api/v1/files/<id>/content`). */
object ImageActions {
    /** The image's bytes (through the API client, so a 401 ends the session as everywhere else). */
    private suspend fun blobOf(url: String): dynamic {
        val fileId = ImagesLogic.fileIdOf(url) ?: error("not a stored file: $url")
        return Server.files.getFileContent(fileId).blob()
    }

    /** Re-encode as PNG (the one image type every clipboard accepts). */
    private suspend fun pngOf(blob: dynamic): dynamic {
        if (blob.type == "image/png") return blob
        val bitmap = browser.createImageBitmap(blob).unsafeCast<Promise<dynamic>>().await()
        val canvas = browser.document.createElement("canvas")
        canvas.width = bitmap.width
        canvas.height = bitmap.height
        canvas.getContext("2d").drawImage(bitmap, 0, 0)
        return Promise<dynamic> { resolve, reject ->
            canvas.toBlob({ b: dynamic -> if (b != null) resolve(b) else reject(Error("encode")) }, "image/png")
        }.await()
    }

    /** Save the image as [name]. */
    suspend fun download(
        url: String,
        name: String,
    ) {
        try {
            Downloads.blob(name, blobOf(url))
        } catch (e: ApiProblem) {
            toast(if (e.isNotFound) "This image was deleted." else "Couldn't download the image: ${e.text}", ToastKind.Error)
        }
    }

    /** Copy the picture itself; where the browser can't, copy its address instead. */
    suspend fun copy(url: String) {
        val clipboard = browser.navigator.clipboard
        val canWriteImages =
            clipboard != null && clipboard != undefined && clipboard.write != undefined && browser.ClipboardItem != undefined
        if (canWriteImages) {
            try {
                val png = pngOf(blobOf(url))
                val item = js("new ClipboardItem({'image/png': png})")
                clipboard.write(arrayOf(item)).unsafeCast<Promise<Any?>>().await()
                toast("Image copied", ToastKind.Ok)
                return
            } catch (e: ApiProblem) {
                if (e.isNotFound) {
                    toast("This image was deleted.", ToastKind.Error)
                    return
                }
            } catch (_: Throwable) {
                // copy the link below
            }
        }
        copyLink(url)
    }

    /** Copy the image's absolute address. */
    suspend fun copyLink(url: String) {
        val absolute = if (url.startsWith("/")) browser.location.origin.unsafeCast<String>() + url else url
        if (Clipboard.copy(absolute)) {
            toast("Image link copied", ToastKind.Ok)
        } else {
            toast("Couldn't copy. Open the image and copy it from there.", ToastKind.Error)
        }
    }

    /** Open the image in a new tab. */
    fun open(url: String) {
        browser.open(url, "_blank", "noopener")
    }
}

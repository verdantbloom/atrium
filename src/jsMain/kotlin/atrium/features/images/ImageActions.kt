package atrium.features.images

import atrium.core.api.Api
import atrium.core.js.browser
import atrium.core.js.fetch
import atrium.core.js.setTimeout
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlin.js.Promise

/** Download, copy and open an image (a same-origin file URL, a `data:` URL or a web link). */
object ImageActions {
    private fun sameOrigin(url: String): Boolean = url.startsWith("/") && !url.startsWith("//")

    /** The image's bytes. Stored files go through the API client (with the token); other URLs are fetched directly. */
    private suspend fun blobOf(url: String): dynamic {
        val response = if (sameOrigin(url)) Api.send("GET", url, accept = "image/*") else fetch(url).await()
        if (!response.ok) error("HTTP ${response.status}")
        return response.blob().await()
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

    /** Save the image as [name]. Falls back to opening it when its bytes can't be read (a web image without CORS). */
    suspend fun download(
        url: String,
        name: String,
    ) {
        val href =
            try {
                browser.URL.createObjectURL(blobOf(url))
            } catch (_: Throwable) {
                null
            }
        val a = browser.document.createElement("a")
        a.href = href ?: url
        if (href != null) a.download = name else a.target = "_blank"
        a.rel = "noopener"
        a.style.display = "none"
        browser.document.body.appendChild(a)
        a.click()
        browser.document.body.removeChild(a)
        if (href != null) {
            setTimeout({ browser.URL.revokeObjectURL(href) }, 4000)
        } else {
            toast("Opened the image in a new tab. Save it from there.", ToastKind.Info)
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
            } catch (_: Throwable) {
                // copy the link below
            }
        }
        copyLink(url)
    }

    /** Copy the image's absolute address. */
    suspend fun copyLink(url: String) {
        val absolute = if (sameOrigin(url)) browser.location.origin.unsafeCast<String>() + url else url
        val ok =
            try {
                clipboard().writeText(absolute).unsafeCast<Promise<Any?>>().await()
                true
            } catch (_: Throwable) {
                false
            }
        if (ok) {
            toast(
                "Image link copied",
                ToastKind.Ok,
            )
        } else {
            toast("Couldn't copy. Open the image and copy it from there.", ToastKind.Error)
        }
    }

    private fun clipboard(): dynamic = browser.navigator.clipboard ?: error("no clipboard")

    /** Open the image in a new tab. */
    fun open(url: String) {
        browser.open(url, "_blank", "noopener")
    }
}

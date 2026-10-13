package atrium.core.js

import kotlinx.coroutines.await
import kotlin.js.Promise

/** The clipboard: the async Clipboard API, falling back to a hidden textarea where it is unavailable or refused. */
object Clipboard {
    /** Copy [text]; false when the browser refused both ways. */
    suspend fun copy(text: String): Boolean {
        val clipboard = browser.navigator.clipboard
        if (clipboard != null && clipboard != undefined) {
            try {
                clipboard.writeText(text).unsafeCast<Promise<Any?>>().await()
                return true
            } catch (_: Throwable) {
                // fall back below
            }
        }
        return try {
            val doc = browser.document
            val area = doc.createElement("textarea")
            area.value = text
            area.setAttribute("readonly", "")
            area.style.position = "fixed"
            area.style.opacity = "0"
            doc.body.appendChild(area)
            area.select()
            val ok = doc.execCommand("copy") == true
            doc.body.removeChild(area)
            ok
        } catch (_: Throwable) {
            false
        }
    }
}

/** Files the browser saves (downloads). */
object Downloads {
    /** Save a `Blob` as [fileName]. */
    fun blob(
        fileName: String,
        blob: dynamic,
    ) {
        val document = browser.document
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

    /** Save [text] as [fileName] with the MIME [type]. */
    fun text(
        fileName: String,
        text: String,
        type: String = "text/plain;charset=utf-8",
    ) {
        val parts = arrayOf(text)
        val options: dynamic = js("({})")
        options.type = type
        blob(fileName, js("new Blob(parts, options)"))
    }
}

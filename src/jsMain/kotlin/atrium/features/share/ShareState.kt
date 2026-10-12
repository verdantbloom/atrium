package atrium.features.share

import atrium.core.js.browser
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import kotlinx.coroutines.await
import kotlin.js.Promise

/** The chat whose share dialog is open (null = closed). Opened by the top-bar button and the command palette. */
object ShareDialogState : Store<String?>(null) {
    fun open(chatId: String) = set(chatId)

    fun close() = set(null)
}

/**
 * Bumped after a link is created, updated or deleted in this tab, so open screens (the shared links list, the
 * dialog) reload. The server sends no socket event for shares.
 */
object ShareSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/** The chat id of an app path (`/c/<id>`), or null. */
fun chatIdOf(path: String): String? =
    path
        .removePrefix("/c/")
        .takeIf { path.startsWith("/c/") && it.isNotEmpty() && '/' !in it }

/** The page's origin (`http://host:port`). */
fun pageOrigin(): String = browser.location.origin.unsafeCast<String>()

/** Copy [text] to the clipboard (falls back to a hidden textarea where the async API is unavailable). */
suspend fun copyText(
    text: String,
    done: String = "Link copied",
) {
    val ok =
        try {
            val clipboard = browser.navigator.clipboard
            if (clipboard == null || clipboard == undefined) {
                legacyCopy(text)
            } else {
                clipboard.writeText(text).unsafeCast<Promise<Any?>>().await()
                true
            }
        } catch (_: Throwable) {
            legacyCopy(text)
        }
    if (ok) {
        Toasts.show(done, ToastKind.Ok)
    } else {
        Toasts.show("Couldn't copy. Select the link and copy it by hand.", ToastKind.Error)
    }
}

private fun legacyCopy(text: String): Boolean {
    val doc = browser.document
    val area = doc.createElement("textarea")
    area.value = text
    area.setAttribute("readonly", "")
    area.style.position = "fixed"
    area.style.opacity = "0"
    doc.body.appendChild(area)
    area.select()
    val ok =
        try {
            doc.execCommand("copy") == true
        } catch (_: Throwable) {
            false
        }
    doc.body.removeChild(area)
    return ok
}

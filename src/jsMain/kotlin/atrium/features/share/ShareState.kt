package atrium.features.share

import atrium.core.js.Clipboard
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts

/** The chat whose share dialog is open (null = closed). Opened by the top-bar button and the command palette. */
object ShareDialogState : Store<String?>(null) {
    fun open(chatId: String) = set(chatId)

    fun close() = set(null)
}

/**
 * Bumped after a link is created, updated or deleted in this tab, so open screens (the shared links list, the
 * dialog) reload. The server sends no realtime event for share links (features/sharing.md, Events).
 */
object ShareSignal : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/** The chat id of an app path (`/c/<id>`), or null. */
fun chatIdOf(path: String): String? =
    path
        .removePrefix("/c/")
        .takeIf { path.startsWith("/c/") && it.isNotEmpty() && '/' !in it }

/** Copy [text] to the clipboard (falls back to a hidden textarea where the async API is unavailable). */
suspend fun copyText(
    text: String,
    done: String = "Link copied",
) {
    val ok = Clipboard.copy(text)
    if (ok) {
        Toasts.show(done, ToastKind.Ok)
    } else {
        Toasts.show("Couldn't copy. Select the link and copy it by hand.", ToastKind.Error)
    }
}

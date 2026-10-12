package atrium.core.ui

import atrium.core.state.Store
import atrium.core.state.useStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div

enum class ToastKind(
    val css: String,
    val icon: IconName,
) {
    Ok("ui-toast--ok", IconName.Check),
    Info("ui-toast--info", IconName.Info),
    Error("ui-toast--error", IconName.Alert),
}

data class ToastItem(
    val id: Int,
    val text: String,
    val kind: ToastKind,
)

/** The toast queue. Show one with [toast]; the shell renders [ToastHost]. */
object Toasts : Store<List<ToastItem>>(emptyList()) {
    private var next = 0

    fun show(
        text: String,
        kind: ToastKind = ToastKind.Info,
        millis: Long = if (kind == ToastKind.Error) 7000 else 4000,
    ): Int {
        val item = ToastItem(++next, text, kind)
        update { (it + item).takeLast(4) }
        atrium.core.state.AppScope.launch {
            delay(millis)
            dismiss(item.id)
        }
        return item.id
    }

    fun dismiss(id: Int) = update { list -> list.filterNot { it.id == id } }
}

/** Show a short message in the corner: `toast("Saved", ToastKind.Ok)`. */
fun toast(
    text: String,
    kind: ToastKind = ToastKind.Info,
) {
    Toasts.show(text, kind)
}

/** Show an exception's message as an error toast. */
fun toastError(
    e: Throwable,
    fallback: String = "Something went wrong.",
) {
    Toasts.show(e.message?.takeIf { it.isNotBlank() } ?: fallback, ToastKind.Error)
}

/** The live region that renders [Toasts] (rendered once by the app). */
val ToastHost =
    FC<Props>("ToastHost") {
        val items = useStore(Toasts)
        div {
            className = cx("ui-toasts")
            role = role("region")
            ariaLabel = "Notifications"
            asDynamic()["aria-live"] = "polite"
            for (t in items) {
                div {
                    key = react.Key(t.id.toString())
                    className = cx("ui-toast", t.kind.css)
                    role = role(if (t.kind == ToastKind.Error) "alert" else "status")
                    asDynamic()["data-testid"] = "toast"
                    Icon { name = t.kind.icon }
                    div {
                        className = cx("ui-toast-text")
                        +t.text
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Dismiss"
                        size = ButtonSize.Sm
                        noTooltip = true
                        onClick = { Toasts.dismiss(t.id) }
                    }
                }
            }
        }
    }

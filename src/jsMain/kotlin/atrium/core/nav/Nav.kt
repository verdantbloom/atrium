package atrium.core.nav

import atrium.core.js.browser
import atrium.core.state.Store
import atrium.core.ui.cx
import react.FC
import react.PropsWithChildren
import react.PropsWithClassName
import react.dom.aria.AriaCurrent
import react.dom.html.ReactHTML.a

/** The current location: path, query string (with `?`) and hash (with `#`). */
data class Location(
    val path: String,
    val search: String = "",
    val hash: String = "",
) {
    /** A query parameter, decoded. */
    fun query(name: String): String? =
        search
            .removePrefix("?")
            .split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it[0] == name }
            ?.let { decodeURIComponent(it.getOrElse(1) { "" }.replace('+', ' ')) }
}

/**
 * Client-side navigation over the History API. [atrium.app.Router] matches [Nav] against the registered routes;
 * features navigate with [go] or render [Link]s.
 */
object Nav : Store<Location>(currentLocation()) {
    init {
        browser.addEventListener("popstate", { sync() })
    }

    /** Navigate to an app path (`/c/123`, `/settings/account?x=1`). [replace] avoids a history entry. */
    fun go(
        to: String,
        replace: Boolean = false,
    ) {
        if (replace) browser.history.replaceState(null, "", to) else browser.history.pushState(null, "", to)
        sync()
    }

    /** Re-read the browser location (after a raw `history` call). */
    fun sync() = set(currentLocation())
}

/**
 * [target] if it is a path inside this app (`/c/1?x=2#y`), else null. Use it for every path that comes from a URL or
 * storage (`?redirect=`). Rejects other origins in every spelling a browser accepts: `//host`, `/\host` (a backslash
 * counts as a slash), and tabs, newlines or other control characters, which URL parsing drops (`/<TAB>/host`).
 */
fun safeAppPath(target: String?): String? {
    val t = target ?: return null
    if (!t.startsWith("/") || t.startsWith("//")) return null
    if (t.any { it == '\\' || it.code < 0x20 || it.code == 0x7f }) return null
    return t
}

private fun currentLocation(): Location {
    val l = browser.location
    return Location(l.pathname.unsafeCast<String>(), l.search.unsafeCast<String>(), l.hash.unsafeCast<String>())
}

external interface LinkProps :
    PropsWithChildren,
    PropsWithClassName {
    var to: String
    var replace: Boolean?
    var ariaLabel: String?
    var title: String?

    /** Marks the link as the current page (`aria-current="page"`). */
    var current: Boolean?
    var onNavigate: (() -> Unit)?

    /** `data-testid` for e2e tests. */
    var testId: String?
}

/** An `<a href>` that navigates in-app on a plain click (modifier clicks open new tabs as usual). */
val Link =
    FC<LinkProps>("Link") { props ->
        a {
            href = props.to
            className = props.className ?: cx()
            props.ariaLabel?.let { ariaLabel = it }
            props.title?.let { title = it }
            props.testId?.let { asDynamic()["data-testid"] = it }
            if (props.current == true) ariaCurrent = "page".unsafeCast<AriaCurrent>()
            onClick = { e ->
                val modified = e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.asDynamic().button != 0
                if (!modified) {
                    e.preventDefault()
                    Nav.go(props.to, props.replace == true)
                    props.onNavigate?.invoke()
                }
            }
            +props.children
        }
    }

private external fun decodeURIComponent(s: String): String

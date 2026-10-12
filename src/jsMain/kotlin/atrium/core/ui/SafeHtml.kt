package atrium.core.ui

import atrium.core.js.DomPurify
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import kotlin.js.json

private var hooked = false

/**
 * Sanitise untrusted HTML (markdown output, server HTML) with DOMPurify. Links open in a new tab with
 * `rel="noopener noreferrer"`. Never put unsanitised HTML into the page.
 */
fun sanitizeHtml(html: String): String {
    if (!hooked) {
        hooked = true
        DomPurify.addHook("afterSanitizeAttributes") { node: dynamic ->
            if (node.tagName == "A" && node.getAttribute("href") != null) {
                node.setAttribute("target", "_blank")
                node.setAttribute("rel", "noopener noreferrer")
            }
        }
    }
    return DomPurify.sanitize(html, json("ADD_ATTR" to arrayOf("target")))
}

external interface SafeHtmlProps : Props {
    var html: String
    var extraClass: String?
}

/** Renders sanitised HTML in a `div`. */
val SafeHtml =
    FC<SafeHtmlProps>("SafeHtml") { props ->
        div {
            className = cx(props.extraClass)
            dangerouslySetInnerHTML = json("__html" to sanitizeHtml(props.html)).unsafeCast<react.dom.DangerouslySetInnerHTML>()
        }
    }

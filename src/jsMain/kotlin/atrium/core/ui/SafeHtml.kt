package atrium.core.ui

import atrium.core.js.DomPurify
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import kotlin.js.json

private var hooked = false

/**
 * Tags no rendered HTML needs, refused on top of DOMPurify's defaults (which already drop scripts, event handlers,
 * `javascript:` URLs, iframes and objects): forms and inputs (fake sign-in boxes), `<style>` (restyling the whole app),
 * and document-level tags.
 */
private val FORBID_TAGS =
    arrayOf("style", "form", "input", "textarea", "select", "option", "fieldset", "dialog", "template", "link", "meta", "base")

private val TABLE_ALIGN = Regex("""^\s*text-align:\s*(left|right|center)\s*;?\s*$""")

/**
 * Sanitise untrusted HTML (markdown output, server HTML) with DOMPurify and a strict config. Links open in a new tab
 * with `rel="noopener noreferrer"`; `id`/`name` values get a `user-content-` prefix so they can't shadow globals
 * (DOM clobbering). Inline `style` attributes are dropped unless [allowStyle] (KaTeX lays out math with them).
 * [extraTags] allows more tags (KaTeX's MathML wrappers). Never put unsanitised HTML into the page.
 */
fun sanitizeHtml(
    html: String,
    allowStyle: Boolean = false,
    extraTags: Array<String> = emptyArray(),
): String {
    if (!hooked) {
        hooked = true
        // Markdown tables align columns with `style="text-align: …"`: the one inline style kept without allowStyle.
        DomPurify.addHook("uponSanitizeAttribute") { node: dynamic, data: dynamic ->
            val tag = node.tagName as String?
            if (data.attrName == "style" && (tag == "TH" || tag == "TD") && TABLE_ALIGN.matches(data.attrValue as String)) {
                data.forceKeepAttr = true
            }
        }
        DomPurify.addHook("afterSanitizeAttributes") { node: dynamic ->
            if (node.tagName == "A" && node.getAttribute("href") != null) {
                node.setAttribute("target", "_blank")
                node.setAttribute("rel", "noopener noreferrer")
            }
        }
    }
    val config =
        json(
            "ADD_ATTR" to arrayOf("target"),
            "ADD_TAGS" to extraTags,
            "FORBID_TAGS" to FORBID_TAGS,
            "FORBID_ATTR" to if (allowStyle) emptyArray<String>() else arrayOf("style"),
            "SANITIZE_NAMED_PROPS" to true,
            "ALLOW_UNKNOWN_PROTOCOLS" to false,
        )
    return DomPurify.sanitize(html, config)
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

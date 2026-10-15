package atrium.security

import atrium.app.Access
import atrium.app.RouteDef
import atrium.app.RouteParams
import atrium.app.Screen
import atrium.app.decideScreen
import atrium.core.js.Lazy
import atrium.core.nav.Location
import atrium.core.nav.safeAppPath
import atrium.core.session.AuthStatus
import atrium.core.ui.sanitizeHtml
import atrium.features.authscreens.safeRedirect
import atrium.features.messagerender.Markdown
import atrium.features.messagerender.RemoteImages
import atrium.features.messagerender.safeImageUrl
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Classic XSS payloads (raw HTML, attribute breaks, URL schemes, SVG/MathML tricks, DOM clobbering, forms). */
private val PAYLOADS =
    listOf(
        "<img src=x onerror=alert(1)>",
        "<svg onload=alert(1)><script>alert(2)</script></svg>",
        "<svg><a xlink:href=\"javascript:alert(1)\"><text y=20>x</text></a></svg>",
        "<math><mtext><table><mglyph><style><img src=x onerror=alert(1)></style></mglyph></table></mtext></math>",
        "<a href=\"javascript:alert(1)\">x</a><a href=\"JaVaScRiPt:alert(1)\">y</a><a href=\" &#14; javascript:alert(1)\">z</a>",
        "<a href=\"data:text/html,<script>alert(1)</script>\">d</a><a href=\"vbscript:msgbox(1)\">v</a>",
        "<iframe src=\"javascript:alert(1)\"></iframe><object data=\"x\"></object><embed src=\"x\">",
        "<form action=\"https://evil.example\"><input name=password type=password><button formaction=\"javascript:alert(1)\">go</button></form>",
        "<style>body{display:none}</style><div style=\"position:fixed;inset:0;background:red\">overlay</div>",
        "<img name=cookie id=defaultView src=x><form name=body></form>",
        "<details open ontoggle=alert(1)>x</details><video><source onerror=alert(1)></video>",
        "<base href=\"https://evil.example/\"><meta http-equiv=refresh content=\"0;url=javascript:alert(1)\"><link rel=import href=x>",
        "\"><img src=x onerror=alert(1)>",
        "<noscript><p title=\"</noscript><img src=x onerror=alert(1)>\"></noscript>",
    )

/** Markdown and math payloads (what a model or a shared chat can put into a reply). */
private val MARKDOWN_PAYLOADS =
    listOf(
        "[click](javascript:alert(1))",
        "[click](JAVASCRIPT:alert(1)) [b](vbscript:x) [c](data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==)",
        "![x](javascript:alert(1)) ![y](data:image/svg+xml;base64,PHN2ZyBvbmxvYWQ9YWxlcnQoMSk+)",
        "<javascript:alert(1)> <img src=x onerror=alert(1)> <script>alert(1)</script>",
        "[a](<javascript:alert(1)>) [b]: javascript:alert(1)\n\n[b]",
        "```html\n<script>alert(1)</script>\n```",
        "```\"><img src=x onerror=alert(1)>\ncode\n```",
        "| a |\n|---|\n| <img src=x onerror=alert(1)> |",
        "Sources [1] and [2]",
        "$\\href{javascript:alert(1)}{x}$ $$\\url{javascript:alert(1)}$$ $\\htmlStyle{color:red}{x}$",
        "$\\includegraphics{https://evil.example/x.png}$ \\(\\htmlData{x=1}{y}\\)",
    )

/** Everything dangerous left in sanitised [html]: script-capable elements, handlers, script URLs, forms, styles. */
private fun dangers(
    html: String,
    styleAllowed: Boolean = false,
): List<String> {
    val doc: dynamic = js("new DOMParser()").parseFromString("<body>$html</body>", "text/html")
    val found = mutableListOf<String>()
    val bad = setOf("script", "style", "iframe", "object", "embed", "form", "input", "base", "meta", "link", "frame", "textarea", "select")
    val all = doc.body.querySelectorAll("*")
    for (i in 0 until (all.length as Int)) {
        val el = all[i]
        val tag = (el.tagName as String).lowercase()
        if (tag in bad) found += "<$tag>"
        val attrs = el.attributes
        for (j in 0 until (attrs.length as Int)) {
            val name = (attrs[j].name as String).lowercase()
            val value = (attrs[j].value as String).lowercase().replace(Regex("[\\s\\u0000-\\u001f]"), "")
            if (name.startsWith("on")) found += "$tag[$name]"
            if (name in setOf("href", "src", "xlink:href", "action", "formaction", "data") &&
                (value.startsWith("javascript:") || value.startsWith("vbscript:") || value.startsWith("data:text"))
            ) {
                found += "$tag[$name=$value]"
            }
            if (name == "style" && !styleAllowed) found += "$tag[style]"
            if ((name == "id" || name == "name") && !value.startsWith("user-content-")) found += "$tag[$name=$value]"
        }
    }
    return found
}

class SanitizerTest {
    @Test
    fun rawHtmlPayloadsComeOutInert() {
        for (p in PAYLOADS) {
            val out = sanitizeHtml(p)
            assertEquals(emptyList(), dangers(out), "payload $p gave $out")
        }
    }

    @Test
    fun linksOpenInANewTabWithoutAnOpener() {
        val out = sanitizeHtml("<a href=\"https://example.org/\">x</a>")
        assertTrue("target=\"_blank\"" in out, out)
        assertTrue("rel=\"noopener noreferrer\"" in out, out)
    }

    @Test
    fun onlyTableAlignmentKeepsAStyle() {
        val out = sanitizeHtml("<table><tr><th style=\"text-align:right\">a</th><td style=\"color:red\">b</td></tr></table><p style=\"text-align:right\">c</p>")
        assertTrue("<th style=\"text-align:right\">" in out, out)
        assertEquals(1, Regex("style=").findAll(out).count(), out)
    }

    @Test
    fun katexStylesAreKeptWhereAllowed() {
        val out = sanitizeHtml("<span style=\"height:1em\">x</span>", allowStyle = true)
        assertTrue("style=\"height:1em\"" in out, out)
    }
}

class MarkdownXssTest {
    @Test
    fun markdownPayloadsComeOutInert() {
        for (p in MARKDOWN_PAYLOADS + PAYLOADS) {
            val out = Markdown.render(p, citationTitles = listOf("a\" onmouseover=\"alert(1)", "<img src=x onerror=alert(1)>")).html
            assertEquals(emptyList(), dangers(out, styleAllowed = true), "payload $p gave $out")
            assertFalse("<img src=\"x\"" in out, out)
        }
    }

    @Test
    fun mathPayloadsComeOutInertWithKatexLoaded() =
        GlobalScope.promise {
            val katex = Lazy.katex()
            for (p in MARKDOWN_PAYLOADS) {
                val out = Markdown.render(p, katex = katex).html
                assertEquals(emptyList(), dangers(out, styleAllowed = true), "payload $p gave $out")
                // Unlinked source text may still read "javascript:" as text; no element may carry it or load anything.
                assertFalse(Regex("""(href|src)="[^"]*(javascript|evil\.example)""").containsMatchIn(out), out)
                assertFalse("<img" in out, out)
            }
        }

    @Test
    fun citationTitlesAreEscapedOnce() {
        val out = Markdown.render("See [1]", citationTitles = listOf("Fish & chips")).html
        assertTrue("aria-label=\"Source 1: Fish &amp; chips\"" in out, out)
        assertFalse("&amp;amp;" in out, out)
    }
}

class RemoteImagesTest {
    @Test
    fun imagesFromOtherSitesWaitForAClick() {
        val out = Markdown.render("![chart](https://evil.example/c.png?q=secret)").html
        assertFalse("<img" in out, out)
        assertTrue("data-mr-image=\"https://evil.example/c.png?q=secret\"" in out, out)
        assertTrue("Show image from evil.example" in out, out)
        val shown = Markdown.render("![chart](https://evil.example/c.png?q=secret)", allowedImages = setOf("https://evil.example/c.png?q=secret")).html
        assertTrue("<img src=\"https://evil.example/c.png?q=secret\"" in shown, shown)
    }

    @Test
    fun ownAndInlineImagesLoadAtOnce() {
        for (src in listOf("/api/v1/files/f1/content", "data:image/png;base64,AAAA")) {
            val out = Markdown.render("![x]($src)").html
            assertTrue("<img src=\"$src\"" in out, out)
        }
    }

    @Test
    fun unusualSpellingsCountAsRemote() {
        assertTrue(RemoteImages.isRemote("//evil.example/x.png"))
        assertTrue(RemoteImages.isRemote("HTTPS://evil.example/x.png"))
        assertTrue(RemoteImages.isRemote("/\\evil.example/x.png"))
        assertTrue(RemoteImages.isRemote("not a url"))
        assertFalse(RemoteImages.isRemote("/api/v1/files/x/content"))
        assertFalse(RemoteImages.isRemote(js("window.location.origin").unsafeCast<String>() + "/api/v1/files/x/content"))
        assertEquals("evil.example", RemoteImages.host("https://evil.example:443/x"))
    }
}

class ImageUrlTest {
    @Test
    fun onlyOurOwnImagePathsLoadFromThisOrigin() {
        assertEquals("/api/v1/files/x/content", safeImageUrl("/api/v1/files/x/content"))
        assertEquals("/api/v1/files/x/content?v=2", safeImageUrl("/api/v1/files/x/content?v=2"))
        assertNull(safeImageUrl("/cache/image/generations/a.png"), "the retired server's image cache is not ours any more")
        // Same-origin pages that render HTML, API reads and traversal tricks are not images.
        assertNull(safeImageUrl("/api/v1/files/x/content/html"))
        assertNull(safeImageUrl("/api/v1/auth/sign-out"))
        assertNull(safeImageUrl("/api/v1/files/../auths/content"))
        assertNull(safeImageUrl("/cache/image/../../x.svg"))
        assertNull(safeImageUrl("/api/v1/files/x\\y/content"))
        assertNull(safeImageUrl("//evil.example/a.png"))
        assertNull(safeImageUrl("javascript:alert(1)"))
        assertNull(safeImageUrl("data:text/html,<b>x</b>"))
    }
}

class RedirectTest {
    @Test
    fun appPathsStayOnThisOrigin() {
        assertEquals("/c/1?x=2#y", safeAppPath("/c/1?x=2#y"))
        for (bad in listOf("//evil.example", "/\\evil.example", "/\t/evil.example", "/\n/evil.example", "https://evil.example", "javascript:alert(1)", " /c/1", "")) {
            assertNull(safeAppPath(bad), "accepted ${bad.encodeForMessage()}")
        }
        assertNull(safeAppPath(null))
    }

    @Test
    fun postSignInRedirectsStayInTheApp() {
        assertEquals("/c/1", safeRedirect(" /c/1 "))
        assertNull(safeRedirect("/%09/evil.example".decodeUri()))
        assertNull(safeRedirect("/\\evil.example"))
        assertNull(safeRedirect("/auth?redirect=/x"))
    }

    @Test
    fun signedInGuestRedirectRejectsOtherOrigins() {
        val guest = RouteDef("/auth", "Sign in", react.FC { }, access = Access.Guest)
        val none = RouteParams(emptyMap())
        for (q in listOf("%2F%5Cevil.example", "%2F%09%2Fevil.example", "%2F%2Fevil.example", "javascript%3Aalert(1)")) {
            assertEquals(Screen.Redirect("/"), decideScreen(Location("/auth", "?redirect=$q"), guest to none, AuthStatus.SignedIn, false, false), q)
        }
        assertEquals(Screen.Redirect("/notes"), decideScreen(Location("/auth", "?redirect=%2Fnotes"), guest to none, AuthStatus.SignedIn, false, false))
    }
}

private fun String.encodeForMessage(): String = replace("\t", "\\t").replace("\n", "\\n")

private fun String.decodeUri(): String = js("decodeURIComponent")(this).unsafeCast<String>()

package atrium.features.messagerender

import atrium.core.i18n.t
import atrium.core.js.Hljs
import atrium.core.js.Katex
import atrium.core.js.MarkdownIt
import atrium.core.ui.IconName
import atrium.core.ui.sanitizeHtml
import kotlin.js.json

/** Markdown rendered to sanitised HTML, plus which lazy libraries it wanted. */
data class Rendered(
    val html: String,
    /** It has code blocks (highlight.js would colour them). */
    val usesCode: Boolean,
    /** It has math (KaTeX would typeset it). */
    val usesMath: Boolean,
)

/**
 * Markdown → sanitised HTML with markdown-it and our own rules:
 * - **math**: `$…$`, `\(…\)` inline; `$$…$$`, `\[…\]` as blocks or inline display. Typeset with KaTeX when it is
 *   loaded, else shown as source until it is. Unclosed delimiters (a reply still streaming) stay plain text.
 * - **citations**: `[1]`, `[1, 2]` become buttons that open the source, but only for numbers that exist.
 * - **code blocks**: a header with the language, copy and download buttons; highlighted when highlight.js is loaded.
 * - **tables** scroll inside their own box; images load lazily; raw HTML in the source is shown as text.
 * - **images from other sites** are a button until the user asks for them ([RemoteImages]): a reply (or a page it
 *   read) could otherwise send the conversation to any server just by naming an image URL.
 * - **caret**: while streaming, a caret is placed at the end of the last block.
 * Everything goes through the kit's strict DOMPurify config (links get `target="_blank" rel="noopener noreferrer"`).
 */
object Markdown {
    /** The HTML class of the streaming caret. */
    const val CARET = "message-render-caret"

    /** The caret's classes: ours, plus the seam's shared `seam-caret` marker ("this message is still streaming"). */
    const val CARET_CLASSES = "$CARET seam-caret"

    private val md: MarkdownIt by lazy { create() }

    /**
     * [citationTitles]: source n's title at `n - 1` (null: no source n, its marker stays text). [runOutputs]: when not
     * null, Python code blocks get a Run button, and the output HTML of the block with fence index i is
     * `runOutputs[i]` (from [CodeRuns]).
     */
    fun render(
        source: String,
        citationTitles: List<String?> = emptyList(),
        caret: Boolean = false,
        hljs: Hljs? = null,
        katex: Katex? = null,
        allowedImages: Set<String> = emptySet(),
        runOutputs: Map<Int, String>? = null,
    ): Rendered {
        val env: dynamic = js("({})")
        env.mrImages = allowedImages.toTypedArray()
        env.mrTitles = citationTitles.toTypedArray()
        env.mrHljs = hljs
        env.mrKatex = katex
        env.mrCode = false
        env.mrMath = false
        env.mrFence = 0
        env.mrRun = runOutputs != null
        env.mrOutputs = runOutputs.orEmpty()
        var html = md.render(source, env)
        if (caret) html = withCaret(html)
        return Rendered(sanitize(html), env.mrCode == true, env.mrMath == true)
    }

    /** Puts the caret inside the last block (before the run of closing tags at the end). */
    fun withCaret(html: String): String {
        val caret = "<span class=\"$CARET_CLASSES\" aria-hidden=\"true\"></span>"
        val trimmed = html.trimEnd()
        val m = Regex("""((?:</[a-z0-9]+>\s*)*)$""").find(trimmed)
        return if (m == null) trimmed + caret else trimmed.substring(0, m.range.first) + caret + m.value
    }

    /** The kit's strict DOMPurify config, plus what KaTeX emits (style attributes, MathML wrappers). */
    fun sanitize(html: String): String = sanitizeHtml(html, allowStyle = true, extraTags = arrayOf("semantics", "annotation"))

    fun escape(s: String): String =
        s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    /** An icon as inline SVG markup (same drawing as the kit's `Icon`). */
    fun iconSvg(name: IconName): String =
        "<svg class=\"ui-icon\" viewBox=\"0 0 24 24\" aria-hidden=\"true\" focusable=\"false\">" +
            name.paths.joinToString("") { "<path d=\"$it\"></path>" } + "</svg>"

    private fun create(): MarkdownIt {
        val m = MarkdownIt(json("html" to false, "linkify" to true, "breaks" to true, "typographer" to false))
        val d = m.asDynamic()
        d.block.ruler.before(
            "fence",
            "mr_math_block",
            { state: dynamic, start: Int, end: Int, silent: Boolean -> mathBlockRule(state, start, end, silent) },
            json("alt" to arrayOf("paragraph", "reference", "blockquote", "list")),
        )
        d.inline.ruler.before("escape", "mr_math_inline", { state: dynamic, silent: Boolean -> mathInlineRule(state, silent) })
        d.inline.ruler.before("link", "mr_cite", { state: dynamic, silent: Boolean -> citeRule(state, silent) })
        val rules = m.renderer.rules
        rules.fence = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            val token = tokens[idx]
            val info = (token.info as String).trim()
            codeBlock(token.content as String, info.split(Regex("\\s+")).first(), env)
        }
        rules.code_block = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            codeBlock(tokens[idx].content as String, "", env)
        }
        rules.math_inline = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            math(tokens[idx].content as String, display = false, env = env)
        }
        rules.math_inline_display = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            math(tokens[idx].content as String, display = true, env = env)
        }
        rules.math_block = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            "<div class=\"message-render-math-block\">" + math(tokens[idx].content as String, display = true, env = env) + "</div>\n"
        }
        rules.mr_cite = { tokens: dynamic, idx: Int, _: dynamic, env: dynamic, _: dynamic ->
            val nums = tokens[idx].meta.unsafeCast<Array<Int>>()
            val titles = env.mrTitles.unsafeCast<Array<String?>>()
            nums.joinToString("", "<span class=\"message-render-cites\">", "</span>") { n ->
                val raw = titles.getOrNull(n - 1) ?: ""
                val title = escape(raw)
                val label = escape(t("message-render.cite.label", "Source {n}: {title}", "n" to n, "title" to raw))
                "<button type=\"button\" class=\"message-render-cite\" data-mr-cite=\"$n\" " +
                    "aria-label=\"$label\" title=\"$title\" data-testid=\"mr-cite\">$n</button>"
            }
        }
        rules.table_open = { _: dynamic, _: Int, _: dynamic, _: dynamic, _: dynamic ->
            "<div class=\"message-render-table\" tabindex=\"0\" role=\"region\" aria-label=\"" +
                escape(t("message-render.table", "Table")) + "\"><table>\n"
        }
        rules.table_close = { _: dynamic, _: Int, _: dynamic, _: dynamic, _: dynamic -> "</table></div>\n" }
        val image = rules.image
        rules.image = { tokens: dynamic, idx: Int, options: dynamic, env: dynamic, self: dynamic ->
            val token = tokens[idx]
            val src = (token.attrGet("src") as String?) ?: ""
            val allowed = env.mrImages.unsafeCast<Array<String>?>()
            if (RemoteImages.isRemote(src) && allowed?.contains(src) != true) {
                remoteImage(src, self.renderInlineAsText(token.children, options, env) as String)
            } else {
                token.attrSet("loading", "lazy")
                image(tokens, idx, options, env, self)
            }
        }
        return m
    }

    private fun codeBlock(
        code: String,
        lang: String,
        env: dynamic,
    ): String {
        env.mrCode = true
        val fence = env.mrFence.unsafeCast<Int>()
        env.mrFence = fence + 1
        val hljs = env.mrHljs.unsafeCast<Hljs?>()
        val language = lang.lowercase().filter { it.isLetterOrDigit() || it in "+#-_." }
        val known = hljs != null && language.isNotEmpty() && hljs.getLanguage(language) != null
        val body =
            if (known && code.length <= MAX_HIGHLIGHT) {
                try {
                    hljs.highlight(code, json("language" to language, "ignoreIllegals" to true)).value
                } catch (_: Throwable) {
                    escape(code)
                }
            } else {
                escape(code)
            }
        val label = language.ifEmpty { t("message-render.code.plain", "text") }
        val copy = escape(t("message-render.code.copy", "Copy"))
        val download = escape(t("message-render.code.download", "Download"))
        val copyLabel = escape(t("message-render.code.copy-label", "Copy code"))
        val downloadLabel = escape(t("message-render.code.download-label", "Download as {file}", "file" to CodeFiles.fileName(language)))
        val regionLabel = escape(t("message-render.code.region", "Code: {lang}", "lang" to label))
        val codeClass = if (language.isEmpty()) "hljs" else "hljs language-${escape(language)}"
        val runnable = env.mrRun == true && CodeRuns.runnable(language)
        val output = if (runnable) env.mrOutputs.unsafeCast<Map<Int, String>>()[fence] else null
        val run =
            if (runnable) {
                val text = escape(t("message-render.code.run", "Run"))
                val runLabel = escape(t("message-render.code.run-label", "Run this code"))
                "<button type=\"button\" class=\"message-render-code-btn message-render-code-run\" data-mr-action=\"run\" " +
                    "aria-label=\"$runLabel\" data-testid=\"mr-code-run\">${iconSvg(IconName.Terminal)}" +
                    "<span class=\"message-render-code-btn-text\">$text</span></button>"
            } else {
                ""
            }
        return "<div class=\"message-render-code\" data-testid=\"mr-code\" data-lang=\"${escape(language)}\" data-mr-fence=\"$fence\">" +
            "<div class=\"message-render-code-head\">" +
            "<span class=\"message-render-code-lang\">${escape(label)}</span>" + run +
            "<button type=\"button\" class=\"message-render-code-btn\" data-mr-action=\"copy\" aria-label=\"$copyLabel\" " +
            "data-testid=\"mr-code-copy\">${iconSvg(IconName.Copy)}<span class=\"message-render-code-btn-text\">$copy</span></button>" +
            "<button type=\"button\" class=\"message-render-code-btn\" data-mr-action=\"download\" aria-label=\"$downloadLabel\" " +
            "data-testid=\"mr-code-download\">${iconSvg(IconName.Download)}" +
            "<span class=\"message-render-code-btn-text\">$download</span></button>" +
            "</div>" +
            "<pre tabindex=\"0\" aria-label=\"$regionLabel\"><code class=\"$codeClass\">" +
            body + "</code></pre>" + (output ?: "") + "</div>\n"
    }

    private const val MAX_HIGHLIGHT = 100_000

    /** The stand-in for an image from another site: a button naming the site (the full URL in its tooltip). */
    private fun remoteImage(
        src: String,
        alt: String,
    ): String {
        val host = RemoteImages.host(src)
        val text = t("message-render.image.remote", "Show image from {host}", "host" to host)
        val label = if (alt.isBlank()) text else t("message-render.image.remote-label", "{text}: {alt}", "text" to text, "alt" to alt)
        return "<button type=\"button\" class=\"message-render-remote-image\" data-mr-image=\"${escape(src)}\" " +
            "title=\"${escape(src)}\" aria-label=\"${escape(label)}\" data-testid=\"mr-remote-image\">" +
            iconSvg(IconName.Image) + "<span class=\"message-render-remote-image-text\">${escape(text)}</span></button>"
    }

    private fun math(
        tex: String,
        display: Boolean,
        env: dynamic,
    ): String {
        env.mrMath = true
        val katex = env.mrKatex.unsafeCast<Katex?>()
        val testId = "data-testid=\"mr-math\""
        if (katex == null) {
            return "<code class=\"message-render-math-src\" $testId>${escape(tex)}</code>"
        }
        return try {
            val html =
                katex.renderToString(
                    tex,
                    json(
                        "displayMode" to display,
                        "throwOnError" to false,
                        "output" to "htmlAndMathml",
                        "strict" to "ignore",
                        "trust" to false,
                        "maxSize" to 50,
                        "maxExpand" to 1000,
                    ),
                )
            "<span class=\"message-render-math${if (display) " message-render-math--display" else ""}\" $testId>$html</span>"
        } catch (_: Throwable) {
            "<code class=\"message-render-math-src\" $testId>${escape(tex)}</code>"
        }
    }

    // ---- rules (markdown-it state objects are untyped) ----

    /** `$$ … $$` and `\[ … \]` blocks (one line or several). An unclosed block is not math. */
    private fun mathBlockRule(
        state: dynamic,
        startLine: Int,
        endLine: Int,
        silent: Boolean,
    ): Boolean {
        val src = state.src as String
        val start = (state.bMarks[startLine] as Int) + (state.tShift[startLine] as Int)
        val max = state.eMarks[startLine] as Int
        if ((state.sCount[startLine] as Int) - (state.blkIndent as Int) >= 4) return false
        val first = src.substring(start, max)
        val (open, close) =
            when {
                first.startsWith("$$") -> "$$" to "$$"
                first.startsWith("\\[") -> "\\[" to "\\]"
                else -> return false
            }
        val rest = first.substring(open.length)
        var content: String
        var last = startLine
        val restTrim = rest.trimEnd()
        if (restTrim.endsWith(close) && restTrim.dropLast(close.length).isNotBlank()) {
            content = restTrim.dropLast(close.length)
        } else {
            if (restTrim.contains(close)) return false
            val lines = mutableListOf(rest)
            var found = false
            var line = startLine + 1
            while (line < endLine) {
                val ls = (state.bMarks[line] as Int) + (state.tShift[line] as Int)
                val le = state.eMarks[line] as Int
                if (ls < le && (state.sCount[line] as Int) < (state.blkIndent as Int)) break
                val text = src.substring(ls, le).trimEnd()
                if (text.endsWith(close)) {
                    lines += text.substring(0, text.length - close.length)
                    found = true
                    last = line
                    break
                }
                lines += text
                line++
            }
            if (!found) return false
            content = lines.joinToString("\n")
        }
        if (content.isBlank()) return false
        if (silent) return true
        state.line = last + 1
        val token = state.push("math_block", "math", 0)
        token.block = true
        token.content = content.trim()
        token.markup = open
        token.map = arrayOf(startLine, last + 1)
        return true
    }

    /** `$…$`, `\(…\)` inline; `$$…$$` and `\[…\]` inside a paragraph as display math. */
    private fun mathInlineRule(
        state: dynamic,
        silent: Boolean,
    ): Boolean {
        val src = state.src as String
        val pos = state.pos as Int
        val max = state.posMax as Int
        val found = InlineMath.find(src, pos, max) ?: return false
        if (!silent) {
            val token = state.push(if (found.display) "math_inline_display" else "math_inline", "math", 0)
            token.content = found.tex
            token.markup = found.open
        }
        state.pos = found.end
        return true
    }

    /** `[1]`, `[1, 2]` for sources that exist; never a link (`[1](…)`) or a defined reference. */
    private fun citeRule(
        state: dynamic,
        silent: Boolean,
    ): Boolean {
        val src = state.src as String
        val pos = state.pos as Int
        val max = state.posMax as Int
        if (src[pos] != '[') return false
        val titles = state.env.mrTitles.unsafeCast<Array<String?>?>() ?: return false
        if (titles.isEmpty()) return false
        val end = src.indexOf(']', pos)
        if (end < 0 || end >= max) return false
        val nums = Citations.markerNumbers(src.substring(pos + 1, end)) ?: return false
        if (nums.any { it < 1 || it > titles.size || titles[it - 1] == null }) return false
        if (end + 1 < max && src[end + 1] == '(') return false
        val refs = state.env.references
        if (refs != null && refs[src.substring(pos + 1, end).uppercase()] != null) return false
        if (!silent) {
            val token = state.push("mr_cite", "", 0)
            token.meta = nums.toTypedArray()
        }
        state.pos = end + 1
        return true
    }
}

/** A math span found in inline text. */
data class InlineMathMatch(
    val tex: String,
    val display: Boolean,
    val open: String,
    val end: Int,
)

/** Inline math delimiters, kept apart from markdown-it so they can be unit-tested. */
object InlineMath {
    fun find(
        src: String,
        pos: Int,
        max: Int,
    ): InlineMathMatch? {
        if (pos >= max) return null
        val c = src[pos]
        if (c == '\\' && pos + 1 < max && (src[pos + 1] == '(' || src[pos + 1] == '[')) {
            val display = src[pos + 1] == '['
            val close = if (display) "\\]" else "\\)"
            val end = src.indexOf(close, pos + 2)
            if (end < 0 || end + 2 > max) return null
            val tex = src.substring(pos + 2, end)
            if (tex.isBlank()) return null
            return InlineMathMatch(tex.trim(), display, src.substring(pos, pos + 2), end + 2)
        }
        if (c != '$') return null
        if (pos + 1 < max && src[pos + 1] == '$') {
            val end = src.indexOf("$$", pos + 2)
            if (end < 0 || end + 2 > max) return null
            val tex = src.substring(pos + 2, end)
            if (tex.isBlank()) return null
            return InlineMathMatch(tex.trim(), true, "$$", end + 2)
        }
        // `$x$`: no space just inside either `$`, and no digit right after the closing one ("$5 and $10" is money).
        if (pos > 0 && src[pos - 1].isLetterOrDigit()) return null
        val next = src.getOrNull(pos + 1)
        if (next == null || pos + 1 >= max || next == ' ' || next == '\t' || next == '\n') return null
        var j = src.indexOf('$', pos + 1)
        while (j in 0 until max) {
            val before = src[j - 1]
            val after = if (j + 1 < max) src[j + 1] else null
            if (before != ' ' && before != '\t' && before != '\n' && before != '\\' && (after == null || !after.isDigit())) {
                val tex = src.substring(pos + 1, j)
                if (tex.contains("\n\n")) return null
                return InlineMathMatch(tex, false, "$", j + 1)
            }
            j = src.indexOf('$', j + 1)
        }
        return null
    }
}

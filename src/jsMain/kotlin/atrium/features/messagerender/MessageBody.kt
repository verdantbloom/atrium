package atrium.features.messagerender

import atrium.core.api.ChatMessage
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.js.setTimeout
import atrium.core.seams.MessageRenderProps
import atrium.core.seams.MessageRenderer
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.iframe
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLDivElement
import kotlin.js.json

/** How often a streaming reply re-renders its markdown at most (ms). */
private const val STREAM_RENDER_MS = 60

/**
 * The message body renderer (the `MessageRenderer` seam): status lines, reasoning, answer text (markdown, code, math,
 * tables, citations), tool calls, code runs, attachments, sources and the error, in that order.
 */
val MessageBody: MessageRenderer =
    FC("MessageBody") { props ->
        val streaming = props.streaming
        val m = useThrottled(props.message, if (streaming) STREAM_RENDER_MS else 0)
        val sources = useMemo(m.sources) { Citations.of(m.sources) }
        val titles = useMemo(m.sources) { sources.map { it.title } }
        val blocks = useMemo(m, streaming) { Blocks.of(m, streaming) }
        val (panel, setPanel) = useState<PanelState?>(null)
        val root = useRef<HTMLDivElement>(null)

        if (m.isUser) {
            div {
                className = cx("message-render", "message-render--user")
                asDynamic()["data-testid"] = "message-render"
                if (m.content.isNotEmpty()) {
                    div {
                        className = cx("message-render-plain")
                        +m.content
                    }
                }
                Attachments { message = m }
            }
            return@FC
        }

        div {
            this.ref = root
            className = cx("message-render")
            asDynamic()["data-testid"] = "message-render"
            onClick = { e -> onBodyClick(e.target.asDynamic()) { n -> setPanel(PanelState(n, "[data-mr-cite=\"$n\"]")) } }
            StatusLines {
                history = m.statusHistory
                active = streaming
            }
            blocks.forEachIndexed { i, block ->
                when (block) {
                    is Block.Reasoning -> {
                        ReasoningBlock {
                            key = react.Key(block.key)
                            this.block = block
                        }
                    }

                    is Block.Text -> {
                        MarkdownView {
                            key = react.Key(block.key)
                            source = block.markdown
                            citationTitles = titles
                            caret = streaming && i == blocks.lastIndex
                        }
                    }

                    is Block.ToolCall -> {
                        ToolCallBlock {
                            key = react.Key(block.key)
                            this.block = block
                            active = streaming
                        }
                    }

                    is Block.CodeRun -> {
                        CodeRunBlock {
                            key = react.Key(block.key)
                            this.block = block
                        }
                    }
                }
            }
            val error = m.errorText
            if (blocks.isEmpty() && error == null) {
                if (streaming) {
                    div {
                        className = cx("message-render-pending")
                        span {
                            className = cx(Markdown.CARET_CLASSES)
                            ariaHidden = true
                        }
                        span {
                            className = cx("sr-only")
                            +t("message-render.pending", "Writing a reply")
                        }
                    }
                } else if (m.done == true && m.statusHistory.isNullOrEmpty()) {
                    div {
                        className = cx("message-render-empty")
                        +t("message-render.empty", "No reply text.")
                    }
                }
            } else if (streaming && blocks.lastOrNull() !is Block.Text) {
                div {
                    className = cx("message-render-pending")
                    span {
                        className = cx(Markdown.CARET_CLASSES)
                        ariaHidden = true
                    }
                }
            }
            Attachments { message = m }
            Embeds { message = m }
            if (sources.isNotEmpty()) {
                SourcesRow {
                    this.sources = sources
                    onOpen = { n ->
                        setPanel(PanelState(n, if (n == null) "[data-testid=\"mr-sources-all\"]" else "[data-mr-source=\"$n\"]"))
                    }
                }
            }
            if (error != null) {
                div {
                    className = cx("message-render-error")
                    role = role("alert")
                    asDynamic()["data-testid"] = "mr-error"
                    Icon { name = IconName.Alert }
                    div {
                        className = cx("message-render-error-text")
                        +error
                    }
                }
            }
        }
        SourcesPanel {
            open = panel != null
            focus = panel?.focus
            this.sources = sources
            messageId = m.id
            onClose = {
                val opener = panel?.opener
                setPanel(null)
                // The dialog returns focus to its opener; if the page re-rendered meanwhile, find the opener again.
                setTimeout({
                    val el = if (opener == null) null else root.current.asDynamic()?.querySelector(opener)
                    if (el != null && browser.document.activeElement != el) el.focus()
                }, 0)
            }
        }
    }

/** The sources panel is open; [focus] is the source to scroll to (null: the top). */
private data class PanelState(
    val focus: Int?,
    /** Selector of the control that opened it (inside the message), to return focus to. */
    val opener: String,
)

/** Clicks inside rendered markdown: code buttons, citation markers, images from other sites (the HTML is not React's). */
private fun onBodyClick(
    target: dynamic,
    openSource: (Int) -> Unit,
) {
    if (target == null || target.closest == undefined) return
    val remote = target.closest("[data-mr-image]")
    if (remote != null) {
        (remote.getAttribute("data-mr-image") as String?)?.let { RemoteImages.allow(it) }
        return
    }
    val cite = target.closest("[data-mr-cite]")
    if (cite != null) {
        (cite.getAttribute("data-mr-cite") as String?)?.toIntOrNull()?.let(openSource)
        return
    }
    val button = target.closest("[data-mr-action]") ?: return
    val block = button.closest(".message-render-code") ?: return
    val code = (block.querySelector("pre code")?.textContent as String?) ?: return
    val lang = (block.getAttribute("data-lang") as String?) ?: ""
    when (button.getAttribute("data-mr-action") as String?) {
        "copy" -> {
            AppScope.launch {
                if (CodeFiles.copy(code)) {
                    flash(button, t("message-render.code.copied", "Copied"))
                } else {
                    toast(t("message-render.code.copy-failed", "Couldn't copy. Select the code and copy it by hand."), ToastKind.Error)
                }
            }
        }

        "download" -> {
            CodeFiles.download(code, CodeFiles.fileName(lang))
        }
    }
}

/** Shows [text] on a code button for a moment (and to screen readers through its label). */
private fun flash(
    button: dynamic,
    text: String,
) {
    val label = button.querySelector(".message-render-code-btn-text") ?: return
    val oldText = label.textContent as String
    val oldAria = button.getAttribute("aria-label") as String?
    label.textContent = text
    button.setAttribute("aria-label", text)
    button.classList.add("message-render-code-btn--done")
    setTimeout({
        label.textContent = oldText
        if (oldAria != null) button.setAttribute("aria-label", oldAria)
        button.classList.remove("message-render-code-btn--done")
    }, 1600)
}

external interface MarkdownViewProps : Props {
    var source: String
    var citationTitles: List<String>?
    var caret: Boolean?
    var extraClass: String?
}

/** Markdown as sanitised HTML; asks for highlight.js / KaTeX when the text needs them. */
val MarkdownView =
    FC<MarkdownViewProps>("MarkdownView") { props ->
        val libs = useStore(RenderLibs)
        val images = useStore(RemoteImages)
        val titles = props.citationTitles.orEmpty()
        val titlesKey = titles.joinToString("\u0000")
        val caret = props.caret == true
        val rendered =
            useMemo(props.source, titlesKey, caret, libs.hljs, libs.katex, images) {
                Markdown.render(props.source, titles, caret, libs.hljs, libs.katex, images)
            }
        useEffect(rendered.usesCode, rendered.usesMath) {
            if (rendered.usesCode) RenderLibs.wantHighlight()
            if (rendered.usesMath) RenderLibs.wantKatex()
        }
        div {
            className = cx("message-render-md", props.extraClass)
            dangerouslySetInnerHTML = json("__html" to rendered.html).unsafeCast<react.dom.DangerouslySetInnerHTML>()
        }
    }

external interface MessageProps : Props {
    var message: ChatMessage
}

/** Files on the message: images inline, other files as chips. */
private val Attachments =
    FC<MessageProps>("MessageAttachments") { props ->
        val files =
            props.message.files
                .orEmpty()
                .mapNotNull { it.obj }
        if (files.isEmpty()) return@FC
        val images = files.filter { isImage(it) }
        val others = files.filterNot { isImage(it) }
        val viewer = atrium.app.Seams.messageImages
        if (images.isNotEmpty() && viewer != null) {
            viewer {
                this.images =
                    images.mapIndexedNotNull { i, f ->
                        val url = fileUrl(f) ?: return@mapIndexedNotNull null
                        val name = f["name"].str ?: t("message-render.image", "Image {n}", "n" to i + 1)
                        atrium.core.seams.MessageImage(url, name, f["id"].str)
                    }
                message = props.message
            }
        } else if (images.isNotEmpty()) {
            div {
                className = cx("message-render-images")
                for ((i, f) in images.withIndex()) {
                    val url = fileUrl(f) ?: continue
                    img {
                        key = react.Key("img-$i")
                        className = cx("message-render-image")
                        src = url
                        alt = f["name"].str ?: t("message-render.image", "Image {n}", "n" to i + 1)
                        asDynamic().loading = "lazy"
                    }
                }
            }
        }
        if (others.isNotEmpty()) {
            div {
                className = cx("message-render-files")
                for ((i, f) in others.withIndex()) {
                    val fileName = f["name"].str ?: f.obj("file")?.get("filename").str ?: t("message-render.file", "File")
                    span {
                        key = react.Key("file-$i")
                        className = cx("ui-chip", "ui-chip--sm", "message-render-file")
                        Icon { name = IconName.Clip }
                        span {
                            className = cx("truncate")
                            +fileName
                        }
                    }
                }
            }
        }
    }

private fun kotlinx.serialization.json.JsonObject.obj(key: String) = this[key].obj

private fun isImage(f: kotlinx.serialization.json.JsonObject): Boolean =
    f["type"].str == "image" ||
        (f["content_type"].str ?: f.obj("meta")?.get("content_type").str ?: "").startsWith("image/")

private fun fileUrl(f: kotlinx.serialization.json.JsonObject): String? {
    f["url"].str?.let { return safeImageUrl(it) }
    val id = f["id"].str ?: return null
    return "/api/v1/files/${encodeURIComponent(id)}/content"
}

/**
 * Same-origin images a message may show: a stored file's content or a generated image in the server's cache. Not any
 * path: "Open" puts the URL in a new tab, and some server paths render HTML on this origin (`/content/html`).
 */
private val OWN_IMAGE = Regex("""^/(api/v1/files/[^/?#\\]+/content|cache/image/[^?#\\]+)([?#][^\\]*)?$""")

/** An image URL we load: one of our own image paths, an inline `data:image/…`, or http(s). Anything else is dropped. */
fun safeImageUrl(url: String): String? {
    val ok = (OWN_IMAGE.matches(url) && ".." !in url) || url.startsWith("data:image/") || Citations.isWebLink(url)
    return url.takeIf { ok }
}

private external fun encodeURIComponent(s: String): String

/** Embedded HTML from tools and actions, in a sandboxed frame (scripts run, but in an opaque origin). */
private val Embeds =
    FC<MessageProps>("MessageEmbeds") { props ->
        val embeds = props.message.embeds.orEmpty()
        if (embeds.isEmpty()) return@FC
        for ((i, e) in embeds.withIndex()) {
            val html = e.str ?: e.obj?.get("content").str ?: e.obj?.get("html").str ?: continue
            val isUrl = Citations.isWebLink(html.trim())
            iframe {
                key = react.Key("embed-$i")
                className = cx("message-render-embed")
                title = t("message-render.embed", "Embedded content {n}", "n" to i + 1)
                asDynamic().sandbox = "allow-scripts allow-popups"
                if (isUrl) src = html.trim() else asDynamic().srcDoc = html
                asDynamic().loading = "lazy"
            }
        }
    }

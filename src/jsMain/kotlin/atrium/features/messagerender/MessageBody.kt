package atrium.features.messagerender

import atrium.app.Seams
import atrium.core.conversation.MessageImage
import atrium.core.conversation.MessageView
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.js.setTimeout
import atrium.core.server.Message
import atrium.core.server.MessageStatus
import atrium.core.server.Problem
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
import react.dom.html.ReactHTML.a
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
 * The reply body (the `MessageView` seam): progress lines, then the reply's parts in order (reasoning, answer text
 * as markdown with code, math, tables and citation markers, tool calls, code runs, generated files and images,
 * embeds), the sources and the error. The thread draws the frame around it (model, actions).
 */
val MessageBody: MessageView =
    FC("MessageBody") { props ->
        val streaming = props.streaming
        val m = useThrottled(props.message, if (streaming) STREAM_RENDER_MS else 0)
        val drafts = props.argumentDrafts.orEmpty()
        val sources = useMemo(m.citations) { Citations.of(m.citations) }
        val titles = useMemo(sources) { Citations.titlesByNumber(sources) }
        val blocks = useMemo(m, drafts) { Blocks.of(m, drafts) }
        val code = useStore(CodeSupport)
        val (panel, setPanel) = useState<PanelState?>(null)
        val root = useRef<HTMLDivElement>(null)
        val canRun = !streaming && code?.execution?.available == true
        val images = blocks.filterIsInstance<Block.File>().filter { it.isImage }
        val firstImage = images.firstOrNull()?.key

        div {
            this.ref = root
            className = cx("message-render")
            asDynamic()["data-testid"] = "message-render"
            onClick = { e ->
                onBodyClick(e.target.asDynamic(), props.chatId) { n -> setPanel(PanelState(n, "[data-mr-cite=\"$n\"]")) }
            }
            StatusLines {
                lines = Status.lines(m.statusSteps)
                active = streaming
            }
            props.progress
                ?.takeIf {
                    streaming && m.parts.isEmpty() && m.statusSteps.isEmpty() && m.error == null
                }?.let { e ->
                    // One cold-start progress line in place of the typing indicator (wait-progress.md §5);
                    // it disappears at the first token and is never stored.
                    StatusLines {
                        lines =
                            listOf(
                                StatusLine(
                                    id = "vb-progress",
                                    kind = "progress",
                                    text = Status.progress(e),
                                    done = false,
                                    error = false,
                                    links = emptyList(),
                                    queries = emptyList(),
                                ),
                            )
                        active = true
                    }
                }
            blocks.forEachIndexed { i, block ->
                when (block) {
                    is Block.Reasoning -> {
                        ReasoningBlock {
                            key = react.Key(block.key)
                            this.block = block
                            active = streaming
                        }
                    }

                    is Block.Text -> {
                        MarkdownView {
                            key = react.Key(block.key)
                            source = block.markdown
                            citationTitles = titles
                            caret = streaming && i == blocks.lastIndex
                            runKey = if (canRun) "${m.id}:${block.key}" else null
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
                            active = streaming
                        }
                    }

                    is Block.File -> {
                        if (!block.isImage) {
                            FileChip {
                                key = react.Key(block.key)
                                this.block = block
                            }
                        } else if (block.key == firstImage) {
                            ImageGroup {
                                key = react.Key(block.key)
                                this.images = images
                                message = m
                            }
                        }
                    }

                    is Block.Embed -> {
                        EmbedFrame {
                            key = react.Key(block.key)
                            this.block = block
                            n = i + 1
                        }
                    }
                }
            }
            val error = m.error
            val failed = error != null || m.status == MessageStatus.Failed
            if (blocks.isEmpty() && !failed) {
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
                } else if (m.status == MessageStatus.Completed && m.statusSteps.none { !it.hidden }) {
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
            if (sources.isNotEmpty()) {
                SourcesRow {
                    this.sources = sources
                    onOpen = { n ->
                        setPanel(PanelState(n, if (n == null) "[data-testid=\"mr-sources-all\"]" else "[data-mr-source=\"$n\"]"))
                    }
                }
            }
            if (failed) {
                div {
                    className = cx("message-render-error")
                    role = role("alert")
                    asDynamic()["data-testid"] = "mr-error"
                    asDynamic()["data-code"] = error?.code ?: ""
                    Icon { name = IconName.Alert }
                    div {
                        className = cx("message-render-error-text")
                        +errorText(error)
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

/** Why a reply failed, in plain words (the server's detail when it has one). */
fun errorText(error: Problem?): String {
    val detail = error?.detail?.takeIf { it.isNotBlank() }
    return when (error?.code) {
        null -> {
            t("message-render.error.unknown", "The reply failed.")
        }

        "upstream_timeout" -> {
            t("message-render.error.timeout", "The model did not answer in time.")
        }

        "runs.interrupted" -> {
            t("message-render.error.interrupted", "The reply was interrupted. What was written so far is kept.")
        }

        "runs.timeout" -> {
            t("message-render.error.run-timeout", "The reply took too long and was stopped.")
        }

        "no_capacity" -> {
            t("message-render.error.no-capacity", "No GPUs are free for this model right now. Try again in a few minutes, or pick another model.")
        }

        "rate_limited" -> {
            detail ?: t("message-render.error.rate", "The model's service is busy. Try again in a moment.")
        }

        "models.model_unavailable", "models.model_disabled" -> {
            detail
                ?: t("message-render.error.model", "This model is not available any more.")
        }

        else -> {
            detail ?: error.title.ifBlank { t("message-render.error.unknown", "The reply failed.") }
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
    chatId: String?,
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

        "run" -> {
            val fence = (block.getAttribute("data-mr-fence") as String?)?.toIntOrNull() ?: return
            val runKey = (block.closest("[data-mr-runkey]")?.getAttribute("data-mr-runkey") as String?) ?: return
            CodeRuns.run(runKey, fence, code, chatId)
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

    /** Source n's title at `n - 1`; null entries are numbers without a source. */
    var citationTitles: List<String?>?
    var caret: Boolean?
    var extraClass: String?

    /** Python blocks get a Run button; their outputs are kept under this key ([CodeRuns]). Null: no Run buttons. */
    var runKey: String?
}

/** Markdown as sanitised HTML; asks for highlight.js / KaTeX when the text needs them. */
val MarkdownView =
    FC<MarkdownViewProps>("MarkdownView") { props ->
        val libs = useStore(RenderLibs)
        val images = useStore(RemoteImages)
        val runs = useStore(CodeRuns)
        val titles = props.citationTitles.orEmpty()
        val titlesKey = titles.joinToString("\u0000") { it ?: "\u0001" }
        val caret = props.caret == true
        val runKey = props.runKey
        val outputs = if (runKey == null) null else CodeRuns.outputsFor(runKey, runs)
        val outputsKey = outputs?.entries?.joinToString("\u0000") { "${it.key}=${it.value}" }
        val rendered =
            useMemo(props.source, titlesKey, caret, libs.hljs, libs.katex, images, runKey, outputsKey) {
                Markdown.render(props.source, titles, caret, libs.hljs, libs.katex, images, outputs)
            }
        useEffect(rendered.usesCode, rendered.usesMath) {
            if (rendered.usesCode) RenderLibs.wantHighlight()
            if (rendered.usesMath) RenderLibs.wantKatex()
        }
        div {
            className = cx("message-render-md", props.extraClass)
            if (runKey != null) asDynamic()["data-mr-runkey"] = runKey
            dangerouslySetInnerHTML = json("__html" to rendered.html).unsafeCast<react.dom.DangerouslySetInnerHTML>()
        }
    }

private external interface ImageGroupProps : Props {
    var images: List<Block.File>
    var message: Message
}

/** Generated images (the images feature's viewer when there is one, else plain images that open in a new tab). */
private val ImageGroup =
    FC<ImageGroupProps>("MessageImages") { props ->
        val list =
            props.images.mapIndexedNotNull { i, b ->
                val url = safeImageUrl(b.file.contentUrl) ?: return@mapIndexedNotNull null
                MessageImage(url, b.file.name.ifBlank { t("message-render.image", "Image {n}", "n" to i + 1) }, b.file.id)
            }
        if (list.isEmpty()) return@FC
        val viewer = Seams.replyImages
        if (viewer != null) {
            viewer {
                images = list
                message = props.message
            }
            return@FC
        }
        div {
            className = cx("message-render-images")
            asDynamic()["data-testid"] = "mr-images"
            for ((i, im) in list.withIndex()) {
                a {
                    key = react.Key("img-$i")
                    className = cx("message-render-image-link")
                    href = im.url
                    asDynamic().target = "_blank"
                    rel = "noopener noreferrer"
                    img {
                        className = cx("message-render-image")
                        src = im.url
                        alt = im.name ?: ""
                        asDynamic().loading = "lazy"
                    }
                }
            }
        }
    }

private external interface FileChipProps : Props {
    var block: Block.File
}

/** A generated document: a chip that downloads it. */
private val FileChip =
    FC<FileChipProps>("MessageFile") { props ->
        val f = props.block.file
        val url = ownFileUrl(f.contentUrl)
        div {
            className = cx("message-render-files")
            a {
                className = cx("ui-chip", "ui-chip--sm", "message-render-file")
                asDynamic()["data-testid"] = "mr-file"
                if (url != null) {
                    href = url
                    asDynamic().download = f.name
                }
                Icon { name = IconName.Clip }
                span {
                    className = cx("truncate")
                    +f.name
                }
                span {
                    className = cx("message-render-file-size")
                    +Format.bytes(f.sizeBytes.toLong())
                }
                if (url != null) Icon { name = IconName.Download }
            }
        }
    }

private external interface EmbedProps : Props {
    var block: Block.Embed
    var n: Int
}

/** Embedded content from tools, in a sandboxed frame (scripts run, but in an opaque origin). */
private val EmbedFrame =
    FC<EmbedProps>("MessageEmbed") { props ->
        val b = props.block
        val url = b.url?.trim()?.takeIf { Citations.isWebLink(it) }
        if (url == null && b.html.isNullOrBlank()) return@FC
        iframe {
            className = cx("message-render-embed")
            title = b.title ?: t("message-render.embed", "Embedded content {n}", "n" to props.n)
            asDynamic().sandbox = "allow-scripts allow-popups"
            if (b.html != null && b.html.isNotBlank()) asDynamic().srcDoc = b.html else src = url
            asDynamic().loading = "lazy"
        }
    }

/** One of our own file URLs (`/api/v1/files/<id>/content`), or null. */
fun ownFileUrl(url: String): String? = url.takeIf { OWN_FILE.matches(it) && ".." !in it }

private val OWN_FILE = Regex("""^/api/v1/files/[^/?#\\]+/content([?#][^\\]*)?$""")

/**
 * An image URL we load: one of our own file URLs, an inline `data:image/…`, or http(s). Anything else is dropped
 * ("Open" puts the URL in a new tab, so no other path of this origin).
 */
fun safeImageUrl(url: String): String? {
    val ok = ownFileUrl(url) != null || url.startsWith("data:image/") || Citations.isWebLink(url)
    return url.takeIf { ok }
}

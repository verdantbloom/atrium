package atrium.features.messagerender

import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useId
import react.useState
import web.html.ButtonType

// ---- disclosure (shared by reasoning, tool calls and code runs) ----

external interface DisclosureProps : PropsWithChildren {
    var kind: String
    var icon: IconName
    var label: String
    var busy: Boolean?
    var tone: String?
    var defaultOpen: Boolean?
    var testId: String
    var meta: String?
}

/** A header button that shows or hides its body (`aria-expanded`), used for every collapsible block. */
private val Disclosure =
    FC<DisclosureProps>("MessageDisclosure") { props ->
        val (open, setOpen) = useState(props.defaultOpen == true)
        val bodyId = ("mr" + useId()).replace(":", "")
        div {
            className = cx("message-render-block", "message-render-${props.kind}", props.tone?.let { "message-render-block--$it" })
            asDynamic()["data-testid"] = props.testId
            asDynamic()["data-state"] = if (props.busy == true) "running" else props.tone ?: "done"
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("message-render-block-head")
                ariaExpanded = open
                asDynamic()["aria-controls"] = bodyId
                onClick = { setOpen(!open) }
                if (props.busy == true) {
                    BusyMark {}
                } else {
                    Icon { name = props.icon }
                }
                span {
                    className = cx("message-render-block-label", "message-render-shimmer".takeIf { props.busy == true })
                    +props.label
                }
                props.meta?.let {
                    span {
                        className = cx("message-render-block-meta")
                        +it
                    }
                }
                Icon {
                    name = IconName.Down
                    extraClass = "message-render-chevron"
                }
            }
            if (open) {
                div {
                    id = id(bodyId)
                    className = cx("message-render-block-body")
                    +props.children
                }
            }
        }
    }

/** A small spinner that is only decoration (the text next to it says what is happening). */
private val BusyMark =
    FC<Props>("BusyMark") {
        span {
            className = cx("ui-spinner", "message-render-spin")
            ariaHidden = true
        }
    }

/** A code block in markdown (with a fence longer than any backtick run inside). */
fun fenced(
    text: String,
    lang: String,
): String {
    val longest = Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0
    val fence = "`".repeat(maxOf(3, longest + 1))
    return "$fence$lang\n$text\n$fence"
}

// ---- reasoning ----

external interface ReasoningProps : Props {
    var block: Block.Reasoning
}

fun reasoningLabel(block: Block.Reasoning): String =
    when {
        !block.done -> {
            t("message-render.reasoning.active", "Thinking…")
        }

        block.seconds == null -> {
            t("message-render.reasoning.done", "Thought it through")
        }

        block.seconds < 1 -> {
            t("message-render.reasoning.instant", "Thought for under a second")
        }

        block.seconds == 1L -> {
            t("message-render.reasoning.one", "Thought for 1 second")
        }

        block.seconds < 60 -> {
            t("message-render.reasoning.seconds", "Thought for {n} seconds", "n" to block.seconds)
        }

        else -> {
            val minutes = block.seconds / 60
            val rest = block.seconds % 60
            if (rest == 0L) {
                t("message-render.reasoning.minutes", "Thought for {m} min", "m" to minutes)
            } else {
                t("message-render.reasoning.minutes-seconds", "Thought for {m} min {s} s", "m" to minutes, "s" to rest)
            }
        }
    }

val ReasoningBlock =
    FC<ReasoningProps>("ReasoningBlock") { props ->
        val b = props.block
        Disclosure {
            kind = "reasoning"
            icon = IconName.Spark
            label = reasoningLabel(b)
            busy = !b.done
            testId = "mr-reasoning"
            if (b.text.isBlank()) {
                p {
                    className = cx("message-render-muted")
                    +t("message-render.reasoning.empty", "No thoughts were shared.")
                }
            } else {
                MarkdownView {
                    source = b.text
                    caret = !b.done
                }
            }
        }
    }

// ---- tool calls ----

external interface ToolCallProps : Props {
    var block: Block.ToolCall

    /** The reply is still streaming (a call without a result is running, not stopped). */
    var active: Boolean
}

val ToolCallBlock =
    FC<ToolCallProps>("ToolCallBlock") { props ->
        val b = props.block
        val result = b.result
        val pending = b.status == "pending" || b.status == "queued"
        val running = result == null && props.active && !pending
        val (labelText, tone) =
            when {
                result?.failed == true -> t("message-render.tool.failed", "{name} failed", "name" to b.name) to "error"
                result != null -> t("message-render.tool.done", "Used {name}", "name" to b.name) to null
                pending -> t("message-render.tool.pending", "{name} is waiting for approval", "name" to b.name) to "waiting"
                running -> t("message-render.tool.running", "Running {name}…", "name" to b.name) to null
                else -> t("message-render.tool.stopped", "{name} did not finish", "name" to b.name) to "waiting"
            }
        Disclosure {
            kind = "tool"
            icon = if (result?.failed == true) IconName.Alert else IconName.Plug
            label = labelText
            busy = running
            this.tone = tone
            testId = "mr-tool"
            div {
                className = cx("message-render-section-label")
                +t("message-render.tool.input", "Input")
            }
            val args = b.arguments.ifBlank { "{}" }
            MarkdownView { source = fenced(Blocks.prettyJson(args), if (Blocks.isJson(args)) "json" else "") }
            if (result != null) {
                div {
                    className = cx("message-render-section-label")
                    +t("message-render.tool.result", "Result")
                }
                if (result.text.isNotEmpty()) {
                    MarkdownView { source = fenced(Blocks.prettyJson(result.text), if (Blocks.isJson(result.text)) "json" else "") }
                }
                for ((i, url) in result.images.mapNotNull(::safeImageUrl).withIndex()) {
                    img {
                        key = react.Key("tool-img-$i")
                        className = cx("message-render-image")
                        src = url
                        alt = t("message-render.tool.image", "Image from {name}", "name" to b.name)
                    }
                }
                if (result.text.isEmpty() && result.images.isEmpty()) {
                    p {
                        className = cx("message-render-muted")
                        +t("message-render.tool.no-output", "No output.")
                    }
                }
            }
        }
    }

// ---- code runs ----

external interface CodeRunProps : Props {
    var block: Block.CodeRun
}

val CodeRunBlock =
    FC<CodeRunProps>("CodeRunBlock") { props ->
        val b = props.block
        val out = b.output
        val failed = out != null && out.stderr.isNotBlank() && out.stdout.isBlank() && out.result.isBlank()
        Disclosure {
            kind = "run"
            icon = if (failed) IconName.Alert else IconName.Terminal
            label =
                (
                    if (b.done) {
                        t("message-render.run.done", "Ran {lang} code", "lang" to b.lang)
                    } else {
                        t("message-render.run.active", "Running {lang} code…", "lang" to b.lang)
                    }
                )
            busy = !b.done
            tone = if (failed) "error" else null
            defaultOpen = true
            testId = "mr-run"
            meta = b.seconds?.takeIf { it > 0 }?.let { t("message-render.run.seconds", "{n} s", "n" to it) }
            MarkdownView { source = fenced(b.code, b.lang) }
            if (out != null) {
                div {
                    className = cx("message-render-section-label")
                    +t("message-render.run.output", "Output")
                }
                if (out.stdout.isNotEmpty()) OutputText { text = out.stdout }
                if (out.result.isNotEmpty()) OutputText { text = out.result }
                if (out.stderr.isNotEmpty()) {
                    OutputText {
                        text = out.stderr
                        error = true
                    }
                }
                for ((i, url) in out.images.mapNotNull(::safeImageUrl).withIndex()) {
                    img {
                        key = react.Key("run-img-$i")
                        className = cx("message-render-image")
                        src = url
                        alt = t("message-render.run.image", "Output image {n}", "n" to i + 1)
                    }
                }
                if (out.stdout.isEmpty() && out.result.isEmpty() && out.stderr.isEmpty() && out.images.isEmpty()) {
                    p {
                        className = cx("message-render-muted")
                        +t("message-render.run.no-output", "No output.")
                    }
                }
            } else if (b.done) {
                p {
                    className = cx("message-render-muted")
                    +t("message-render.run.no-output", "No output.")
                }
            }
        }
    }

private external interface OutputTextProps : Props {
    var text: String
    var error: Boolean?
}

private val OutputText =
    FC<OutputTextProps>("RunOutput") { props ->
        pre {
            className = cx("message-render-output", "message-render-output--error".takeIf { props.error == true })
            tabIndex = 0
            ariaLabel = if (props.error == true) t("message-render.run.errors", "Errors") else t("message-render.run.output", "Output")
            +props.text
        }
    }

// ---- status lines ----

external interface StatusLinesProps : Props {
    var history: JsonArray?

    /** The reply is still streaming (an unfinished step shows a spinner). */
    var active: Boolean
}

val StatusLines =
    FC<StatusLinesProps>("StatusLines") { props ->
        val steps = Status.steps(props.history)
        val (open, setOpen) = useState(false)
        val listId = ("mrs" + useId()).replace(":", "")
        if (steps.isEmpty()) return@FC
        val last = steps.last()
        val running = props.active && !last.done && !last.error
        val expandable = steps.size > 1 || last.links.isNotEmpty()
        div {
            className = cx("message-render-status", "message-render-status--error".takeIf { last.error })
            asDynamic()["data-testid"] = "mr-status"
            asDynamic()["data-state"] = if (running) "running" else "done"
            val inner: react.ChildrenBuilder.() -> Unit = {
                if (running) {
                    BusyMark {}
                } else {
                    Icon { name = if (last.error) IconName.Alert else statusIcon(last.action) }
                }
                span {
                    className = cx("message-render-status-text", "message-render-shimmer".takeIf { running })
                    +last.text
                }
            }
            if (expandable) {
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("message-render-status-line")
                    ariaExpanded = open
                    asDynamic()["aria-controls"] = listId
                    onClick = { setOpen(!open) }
                    inner()
                    Icon {
                        name = IconName.Down
                        extraClass = "message-render-chevron"
                    }
                }
            } else {
                div {
                    className = cx("message-render-status-line")
                    role = atrium.core.ui.role("status")
                    inner()
                }
            }
            if (open) {
                ol {
                    id = id(listId)
                    className = cx("message-render-status-list")
                    for ((i, step) in steps.withIndex()) {
                        li {
                            key = react.Key("s$i")
                            span {
                                className = cx("message-render-status-step", "message-render-status-step--error".takeIf { step.error })
                                +step.text
                            }
                            if (step.links.isNotEmpty()) {
                                ol {
                                    className = cx("message-render-status-links")
                                    for ((j, link) in step.links.withIndex()) {
                                        li {
                                            key = react.Key("l$j")
                                            ExternalLink {
                                                href = link.url
                                                text = link.title ?: Citations.host(link.url) ?: link.url
                                                hint = Citations.host(link.url)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private fun statusIcon(action: String?): IconName =
    when (action) {
        "web_search", "web_search_queries_generated" -> IconName.Globe
        "knowledge_search", "queries_generated", "sources_retrieved" -> IconName.Book
        else -> IconName.Check
    }

private external interface ExternalLinkProps : Props {
    var href: String
    var text: String
    var hint: String?
}

/** A link to another site: new tab, no opener, no referrer. */
private val ExternalLink =
    FC<ExternalLinkProps>("ExternalLink") { props ->
        a {
            className = cx("message-render-link")
            href = props.href
            asDynamic().target = "_blank"
            rel = "noopener noreferrer"
            span {
                className = cx("truncate")
                +props.text
            }
            props.hint?.takeIf { it != props.text }?.let {
                span {
                    className = cx("message-render-link-hint")
                    +it
                }
            }
            Icon {
                name = IconName.External
                size = 12
            }
        }
    }

// ---- sources ----

private fun sourceIcon(kind: SourceKind): IconName =
    when (kind) {
        SourceKind.File -> IconName.Note
        SourceKind.Knowledge -> IconName.Book
        SourceKind.Web -> IconName.Globe
        SourceKind.Tool -> IconName.Plug
        SourceKind.Other -> IconName.Link
    }

private fun kindLabel(kind: SourceKind): String =
    when (kind) {
        SourceKind.File -> t("message-render.source.file", "File")
        SourceKind.Knowledge -> t("message-render.source.knowledge", "Knowledge")
        SourceKind.Web -> t("message-render.source.web", "Web")
        SourceKind.Tool -> t("message-render.source.tool", "Tool")
        SourceKind.Other -> t("message-render.source.other", "Source")
    }

external interface SourcesRowProps : Props {
    var sources: List<CitedSource>
    var onOpen: (Int?) -> Unit
}

private const val CHIPS_SHOWN = 4

/** Chips under the reply: one per source (the first few), and a button for the full list. */
val SourcesRow =
    FC<SourcesRowProps>("SourcesRow") { props ->
        val sources = props.sources
        div {
            className = cx("message-render-sources")
            role = atrium.core.ui.role("group")
            ariaLabel = t("message-render.sources", "Sources")
            asDynamic()["data-testid"] = "mr-sources"
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("message-render-sources-all")
                asDynamic()["data-testid"] = "mr-sources-all"
                onClick = { props.onOpen(null) }
                Icon { name = IconName.Book }
                +(
                    if (sources.size == 1) {
                        t("message-render.sources.one", "1 source")
                    } else {
                        t("message-render.sources.count", "{n} sources", "n" to sources.size)
                    }
                )
            }
            for (s in sources.take(CHIPS_SHOWN)) {
                button {
                    key = react.Key("c${s.n}")
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("message-render-source-chip")
                    asDynamic()["data-testid"] = "mr-source-chip"
                    asDynamic()["data-mr-source"] = s.n
                    title = s.title
                    onClick = { props.onOpen(s.n) }
                    span {
                        className = cx("sr-only")
                        +t("message-render.source.prefix", "Source ")
                    }
                    span {
                        className = cx("message-render-source-n")
                        +s.n.toString()
                    }
                    Icon { name = sourceIcon(s.kind) }
                    span {
                        className = cx("truncate")
                        +s.title
                    }
                }
            }
            if (sources.size > CHIPS_SHOWN) {
                button {
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("message-render-source-chip", "message-render-source-more")
                    onClick = { props.onOpen(null) }
                    +t("message-render.sources.more", "+{n} more", "n" to sources.size - CHIPS_SHOWN)
                }
            }
        }
    }

external interface SourcesPanelProps : Props {
    var open: Boolean
    var focus: Int?
    var sources: List<CitedSource>
    var messageId: String
    var onClose: () -> Unit
}

private const val SNIPPET_CHARS = 420

/** The side panel listing every source with its passages; opens scrolled to [SourcesPanelProps.focus]. */
val SourcesPanel =
    FC<SourcesPanelProps>("SourcesPanel") { props ->
        val prefix = "mr-src-" + props.messageId.filter { it.isLetterOrDigit() || it == '-' }
        useEffect(props.open, props.focus) {
            val n = props.focus
            if (!props.open || n == null) return@useEffect
            delay(30)
            val el = browser.document.getElementById("$prefix-$n") ?: return@useEffect
            scrollWithin(el)
            el.focus(kotlin.js.json("preventScroll" to true))
        }
        Modal {
            open = props.open
            title = t("message-render.sources.title", "Sources")
            onClose = props.onClose
            sheet = true
            testId = "mr-sources-panel"
            if (props.sources.isEmpty()) {
                p {
                    className = cx("message-render-muted")
                    +t("message-render.sources.none", "This reply has no sources.")
                }
            }
            ol {
                className = cx("message-render-source-list")
                for (s in props.sources) {
                    li {
                        key = react.Key("s${s.n}")
                        id = id("$prefix-${s.n}")
                        tabIndex = -1
                        className = cx("message-render-source", "message-render-source--focus".takeIf { s.n == props.focus })
                        asDynamic()["data-testid"] = "mr-source"
                        div {
                            className = cx("message-render-source-head")
                            span {
                                className = cx("message-render-source-n")
                                +s.n.toString()
                            }
                            Icon { name = sourceIcon(s.kind) }
                            span {
                                className = cx("message-render-source-title")
                                +s.title
                            }
                        }
                        div {
                            className = cx("message-render-source-meta")
                            span { +kindLabel(s.kind) }
                            val url = s.url
                            if (url != null) {
                                ExternalLink {
                                    href = url
                                    text = Citations.host(url) ?: url
                                }
                            }
                        }
                        for ((i, passage) in s.passages.withIndex()) {
                            Passage {
                                key = react.Key("p$i")
                                this.passage = passage
                            }
                        }
                    }
                }
            }
        }
    }

/** Scrolls the nearest scrolling ancestor so [el] is at its top (unlike `scrollIntoView`, the page itself stays put). */
private fun scrollWithin(el: dynamic) {
    var p = el.parentElement
    while (p != null && p != browser.document.body) {
        val overflow = browser.getComputedStyle(p).overflowY as String
        if ((overflow == "auto" || overflow == "scroll") && p.scrollHeight > p.clientHeight) {
            val top = el.getBoundingClientRect().top as Double - (p.getBoundingClientRect().top as Double)
            p.scrollTop = (p.scrollTop as Double) + top - 8
            return
        }
        p = p.parentElement
    }
}

private external interface PassageProps : Props {
    var passage: SourcePassage
}

private val Passage =
    FC<PassageProps>("SourcePassage") { props ->
        val text = props.passage.text.trim()
        val long = text.length > SNIPPET_CHARS
        val (all, setAll) = useState(false)
        div {
            className = cx("message-render-passage")
            p {
                className = cx("message-render-passage-text")
                +(if (long && !all) text.take(SNIPPET_CHARS).trimEnd() + "…" else text)
            }
            div {
                className = cx("message-render-passage-foot")
                props.passage.score?.let { score ->
                    span {
                        className = cx("message-render-muted")
                        +t("message-render.source.score", "Relevance {s}", "s" to score.asDynamic().toFixed(2) as String)
                    }
                }
                if (long) {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("message-render-more")
                        ariaExpanded = all
                        onClick = { setAll(!all) }
                        +(if (all) t("message-render.source.less", "Show less") else t("message-render.source.all", "Show all"))
                    }
                }
            }
        }
    }

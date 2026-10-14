package atrium.features.knowledge

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeChunkHit
import atrium.core.server.KnowledgeQueryRequest
import atrium.core.server.KnowledgeQueryResult
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useState
import web.html.ButtonType
import web.html.button

/** Passages are cut to this many characters with "Show all" (as citations are). */
private const val CUT = 420

external interface QueryPanelProps : Props {
    var kb: KnowledgeBase
}

/** "Try a search": one query against this base (`POST …/query`), the passages with their scores, best first. */
val QueryPanel =
    FC<QueryPanelProps>("KnowledgeQueryPanel") { props ->
        val kb = props.kb
        val (query, setQuery) = useState("")
        val (topK, setTopK) = useState("")
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<KnowledgeQueryResult?>(null)
        val (error, setError) = useState<ApiProblem?>(null)

        fun search() {
            if (query.isBlank() || busy) return
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    setResult(Server.knowledge.queryKnowledgeBase(kb.id, KnowledgeQueryRequest(query.trim(), topK.toIntOrNull())))
                } catch (e: ApiProblem) {
                    setResult(null)
                    setError(e)
                }
                setBusy(false)
            }
        }

        div {
            className = cx("knowledge-query")
            asDynamic()["data-testid"] = "knowledge-query"
            p {
                className = cx("knowledge-hint")
                +t(
                    "knowledge.query-lede",
                    "Ask something the documents answer and see which passages a model would get, with their scores.",
                )
            }
            form {
                className = cx("knowledge-try")
                onSubmit = { e ->
                    e.preventDefault()
                    search()
                }
                div {
                    className = cx("knowledge-search")
                    TextField {
                        label = t("knowledge.query", "Search query")
                        hideLabel = true
                        type = "search"
                        value = query
                        onChange = { setQuery(it) }
                        inputId = "knowledge-query-input"
                        autoComplete = "off"
                        placeholder = t("knowledge.query-placeholder", "e.g. How many days of leave do I get?")
                    }
                }
                SelectField {
                    label = t("knowledge.top-k", "Passages")
                    hideLabel = true
                    value = topK
                    inputId = "knowledge-query-topk"
                    options =
                        listOf(SelectOption("", t("knowledge.top-k-default", "Default count"))) +
                        listOf(3, 5, 10, 20).map { SelectOption(it.toString(), t("knowledge.top-k-n", "Top {n}", "n" to it)) }
                    onChange = { setTopK(it) }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    submit = true
                    loading = busy
                    disabled = query.isBlank()
                    testId = "knowledge-query-run"
                    +t("knowledge.search-button", "Search")
                }
            }
            error?.let { e ->
                Notice {
                    kind = if (e.status == 409) NoticeKind.Warn else NoticeKind.Error
                    span {
                        asDynamic()["data-testid"] = "knowledge-query-error"
                        +(
                            if (e.status >=
                                500
                            ) {
                                t("knowledge.source-down", "The search failed: {error}", "error" to e.text)
                            } else {
                                KnowledgeLogic.message(e)
                            }
                        )
                    }
                }
            }
            result?.let { r ->
                p {
                    className = cx("knowledge-hint")
                    asDynamic()["data-testid"] = "knowledge-query-meta"
                    +t(
                        "knowledge.query-meta",
                        "{n} in {ms} ms · {model}",
                        "n" to (if (r.items.size == 1) "1 passage" else "${r.items.size} passages"),
                        "ms" to r.tookMs,
                        "model" to "${r.embedding.engine.value}/${r.embedding.model}",
                    )
                }
                if (r.items.isEmpty()) {
                    p {
                        className = cx("knowledge-hint")
                        asDynamic()["data-testid"] = "knowledge-query-empty"
                        +t("knowledge.no-results", "Nothing relevant found.")
                    }
                } else {
                    ol {
                        className = cx("knowledge-hits")
                        asDynamic()["data-testid"] = "knowledge-hits"
                        r.items.forEachIndexed { i, hit ->
                            li {
                                key = react.Key("hit-$i-${hit.fileId}-${hit.chunkIndex}")
                                Hit { this.hit = hit }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface HitProps : Props {
    var hit: KnowledgeChunkHit
}

/** One passage: file, page or headings, score, text (cut with "Show all"). */
private val Hit =
    FC<HitProps>("KnowledgeHit") { props ->
        val hit = props.hit
        val (all, setAll) = useState(false)
        val name =
            hit.fileName
                ?: (hit.metadata["source"] as? JsonPrimitive)?.contentOrNull
                ?: t("knowledge.document", "Document")
        div {
            className = cx("knowledge-hit")
            asDynamic()["data-testid"] = "knowledge-hit"
            div {
                className = cx("knowledge-hit-head")
                span {
                    className = cx("knowledge-hit-file", "truncate")
                    +name
                }
                KnowledgeLogic.location(hit.page, hit.headingPath).takeIf { it.isNotEmpty() }?.let {
                    span {
                        className = cx("knowledge-hit-loc", "truncate")
                        +it
                    }
                }
                span {
                    className = cx("knowledge-hit-score")
                    asDynamic()["data-testid"] = "knowledge-hit-score"
                    +t("knowledge.score", "score {s}", "s" to KnowledgeLogic.score(hit.score))
                }
            }
            p {
                className = cx("knowledge-hit-text")
                +(if (all || hit.text.length <= CUT) hit.text else hit.text.take(CUT).trimEnd() + "…")
            }
            if (hit.text.length > CUT) showAll(all) { setAll(!all) }
        }
    }

private fun ChildrenBuilder.showAll(
    all: Boolean,
    toggle: () -> Unit,
) {
    button {
        type = ButtonType.button
        className = cx("knowledge-link")
        onClick = { toggle() }
        +(if (all) t("knowledge.show-less", "Show less") else t("knowledge.show-all", "Show all"))
    }
}

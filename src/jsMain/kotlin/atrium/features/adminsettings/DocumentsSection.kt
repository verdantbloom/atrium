package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Job
import atrium.core.server.JobStatus
import atrium.core.server.RetrievalCheckResult
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectOption
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

// Admin › Settings › Documents: the `retrieval` section (embedding, chunks, search, reranking, context) with its
// check, reindexing every knowledge base, and the external vector stores (VectorConnections.kt).

private fun emb(k: String) = path("embedding", k)

private fun chunk(k: String) = path("chunking", k)

private fun search(k: String) = path("search", k)

private fun rerank(k: String) = path("search", "reranker", k)

val RETRIEVAL_RULES =
    listOf(
        NumberRule(emb("batchSize"), "Batch size", min = 1.0, max = 2048.0),
        NumberRule(emb("concurrency"), "Parallel requests", min = 0.0, max = 64.0),
        NumberRule(emb("dimensions"), "Dimensions", min = 1.0, empty = kotlinx.serialization.json.JsonNull),
        NumberRule(chunk("chunkSize"), "Chunk size", min = 50.0, max = 20000.0),
        NumberRule(chunk("chunkOverlap"), "Chunk overlap", min = 0.0),
        NumberRule(search("topK"), "Results", min = 1.0, max = 100.0),
        NumberRule(search("keywordWeight"), "Keyword weight", min = 0.0, max = 1.0, integer = false),
        NumberRule(search("topKAfterRerank"), "Results after reranking", min = 1.0, max = 100.0),
        NumberRule(search("relevanceThreshold"), "Minimum relevance", min = 0.0, max = 1.0, integer = false),
        NumberRule(search("wholeDocumentMaxChars"), "Whole-document budget", min = 1.0),
    )

val RETRIEVAL_SECRETS =
    listOf(
        SecretRule(emb("apiKey"), listOf(emb("baseUrl"), emb("engine"))),
        SecretRule(rerank("apiKey"), listOf(rerank("url"), rerank("engine"))),
    )

val EMBEDDING_ENGINES =
    listOf(
        SelectOption("local_onnx", "Built in (runs on the server)"),
        SelectOption("openai", "OpenAI-compatible API"),
        SelectOption("ollama", "Ollama"),
        SelectOption("azure_openai", "Azure OpenAI"),
    )

/** Retrieval checks the server would refuse anyway, shown under the field before anything is sent. */
fun checkRetrieval(d: JsonObject): FieldErrors =
    buildMap {
        if (d.text(emb("model")).isBlank()) put(pathKey(emb("model")), "Enter the embedding model.")
        if (d.text(emb("engine")) != "local_onnx") {
            checkUrl(d.text(emb("baseUrl")), optional = false)?.let { put(pathKey(emb("baseUrl")), it) }
        }
        checkOverlap(d.text(chunk("chunkSize")), d.text(chunk("chunkOverlap")))?.let { put(pathKey(chunk("chunkOverlap")), it) }
        val template = d.text(path("contextTemplate"))
        if (template.isNotBlank() && "{{SOURCES}}" !in template && "{{CONTEXT}}" !in template) {
            put("contextTemplate", "Include {{SOURCES}} where the found text goes.")
        }
        if (d.flag(search("hybrid")) && d.text(rerank("engine")) == "external") {
            checkUrl(d.text(rerank("url")), optional = false)?.let { put(pathKey(rerank("url")), it) }
        }
    }

/** The lines of a retrieval check (embedding, reranker, vector store). */
fun retrievalCheckLines(r: RetrievalCheckResult): List<CheckLine> =
    listOf(
        CheckLine(
            "Embedding model",
            r.embedding.ok,
            checkText(r.embedding.ok, r.embedding.latencyMs, r.embedding.error?.message()) +
                (r.embedding.dimensions?.let { " ($it dimensions)" } ?: ""),
        ),
        CheckLine("Reranker", r.reranker?.ok, checkText(r.reranker?.ok, r.reranker?.latencyMs, r.reranker?.error?.message())),
        CheckLine("Vector store", r.vectorStore.ok, checkText(r.vectorStore.ok, r.vectorStore.latencyMs, r.vectorStore.error?.message())),
    )

external interface KnobFormProps : Props {
    var form: ConfigForm
}

private val RetrievalStatus =
    FC<KnobFormProps>("AdminSettingsRetrievalStatus") { props ->
        val o = props.form.state.original ?: return@FC
        val store = o["vectorStore"] as? JsonObject
        val state = o["state"] as? JsonObject
        Section {
            title = t("admin-settings.docs.status", "Status")
            testId = "as-retrieval-status"
            ul {
                className = cx("admin-settings-status")
                statusRow(
                    "Vector store",
                    listOfNotNull(store?.text(path("backend")), store?.text(path("url"))?.ifEmpty { null }).joinToString(" · "),
                )
                statusRow(
                    "Embedding size",
                    state?.text(path("embeddingDimensions"))?.ifEmpty { null }?.let { "$it dimensions" } ?: "Not known yet",
                )
                statusRow("Knowledge bases needing reindex", state?.text(path("knowledgeBasesNeedingReindex")) ?: "0")
                statusRow(
                    "Reranker",
                    listOfNotNull(
                        state?.text(path("rerankerStatus"))?.replace('_', ' '),
                        state?.text(path("rerankerError"))?.ifEmpty { null },
                    ).joinToString(": "),
                )
            }
            note("The vector store is chosen by the server's environment; switching it needs a restart and a full reindex.")
        }
        warningsText(o)?.let {
            Notice {
                kind = NoticeKind.Warn
                +it
            }
        }
    }

private fun react.ChildrenBuilder.statusRow(
    label: String,
    value: String,
) {
    li {
        className = cx("admin-settings-status-row")
        span {
            className = cx("admin-settings-status-text")
            +label
        }
        span {
            className = cx("admin-settings-check-detail")
            +value
        }
    }
}

private val RetrievalForm =
    FC<KnobFormProps>("AdminSettingsRetrieval") { props ->
        val form = props.form
        val engine = form.text(emb("engine"))
        val hybrid = form.flag(search("hybrid"))
        val (checking, setChecking) = useState(false)
        val (checkResult, setCheckResult) = useState<RetrievalCheckResult?>(null)
        val (checkError, setCheckError) = useState<ApiProblem?>(null)
        FormFrame {
            this.form = form
            testId = "as-retrieval-form"
            onSave = {
                form.saveKnob(RETRIEVAL_SECRETS, check = ::checkRetrieval, after = { _, saved -> warningsText(saved) })
            }
            RetrievalStatus { this.form = form }
            Section {
                title = t("admin-settings.embedding", "Embedding")
                description = t("admin-settings.embedding-desc", "The model that turns documents into vectors for search.")
                selectInput(form, emb("engine"), "Engine", EMBEDDING_ENGINES)
                textInput(
                    form,
                    emb("model"),
                    if (engine == "azure_openai") "Deployment" else "Model",
                    hint = "Changing it means existing documents need reindexing.",
                )
                if (engine != "local_onnx") {
                    FieldGrid {
                        textInput(
                            form,
                            emb("baseUrl"),
                            "API URL",
                            type = "url",
                            placeholder = if (engine == "ollama") "http://localhost:11434" else "https://api.openai.com/v1",
                        )
                        knobSecret(form, emb("apiKey"), "API key")
                        if (engine == "azure_openai") textInput(form, emb("apiVersion"), "API version", placeholder = "2024-02-01")
                    }
                }
                FieldGrid {
                    numberInput(form, emb("batchSize"), "Batch size", hint = "Texts per request.")
                    numberInput(form, emb("concurrency"), "Parallel requests", hint = "When embedding in the background. 0 = 32.")
                    numberInput(
                        form,
                        emb("dimensions"),
                        "Dimensions",
                        hint = "Shorter vectors, where the model supports it. Empty = the model's own.",
                    )
                }
                toggleRow(form, emb("async"), "Embed in the background", "Send a file's batches in parallel.")
            }
            Section {
                title = t("admin-settings.docs.search", "Search")
                description = t("admin-settings.docs.search-desc", "How chats find the right parts of attached documents and knowledge.")
                FieldGrid {
                    numberInput(form, search("topK"), "Results", hint = "How many chunks are given to the model.")
                    numberInput(form, search("relevanceThreshold"), "Minimum relevance", hint = "0 to 1. 0 keeps everything.")
                    numberInput(
                        form,
                        search("wholeDocumentMaxChars"),
                        "Whole-document budget",
                        hint = "Characters per reply when documents go in whole.",
                    )
                }
                toggleRow(
                    form,
                    search("fullContext"),
                    "Use whole documents",
                    "Give the model every attached document in full instead of searching. Needs a long context.",
                )
                toggleRow(
                    form,
                    search("bypassEmbedding"),
                    "Skip embedding",
                    "Uploads are only read, never split or embedded; sources go in whole.",
                )
            }
            Section {
                title = t("admin-settings.docs.chunks", "Chunks")
                selectInput(
                    form,
                    chunk("splitter"),
                    "Split by",
                    listOf(
                        SelectOption("characters", "Characters"),
                        SelectOption("tokens", "Tokens"),
                        SelectOption("model_tokenizer", "Tokens (model tokenizer)"),
                    ),
                )
                FieldGrid {
                    numberInput(form, chunk("chunkSize"), "Chunk size")
                    numberInput(form, chunk("chunkOverlap"), "Chunk overlap")
                }
                toggleRow(form, chunk("markdownHeaders"), "Split Markdown at headings first")
            }
            Section {
                title = t("admin-settings.docs.hybrid", "Hybrid search and reranking")
                toggleRow(form, search("hybrid"), "Hybrid search", "Combine keyword and vector search, then rerank the results.")
                if (hybrid) {
                    numberInput(form, search("keywordWeight"), "Keyword weight", hint = "0 to 1: how much keyword matches count.")
                    selectInput(
                        form,
                        rerank("engine"),
                        "Reranker",
                        listOf(
                            SelectOption("none", "None"),
                            SelectOption("local_onnx", "Built in (runs on the server)"),
                            SelectOption("external", "External API"),
                        ),
                    )
                    val rr = form.text(rerank("engine"))
                    if (rr != "none") {
                        textInput(form, rerank("model"), "Reranking model", placeholder = "ms-marco-MiniLM-L-6-v2")
                    }
                    if (rr == "external") {
                        FieldGrid {
                            textInput(form, rerank("url"), "Reranker URL", type = "url")
                            knobSecret(form, rerank("apiKey"), "Reranker API key")
                        }
                    }
                    if (rr != "none") numberInput(form, search("topKAfterRerank"), "Results after reranking")
                }
            }
            Section {
                title = t("admin-settings.docs.template", "Context")
                textAreaInput(
                    form,
                    path("contextTemplate"),
                    "Context template",
                    hint =
                        "How found text is given to the model. {{SOURCES}} is replaced with it, {{QUERY}} with the question. " +
                            "Empty uses the built-in template.",
                    rows = 6,
                )
                selectInput(
                    form,
                    path("contextPlacement"),
                    "Put the context in",
                    listOf(SelectOption("system", "The system message"), SelectOption("user", "The last user message")),
                )
            }
            Section {
                title = t("admin-settings.docs.check", "Test the setup")
                description =
                    t(
                        "admin-settings.docs.check-desc",
                        "Embeds a short text, reranks two passages and pings the vector store, with the values above (saved or not).",
                    )
                div {
                    className = cx("admin-settings-actions", "admin-settings-actions--start")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Check
                        loading = checking
                        testId = "as-retrieval-check"
                        onClick = {
                            setChecking(true)
                            setCheckError(null)
                            AppScope.launch {
                                try {
                                    val patch = form.unsavedPatch(RETRIEVAL_SECRETS)
                                    setCheckResult(
                                        postJson(RetrievalCheckResult.serializer(), "/api/v1/admin/retrieval/check", patch.ifEmptyNull()),
                                    )
                                } catch (e: ApiProblem) {
                                    setCheckResult(null)
                                    setCheckError(e)
                                    if (e.errors.isNotEmpty()) form.fail(e.fieldErrors(), e.text)
                                }
                                setChecking(false)
                            }
                        }
                        +t("admin-settings.docs.check-run", "Run the check")
                    }
                }
                checkResult?.let { r ->
                    CheckResult {
                        lines = retrievalCheckLines(r)
                        testId = "as-retrieval-check-result"
                    }
                }
                problemNotice(checkError, "as-retrieval-check-error")
            }
        }
    }

/** An empty patch means "use the stored settings": send no body. */
fun JsonObject.ifEmptyNull(): JsonObject? = takeIf { it.isNotEmpty() }

// ---- reindex ------------------------------------------------------------------------------------------------------

/** "Reindexed 3 knowledge bases (12 files)." from a finished reindex job. */
fun reindexSummary(job: Job): String =
    when (job.status) {
        JobStatus.Succeeded -> {
            val bases = (job.result?.get("knowledgeBases") as? JsonPrimitive)?.intOrNull ?: 0
            val files = (job.result?.get("files") as? JsonPrimitive)?.intOrNull ?: 0
            "Reindexed $bases knowledge ${if (bases == 1) "base" else "bases"} ($files ${if (files == 1) "file" else "files"})."
        }

        JobStatus.Failed -> {
            "Reindexing failed: " + (job.error?.message() ?: "unknown error")
        }

        JobStatus.Cancelled -> {
            "Reindexing was cancelled."
        }

        else -> {
            val p = job.progress
            if (p?.total != null) "Reindexing: ${p.done} of ${p.total} files…" else "Reindexing…"
        }
    }

val Job.finished: Boolean get() = status == JobStatus.Succeeded || status == JobStatus.Failed || status == JobStatus.Cancelled

external interface ReindexProps : Props {
    var runningJobId: String?
    var needing: Int
    var onDone: () -> Unit
}

private val ReindexPanel =
    FC<ReindexProps>("AdminSettingsReindex") { props ->
        val (confirm, setConfirm) = useState(false)
        val (starting, setStarting) = useState(false)
        val (jobId, setJobId) = useState(props.runningJobId)
        val (job, setJob) = useState<Job?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        useEffect(props.runningJobId) { if (props.runningJobId != null && jobId == null) setJobId(props.runningJobId) }
        // Follow the job until it ends (it is short on small servers; progress counts files).
        useEffect(jobId) {
            val id = jobId ?: return@useEffect
            for (attempt in 0 until 1800) {
                try {
                    val j = Server.platform.getJob(id)
                    setJob(j)
                    if (j.finished) {
                        props.onDone()
                        break
                    }
                } catch (e: ApiProblem) {
                    setError(e)
                    break
                }
                delay(if (attempt < 10) 300L else 1000L)
            }
        }
        val running = job?.finished == false || (jobId != null && job == null)
        Section {
            title = t("admin-settings.reindex", "Reindex knowledge")
            description =
                t(
                    "admin-settings.reindex-desc",
                    "Rebuild the search index of every knowledge base, for example after changing the embedding model. Large collections take a while.",
                )
            testId = "as-reindex"
            if (props.needing > 0) {
                Notice {
                    kind = NoticeKind.Warn
                    val what = if (props.needing == 1) "base needs" else "bases need"
                    +"${props.needing} knowledge $what reindexing to use the current embedding model."
                }
            }
            div {
                className = cx("admin-settings-actions", "admin-settings-actions--start")
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.Refresh
                    loading = starting || running
                    testId = "as-reindex-start"
                    onClick = { setConfirm(true) }
                    +t("admin-settings.reindex-start", "Reindex all knowledge")
                }
            }
            job?.let { j ->
                div {
                    className = cx("admin-settings-text")
                    role = role("status")
                    asDynamic()["data-testid"] = "as-reindex-result"
                    +reindexSummary(j)
                }
            }
            problemNotice(error, "as-reindex-error")
        }
        ConfirmDialog {
            open = confirm
            title = t("admin-settings.reindex-title", "Reindex all knowledge?")
            message = "Every file in every knowledge base is embedded again. Search may miss documents until it's done."
            confirmLabel = "Reindex"
            busy = starting
            onCancel = { setConfirm(false) }
            onConfirm = {
                setStarting(true)
                setError(null)
                AppScope.launch {
                    try {
                        val j = Server.knowledge.reindexAllKnowledge()
                        setJob(j)
                        setJobId(j.id)
                    } catch (e: ApiProblem) {
                        setError(e)
                    }
                    setStarting(false)
                    setConfirm(false)
                }
            }
        }
    }

/** Admin › Settings › Documents: embedding, search, chunks, reranking, context, check, reindex, vector stores. */
val DocumentsSection =
    FC<Props>("AdminSettingsDocuments") {
        val form = useKnobForm("retrieval", "retrieval", RETRIEVAL_RULES)
        val state = form.state.original?.get("state") as? JsonObject
        div {
            className = cx("admin-settings-stack")
            RetrievalForm { this.form = form }
            if (form.loaded) {
                ReindexPanel {
                    runningJobId = state?.text(path("reindexJobId"))?.ifEmpty { null }
                    needing = state?.text(path("knowledgeBasesNeedingReindex"))?.toIntOrNull() ?: 0
                    onDone = { if (!form.dirty) form.reload() }
                }
                VectorConnectionsPanel {}
            }
        }
    }

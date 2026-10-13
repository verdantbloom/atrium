package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.SelectOption
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useState

// ---- embedding ----------------------------------------------------------------------------------------------------

private val ENGINE = path("RAG_EMBEDDING_ENGINE")
private val MODEL = path("RAG_EMBEDDING_MODEL")

val EMBEDDING_RULES =
    listOf(
        NumberRule(path("RAG_EMBEDDING_BATCH_SIZE"), "Batch size", min = 1.0),
        NumberRule(path("RAG_EMBEDDING_CONCURRENT_REQUESTS"), "Parallel requests", min = 0.0),
    )

fun checkEmbedding(d: JsonObject): FieldErrors =
    buildMap {
        if (d.text(MODEL).isBlank()) put(pathKey(MODEL), "Enter the embedding model.")
        val urlPath =
            when (d.text(ENGINE)) {
                "openai" -> path("openai_config", "url")
                "ollama" -> path("ollama_config", "url")
                "azure_openai" -> path("azure_openai_config", "url")
                else -> null
            }
        if (urlPath != null) checkUrl(d.text(urlPath), optional = false)?.let { put(pathKey(urlPath), it) }
    }

/** Drop the response-only `status` flag. */
fun withoutStatus(o: JsonObject): JsonObject = JsonObject(o - "status")

private val EmbeddingForm =
    FC<Props>("AdminSettingsEmbedding") {
        val form = useConfigForm("embedding", EMBEDDING_RULES, prepare = ::withoutStatus) { AdminSettingsApi.embedding() }
        val engine = form.text(ENGINE)
        FormFrame {
            this.form = form
            testId = "as-embedding-form"
            onSave = {
                form.save(::checkEmbedding) { body, original ->
                    val saved = withoutStatus(AdminSettingsApi.saveEmbedding(body))
                    if (saved.text(ENGINE) != original.text(ENGINE) || saved.text(MODEL) != original.text(MODEL)) {
                        toast("Reindex your knowledge so search uses the new model.", ToastKind.Info)
                    }
                    saved
                }
            }
            Section {
                title = t("admin-settings.embedding", "Embedding")
                description = t("admin-settings.embedding-desc", "The model that turns documents into vectors for search.")
                selectInput(
                    form,
                    ENGINE,
                    "Engine",
                    listOf(
                        SelectOption("", "Built in (runs on the server)"),
                        SelectOption("openai", "OpenAI-compatible API"),
                        SelectOption("ollama", "Ollama"),
                        SelectOption("azure_openai", "Azure OpenAI"),
                    ),
                )
                textInput(form, MODEL, "Model", hint = "Changing it means existing documents need reindexing.")
                when (engine) {
                    "openai" -> {
                        FieldGrid {
                            textInput(
                                form,
                                path("openai_config", "url"),
                                "API URL",
                                type = "url",
                                placeholder = "https://api.openai.com/v1",
                            )
                            secretInput(form, path("openai_config", "key"), "API key")
                        }
                    }

                    "ollama" -> {
                        FieldGrid {
                            textInput(
                                form,
                                path("ollama_config", "url"),
                                "Ollama URL",
                                type = "url",
                                placeholder = "http://localhost:11434",
                            )
                            secretInput(form, path("ollama_config", "key"), "API key", hint = "Only if your Ollama needs one.")
                        }
                    }

                    "azure_openai" -> {
                        FieldGrid {
                            textInput(form, path("azure_openai_config", "url"), "Endpoint", type = "url")
                            secretInput(form, path("azure_openai_config", "key"), "API key")
                            textInput(form, path("azure_openai_config", "version"), "API version", placeholder = "2024-02-01")
                        }
                    }
                }
                FieldGrid {
                    numberInput(form, path("RAG_EMBEDDING_BATCH_SIZE"), "Batch size")
                    numberInput(form, path("RAG_EMBEDDING_CONCURRENT_REQUESTS"), "Parallel requests", hint = "0 = no limit.")
                }
                toggleRow(
                    form,
                    path("ENABLE_ASYNC_EMBEDDING"),
                    "Embed in the background",
                    "Uploads finish sooner; search catches up shortly after.",
                )
            }
        }
    }

// ---- retrieval ----------------------------------------------------------------------------------------------------

private val HYBRID = path("ENABLE_RAG_HYBRID_SEARCH")
private val RERANK_ENGINE = path("RAG_RERANKING_ENGINE")
private val CHUNK_SIZE = path("CHUNK_SIZE")
private val CHUNK_OVERLAP = path("CHUNK_OVERLAP")
private val EXTENSIONS = path("ALLOWED_FILE_EXTENSIONS")

/** The server skips `null` in a partial update; `""` is how a limit is removed (it then reads back as null). */
private val NO_LIMIT = JsonPrimitive("")

val DOCUMENT_RULES =
    listOf(
        NumberRule(path("TOP_K"), "Results", min = 1.0),
        NumberRule(CHUNK_SIZE, "Chunk size", min = 1.0),
        NumberRule(CHUNK_OVERLAP, "Chunk overlap", min = 0.0),
        NumberRule(path("TOP_K_RERANKER"), "Results after reranking", min = 1.0),
        NumberRule(path("RELEVANCE_THRESHOLD"), "Minimum relevance", min = 0.0, max = 1.0, integer = false),
        NumberRule(path("HYBRID_BM25_WEIGHT"), "Keyword weight", min = 0.0, max = 1.0, integer = false),
        NumberRule(path("FILE_MAX_SIZE"), "Largest file", min = 0.0, exclusiveMin = true, integer = false, empty = NO_LIMIT),
        NumberRule(path("FILE_MAX_COUNT"), "Files per upload", min = 1.0, empty = NO_LIMIT),
    )

val DOCUMENT_LISTS: ListRules = mapOf(EXTENSIONS to ::parseExtensions)

fun checkDocuments(d: JsonObject): FieldErrors =
    buildMap {
        checkOverlap(d.text(CHUNK_SIZE), d.text(CHUNK_OVERLAP))?.let { put(pathKey(CHUNK_OVERLAP), it) }
        if (d.flag(HYBRID) && d.text(RERANK_ENGINE) == "external") {
            checkUrl(d.text(path("RAG_EXTERNAL_RERANKER_URL")), optional = false)?.let { put("RAG_EXTERNAL_RERANKER_URL", it) }
        }
    }

/** The body of a documents save: only the top-level settings that changed (the server keeps the rest). */
fun documentsUpdate(
    original: JsonObject,
    body: JsonObject,
): JsonObject = JsonObject(changedKeys(original, body).filter { it != "web" && it in body }.associateWith { body[it]!! })

/** Warn when the server turned hybrid search back off (it does when the reranker can't be loaded). */
fun hybridNote(
    sent: JsonObject,
    saved: JsonObject,
): String? =
    if (sent.flag(HYBRID) && !saved.flag(HYBRID)) {
        "Hybrid search was turned off: the server couldn't load the reranking model. Check the model name or the reranker URL."
    } else {
        null
    }

private val RetrievalForm =
    FC<Props>("AdminSettingsRetrieval") {
        val form = useConfigForm("documents", DOCUMENT_RULES, DOCUMENT_LISTS, ::withoutStatus) { AdminSettingsApi.retrieval() }
        val hybrid = form.flag(HYBRID)
        FormFrame {
            this.form = form
            testId = "as-documents-form"
            onSave = {
                form.save(::checkDocuments, ::hybridNote) { body, original ->
                    withoutStatus(AdminSettingsApi.saveRetrieval(documentsUpdate(original, body)))
                }
            }
            Section {
                title = t("admin-settings.docs.search", "Search")
                description = t("admin-settings.docs.search-desc", "How chats find the right parts of attached documents and knowledge.")
                numberInput(form, path("TOP_K"), "Results", hint = "How many chunks are given to the model.")
                toggleRow(
                    form,
                    path("RAG_FULL_CONTEXT"),
                    "Use whole documents",
                    "Give the model every document in full instead of searching. Needs a long context.",
                )
                toggleRow(
                    form,
                    path("BYPASS_EMBEDDING_AND_RETRIEVAL"),
                    "Skip embedding",
                    "Send extracted text as is, without vector search.",
                )
            }
            Section {
                title = t("admin-settings.docs.chunks", "Chunks")
                selectInput(
                    form,
                    path("TEXT_SPLITTER"),
                    "Split by",
                    listOf(
                        SelectOption("", "Characters"),
                        SelectOption("token", "Tokens"),
                        SelectOption("token_transformers", "Tokens (model tokenizer)"),
                    ),
                )
                FieldGrid {
                    numberInput(form, CHUNK_SIZE, "Chunk size")
                    numberInput(form, CHUNK_OVERLAP, "Chunk overlap")
                }
                toggleRow(form, path("ENABLE_MARKDOWN_HEADER_TEXT_SPLITTER"), "Split Markdown at headings first")
            }
            Section {
                title = t("admin-settings.docs.hybrid", "Hybrid search and reranking")
                toggleRow(form, HYBRID, "Hybrid search", "Combine keyword and vector search, then rerank the results.")
                if (hybrid) {
                    selectInput(
                        form,
                        RERANK_ENGINE,
                        "Reranker",
                        listOf(SelectOption("", "Built in (runs on the server)"), SelectOption("external", "External API")),
                    )
                    textInput(form, path("RAG_RERANKING_MODEL"), "Reranking model", hint = "Leave empty to rank by vector similarity only.")
                    if (form.text(RERANK_ENGINE) == "external") {
                        FieldGrid {
                            textInput(
                                form,
                                path("RAG_EXTERNAL_RERANKER_URL"),
                                "Reranker URL",
                                type = "url",
                                error = form.state.errors["RAG_EXTERNAL_RERANKER_URL"],
                            )
                            secretInput(form, path("RAG_EXTERNAL_RERANKER_API_KEY"), "Reranker API key")
                        }
                    }
                    FieldGrid {
                        numberInput(form, path("TOP_K_RERANKER"), "Results after reranking")
                        numberInput(form, path("RELEVANCE_THRESHOLD"), "Minimum relevance", hint = "0 to 1. 0 keeps everything.")
                        numberInput(form, path("HYBRID_BM25_WEIGHT"), "Keyword weight", hint = "0 to 1: how much keyword matches count.")
                    }
                }
            }
            Section {
                title = t("admin-settings.docs.uploads", "Uploads")
                FieldGrid {
                    numberInput(form, path("FILE_MAX_SIZE"), "Largest file (MB)", hint = "Empty = no limit.")
                    numberInput(form, path("FILE_MAX_COUNT"), "Files per upload", hint = "Empty = no limit.")
                }
                listInput(
                    form,
                    EXTENSIONS,
                    "Allowed file types",
                    hint = "Extensions, comma-separated (pdf, docx, md). Empty allows every type.",
                    placeholder = "pdf, docx, md",
                )
            }
            Section {
                title = t("admin-settings.docs.template", "Prompt")
                textAreaInput(
                    form,
                    path("RAG_TEMPLATE"),
                    "Context template",
                    hint = "How found text is given to the model. {{CONTEXT}} is replaced with it.",
                    rows = 6,
                )
            }
        }
    }

// ---- reindex ------------------------------------------------------------------------------------------------------

private val ReindexPanel =
    FC<Props>("AdminSettingsReindex") {
        val (confirm, setConfirm) = useState(false)
        val (busy, setBusy) = useState(false)
        Section {
            title = t("admin-settings.reindex", "Reindex knowledge")
            description =
                t(
                    "admin-settings.reindex-desc",
                    "Rebuild the search index of every knowledge base, for example after changing the embedding model. Large collections take a while.",
                )
            testId = "as-reindex"
            div {
                className = cx("admin-settings-actions")
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.Refresh
                    loading = busy
                    testId = "as-reindex-start"
                    onClick = { setConfirm(true) }
                    +t("admin-settings.reindex-start", "Reindex all knowledge")
                }
            }
        }
        ConfirmDialog {
            open = confirm
            title = t("admin-settings.reindex-title", "Reindex all knowledge?")
            message = "Every file in every knowledge base is processed again. Search may miss documents until it's done."
            confirmLabel = "Reindex"
            this.busy = busy
            onCancel = { setConfirm(false) }
            onConfirm = {
                setBusy(true)
                AppScope.launch {
                    try {
                        AdminSettingsApi.reindexKnowledge()
                        toast("Knowledge reindexed", ToastKind.Ok)
                    } catch (e: ApiError) {
                        toast(e.detail, ToastKind.Error)
                    }
                    setBusy(false)
                    setConfirm(false)
                }
            }
        }
    }

/** Admin › Settings › Documents: embedding, search, chunks, hybrid search, uploads, reindex. */
val DocumentsSection =
    FC<Props>("AdminSettingsDocuments") {
        div {
            className = cx("admin-settings-stack")
            EmbeddingForm {}
            RetrievalForm {}
            ReindexPanel {}
        }
    }

package atrium.features.knowledge

import atrium.core.api.ApiError
import atrium.core.api.jsonObject
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.submit

/** The vector stores the server can read from. */
private val PROVIDERS = listOf(SelectOption("qdrant", "Qdrant"), SelectOption("pgvector", "pgvector"), SelectOption("milvus", "Milvus"))

private const val NEW_CONNECTION = "__new"

/** The `source` object of an external base. */
fun externalSource(
    collection: String,
    contentField: String,
    vectorField: String,
): JsonObject {
    val config =
        buildMap<String, Any?> {
            put("content_field", contentField.trim())
            if (vectorField.isNotBlank()) put("vector_field", vectorField.trim())
        }
    return jsonObject("name" to collection.trim(), "config" to config)
}

external interface ExternalSourceDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onSaved: (KnowledgeBase) -> Unit
}

/** Admins: a read-only base backed by a collection in an external vector store (a stored or a new connection). */
val ExternalSourceDialog =
    FC<ExternalSourceDialogProps>("KnowledgeExternalSourceDialog") { props ->
        val (connections, setConnections) = useState<List<ExternalConnection>?>(null)
        val (connection, setConnection) = useState(NEW_CONNECTION)
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (provider, setProvider) = useState("qdrant")
        val (endpoint, setEndpoint) = useState("")
        val (apiKey, setApiKey) = useState("")
        val (collection, setCollection) = useState("")
        val (contentField, setContentField) = useState("")
        val (vectorField, setVectorField) = useState("")
        val (testQuery, setTestQuery) = useState("")
        val (busy, setBusy) = useState(false)
        val (error, setError) = useState<String?>(null)
        val isNew = connection == NEW_CONNECTION

        useEffect(props.open) {
            if (!props.open) return@useEffect
            setError(null)
            setBusy(false)
            setName("")
            setDescription("")
            setEndpoint("")
            setApiKey("")
            setCollection("")
            setContentField("")
            setVectorField("")
            setTestQuery("")
            val list =
                try {
                    KnowledgeApi.connections()
                } catch (e: ApiError) {
                    setError(KnowledgeLogic.message(e))
                    emptyList()
                }
            setConnections(list)
            setConnection(list.firstOrNull { it.enabled }?.id ?: NEW_CONNECTION)
        }

        fun missing(): String? =
            when {
                name.isBlank() -> t("knowledge.name-required", "Give it a name.")
                isNew && endpoint.isBlank() -> t("knowledge.endpoint-required", "Enter the address of the vector store.")
                collection.isBlank() -> t("knowledge.collection-required", "Enter the collection to read from.")
                contentField.isBlank() -> t("knowledge.content-field-required", "Enter the field that holds the text.")
                isNew && testQuery.isBlank() -> t("knowledge.test-required", "Enter a test search.")
                else -> null
            }

        fun save() {
            if (busy) return
            missing()?.let {
                setError(it)
                return
            }
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val source = externalSource(collection, contentField, vectorField)
                    val kb =
                        if (isNew) {
                            val conn =
                                jsonObject(
                                    "name" to name.trim(),
                                    "provider" to provider,
                                    "endpoint" to endpoint.trim(),
                                    "auth_config" to (if (apiKey.isBlank()) null else mapOf("api_key" to apiKey)),
                                )
                            KnowledgeApi.createExternalSource(name.trim(), description.trim(), conn, source, testQuery.trim())
                        } else {
                            KnowledgeApi.createExternal(name.trim(), description.trim(), connection, source)
                        }
                    props.onSaved(kb)
                } catch (e: ApiError) {
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(false)
            }
        }

        Modal {
            open = props.open
            title = t("knowledge.external-title", "Connect an external source")
            onClose = props.onClose
            wide = true
            testId = "knowledge-external-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("knowledge.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "knowledge-external-save"
                        onClick = { save() }
                        +t("knowledge.connect", "Connect")
                    }
                }
            form {
                className = cx("knowledge-form")
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                p {
                    className = cx("knowledge-hint")
                    +t(
                        "knowledge.external-lede",
                        "The knowledge base reads from a collection in your own vector store. It is read-only here: documents are managed in the store.",
                    )
                }
                TextField {
                    label = t("knowledge.name", "Name")
                    value = name
                    onChange = { setName(it) }
                    inputId = "knowledge-external-name"
                    autoComplete = "off"
                }
                TextArea {
                    label = t("knowledge.description", "Description")
                    value = description
                    onChange = { setDescription(it) }
                    rows = 2
                    inputId = "knowledge-external-description"
                }
                SelectField {
                    label = t("knowledge.connection", "Connection")
                    value = connection
                    options =
                        connections.orEmpty().map { c ->
                            SelectOption(c.id, "${c.name} (${c.provider})" + if (c.enabled) "" else " · off")
                        } + SelectOption(NEW_CONNECTION, t("knowledge.new-connection", "New connection…"))
                    onChange = { setConnection(it) }
                }
                if (isNew) {
                    div {
                        className = cx("knowledge-form-row")
                        SelectField {
                            label = t("knowledge.provider", "Store")
                            value = provider
                            options = PROVIDERS
                            onChange = { setProvider(it) }
                        }
                        TextField {
                            label = t("knowledge.endpoint", "Address")
                            value = endpoint
                            onChange = { setEndpoint(it) }
                            inputId = "knowledge-external-endpoint"
                            autoComplete = "off"
                            placeholder = if (provider == "pgvector") "postgresql://user:pass@host/db" else "http://localhost:6333"
                        }
                    }
                    TextField {
                        label = t("knowledge.api-key", "API key (optional)")
                        type = "password"
                        value = apiKey
                        onChange = { setApiKey(it) }
                        inputId = "knowledge-external-key"
                        autoComplete = "off"
                    }
                }
                div {
                    className = cx("knowledge-form-row")
                    TextField {
                        label = t("knowledge.collection", "Collection")
                        value = collection
                        onChange = { setCollection(it) }
                        inputId = "knowledge-external-collection"
                        autoComplete = "off"
                    }
                    TextField {
                        label = t("knowledge.content-field", "Text field")
                        value = contentField
                        onChange = { setContentField(it) }
                        inputId = "knowledge-external-content"
                        autoComplete = "off"
                        placeholder = if (provider == "qdrant") "payload.text" else "text"
                    }
                }
                TextField {
                    label = t("knowledge.vector-field", "Vector field (if the collection has several)")
                    value = vectorField
                    onChange = { setVectorField(it) }
                    inputId = "knowledge-external-vector"
                    autoComplete = "off"
                }
                if (isNew) {
                    TextField {
                        label = t("knowledge.test-query", "Test search")
                        value = testQuery
                        onChange = { setTestQuery(it) }
                        inputId = "knowledge-external-test"
                        autoComplete = "off"
                        hint = t("knowledge.test-query-hint", "Atrium runs this search first and only connects if it finds something.")
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                button {
                    type = ButtonType.submit
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                }
            }
        }
    }

external interface ExternalPanelProps : Props {
    var kb: KnowledgeBase
}

/** An external base: where it reads from, and (admins) a test search against it. */
val ExternalPanel =
    FC<ExternalPanelProps>("KnowledgeExternalPanel") { props ->
        val user = useStoreSelect(Session) { it.user }
        val source = props.kb.external
        val (query, setQuery) = useState("")
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<RetrieveResult?>(null)
        val (error, setError) = useState<String?>(null)

        fun search() {
            val connectionId = source?.connectionId ?: return
            if (query.isBlank()) return
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val src = source.collection?.let { jsonObject("name" to it, "config" to (source.config ?: JsonObject(emptyMap()))) }
                    setResult(KnowledgeApi.retrieveTest(connectionId, query.trim(), src))
                } catch (e: ApiError) {
                    setResult(null)
                    setError(
                        if (e.status >=
                            500
                        ) {
                            t("knowledge.source-down", "The source didn't answer. Check that it is running and reachable from the server.")
                        } else {
                            KnowledgeLogic.message(e)
                        },
                    )
                }
                setBusy(false)
            }
        }

        section {
            className = cx("knowledge-external")
            asDynamic()["data-testid"] = "knowledge-external"
            asDynamic()["aria-label"] = t("knowledge.source", "Source")
            div {
                className = cx("ui-section-label")
                +t("knowledge.source", "Source")
            }
            dl {
                className = cx("knowledge-facts")
                dt { +t("knowledge.provider", "Store") }
                dd { +(source?.provider ?: "—") }
                dt { +t("knowledge.collection", "Collection") }
                dd { +(source?.collection ?: "—") }
                dt { +t("knowledge.content-field", "Text field") }
                dd { +(source?.contentField ?: "—") }
            }
            p {
                className = cx("knowledge-hint")
                +t(
                    "knowledge.external-body",
                    "Documents live in the external store, so they aren't listed here. Attach this knowledge base to a chat to search it.",
                )
            }
            if (user?.isAdmin == true && source?.connectionId != null) {
                div {
                    className = cx("ui-section-label")
                    +t("knowledge.try-search", "Try a search")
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
                            label = t("knowledge.try-query", "Search the source")
                            hideLabel = true
                            type = "search"
                            value = query
                            onChange = { setQuery(it) }
                            inputId = "knowledge-try-query"
                            autoComplete = "off"
                            placeholder = t("knowledge.try-placeholder", "Ask something the documents answer…")
                        }
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        submit = true
                        loading = busy
                        testId = "knowledge-try"
                        +t("knowledge.search-button", "Search")
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                result?.let { r ->
                    if (r.documents.isEmpty()) {
                        p {
                            className = cx("knowledge-hint")
                            +t("knowledge.no-results", "Nothing found.")
                        }
                    } else {
                        ol {
                            className = cx("knowledge-hits")
                            asDynamic()["data-testid"] = "knowledge-hits"
                            r.documents.forEachIndexed { i, doc ->
                                val meta = r.metadatas.getOrNull(i)
                                li {
                                    key = react.Key("hit-$i")
                                    className = cx("knowledge-hit")
                                    div {
                                        className = cx("knowledge-hit-head")
                                        span {
                                            className = cx("truncate")
                                            +(meta?.get("source").str ?: meta?.get("name").str ?: t("knowledge.document", "Document"))
                                        }
                                        r.distances.getOrNull(i)?.let { d ->
                                            span {
                                                className = cx("knowledge-hit-score")
                                                +t("knowledge.score", "score {s}", "s" to (kotlin.math.round(d * 100) / 100).toString())
                                            }
                                        }
                                    }
                                    p {
                                        className = cx("knowledge-hit-text")
                                        +doc.ifBlank { t("knowledge.empty-text", "(no text)") }.take(600)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

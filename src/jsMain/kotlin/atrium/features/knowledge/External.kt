package atrium.features.knowledge

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeBaseCreate
import atrium.core.server.KnowledgeExternalSourceCreate
import atrium.core.server.KnowledgeQueryResult
import atrium.core.server.Server
import atrium.core.server.VectorConnection
import atrium.core.server.VectorConnectionCollectionListItem
import atrium.core.server.VectorConnectionProvider
import atrium.core.server.VectorConnectionTestSearch
import atrium.core.state.AppScope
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

/** The store names as people know them. */
fun providerLabel(p: VectorConnectionProvider): String =
    when (p) {
        VectorConnectionProvider.Qdrant -> "Qdrant"
        VectorConnectionProvider.Pgvector -> "pgvector"
        VectorConnectionProvider.Opensearch -> "OpenSearch"
        VectorConnectionProvider.Elasticsearch -> "Elasticsearch"
        else -> p.value
    }

/** The text field the client suggests (Rule 23): `payload.text` for Qdrant, `text` otherwise. */
fun textFieldHint(p: VectorConnectionProvider?): String = if (p == VectorConnectionProvider.Qdrant) "payload.text" else "text"

external interface ExternalBaseDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onSaved: (KnowledgeBase) -> Unit
}

/**
 * Admins: a read-only base on a collection of a stored vector connection (Rule 23). "Try a search" runs the test search
 * first; creating runs it again on the server, which refuses a vector size mismatch or a failing store.
 */
val ExternalBaseDialog =
    FC<ExternalBaseDialogProps>("KnowledgeExternalBaseDialog") { props ->
        val (connections, setConnections) = useState<List<VectorConnection>?>(null)
        val (connectionId, setConnectionId) = useState("")
        val (collections, setCollections) = useState<List<VectorConnectionCollectionListItem>>(emptyList())
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (collection, setCollection) = useState("")
        val (textField, setTextField) = useState("")
        val (vectorField, setVectorField) = useState("")
        val (testQuery, setTestQuery) = useState("test")
        val (busy, setBusy) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        val (trial, setTrial) = useState<KnowledgeQueryResult?>(null)
        val connection = connections?.firstOrNull { it.id == connectionId }

        useEffect(props.open) {
            if (!props.open) return@useEffect
            setError(null)
            setBusy(null)
            setName("")
            setDescription("")
            setCollection("")
            setTextField("")
            setVectorField("")
            setTestQuery("test")
            setTrial(null)
            val list =
                try {
                    Server.knowledge.listVectorConnections().items
                } catch (e: ApiProblem) {
                    setError(KnowledgeLogic.message(e))
                    emptyList()
                }
            setConnections(list)
            setConnectionId(list.firstOrNull { it.enabled }?.id ?: list.firstOrNull()?.id ?: "")
        }

        useEffect(connectionId) {
            setCollections(emptyList())
            if (connectionId.isEmpty()) return@useEffect
            try {
                setCollections(Server.knowledge.listVectorConnectionCollections(connectionId).items)
            } catch (_: ApiProblem) {
                // The collection can still be typed in.
            }
        }

        fun missing(): String? =
            when {
                connectionId.isEmpty() -> t("knowledge.connection-required", "Choose a connection.")
                collection.isBlank() -> t("knowledge.collection-required", "Enter the collection to read from.")
                textField.isBlank() -> t("knowledge.content-field-required", "Enter the field that holds the text.")
                else -> null
            }

        fun tryIt() {
            missing()?.let {
                setError(it)
                return
            }
            setBusy("try")
            setError(null)
            AppScope.launch {
                try {
                    setTrial(
                        Server.knowledge.testVectorConnectionSearch(
                            connectionId,
                            VectorConnectionTestSearch(
                                collection.trim(),
                                textField.trim(),
                                vectorField.trim().ifEmpty { null },
                                testQuery.ifBlank { "test" },
                                5,
                            ),
                        ),
                    )
                } catch (e: ApiProblem) {
                    setTrial(null)
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(null)
            }
        }

        fun save() {
            if (busy != null) return
            if (name.isBlank()) {
                setError(t("knowledge.name-required", "Give it a name."))
                return
            }
            missing()?.let {
                setError(it)
                return
            }
            setBusy("save")
            setError(null)
            AppScope.launch {
                try {
                    props.onSaved(
                        Server.knowledge.createKnowledgeBase(
                            KnowledgeBaseCreate(
                                name = name.trim(),
                                description = description.trim(),
                                external =
                                    KnowledgeExternalSourceCreate(
                                        vectorConnectionId = connectionId,
                                        collection = collection.trim(),
                                        textField = textField.trim(),
                                        vectorField = vectorField.trim().ifEmpty { null },
                                        testQuery = testQuery.ifBlank { null },
                                    ),
                            ),
                        ),
                    )
                } catch (e: ApiProblem) {
                    setError(KnowledgeLogic.message(e))
                }
                setBusy(null)
            }
        }

        Modal {
            open = props.open
            title = t("knowledge.external-title", "New external knowledge base")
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
                        variant = ButtonVariant.Secondary
                        loading = busy == "try"
                        disabled = connections.isNullOrEmpty()
                        testId = "knowledge-external-try"
                        onClick = { tryIt() }
                        +t("knowledge.try-search", "Try a search")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy == "save"
                        disabled = connections.isNullOrEmpty()
                        testId = "knowledge-external-save"
                        onClick = { save() }
                        +t("knowledge.create", "Create")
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
                        "Reads a collection that already exists in a vector store. It is read-only here: Atrium never changes the collection.",
                    )
                }
                if (connections != null && connections.isEmpty()) {
                    Notice {
                        kind = NoticeKind.Info
                        span {
                            asDynamic()["data-testid"] = "knowledge-external-no-connections"
                            +t(
                                "knowledge.no-connections",
                                "There are no vector connections yet. Add one in the admin settings (Retrieval › Vector connections) first.",
                            )
                        }
                    }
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
                    value = connectionId
                    inputId = "knowledge-external-connection"
                    options =
                        connections.orEmpty().map { c ->
                            SelectOption(c.id, "${c.name} (${providerLabel(c.provider)})" + if (c.enabled) "" else " · off")
                        }
                    onChange = { setConnectionId(it) }
                }
                div {
                    className = cx("knowledge-form-row")
                    TextField {
                        label = t("knowledge.collection", "Collection")
                        value = collection
                        onChange = { setCollection(it) }
                        inputId = "knowledge-external-collection"
                        autoComplete = "off"
                        hint =
                            collections.takeIf { it.isNotEmpty() }?.let { list ->
                                t(
                                    "knowledge.collections-found",
                                    "In this store: {names}",
                                    "names" to list.take(6).joinToString(", ") { it.name },
                                )
                            }
                    }
                    TextField {
                        label = t("knowledge.content-field", "Text field")
                        value = textField
                        onChange = { setTextField(it) }
                        inputId = "knowledge-external-text-field"
                        autoComplete = "off"
                        placeholder = textFieldHint(connection?.provider)
                    }
                }
                div {
                    className = cx("knowledge-form-row")
                    TextField {
                        label = t("knowledge.vector-field", "Vector field (optional)")
                        value = vectorField
                        onChange = { setVectorField(it) }
                        inputId = "knowledge-external-vector-field"
                        autoComplete = "off"
                    }
                    TextField {
                        label = t("knowledge.test-query", "Test search")
                        value = testQuery
                        onChange = { setTestQuery(it) }
                        inputId = "knowledge-external-test"
                        autoComplete = "off"
                    }
                }
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        span {
                            asDynamic()["data-testid"] = "knowledge-external-error"
                            +it
                        }
                    }
                }
                trial?.let { r ->
                    p {
                        className = cx("knowledge-hint")
                        asDynamic()["data-testid"] = "knowledge-external-trial"
                        +t(
                            "knowledge.trial",
                            "The test search found {n}.",
                            "n" to (if (r.items.size == 1) "1 passage" else "${r.items.size} passages"),
                        )
                    }
                    if (r.items.isNotEmpty()) {
                        ol {
                            className = cx("knowledge-hits")
                            r.items.take(3).forEachIndexed { i, hit ->
                                li {
                                    key = react.Key("t$i")
                                    className = cx("knowledge-hit")
                                    div {
                                        className = cx("knowledge-hit-head")
                                        span {
                                            className = cx("knowledge-hit-file", "truncate")
                                            +(hit.fileName ?: t("knowledge.document", "Document"))
                                        }
                                        span {
                                            className = cx("knowledge-hit-score")
                                            +t("knowledge.score", "score {s}", "s" to KnowledgeLogic.score(hit.score))
                                        }
                                    }
                                    p {
                                        className = cx("knowledge-hit-text")
                                        +hit.text.take(300)
                                    }
                                }
                            }
                        }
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

/** An external base: where it reads from (store, connection, collection, fields, embedding model). */
val ExternalPanel =
    FC<ExternalPanelProps>("KnowledgeExternalPanel") { props ->
        val source = props.kb.external
        val emb = props.kb.embedding
        section {
            className = cx("knowledge-external")
            asDynamic()["data-testid"] = "knowledge-external"
            asDynamic()["aria-label"] = t("knowledge.source", "Source")
            dl {
                className = cx("knowledge-facts")
                dt { +t("knowledge.provider", "Store") }
                dd { +(source?.provider?.let { providerLabel(it) } ?: "—") }
                dt { +t("knowledge.connection", "Connection") }
                dd { +(source?.connectionName ?: "—") }
                dt { +t("knowledge.collection", "Collection") }
                dd { +(source?.collection ?: "—") }
                dt { +t("knowledge.content-field", "Text field") }
                dd { +(source?.textField ?: "—") }
                if (source?.vectorField != null) {
                    dt { +t("knowledge.vector-field-short", "Vector field") }
                    dd { +source.vectorField.orEmpty() }
                }
                if (emb != null) {
                    dt { +t("knowledge.embedding", "Embedding") }
                    dd { +"${emb.model} (${emb.dimensions})" }
                }
            }
            p {
                className = cx("knowledge-hint")
                +t(
                    "knowledge.external-body",
                    "Its documents live in the external store, so they aren't listed here. Use “Try a search” to see what it returns, or attach it to a chat.",
                )
            }
            Button {
                variant = ButtonVariant.Ghost
                size = ButtonSize.Sm
                onClick = {
                    atrium.core.nav.Nav
                        .go("/workspace/knowledge/${props.kb.id}?tab=search", replace = true)
                }
                +t("knowledge.try-search", "Try a search")
            }
        }
    }

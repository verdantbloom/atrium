package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeQueryResult
import atrium.core.server.Server
import atrium.core.server.VectorConnection
import atrium.core.server.VectorConnectionCollectionListItem
import atrium.core.server.VectorConnectionCreate
import atrium.core.server.VectorConnectionOptions
import atrium.core.server.VectorConnectionProvider
import atrium.core.server.VectorConnectionTestSearch
import atrium.core.server.VectorConnectionUpdate
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

// External vector stores (knowledge.md rules 22–23): stored connections that admins create external knowledge bases
// on. `/api/v1/admin/vector-connections`: list, create (tested before saving), edit, delete (refused while bases use
// it), list collections and "Try a search".

/** What the editor holds; numbers stay text until saved. */
data class VectorDraft(
    val name: String = "",
    val provider: String = "qdrant",
    val endpoint: String = "",
    val username: String = "",
    val apiKey: String = "",
    val schema: String = "",
    val verifyTls: Boolean = true,
    val timeoutSeconds: String = "15",
    val enabled: Boolean = true,
)

fun VectorConnection.toDraft(): VectorDraft =
    VectorDraft(
        name = name,
        provider = provider.value,
        endpoint = endpoint,
        username = username.orEmpty(),
        apiKey = apiKey.orEmpty(),
        schema = options.schema.orEmpty(),
        verifyTls = options.verifyTls ?: true,
        timeoutSeconds = options.timeoutSeconds?.toString() ?: "15",
        enabled = enabled,
    )

/** Field problems of a draft before it is sent. */
fun checkVectorDraft(d: VectorDraft): FieldErrors =
    buildMap {
        if (d.name.isBlank()) put("name", "Enter a name.")
        checkUrl(d.endpoint, optional = d.provider == "pgvector")?.let { if (d.provider != "pgvector") put("endpoint", it) }
        if (d.endpoint.isBlank()) put("endpoint", "Enter the store's address.")
        val timeout = d.timeoutSeconds.trim()
        if (timeout.isNotEmpty() && (timeout.toIntOrNull() == null || timeout.toInt() !in 1..300)) {
            put("options.timeoutSeconds", "Enter whole seconds from 1 to 300.")
        }
    }

fun VectorDraft.options(): VectorConnectionOptions =
    VectorConnectionOptions(
        schema = schema.trim().ifEmpty { null }.takeIf { provider == "pgvector" },
        verifyTls = verifyTls,
        timeoutSeconds = timeoutSeconds.trim().toIntOrNull(),
    )

fun VectorDraft.toCreate(): VectorConnectionCreate =
    VectorConnectionCreate(
        name = name.trim(),
        provider = VectorConnectionProvider(provider),
        endpoint = endpoint.trim(),
        username = username.trim().ifEmpty { null },
        apiKey = apiKey.ifEmpty { null },
        options = options(),
        enabled = enabled,
    )

/**
 * The changes of [d] against the stored [c]. The key is sent whenever the address changes (the mask then makes the
 * server ask for the key again, rule 22a) or when a new one was typed.
 */
fun VectorDraft.toUpdate(c: VectorConnection): Pair<VectorConnectionUpdate, Set<String>> {
    val stored = c.toDraft()
    val endpointChanged = endpoint.trim() != stored.endpoint
    val keyChanged = apiKey != stored.apiKey
    val clear = mutableSetOf<String>()
    if (username.isBlank() && stored.username.isNotEmpty()) clear += "username"
    if (keyChanged && apiKey.isEmpty()) clear += "apiKey"
    val update =
        VectorConnectionUpdate(
            name = name.trim().takeIf { it != stored.name },
            endpoint = endpoint.trim().takeIf { endpointChanged },
            username = username.trim().ifEmpty { null }.takeIf { username.trim() != stored.username },
            apiKey = apiKey.ifEmpty { null }.takeIf { keyChanged || endpointChanged },
            options = options().takeIf { it != stored.options() },
            enabled = enabled.takeIf { it != stored.enabled },
        )
    return update to clear
}

private val PROVIDERS =
    listOf(
        SelectOption("qdrant", "Qdrant"),
        SelectOption("pgvector", "PostgreSQL (pgvector)"),
        SelectOption("opensearch", "OpenSearch"),
        SelectOption("elasticsearch", "Elasticsearch"),
    )

private fun providerLabel(p: String) = PROVIDERS.firstOrNull { it.value == p }?.label ?: p

external interface VectorEditorProps : Props {
    /** null = a new connection. */
    var editing: VectorConnection?
    var open: Boolean
    var onClose: () -> Unit
    var onSaved: (VectorConnection) -> Unit
}

private val VectorEditor =
    FC<VectorEditorProps>("AdminSettingsVectorEditor") { props ->
        val c = props.editing
        val (d, setD) = useState(VectorDraft())
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (problem, setProblem) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        useEffect(props.open, c?.id) {
            setD(c?.toDraft() ?: VectorDraft())
            setErrors(emptyMap())
            setProblem(null)
        }
        val save = {
            val errs = checkVectorDraft(d)
            setErrors(errs)
            if (errs.isEmpty()) {
                setBusy(true)
                setProblem(null)
                AppScope.launch {
                    try {
                        val saved =
                            if (c == null) {
                                Server.knowledge.createVectorConnection(d.toCreate())
                            } else {
                                val (update, clear) = d.toUpdate(c)
                                Server.knowledge.updateVectorConnection(c.id, update, clear)
                            }
                        toast(if (c == null) "Vector store added" else "Vector store saved", ToastKind.Ok)
                        props.onSaved(saved)
                    } catch (e: ApiProblem) {
                        setErrors(e.fieldErrors())
                        setProblem(e.text)
                    }
                    setBusy(false)
                }
            }
        }
        Modal {
            open = props.open
            title = if (c == null) "Add a vector store" else "Edit ${c.name}"
            onClose = props.onClose
            testId = "as-vector-editor"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +"Cancel"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "as-vector-save"
                        onClick = save
                        +(if (c == null) "Connect and add" else "Save")
                    }
                }
            form {
                className = cx("admin-settings-dialog-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    if (!busy) save()
                }
                TextField {
                    label = "Name"
                    value = d.name
                    inputId = "as-vector-name"
                    error = errors["name"]
                    onChange = { v -> setD { it.copy(name = v) } }
                }
                SelectField {
                    label = "Store"
                    value = d.provider
                    options = PROVIDERS
                    inputId = "as-vector-provider"
                    disabled = c != null
                    hint = if (c != null) "The store type can't change." else null
                    onChange = { v -> setD { it.copy(provider = v) } }
                }
                TextField {
                    label = if (d.provider == "pgvector") "Connection (host:port/database)" else "Address"
                    value = d.endpoint
                    inputId = "as-vector-endpoint"
                    type = if (d.provider == "pgvector") null else "url"
                    placeholder = if (d.provider == "pgvector") "db.internal:5432/vectors" else "http://qdrant:6333"
                    error = errors["endpoint"]
                    onChange = { v -> setD { it.copy(endpoint = v) } }
                }
                div {
                    className = cx("admin-settings-grid")
                    TextField {
                        label = "User name"
                        value = d.username
                        inputId = "as-vector-username"
                        autoComplete = "off"
                        hint = "pgvector, or basic sign-in for OpenSearch and Elasticsearch."
                        error = errors["username"]
                        onChange = { v -> setD { it.copy(username = v) } }
                    }
                    TextField {
                        label = if (d.provider == "pgvector") "Password" else "API key or password"
                        value = d.apiKey
                        inputId = "as-vector-apikey"
                        type = "password"
                        autoComplete = "new-password"
                        hint = if (d.apiKey == SECRET_MASK) "Saved. Type it again when you change the address." else null
                        error = errors["apiKey"]
                        onChange = { v -> setD { it.copy(apiKey = v) } }
                    }
                    if (d.provider == "pgvector") {
                        TextField {
                            label = "Schema"
                            value = d.schema
                            inputId = "as-vector-schema"
                            placeholder = "public"
                            error = errors["options.schema"]
                            onChange = { v -> setD { it.copy(schema = v) } }
                        }
                    }
                    TextField {
                        label = "Time limit (seconds)"
                        value = d.timeoutSeconds
                        inputId = "as-vector-timeout"
                        error = errors["options.timeoutSeconds"]
                        onChange = { v -> setD { it.copy(timeoutSeconds = v) } }
                    }
                }
                div {
                    className = cx("admin-settings-dialog-toggle")
                    Toggle {
                        label = "Verify TLS certificates"
                        checked = d.verifyTls
                        onChange = { v -> setD { it.copy(verifyTls = v) } }
                    }
                }
                div {
                    className = cx("admin-settings-dialog-toggle")
                    Toggle {
                        label = "Enabled"
                        checked = d.enabled
                        onChange = { v -> setD { it.copy(enabled = v) } }
                    }
                }
                problem?.let {
                    div {
                        asDynamic()["data-testid"] = "as-vector-error"
                        Notice {
                            kind = NoticeKind.Error
                            +it
                        }
                    }
                }
            }
        }
    }

external interface VectorSearchProps : Props {
    var connection: VectorConnection?
    var onClose: () -> Unit
}

/** "Try a search": pick a collection, say where the text is, and see what comes back. */
private val VectorTrySearch =
    FC<VectorSearchProps>("AdminSettingsVectorSearch") { props ->
        val c = props.connection
        val (collections, setCollections) = useState<List<VectorConnectionCollectionListItem>?>(null)
        val (collection, setCollection) = useState("")
        val (textField, setTextField) = useState("")
        val (vectorField, setVectorField) = useState("")
        val (query, setQuery) = useState("test")
        val (busy, setBusy) = useState(false)
        val (result, setResult) = useState<KnowledgeQueryResult?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        useEffect(c?.id) {
            setCollections(null)
            setResult(null)
            setProblem(null)
            if (c == null) return@useEffect
            setTextField(if (c.provider == VectorConnectionProvider.Qdrant) "payload.text" else "text")
            try {
                val list = Server.knowledge.listVectorConnectionCollections(c.id).items
                setCollections(list)
                setCollection(list.firstOrNull()?.name.orEmpty())
            } catch (e: ApiProblem) {
                setCollections(emptyList())
                setProblem(e)
            }
        }
        val run = {
            if (c != null && collection.isNotBlank()) {
                setBusy(true)
                setProblem(null)
                AppScope.launch {
                    try {
                        setResult(
                            Server.knowledge.testVectorConnectionSearch(
                                c.id,
                                VectorConnectionTestSearch(
                                    collection = collection,
                                    textField = textField.trim(),
                                    vectorField = vectorField.trim().ifEmpty { null },
                                    query = query.ifBlank { "test" },
                                ),
                            ),
                        )
                    } catch (e: ApiProblem) {
                        setResult(null)
                        setProblem(e)
                    }
                    setBusy(false)
                }
            }
        }
        Modal {
            open = c != null
            title = "Try a search${c?.let { " in ${it.name}" } ?: ""}"
            onClose = props.onClose
            wide = true
            testId = "as-vector-search"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +"Close"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Search
                        loading = busy
                        disabled = collection.isBlank()
                        testId = "as-vector-search-run"
                        onClick = run
                        +"Search"
                    }
                }
            form {
                className = cx("admin-settings-dialog-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    if (!busy) run()
                }
                if (collections == null) {
                    Skeleton { lines = 2 }
                } else {
                    SelectField {
                        label = "Collection"
                        value = collection
                        inputId = "as-vector-collection"
                        options =
                            collections
                                .map { col ->
                                    SelectOption(
                                        col.name,
                                        col.name +
                                            listOfNotNull(col.dimensions?.let { "$it dims" }, col.count?.let { "$it entries" })
                                                .joinToString(", ")
                                                .let { if (it.isEmpty()) "" else " ($it)" },
                                    )
                                }.ifEmpty { listOf(SelectOption("", "No collections found")) }
                        onChange = { setCollection(it) }
                    }
                }
                div {
                    className = cx("admin-settings-grid")
                    TextField {
                        label = "Text field"
                        value = textField
                        inputId = "as-vector-textfield"
                        hint = "Where each hit's text is (a dotted path for Qdrant payloads)."
                        onChange = { setTextField(it) }
                    }
                    TextField {
                        label = "Vector field"
                        value = vectorField
                        inputId = "as-vector-vectorfield"
                        hint = "Only for named vectors or a custom column."
                        onChange = { setVectorField(it) }
                    }
                }
                TextField {
                    label = "Search for"
                    value = query
                    inputId = "as-vector-query"
                    onChange = { setQuery(it) }
                }
                problemNotice(problem, "as-vector-search-error")
                result?.let { r ->
                    div {
                        className = cx("admin-settings-text")
                        val hits = if (r.items.size == 1) "hit" else "hits"
                        +"${r.items.size} $hits in ${r.tookMs} ms, embedded with ${r.embedding.model}."
                    }
                    ol {
                        className = cx("admin-settings-hits")
                        asDynamic()["data-testid"] = "as-vector-hits"
                        for (hit in r.items) {
                            li {
                                className = cx("admin-settings-hit")
                                div {
                                    className = cx("admin-settings-list-title")
                                    +(hit.fileName ?: "Hit")
                                    Tag {
                                        tone = TagTone.Muted
                                        +"score ${(hit.score * 100).toInt() / 100.0}"
                                    }
                                }
                                div {
                                    className = cx("admin-settings-list-sub")
                                    +hit.text.take(400)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** The list of stored vector store connections with add, edit, delete and "Try a search". */
val VectorConnectionsPanel =
    FC<Props>("AdminSettingsVectorConnections") {
        val (list, setList) = useState<List<VectorConnection>?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (editorOpen, setEditorOpen) = useState(false)
        val (editing, setEditing) = useState<VectorConnection?>(null)
        val (searching, setSearching) = useState<VectorConnection?>(null)
        val (deleting, setDeleting) = useState<VectorConnection?>(null)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val (deleteError, setDeleteError) = useState<String?>(null)
        useEffect(reload) {
            try {
                setList(Server.knowledge.listVectorConnections().items)
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        Section {
            title = t("admin-settings.vector", "External vector stores")
            description =
                t(
                    "admin-settings.vector-desc",
                    "Stores you already fill yourself. Admins create external knowledge bases on their collections.",
                )
            testId = "as-vector-connections"
            when {
                loadError != null -> {
                    problemNotice(loadError, "as-vector-load-error")
                }

                list == null -> {
                    Skeleton { lines = 2 }
                }

                list.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Server
                        title = "No vector stores yet"
                        body = "Add Qdrant, pgvector, OpenSearch or Elasticsearch to search collections you manage elsewhere."
                    }
                }

                else -> {
                    ul {
                        className = cx("admin-settings-list")
                        for (c in list) {
                            li {
                                key = react.Key(c.id)
                                className = cx("admin-settings-list-row")
                                asDynamic()["data-testid"] = "as-vector-row"
                                div {
                                    className = cx("admin-settings-list-main")
                                    div {
                                        className = cx("admin-settings-list-title")
                                        span {
                                            className = cx("admin-settings-ellipsis")
                                            +c.name
                                        }
                                        Tag {
                                            tone = TagTone.Muted
                                            +providerLabel(c.provider.value)
                                        }
                                        if (!c.enabled) {
                                            Tag {
                                                tone = TagTone.Warn
                                                +"Off"
                                            }
                                        }
                                    }
                                    div {
                                        className = cx("admin-settings-list-sub")
                                        +c.endpoint
                                        +" · "
                                        +"${c.knowledgeBaseCount} knowledge ${if (c.knowledgeBaseCount == 1) "base" else "bases"}"
                                    }
                                }
                                div {
                                    className = cx("admin-settings-list-actions")
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        icon = IconName.Search
                                        ariaLabel = "Try a search in ${c.name}"
                                        testId = "as-vector-try"
                                        onClick = { setSearching(c) }
                                        +"Try"
                                    }
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        icon = IconName.Pencil
                                        ariaLabel = "Edit ${c.name}"
                                        testId = "as-vector-edit"
                                        onClick = {
                                            setEditing(c)
                                            setEditorOpen(true)
                                        }
                                        +"Edit"
                                    }
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        icon = IconName.Trash
                                        ariaLabel = "Delete ${c.name}"
                                        testId = "as-vector-delete"
                                        onClick = {
                                            setDeleteError(null)
                                            setDeleting(c)
                                        }
                                        +"Delete"
                                    }
                                }
                            }
                        }
                    }
                }
            }
            div {
                className = cx("admin-settings-actions", "admin-settings-actions--start")
                Button {
                    variant = ButtonVariant.Secondary
                    icon = IconName.Plus
                    testId = "as-vector-add"
                    onClick = {
                        setEditing(null)
                        setEditorOpen(true)
                    }
                    +"Add a vector store"
                }
            }
            deleteError?.let {
                div {
                    asDynamic()["data-testid"] = "as-vector-delete-error"
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
        VectorEditor {
            open = editorOpen
            this.editing = editing
            onClose = { setEditorOpen(false) }
            onSaved = {
                setEditorOpen(false)
                setReload { it + 1 }
            }
        }
        VectorTrySearch {
            connection = searching
            onClose = { setSearching(null) }
        }
        ConfirmDialog {
            open = deleting != null
            title = "Delete ${deleting?.name ?: "this vector store"}?"
            message = "The connection is removed. The data in the store itself is not touched."
            confirmLabel = "Delete"
            danger = true
            busy = deleteBusy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val c = deleting
                if (c != null) {
                    setDeleteBusy(true)
                    AppScope.launch {
                        try {
                            Server.knowledge.deleteVectorConnection(c.id)
                            toast("Vector store deleted", ToastKind.Ok)
                            setReload { it + 1 }
                        } catch (e: ApiProblem) {
                            setDeleteError(
                                if (e.code == "vector_connections.in_use") {
                                    "${c.name} is used by external knowledge bases. Delete those first."
                                } else {
                                    e.text
                                },
                            )
                        }
                        setDeleteBusy(false)
                        setDeleting(null)
                    }
                }
            }
        }
    }

package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Nav
import atrium.core.server.AccessControl
import atrium.core.server.ApiProblem
import atrium.core.server.Http
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.server.ToolServer
import atrium.core.server.ToolServerAuthType
import atrium.core.server.ToolServerCheckRequest
import atrium.core.server.ToolServerCheckResult
import atrium.core.server.ToolServerKind
import atrium.core.server.ToolServerToolInfo
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.InputType

/** `/workspace/tools/new`. */
val NewToolServerPage = FC<RouteProps>("NewToolServerPage") { ToolServerEditor { serverId = null } }

/** `/workspace/tools/:id`. */
val EditToolServerPage =
    FC<RouteProps>("EditToolServerPage") { props ->
        ToolServerEditor {
            key = react.Key(props.params["id"] ?: "")
            serverId = props.params["id"]
        }
    }

private external interface ToolServerEditorProps : Props {
    var serverId: String?
}

/**
 * `PATCH /tool-servers/{id}` with a merge patch built by [ToolServerPatch]: the generated operation can't send `null`
 * inside `config` (a removed header, "every tool", the default timeout), so the body is sent as JSON through [Http].
 */
private suspend fun patchToolServer(
    id: String,
    body: JsonObject,
    ifMatch: Int,
): ToolServer =
    Http.json(
        serializer = ToolServer.serializer(),
        method = "PATCH",
        path = "/api/v1/tool-servers/${Http.seg(id)}",
        headers = listOf("If-Match" to "\"$ifMatch\""),
        body = Http.RequestBody.JsonBody(body),
    )

private fun currentServerOf(e: ApiProblem): ToolServer? =
    e.current?.let { runCatching { ServerJson.decodeFromJsonElement(ToolServer.serializer(), it) }.getOrNull() }

/**
 * Add or edit a tool server (owners and admins): kind, address, the OpenAPI document or MCP transport, sign-in,
 * headers, timeout, which tools models get and which ask first, and who can use it. "Check connection" tries the
 * settings in the form without saving. People who can only use the server see what it is and its tools.
 */
private val ToolServerEditor =
    FC<ToolServerEditorProps>("ToolServerEditor") { props ->
        val me = useStore(Auth).me ?: return@FC
        val admin = Rights.isAdmin(me)
        val id = props.serverId
        val (server, setServer) = useState<ToolServer?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (original, setOriginal) = useState(ToolServerForm())
        val (f, setF) = useState(ToolServerForm())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (accessErrors, setAccessErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (conflict, setConflict) = useState<ToolServer?>(null)
        val (saving, setSaving) = useState(false)
        val (checking, setChecking) = useState(false)
        val (check, setCheck) = useState<ToolServerCheckResult?>(null)
        val (known, setKnown) = useState<List<ToolServerToolInfo>>(emptyList())
        val (confirmDelete, setConfirmDelete) = useState(false)
        val rules = AccessLogic.rules(me, "tools")

        fun adopt(s: ToolServer) {
            val form = ToolServerForm.of(s)
            setServer(s)
            setOriginal(form)
            setF(form)
            setConflict(null)
            setErrors(emptyMap())
            setAccessErrors(emptyMap())
            setFormError(null)
        }

        useEffect(id) {
            if (id == null) return@useEffect
            try {
                adopt(Server.tools.getToolServer(id))
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        useEffect(id, server?.lastCheckedAt) {
            if (id == null || server == null) return@useEffect
            try {
                setKnown(Server.tools.listToolServerTools(id).items)
            } catch (_: ApiProblem) {
                // The list stays empty: the editor then offers to check the connection.
            }
        }

        fun page(block: react.ChildrenBuilder.() -> Unit) {
            div {
                className = cx("ui-page", "prompts-tools-editor")
                BackLink {
                    to = TOOLS_PATH
                    label = "Tools"
                }
                block()
            }
        }

        if (id == null && !Rights.createToolServers(me)) {
            page {
                EmptyState {
                    icon = IconName.Lock
                    title = "You can't add tool servers"
                    body = "Adding your own tool servers needs an administrator to turn on personal tool servers for you."
                }
            }
            return@FC
        }
        if (loadError != null) {
            page {
                EmptyState {
                    icon = IconName.Plug
                    title = if (loadError.isNotFound) "Tool server not found" else "Couldn't open this tool server"
                    body = if (loadError.isNotFound) "It was removed, or it isn't shared with you." else problemText(loadError, "open it")
                }
            }
            return@FC
        }
        if (id != null && server == null) {
            page { Skeleton { lines = 8 } }
            return@FC
        }
        if (server != null && !ToolServerLogic.isOwner(server)) {
            page { ReaderView { this.server = server } }
            return@FC
        }

        fun update(change: (ToolServerForm) -> ToolServerForm) = setF { change(it) }

        fun showProblem(
            e: ApiProblem,
            sentAccess: AccessControl?,
        ) {
            val fields = e.fieldMessages()
            when {
                e.code == ApiProblem.VALIDATION_FAILED && fields.isNotEmpty() -> {
                    val mapped = fields.filterKeys { !it.startsWith("access") }.mapValues { (k, v) -> fieldText(k, v) }
                    setErrors(mapped)
                    setAccessErrors(AccessLogic.errors(fields, sentAccess))
                    setFormError("Check the highlighted fields.")
                }

                e.code == ApiProblem.VERSION_MISMATCH -> {
                    setConflict(currentServerOf(e) ?: server)
                }

                e.code == "tools.server_limit" -> {
                    setFormError("You already have as many tool servers as you may own. Remove one first.")
                }

                else -> {
                    setFormError(problemText(e, if (server == null) "add tool servers" else "change this server"))
                }
            }
        }

        fun runCheck() {
            val errs = f.validate().filterKeys { it != "name" && it != "description" }
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            setChecking(true)
            setCheck(null)
            AppScope.launch {
                try {
                    val r =
                        Server.tools.checkToolServerConfig(
                            ToolServerCheckRequest(f.kind, f.configInput(admin), toolServerId = server?.id),
                        )
                    setCheck(r)
                    if (r.tools.isNotEmpty()) setKnown(r.tools)
                } catch (e: ApiProblem) {
                    showProblem(e, null)
                } finally {
                    setChecking(false)
                }
            }
        }

        fun save() {
            if (saving) return
            val errs = f.validate()
            setErrors(errs)
            setAccessErrors(emptyMap())
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            val access = AccessLogic.toControl(f.access, readOnly = true)
            AppScope.launch {
                setSaving(true)
                try {
                    if (server == null) {
                        val sent = access.takeIf { rules.canShare }
                        try {
                            val created = Server.tools.createToolServer(f.toCreate(admin, sent))
                            Toasts.show("${created.name} added. Check the connection to load its tools.", ToastKind.Ok)
                            Nav.go("/workspace/tools/${created.id}", replace = true)
                        } catch (e: ApiProblem) {
                            showProblem(e, sent)
                        }
                    } else {
                        val sent = access.takeIf { rules.canShare && !AccessLogic.same(it, server.access) }
                        val body = ToolServerPatch.body(original, f, admin, sent)
                        if (body == null) {
                            Toasts.show("Nothing to save", ToastKind.Info)
                            return@launch
                        }
                        try {
                            val saved = patchToolServer(server.id, body, server.version)
                            adopt(saved)
                            Toasts.show("Saved", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            showProblem(e, sent)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        val knownNames = (known.map { it.name } + f.filter + f.confirmTools).distinct()

        page {
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +(server?.name ?: "Add tool server")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +(
                            if (server == null) {
                                "Connect an OpenAPI web service or an MCP server. Nothing is contacted until you check or use it."
                            } else {
                                listOfNotNull(
                                    ToolServerLogic.kindLabel(server.kind),
                                    ToolServerLogic.statusLabel(server.status),
                                    server.owner.name
                                        .takeIf { server.owner.id != me.id }
                                        ?.let { "by $it" },
                                    server.lastCheckedAt?.let { "checked ${Format.dateTime(Format.epochSeconds(it))}" },
                                ).joinToString(" · ")
                            }
                        )
                    }
                }
            }
            if (server?.status?.value == "not_loading" && server.lastError != null) {
                Notice {
                    kind = NoticeKind.Warn
                    +"The last check failed: ${server.lastError}"
                }
            }
            if (conflict != null) {
                div {
                    className = cx("prompts-tools-conflict")
                    asDynamic()["data-testid"] = "tool-conflict"
                    Notice {
                        kind = NoticeKind.Warn
                        +(
                            "Someone else changed this server while you were editing. Load their version to continue; " +
                                "your unsaved changes here will be replaced."
                        )
                    }
                    div {
                        className = cx("prompts-tools-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Refresh
                            testId = "tool-reload"
                            onClick = {
                                AppScope.launch {
                                    try {
                                        adopt(Server.tools.getToolServer(server!!.id))
                                    } catch (e: ApiProblem) {
                                        Toasts.show(problemText(e, "load it"), ToastKind.Error)
                                    }
                                }
                            }
                            +"Load their version"
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            onClick = { setConflict(null) }
                            +"Keep editing"
                        }
                    }
                }
            }
            form {
                className = cx("prompts-tools-form")
                asDynamic()["data-testid"] = "tool-server-form"
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("prompts-tools-grid")
                    SelectField {
                        label = "Kind"
                        inputId = "tool-kind"
                        value = f.kind.value
                        disabled = server != null
                        hint = if (server != null) "The kind can't change: add a new server instead." else null
                        options = listOf(SelectOption("mcp", "MCP server"), SelectOption("openapi", "OpenAPI web service"))
                        onChange = { v -> update { it.copy(kind = ToolServerKind(v)) } }
                    }
                    TextField {
                        label = "Name"
                        inputId = "tool-name"
                        value = f.name
                        error = errors["name"]
                        autoFocus = server == null
                        onChange = { v -> update { it.copy(name = v) } }
                    }
                }
                TextArea {
                    label = "Description (optional)"
                    inputId = "tool-description"
                    rows = 2
                    value = f.description
                    error = errors["description"]
                    onChange = { v -> update { it.copy(description = v) } }
                }
                TextField {
                    label = if (f.isOpenApi) "Base address" else "MCP endpoint"
                    inputId = "tool-base-url"
                    type = "url"
                    value = f.baseUrl
                    placeholder = if (f.isOpenApi) "https://tickets.example.com/api" else "https://tickets.example.com/mcp"
                    hint =
                        if (f.isOpenApi) {
                            "Operation paths are added to it."
                        } else {
                            "The address Atrium sends the MCP messages to."
                        }
                    error = errors["config.baseUrl"]
                    autoComplete = "off"
                    onChange = { v -> update { it.copy(baseUrl = v) } }
                }
                if (f.isOpenApi) {
                    div {
                        className = cx("prompts-tools-grid")
                        SelectField {
                            label = "OpenAPI document"
                            inputId = "tool-spec-source"
                            value = if (f.specInline) "inline" else "url"
                            options = listOf(SelectOption("url", "Load it from an address"), SelectOption("inline", "Paste it here"))
                            onChange = { v -> update { it.copy(specInline = v == "inline") } }
                        }
                        if (!f.specInline) {
                            TextField {
                                label = "Document address"
                                inputId = "tool-spec-url"
                                value = f.specUrl
                                hint = "Relative to the base address (openapi.json), or a full address."
                                error = errors["config.openapi.specUrl"]
                                autoComplete = "off"
                                onChange = { v -> update { it.copy(specUrl = v) } }
                            }
                        }
                    }
                    if (f.specInline) {
                        TextArea {
                            label = "OpenAPI 3.0 or 3.1 document (JSON or YAML)"
                            inputId = "tool-inline-spec"
                            rows = 8
                            value = f.inlineSpec
                            error = errors["config.openapi.inlineSpec"] ?: errors["config.openapi"]
                            onChange = { v -> update { it.copy(inlineSpec = v) } }
                        }
                    }
                } else {
                    SelectField {
                        label = "Transport"
                        inputId = "tool-transport"
                        value = f.transport
                        options = ToolServerLogic.TRANSPORTS.map { SelectOption(it, ToolServerLogic.transportLabel(it)) }
                        onChange = { v -> update { it.copy(transport = v) } }
                    }
                }
                if (admin) {
                    div {
                        className = cx("prompts-tools-field")
                        Toggle {
                            label = "Local server: it may be on this machine or a private network"
                            checked = f.local
                            onChange = { on -> update { it.copy(local = on) } }
                        }
                        p {
                            className = cx("prompts-tools-hint")
                            +"Only admins can set this. Other servers may only reach public addresses."
                        }
                        errors["config.local"]?.let {
                            p {
                                className = cx("prompts-tools-error")
                                +it
                            }
                        }
                    }
                }
                AuthFields {
                    form = f
                    onChange = { change -> update(change) }
                    this.errors = errors
                    isNew = server == null
                }
                HeadersEditor {
                    rows = f.headers
                    error = errors["config.headers"] ?: errors.entries.firstOrNull { it.key.startsWith("config.headers") }?.value
                    onChange = { rows -> update { it.copy(headers = rows) } }
                }
                TextField {
                    label = "Timeout per call, in seconds (optional)"
                    inputId = "tool-timeout"
                    type = "number"
                    value = f.timeout
                    placeholder = "Server default"
                    error = errors["config.timeoutSeconds"]
                    onChange = { v -> update { it.copy(timeout = v) } }
                }
                ToolChoices {
                    form = f
                    names = knownNames
                    onChange = { change -> update(change) }
                    error =
                        errors.entries
                            .firstOrNull {
                                it.key.startsWith(
                                    "config.toolFilter",
                                ) || it.key.startsWith("config.confirmTools")
                            }?.value
                }
                if (rules.canShare || f.access.principals.isNotEmpty()) {
                    AccessEditor {
                        value = f.access
                        onChange = { a -> update { it.copy(access = a) } }
                        this.rules = rules
                        useOnly = true
                        privateText = if (admin) "Only you and other admins" else "Only you"
                        this.errors = accessErrors
                    }
                }
                div {
                    className = cx("prompts-tools-check-area")
                    asDynamic()["data-testid"] = "tool-check-area"
                    if (checking) {
                        Spinner {
                            small = true
                            label = "Checking the connection"
                        }
                    }
                    check?.let { r ->
                        CheckResultView {
                            result = r
                            fallbackName = f.name.ifBlank { "the server" }
                        }
                    }
                }
                formError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                div {
                    className = cx("prompts-tools-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        testId = "tool-save"
                        +(if (server == null) "Add server" else "Save")
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Refresh
                        loading = checking
                        testId = "tool-check"
                        onClick = { runCheck() }
                        +"Check connection"
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = { Nav.go(TOOLS_PATH) }
                        +"Cancel"
                    }
                    if (server != null) {
                        span { className = cx("prompts-tools-spacer") }
                        Button {
                            variant = ButtonVariant.Danger
                            icon = IconName.Trash
                            testId = "tool-delete"
                            onClick = { setConfirmDelete(true) }
                            +"Remove"
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = "Remove tool server?"
            message =
                "${server?.name} will be removed for everyone it's shared with, with everyone's sign-ins. " +
                "Chats and models that use it keep working without its tools."
            confirmLabel = "Remove"
            danger = true
            busy = saving
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                val s = server
                if (s != null && !saving) {
                    setSaving(true)
                    AppScope.launch {
                        try {
                            Server.tools.deleteToolServer(s.id)
                            Toasts.show("${s.name} removed", ToastKind.Ok)
                            Nav.go(TOOLS_PATH)
                        } catch (e: ApiProblem) {
                            setConfirmDelete(false)
                            Toasts.show(problemText(e, "remove this server"), ToastKind.Error)
                        } finally {
                            setSaving(false)
                        }
                    }
                }
            }
        }
    }

/** Server field messages in the editor's words where the server's are terse. */
private fun fieldText(
    field: String,
    message: String,
): String =
    when {
        message.contains("secret again", ignoreCase = true) || message.lowercase().startsWith("enter the secret") -> {
            "The address changed: enter the ${if (field.endsWith("clientSecret")) "client secret" else "key"} again."
        }

        else -> {
            message
        }
    }

private external interface AuthFieldsProps : Props {
    var form: ToolServerForm
    var onChange: ((ToolServerForm) -> ToolServerForm) -> Unit
    var errors: Map<String, String>
    var isNew: Boolean
}

/** The sign-in method and its settings (features/tools.md §Sign-in). */
private val AuthFields =
    FC<AuthFieldsProps>("AuthFields") { props ->
        val f = props.form
        val errors = props.errors
        fieldset {
            className = cx("prompts-tools-fieldset")
            legend {
                className = cx("prompts-tools-label")
                +"Sign-in"
            }
            SelectField {
                label = "How Atrium signs in to the server"
                inputId = "tool-auth-type"
                value = f.authType.value
                options = ToolServerAuthType.entries.map { SelectOption(it.value, ToolServerLogic.authLabel(it)) }
                onChange = { v -> props.onChange { it.copy(authType = ToolServerAuthType(v)) } }
            }
            when (f.authType) {
                ToolServerAuthType.ApiKey -> {
                    div {
                        className = cx("prompts-tools-grid")
                        TextField {
                            label = "API key"
                            inputId = "tool-api-key"
                            type = "password"
                            value = f.apiKey
                            autoComplete = "off"
                            placeholder = if (f.apiKeyStored) "Stored: leave empty to keep it" else null
                            hint =
                                if (f.apiKeyStored) {
                                    "A key is stored. Type a new one to replace it."
                                } else {
                                    "Stored encrypted; never shown again."
                                }
                            error = errors["config.auth.apiKey"]
                            onChange = { v -> props.onChange { it.copy(apiKey = v) } }
                        }
                        TextField {
                            label = "Header (optional)"
                            inputId = "tool-header-name"
                            value = f.headerName
                            placeholder = "Authorization"
                            hint = "Authorization sends \"Bearer <key>\"; any other header gets the key as it is."
                            error = errors["config.auth.headerName"]
                            autoComplete = "off"
                            onChange = { v -> props.onChange { it.copy(headerName = v) } }
                        }
                    }
                }

                ToolServerAuthType.AtriumIdentity -> {
                    TextField {
                        label = "Audience (optional)"
                        inputId = "tool-audience"
                        value = f.audience
                        placeholder = "The server's origin"
                        hint = "Each call carries a short-lived token signed by Atrium that says who the user is."
                        error = errors["config.auth.audience"]
                        onChange = { v -> props.onChange { it.copy(audience = v) } }
                    }
                }

                ToolServerAuthType.UserOauthToken -> {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Calls carry the access token from the user's single sign-on. People who signed in another way can't use it."
                    }
                }

                ToolServerAuthType.Oauth2 -> {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Each person signs in to the server once, from the Tools page."
                    }
                    div {
                        className = cx("prompts-tools-grid")
                        SelectField {
                            label = "Client registration"
                            inputId = "tool-oauth-registration"
                            value = f.clientRegistration
                            options =
                                listOf(
                                    SelectOption("dynamic", "Atrium registers itself"),
                                    SelectOption("static", "Use a client id from the provider"),
                                )
                            onChange = { v -> props.onChange { it.copy(clientRegistration = v) } }
                        }
                        TextField {
                            label = "Scopes (optional)"
                            inputId = "tool-scopes"
                            value = f.scopes
                            placeholder = "tickets.read tickets.write"
                            hint = "Separated by spaces. Empty asks for what the server offers."
                            error = errors.entries.firstOrNull { it.key.startsWith("config.auth.scopes") }?.value
                            autoComplete = "off"
                            onChange = { v -> props.onChange { it.copy(scopes = v) } }
                        }
                    }
                    TextField {
                        label = if (f.clientRegistration == "static") "Authorization server (issuer)" else "Authorization server (optional)"
                        inputId = "tool-as-url"
                        type = "url"
                        value = f.authorizationServerUrl
                        hint =
                            if (f.clientRegistration == "static") {
                                "The issuer the client id belongs to."
                            } else {
                                "Only used when the server doesn't name its authorization server."
                            }
                        error = errors["config.auth.authorizationServerUrl"]
                        autoComplete = "off"
                        onChange = { v -> props.onChange { it.copy(authorizationServerUrl = v) } }
                    }
                    if (f.clientRegistration == "static") {
                        div {
                            className = cx("prompts-tools-grid")
                            TextField {
                                label = "Client id"
                                inputId = "tool-client-id"
                                value = f.clientId
                                error = errors["config.auth.clientId"]
                                autoComplete = "off"
                                onChange = { v -> props.onChange { it.copy(clientId = v) } }
                            }
                            TextField {
                                label = "Client secret (optional)"
                                inputId = "tool-client-secret"
                                type = "password"
                                value = f.clientSecret
                                placeholder = if (f.clientSecretStored) "Stored: leave empty to keep it" else null
                                error = errors["config.auth.clientSecret"]
                                autoComplete = "off"
                                onChange = { v -> props.onChange { it.copy(clientSecret = v) } }
                            }
                        }
                    }
                }

                else -> {}
            }
        }
    }

private external interface HeadersEditorProps : Props {
    var rows: List<HeaderRow>
    var error: String?
    var onChange: (List<HeaderRow>) -> Unit
}

/** Extra headers sent on every request; values may use `{{USER_EMAIL}}` and the other user placeholders. */
private val HeadersEditor =
    FC<HeadersEditorProps>("HeadersEditor") { props ->
        val rows = props.rows
        fieldset {
            className = cx("prompts-tools-fieldset")
            asDynamic()["data-testid"] = "tool-headers"
            legend {
                className = cx("prompts-tools-label")
                +"Extra headers"
            }
            p {
                className = cx("prompts-tools-hint")
                +(
                    "Sent with every request. Values may use {{USER_ID}}, {{USER_NAME}}, {{USER_EMAIL}} and {{USER_ROLE}}. " +
                        "Not for secrets: owners can read them."
                )
            }
            rows.forEachIndexed { i, row ->
                div {
                    key = react.Key("h$i")
                    className = cx("prompts-tools-header-row")
                    TextField {
                        label = "Header ${i + 1} name"
                        hideLabel = true
                        inputId = "tool-header-$i-name"
                        value = row.name
                        placeholder = "X-User"
                        autoComplete = "off"
                        onChange = { v -> props.onChange(rows.mapIndexed { j, r -> if (j == i) r.copy(name = v) else r }) }
                    }
                    TextField {
                        label = "Header ${i + 1} value"
                        hideLabel = true
                        inputId = "tool-header-$i-value"
                        value = row.value
                        placeholder = "{{USER_EMAIL}}"
                        autoComplete = "off"
                        onChange = { v -> props.onChange(rows.mapIndexed { j, r -> if (j == i) r.copy(value = v) else r }) }
                    }
                    IconButton {
                        icon = IconName.Close
                        label = "Remove header ${row.name.ifBlank { "${i + 1}" }}"
                        onClick = { props.onChange(rows.filterIndexed { j, _ -> j != i }) }
                    }
                }
            }
            props.error?.let {
                p {
                    className = cx("prompts-tools-error")
                    +it
                }
            }
            div {
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "tool-header-add"
                    onClick = { props.onChange(rows + HeaderRow()) }
                    +"Add header"
                }
            }
        }
    }

private external interface ToolChoicesProps : Props {
    var form: ToolServerForm
    var names: List<String>
    var onChange: ((ToolServerForm) -> ToolServerForm) -> Unit
    var error: String?
}

/** Which tools models get (`toolFilter`) and which ask before each call (`confirmTools`). */
private val ToolChoices =
    FC<ToolChoicesProps>("ToolChoices") { props ->
        val f = props.form
        val needList = f.filterOn || f.confirmMode == "listed"
        fieldset {
            className = cx("prompts-tools-fieldset")
            asDynamic()["data-testid"] = "tool-choices"
            legend {
                className = cx("prompts-tools-label")
                +"Tools"
            }
            div {
                className = cx("prompts-tools-grid")
                SelectField {
                    label = "Offer to models"
                    inputId = "tool-filter-mode"
                    value = if (f.filterOn) "listed" else "all"
                    options = listOf(SelectOption("all", "Every tool"), SelectOption("listed", "Only the checked tools"))
                    onChange = { v -> props.onChange { it.copy(filterOn = v == "listed") } }
                }
                SelectField {
                    label = "Ask the user before a call"
                    inputId = "tool-confirm-mode"
                    value = f.confirmMode
                    options = ToolServerLogic.CONFIRM_MODES.map { SelectOption(it, ToolServerLogic.confirmLabel(it)) }
                    onChange = { v -> props.onChange { it.copy(confirmMode = v) } }
                }
            }
            if (needList) {
                if (props.names.isEmpty()) {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Check the connection to list the tools you can choose from."
                    }
                } else {
                    ul {
                        className = cx("prompts-tools-choices")
                        ariaLabel = "Tool choices"
                        for (name in props.names) {
                            li {
                                key = react.Key(name)
                                span {
                                    className = cx("prompts-tools-spec-name")
                                    +name
                                }
                                if (f.filterOn) {
                                    CheckBox {
                                        label = "Offer"
                                        accessibleLabel = "Offer $name"
                                        checked = name in f.filter
                                        onChange = { on ->
                                            props.onChange { it.copy(filter = if (on) it.filter + name else it.filter - name) }
                                        }
                                    }
                                }
                                if (f.confirmMode == "listed") {
                                    CheckBox {
                                        label = "Ask first"
                                        accessibleLabel = "Ask before calling $name"
                                        checked = name in f.confirmTools
                                        onChange = { on ->
                                            props.onChange {
                                                it.copy(
                                                    confirmTools =
                                                        if (on) {
                                                            it.confirmTools + name
                                                        } else {
                                                            it.confirmTools -
                                                                name
                                                        },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            props.error?.let {
                p {
                    className = cx("prompts-tools-error")
                    +it
                }
            }
        }
    }

private external interface CheckBoxProps : Props {
    var label: String
    var accessibleLabel: String
    var checked: Boolean
    var onChange: (Boolean) -> Unit
}

private val CheckBox =
    FC<CheckBoxProps>("CheckBox") { props ->
        label {
            className = cx("prompts-tools-checkbox")
            input {
                type = "checkbox".unsafeCast<InputType>()
                checked = props.checked
                ariaLabel = props.accessibleLabel
                onChange = { e -> props.onChange(e.target.asDynamic().checked as Boolean) }
            }
            span { +props.label }
        }
    }

private external interface ReaderViewProps : Props {
    var server: ToolServer
}

/** A server the user can use but not change: what it is, its sign-in state, its tools. */
private val ReaderView =
    FC<ReaderViewProps>("ReaderView") { props ->
        val s = props.server
        val (tools, setTools) = useState<List<ToolServerToolInfo>?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(s.id) {
            try {
                setTools(Server.tools.listToolServerTools(s.id).items)
            } catch (e: ApiProblem) {
                setError(problemText(e, "see its tools"))
            }
        }
        div {
            className = cx("ui-page-head")
            div {
                className = cx("prompts-tools-heading")
                h1 {
                    className = cx("ui-page-title")
                    +s.name
                }
                p {
                    className = cx("ui-page-sub")
                    +listOfNotNull(
                        ToolServerLogic.kindLabel(s.kind),
                        "by ${s.owner.name}",
                        ToolServerLogic.authLabel(s.authType),
                    ).joinToString(" · ")
                }
            }
        }
        Notice {
            kind = NoticeKind.Info
            +"This tool server is shared with you to use. Only its owner can change it."
        }
        s.description?.takeIf { it.isNotBlank() }?.let {
            p {
                className = cx("prompts-tools-hint")
                +it
            }
        }
        div {
            className = cx("prompts-tools-row-meta")
            Tag {
                tone = if (s.status.value == "ready") TagTone.Ok else TagTone.Warn
                +ToolServerLogic.statusLabel(s.status)
            }
            ToolServerLogic.signInLabel(s.signIn)?.let {
                Tag {
                    tone = TagTone.Warn
                    +it
                }
            }
        }
        if (s.needsSignIn) {
            div {
                className = cx("prompts-tools-actions")
                Button {
                    variant = ButtonVariant.Primary
                    icon = IconName.Lock
                    onClick = { startSignIn(s) { Toasts.show(it, ToastKind.Error) } }
                    +"Sign in"
                }
            }
        }
        when {
            error != null -> {
                Notice {
                    kind = NoticeKind.Error
                    +error
                }
            }

            tools == null -> {
                Skeleton { lines = 3 }
            }

            tools.isEmpty() -> {
                p {
                    className = cx("prompts-tools-hint")
                    +"No tools loaded yet."
                }
            }

            else -> {
                ToolList { items = tools }
            }
        }
    }

package atrium.features.promptstools

import atrium.core.api.ApiError
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.p
import react.useState

/** The outcome of a connection check. */
sealed interface CheckResult {
    data class Ok(
        val title: String?,
        val tools: List<ToolSpec>,
    ) : CheckResult

    data class Failed(
        val message: String,
    ) : CheckResult
}

/** Run a connection check for [connection]. */
suspend fun checkConnection(connection: JsonObject): CheckResult =
    try {
        val result = ToolsApi.verify(connection)
        CheckResult.Ok(ToolServerLogic.specTitle(result), ToolServerLogic.toolsFrom(result))
    } catch (e: ApiError) {
        CheckResult.Failed(e.detail)
    }

external interface ToolServerDialogProps : Props {
    var open: Boolean

    /** The connection being edited, or null for a new one. */
    var original: JsonObject?

    /** The other connections (ids must stay unique). */
    var others: List<JsonObject>

    /** Save; throws [ApiError] to show the server's message. */
    var onSave: suspend (JsonObject) -> Unit
    var onClose: () -> Unit
}

/** Add or edit an OpenAPI or MCP tool server: address, sign-in, headers, name, access; check the connection. */
val ToolServerDialog =
    FC<ToolServerDialogProps>("ToolServerDialog") { props ->
        val (f, setF) = useState { props.original?.let { ToolServerLogic.toForm(it) } ?: ToolServerForm(enabled = true) }
        val (idTouched, setIdTouched) = useState(props.original != null)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (checking, setChecking) = useState(false)
        val (check, setCheck) = useState<CheckResult?>(null)
        val isNew = props.original == null
        val choices = ToolServerLogic.authChoices(f.authType)
        val needsKey = choices.firstOrNull { it.key == f.authType }?.needsKey == true

        fun update(change: (ToolServerForm) -> ToolServerForm) {
            setF { change(it) }
            setCheck(null)
        }

        fun validate(): Boolean {
            val errs = ToolServerLogic.errors(f, props.others)
            setErrors(errs)
            setFormError(if (errs.isEmpty()) null else "Check the highlighted fields.")
            return errs.isEmpty()
        }

        fun runCheck() {
            val errs = ToolServerLogic.errors(f, props.others).filterKeys { it in setOf("url", "key", "headers") }
            setErrors(errs)
            if (errs.isNotEmpty()) return
            setChecking(true)
            AppScope.launch {
                setCheck(checkConnection(ToolServerLogic.apply(f, props.original)))
                setChecking(false)
            }
        }

        fun save() {
            if (saving || !validate()) return
            setSaving(true)
            AppScope.launch {
                try {
                    props.onSave(ToolServerLogic.apply(f, props.original))
                } catch (e: ApiError) {
                    setFormError(e.detail)
                } finally {
                    setSaving(false)
                }
            }
        }

        Modal {
            open = props.open
            title = if (isNew) "Add tool server" else "Edit ${ToolServerLogic.displayName(props.original!!)}"
            wide = true
            testId = "tool-server-dialog"
            onClose = props.onClose
            footer =
                div.create {
                    className = cx("prompts-tools-dialog-foot")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Refresh
                        loading = checking
                        testId = "tool-server-check"
                        onClick = { runCheck() }
                        +"Check connection"
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +"Cancel"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "tool-server-save"
                        onClick = { save() }
                        +(if (isNew) "Add server" else "Save")
                    }
                }
            form {
                className = cx("prompts-tools-form", "prompts-tools-server-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("prompts-tools-grid")
                    SelectField {
                        label = "Kind"
                        value = f.type
                        options =
                            listOf(
                                SelectOption(ToolServerLogic.OPENAPI, "OpenAPI server"),
                                SelectOption(ToolServerLogic.MCP, "MCP server"),
                            )
                        hint =
                            if (f.type == ToolServerLogic.MCP) {
                                "Model Context Protocol over HTTP (streamable)."
                            } else {
                                "A web API described by an OpenAPI spec."
                            }
                        onChange = { v ->
                            update { s -> s.copy(type = v, path = if (v == ToolServerLogic.MCP) "" else s.path.ifEmpty { "openapi.json" }) }
                        }
                    }
                    TextField {
                        label = "Address"
                        type = "url"
                        value = f.url
                        inputId = "tool-server-url"
                        placeholder = if (f.type == ToolServerLogic.MCP) "https://example.com/mcp" else "https://example.com"
                        error = errors["url"]
                        autoComplete = "off"
                        onChange = { v -> update { s -> s.copy(url = v) } }
                    }
                }
                if (f.type == ToolServerLogic.OPENAPI) {
                    if (f.specType == "json") {
                        Notice {
                            kind = NoticeKind.Info
                            +"This server's spec is stored in its settings instead of being downloaded. It stays as it is."
                        }
                    } else {
                        TextField {
                            label = "Spec path"
                            value = f.path
                            inputId = "tool-server-path"
                            hint = "Where the OpenAPI spec is, relative to the address (or a full URL)."
                            autoComplete = "off"
                            onChange = { v -> update { s -> s.copy(path = v) } }
                        }
                    }
                }
                div {
                    className = cx("prompts-tools-grid")
                    SelectField {
                        label = "Sign-in"
                        value = f.authType
                        options = choices.map { SelectOption(it.key, it.label) }
                        hint =
                            when (f.authType) {
                                "session" -> "Atrium passes the user's session token to the server."
                                "system_oauth" -> "Atrium passes the token from the user's single sign-on."
                                "none" -> "The server needs no sign-in."
                                "bearer" -> "Sent as a bearer token."
                                else -> "Set up outside this screen; it's kept as it is."
                            }
                        onChange = { v -> update { s -> s.copy(authType = v) } }
                    }
                    if (needsKey) {
                        TextField {
                            label = "API key"
                            type = "password"
                            value = f.key
                            inputId = "tool-server-key"
                            error = errors["key"]
                            autoComplete = "off"
                            onChange = { v -> update { s -> s.copy(key = v) } }
                        }
                    }
                }
                TextArea {
                    label = "Extra headers (optional)"
                    value = f.headers
                    inputId = "tool-server-headers"
                    rows = 3
                    error = errors["headers"]
                    placeholder = "{\"X-Team\": \"{{USER_EMAIL}}\"}"
                    hint = "A JSON object. {{USER_NAME}}, {{USER_EMAIL}}, {{USER_ID}} and {{USER_ROLE}} are filled in."
                    onChange = { v -> update { s -> s.copy(headers = v) } }
                }
                div {
                    className = cx("prompts-tools-grid")
                    TextField {
                        label = "Name"
                        value = f.name
                        inputId = "tool-server-name"
                        error = errors["name"]
                        onChange = { v -> update { s -> s.copy(name = v, id = if (idTouched) s.id else ToolServerLogic.idFrom(v)) } }
                    }
                    TextField {
                        label = "Id"
                        value = f.id
                        inputId = "tool-server-id"
                        error = errors["id"]
                        hint =
                            if (isNew) "Chats and models refer to the server by this id." else "Changing it breaks chats that use it."
                        autoComplete = "off"
                        onChange = { v ->
                            setIdTouched(true)
                            update { s -> s.copy(id = v.trim()) }
                        }
                    }
                }
                TextField {
                    label = "Description (optional)"
                    value = f.description
                    inputId = "tool-server-description"
                    onChange = { v -> update { s -> s.copy(description = v) } }
                }
                Toggle {
                    label = "Turned on"
                    checked = f.enabled
                    onChange = { on -> update { s -> s.copy(enabled = on) } }
                }
                AccessEditor {
                    value = AccessLogic.fromGrants(f.grants)
                    onChange = { a -> update { s -> s.copy(grants = AccessLogic.toGrants(a)) } }
                    rules = SharingRules(canShare = true, allowPublic = true, allowUsers = true, allowGroups = true)
                    allowEdit = false
                    privateText = "Only admins"
                }
                when (check) {
                    is CheckResult.Ok -> {
                        div {
                            asDynamic()["data-testid"] = "tool-server-check-result"
                            Notice {
                                kind = NoticeKind.Info
                                +(
                                    listOfNotNull("Connected", check.title?.let { "to $it" }).joinToString(" ") + ". " +
                                        when (check.tools.size) {
                                            0 -> "It offers no tools."
                                            1 -> "It offers 1 tool."
                                            else -> "It offers ${check.tools.size} tools."
                                        }
                                )
                            }
                            ToolSpecList { tools = check.tools }
                        }
                    }

                    is CheckResult.Failed -> {
                        div {
                            asDynamic()["data-testid"] = "tool-server-check-result"
                            Notice {
                                kind = NoticeKind.Error
                                +"Couldn't connect: ${check.message}"
                            }
                        }
                    }

                    null -> {}
                }
                formError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                if (isNew) {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Tools run on the server, not in the browser. Turn them on per chat from the composer."
                    }
                }
            }
        }
    }

external interface ToolSpecListProps : Props {
    var tools: List<ToolSpec>
}

/** The tools a server offers: name and description. */
val ToolSpecList =
    FC<ToolSpecListProps>("ToolSpecList") { props ->
        if (props.tools.isEmpty()) return@FC
        react.dom.html.ReactHTML.ul {
            className = cx("prompts-tools-specs")
            ariaLabel = "Tools"
            for ((i, t) in props.tools.withIndex()) {
                react.dom.html.ReactHTML.li {
                    key = react.Key("$i:${t.name}")
                    react.dom.html.ReactHTML.code {
                        className = cx("prompts-tools-spec-name")
                        +t.name
                    }
                    t.description?.let {
                        react.dom.html.ReactHTML.span {
                            className = cx("prompts-tools-muted")
                            +it
                        }
                    }
                }
            }
        }
    }

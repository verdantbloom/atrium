package atrium.features.adminconnectionsmodels

import atrium.core.api.EmptyBody
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Spinner
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.ul
import react.useState

internal external interface ConnectionDialogProps : Props {
    var kind: ConnKind

    /** The connection being edited, or null for a new one. */
    var editing: Connection?

    /** Store the connection; throws to keep the dialog open (the error is shown inside). */
    var onSave: suspend (Connection) -> Unit
    var onClose: () -> Unit
}

/** Add or edit an OpenAI-compatible or Ollama connection, with a "Check connection" button. */
internal val ConnectionDialog =
    FC<ConnectionDialogProps>("AdminConnectionsModelsConnectionDialog") { props ->
        val connKind = props.kind
        val openai = connKind == ConnKind.OpenAI
        val (draft, setDraft) = useState { props.editing?.let { ConnectionDraft.of(connKind, it) } ?: ConnectionDraft.empty(connKind) }
        val (touched, setTouched) = useState(false)
        val (saving, setSaving) = useState(false)
        val (saveError, setSaveError) = useState<String?>(null)
        val (check, setCheck) = useState<CheckResult?>(null)
        val (checking, setChecking) = useState(false)
        val errors = if (touched) draft.errors() else emptyMap()

        fun edit(change: (ConnectionDraft) -> ConnectionDraft) {
            setDraft(change)
            setCheck(null)
        }

        fun runCheck() {
            setTouched(true)
            val errs = draft.errors()
            if (errs.containsKey("url") || errs.containsKey("headers")) return
            val conn = draft.toConnection(connKind, props.editing?.config ?: EmptyBody)
            setChecking(true)
            setCheck(null)
            AppScope.launch {
                val result =
                    try {
                        val response =
                            if (openai) {
                                ConnectionsApi.verifyOpenai(
                                    conn.url,
                                    conn.key,
                                    conn.config,
                                )
                            } else {
                                ConnectionsApi.verifyOllama(conn.url, conn.key)
                            }
                        ConnectionsLogic.checkResult(connKind, response)
                    } catch (e: Throwable) {
                        CheckResult.Failed(ConnectionsLogic.errorText(e))
                    }
                setCheck(result)
                setChecking(false)
            }
        }

        fun save() {
            setTouched(true)
            if (draft.errors().isNotEmpty()) return
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                try {
                    props.onSave(draft.toConnection(connKind, props.editing?.config ?: EmptyBody))
                } catch (e: Throwable) {
                    setSaveError(ConnectionsLogic.errorText(e))
                    setSaving(false)
                }
            }
        }

        val title =
            when {
                props.editing != null -> t("$P.conn.edit-title", "Edit connection")
                openai -> t("$P.conn.add-openai", "Add an OpenAI-compatible connection")
                else -> t("$P.conn.add-ollama", "Add an Ollama connection")
            }
        useFocusOnOpen("$P-conn-url")
        Modal {
            open = true
            this.title = title
            wide = true
            testId = "$P-conn-dialog"
            onClose = { if (!saving) props.onClose() }
            footer =
                div.create {
                    className = cx("$P-dialog-foot")
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Refresh
                        loading = checking
                        testId = "$P-conn-check"
                        onClick = { runCheck() }
                        +t("$P.conn.check", "Check connection")
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        onClick = props.onClose
                        +t("$P.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "$P-conn-save"
                        onClick = { save() }
                        +(if (props.editing == null) t("$P.conn.add", "Add connection") else t("$P.save", "Save"))
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                TextField {
                    label = t("$P.conn.url", "Address")
                    value = draft.url
                    inputId = "$P-conn-url"
                    type = "url"
                    autoFocus = true
                    autoComplete = "off"
                    placeholder = if (openai) "https://api.example.com/v1" else "http://localhost:11434"
                    hint =
                        if (openai) {
                            t("$P.conn.url-hint-openai", "The API's base URL, usually ending in /v1.")
                        } else {
                            t("$P.conn.url-hint-ollama", "Where the Ollama server listens.")
                        }
                    error = errors["url"]
                    onChange = { v -> edit { it.copy(url = v) } }
                }
                div {
                    className = cx("$P-grid")
                    if (openai) {
                        SelectField {
                            label = t("$P.conn.auth", "Sign-in")
                            value = draft.authType
                            options = AUTH_TYPES.map { (v, l) -> SelectOption(v, l) }
                            hint =
                                when (draft.authType) {
                                    "none" -> t("$P.conn.auth-none", "The server needs no key.")
                                    "session" -> t("$P.conn.auth-session", "Each request carries the signed-in person's own token.")
                                    else -> t("$P.conn.auth-bearer", "Sent as a Bearer token.")
                                }
                            onChange = { v -> edit { it.copy(authType = v) } }
                        }
                    }
                    if (!openai || draft.authType == "bearer") {
                        TextField {
                            label = if (openai) t("$P.conn.key", "API key") else t("$P.conn.key-optional", "API key (optional)")
                            value = draft.key
                            inputId = "$P-conn-key"
                            type = "password"
                            autoComplete = "off"
                            hint =
                                if (openai) {
                                    null
                                } else {
                                    t(
                                        "$P.conn.key-ollama-hint",
                                        "Only for an Ollama server behind a proxy that asks for one.",
                                    )
                                }
                            onChange = { v -> edit { it.copy(key = v) } }
                        }
                    }
                    TextField {
                        label = t("$P.conn.prefix", "Prefix (optional)")
                        value = draft.prefixId
                        inputId = "$P-conn-prefix"
                        autoComplete = "off"
                        placeholder = "work"
                        hint = t("$P.conn.prefix-hint", "Put in front of model ids (work.model) to tell connections apart.")
                        error = errors["prefix"]
                        onChange = { v -> edit { it.copy(prefixId = v) } }
                    }
                    SelectField {
                        label = t("$P.conn.type", "Kind")
                        value = draft.connectionType
                        options =
                            listOf(
                                SelectOption("external", t("$P.conn.type-external", "External service")),
                                SelectOption("local", t("$P.conn.type-local", "Local, on this network")),
                            )
                        hint = t("$P.conn.type-hint", "Shown next to the models so people know where they run.")
                        onChange = { v -> edit { it.copy(connectionType = v) } }
                    }
                    TextField {
                        label = t("$P.conn.model-ids", "Only these models (optional)")
                        value = draft.modelIds
                        inputId = "$P-conn-models"
                        autoComplete = "off"
                        placeholder = "model-a, model-b"
                        hint = t("$P.conn.model-ids-hint", "Comma-separated ids. Empty: every model the server lists.")
                        onChange = { v -> edit { it.copy(modelIds = v) } }
                    }
                    TextField {
                        label = t("$P.conn.tags", "Tags (optional)")
                        value = draft.tags
                        inputId = "$P-conn-tags"
                        autoComplete = "off"
                        placeholder = "fast, team"
                        hint = t("$P.conn.tags-hint", "Comma-separated. Added to every model of this connection.")
                        onChange = { v -> edit { it.copy(tags = v) } }
                    }
                }
                if (openai) {
                    div {
                        className = cx("$P-grid")
                        div {
                            className = cx("$P-field-switch")
                            asDynamic()["data-testid"] = "$P-conn-azure"
                            Toggle {
                                label = t("$P.conn.azure", "Azure OpenAI")
                                checked = draft.azure
                                onChange = { on -> edit { it.copy(azure = on) } }
                            }
                            p {
                                className = cx("$P-hint")
                                +t("$P.conn.azure-hint", "Uses Azure's api-key header and deployment paths.")
                            }
                        }
                        if (draft.azure) {
                            TextField {
                                label = t("$P.conn.api-version", "API version (optional)")
                                value = draft.apiVersion
                                inputId = "$P-conn-api-version"
                                placeholder = "2024-10-21"
                                onChange = { v -> edit { it.copy(apiVersion = v) } }
                            }
                        }
                    }
                }
                TextArea {
                    label = t("$P.conn.headers", "Extra headers (optional)")
                    value = draft.headers
                    inputId = "$P-conn-headers"
                    rows = 3
                    placeholder = "{\"X-Team\": \"{{USER_EMAIL}}\"}"
                    hint =
                        t(
                            "$P.conn.headers-hint",
                            "A JSON object sent with every request. {{USER_NAME}}, {{USER_EMAIL}}, {{USER_ID}} and {{USER_ROLE}} are filled in.",
                        )
                    error = errors["headers"]
                    onChange = { v -> edit { it.copy(headers = v) } }
                }
                div {
                    className = cx("$P-field-switch")
                    asDynamic()["data-testid"] = "$P-conn-enabled"
                    Toggle {
                        label = t("$P.conn.enabled", "Turned on")
                        checked = draft.enabled
                        onChange = { on -> edit { it.copy(enabled = on) } }
                    }
                }
                CheckView {
                    this.kind = connKind
                    result = check
                    busy = checking
                }
                saveError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
    }

internal external interface CheckViewProps : Props {
    var kind: ConnKind
    var result: CheckResult?
    var busy: Boolean
}

/** The result of "Check connection": what it found, or why it failed. */
internal val CheckView =
    FC<CheckViewProps>("AdminConnectionsModelsCheckView") { props ->
        val r = props.result
        if (r == null && !props.busy) return@FC
        div {
            className = cx("$P-check")
            asDynamic()["data-testid"] = "$P-check-result"
            asDynamic()["aria-live"] = "polite"
            when (r) {
                null -> {
                    Spinner {
                        small = true
                        label = t("$P.conn.checking", "Checking the connection")
                    }
                }

                is CheckResult.Failed -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("$P.conn.check-failed", "Couldn't connect. {msg}", "msg" to r.message)
                    }
                }

                is CheckResult.Ok -> {
                    Notice {
                        kind = NoticeKind.Info
                        +r.summary(props.kind)
                    }
                    if (r.models.isNotEmpty()) {
                        ul {
                            className = cx("$P-check-models")
                            ariaLabel = t("$P.conn.found", "Models found")
                            for (m in r.models.take(40)) {
                                li {
                                    key = react.Key(m)
                                    +m
                                }
                            }
                            if (r.models.size > 40) {
                                li {
                                    className = cx("$P-muted")
                                    +t("$P.conn.more", "and {n} more", "n" to (r.models.size - 40))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

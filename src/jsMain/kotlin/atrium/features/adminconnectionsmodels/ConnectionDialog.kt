package atrium.features.adminconnectionsmodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Connection
import atrium.core.server.ConnectionCheckResult
import atrium.core.server.ConnectionKind
import atrium.core.server.Server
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
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useState

internal external interface ConnectionDialogProps : Props {
    /** The connection being edited, or null for a new one. */
    var editing: Connection?

    /** Called with what the server stored. */
    var onSaved: (Connection, Boolean) -> Unit
    var onClose: () -> Unit
}

/** Add or edit a connection of any kind, with "Check connection" on the values in the form (saved or not). */
internal val ConnectionDialog =
    FC<ConnectionDialogProps>("AdminConnectionsModelsConnectionDialog") { props ->
        val original = props.editing
        val (draft, setDraft) = useState { original?.let { ConnectionDraft.of(it) } ?: ConnectionDraft.empty() }
        val (touched, setTouched) = useState(false)
        val (saving, setSaving) = useState(false)
        val (saveError, setSaveError) = useState<String?>(null)
        val (serverErrors, setServerErrors) = useState<Map<String, String>>(emptyMap())
        val (check, setCheck) = useState<ConnectionCheckResult?>(null)
        val (checking, setChecking) = useState(false)
        val local = if (touched) draft.errors() else emptyMap()
        val errors = serverErrors + local
        val kind = draft.kind

        fun edit(change: (ConnectionDraft) -> ConnectionDraft) {
            setDraft(change)
            setCheck(null)
            setServerErrors(emptyMap())
        }

        fun failed(e: Throwable) {
            if (e is ApiProblem && e.code == ApiProblem.VALIDATION_FAILED && e.errors.isNotEmpty()) {
                setServerErrors(ConnectionsLogic.fieldErrors(e))
                setSaveError(t("$P.conn.fix", "Check the fields marked above."))
            } else {
                setSaveError(problemText(e))
            }
        }

        fun runCheck() {
            setTouched(true)
            val errs = draft.errors()
            if (listOf("url", "headers", "prefix").any { it in errs }) return
            setChecking(true)
            setCheck(null)
            setSaveError(null)
            AppScope.launch {
                try {
                    setCheck(Server.models.checkConnectionConfig(draft.toCheck(original)))
                } catch (e: Throwable) {
                    failed(e)
                }
                setChecking(false)
            }
        }

        fun save() {
            setTouched(true)
            if (draft.errors().isNotEmpty()) return
            setSaving(true)
            setSaveError(null)
            setServerErrors(emptyMap())
            AppScope.launch {
                try {
                    if (original == null) {
                        props.onSaved(Server.models.createConnection(draft.toCreate()), true)
                    } else {
                        val patch = draft.patch(original)
                        val saved = if (patch.isEmpty()) original else AdminApi.patchConnection(original.id, patch, original.version)
                        props.onSaved(saved, false)
                    }
                } catch (e: Throwable) {
                    failed(e)
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title =
                if (original != null) {
                    t("$P.conn.edit-title", "Edit connection")
                } else {
                    t("$P.conn.add-title", "Add a connection")
                }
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
                        +(if (original == null) t("$P.conn.add", "Add connection") else t("$P.save", "Save"))
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("$P-grid")
                    SelectField {
                        label = t("$P.conn.kind", "Kind")
                        value = kind.value
                        inputId = "$P-conn-kind"
                        disabled = original != null
                        options = Kinds.all.map { SelectOption(it.value, Kinds.label(it)) }
                        hint =
                            if (original != null) {
                                t("$P.conn.kind-fixed", "The kind can't change. Remove the connection and add a new one instead.")
                            } else {
                                Kinds.description(kind)
                            }
                        onChange = { v ->
                            val k = ConnectionKind(v)
                            edit {
                                it.copy(
                                    kind = k,
                                    locality = if (k == ConnectionKind.Ollama) "local" else it.locality,
                                    authType = if (k == ConnectionKind.Ollama && it.key.isBlank()) "none" else it.authType,
                                    azure = it.azure && k == ConnectionKind.Openai,
                                )
                            }
                        }
                    }
                    TextField {
                        label = t("$P.conn.name", "Name")
                        value = draft.name
                        inputId = "$P-conn-name"
                        autoFocus = true
                        autoComplete = "off"
                        placeholder = t("$P.conn.name-placeholder", "Team vLLM")
                        error = errors["name"]
                        onChange = { v -> edit { it.copy(name = v) } }
                    }
                }
                TextField {
                    label = t("$P.conn.url", "Address")
                    value = draft.url
                    inputId = "$P-conn-url"
                    type = "url"
                    autoComplete = "off"
                    placeholder = Kinds.urlPlaceholder(kind)
                    hint = Kinds.urlHint(kind)
                    error = errors["url"]
                    onChange = { v -> edit { it.copy(url = v) } }
                }
                div {
                    className = cx("$P-grid")
                    SelectField {
                        label = t("$P.conn.auth", "Sign-in")
                        value = draft.authType
                        inputId = "$P-conn-auth"
                        options = AuthTypes.all.map { SelectOption(it.value, AuthTypes.label(it.value)) }
                        hint = AuthTypes.hint(draft.authType)
                        error = errors["auth"]
                        onChange = { v -> edit { it.copy(authType = v) } }
                    }
                    if (draft.keyUsed) {
                        TextField {
                            label =
                                if (draft.authType == "api_key") {
                                    t("$P.conn.key", "API key")
                                } else {
                                    t("$P.conn.key-list", "Key for reading the model list (optional)")
                                }
                            value = draft.key
                            inputId = "$P-conn-key"
                            type = "password"
                            autoComplete = "off"
                            hint =
                                when {
                                    draft.needsKeyAgain(original) -> {
                                        t(
                                            "$P.conn.key-again",
                                            "The address changed: enter the key again. A stored key is never sent to a new address.",
                                        )
                                    }

                                    draft.key == MASK -> {
                                        t("$P.conn.key-stored", "A key is stored. Leave it to keep it, or type a new one.")
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            error = errors["key"]
                            onChange = { v -> edit { it.copy(key = v) } }
                        }
                    }
                    SelectField {
                        label = t("$P.conn.locality", "Where it runs")
                        value = draft.locality
                        inputId = "$P-conn-locality"
                        options =
                            listOf(
                                SelectOption("external", t("$P.conn.external", "External service (public addresses only)")),
                                SelectOption("local", t("$P.conn.local-opt", "Local, on this network")),
                            )
                        hint = t("$P.conn.locality-hint", "Only local connections may reach private or loopback addresses.")
                        error = errors["locality"]
                        onChange = { v -> edit { it.copy(locality = v) } }
                    }
                    TextField {
                        label = t("$P.conn.prefix", "Prefix (optional)")
                        value = draft.prefix
                        inputId = "$P-conn-prefix"
                        autoComplete = "off"
                        placeholder = "team"
                        hint =
                            t(
                                "$P.conn.prefix-hint",
                                "Put in front of model ids (team.model) so they don't clash with another connection's.",
                            )
                        error = errors["prefix"]
                        onChange = { v -> edit { it.copy(prefix = v) } }
                    }
                    TextField {
                        label =
                            if (draft.azure) {
                                t(
                                    "$P.conn.deployments",
                                    "Deployments",
                                )
                            } else {
                                t("$P.conn.model-ids", "Only these models (optional)")
                            }
                        value = draft.allowlist
                        inputId = "$P-conn-models"
                        autoComplete = "off"
                        placeholder = "model-a, model-b"
                        hint =
                            t(
                                "$P.conn.model-ids-hint",
                                "Comma-separated ids, offered even if the server doesn't list them. Empty: every model it lists.",
                            )
                        error = errors["allowlist"]
                        onChange = { v -> edit { it.copy(allowlist = v) } }
                    }
                    TextField {
                        label = t("$P.conn.tags", "Tags (optional)")
                        value = draft.tags
                        inputId = "$P-conn-tags"
                        autoComplete = "off"
                        placeholder = "fast, team"
                        hint = t("$P.conn.tags-hint", "Comma-separated, to tell connections apart.")
                        error = errors["tags"]
                        onChange = { v -> edit { it.copy(tags = v) } }
                    }
                }
                if (kind == ConnectionKind.Openai) {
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
                                +t("$P.conn.azure-hint", "Uses Azure's api-key header and deployment addresses.")
                            }
                        }
                        if (draft.azure) {
                            TextField {
                                label = t("$P.conn.api-version", "API version")
                                value = draft.apiVersion
                                inputId = "$P-conn-api-version"
                                placeholder = "2024-10-21"
                                error = errors["apiVersion"]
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
                fieldset {
                    className = cx("$P-fieldset")
                    legend {
                        className = cx("ui-field-label")
                        +t("$P.conn.timeouts", "Timeouts in seconds (optional)")
                    }
                    div {
                        className = cx("$P-grid3")
                        TextField {
                            label = t("$P.conn.t-connect", "Connect")
                            value = draft.connectTimeout
                            inputId = "$P-conn-t-connect"
                            type = "number"
                            placeholder = t("$P.conn.t-default", "default")
                            onChange = { v -> edit { it.copy(connectTimeout = v) } }
                        }
                        TextField {
                            label = t("$P.conn.t-first", "First token")
                            value = draft.firstTokenTimeout
                            inputId = "$P-conn-t-first"
                            type = "number"
                            placeholder = t("$P.conn.t-default", "default")
                            onChange = { v -> edit { it.copy(firstTokenTimeout = v) } }
                        }
                        TextField {
                            label = t("$P.conn.t-idle", "Between tokens")
                            value = draft.idleTimeout
                            inputId = "$P-conn-t-idle"
                            type = "number"
                            placeholder = t("$P.conn.t-default", "default")
                            onChange = { v -> edit { it.copy(idleTimeout = v) } }
                        }
                    }
                    p {
                        className = cx("$P-hint")
                        +(errors["timeouts"] ?: t("$P.conn.t-hint", "Empty uses the limits under Options on the Connections page."))
                    }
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
                    kindValue = kind.value
                    result = check
                    busy = checking
                }
                saveError?.let {
                    Notice {
                        this.kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
    }

internal external interface CheckViewProps : Props {
    /** The connection kind (`ConnectionKind.value`). */
    var kindValue: String
    var result: ConnectionCheckResult?
    var busy: Boolean
}

/** The result of a check: what the provider offers (the first 40 models), or why it failed. */
internal val CheckView =
    FC<CheckViewProps>("AdminConnectionsModelsCheckView") { props ->
        val r = props.result
        if (r == null && !props.busy) return@FC
        div {
            className = cx("$P-check")
            asDynamic()["data-testid"] = "$P-check-result"
            asDynamic()["aria-live"] = "polite"
            when {
                r == null -> {
                    Spinner {
                        small = true
                        label = t("$P.conn.checking", "Checking the connection")
                    }
                }

                !r.ok -> {
                    Notice {
                        kind = NoticeKind.Error
                        +ConnectionsLogic.checkSummary(r, ConnectionKind(props.kindValue))
                    }
                }

                else -> {
                    Notice {
                        kind = NoticeKind.Info
                        +ConnectionsLogic.checkSummary(r, ConnectionKind(props.kindValue))
                    }
                    if (r.models.isNotEmpty()) {
                        ul {
                            className = cx("$P-check-models")
                            ariaLabel = t("$P.conn.found", "Models found")
                            for (m in r.models.take(40)) {
                                val note = ConnectionsLogic.checkNote(m)
                                li {
                                    key = react.Key(m.upstreamId)
                                    className = cx("$P-check-model--skipped".takeIf { note != null })
                                    +(m.modelId ?: m.upstreamId)
                                    note?.let {
                                        span {
                                            className = cx("$P-muted")
                                            +" ($it)"
                                        }
                                    }
                                }
                            }
                            if (r.modelCount > 40) {
                                li {
                                    className = cx("$P-muted")
                                    +t("$P.conn.more", "and {n} more", "n" to (r.modelCount - 40))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

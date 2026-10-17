package atrium.features.adminconnectionsmodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Model
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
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
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.p
import react.useState

internal external interface ModelDialogProps : Props {
    var model: Model

    /** The models settings' `defaultAccess` (`admins` or `everyone`). */
    var defaultAccess: String

    /** Store the change; throws an [ApiProblem] to show. */
    var onSave: suspend (ModelDraft) -> Unit
    var onClose: () -> Unit
}

/**
 * The settings of one base model (its override, rule 20): name, description, on/off, shown in the picker, tags, who
 * can use it, the system prompt, generation parameters and capabilities. Fields never changed show the connection's
 * values.
 */
internal val ModelDialog =
    FC<ModelDialogProps>("AdminModelDialog") { props ->
        val m = props.model
        val (draft, setDraft) = useState { ModelDraft.of(m) }
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (saving, setSaving) = useState(false)
        val (saveError, setSaveError) = useState<String?>(null)

        fun save() {
            val local = draft.errors()
            setErrors(local)
            if (local.isNotEmpty()) return
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                try {
                    props.onSave(draft)
                } catch (e: ApiProblem) {
                    setErrors(e.errors.associate { it.field.removePrefix("params.") to it.message })
                    setSaveError(problemText(e))
                    setSaving(false)
                }
            }
        }

        fun num(
            field: String,
            label: String,
            value: String,
            hint: String? = null,
            set: (String) -> ModelDraft,
        ) = TextField.create {
            this.label = label
            this.value = value
            inputId = "$P-model-$field"
            this.hint = hint
            autoComplete = "off"
            asDynamic().inputMode = "decimal"
            error = errors[field]
            onChange = { v -> setDraft(set(v)) }
        }

        Modal {
            open = true
            wide = true
            title = t("$P.model.title", "Settings of {name}", "name" to m.name)
            testId = "$P-model-dialog"
            onClose = { if (!saving) props.onClose() }
            footer =
                div.create {
                    className = cx("$P-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        onClick = props.onClose
                        +t("$P.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "$P-model-save"
                        onClick = { save() }
                        +t("$P.save", "Save")
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                p {
                    className = cx("$P-hint")
                    +listOfNotNull(
                        m.id,
                        m.connection?.let { t("$P.model.from", "from {c}", "c" to it.name) },
                        m.upstreamId?.takeIf { it != m.id }?.let { t("$P.model.upstream", "upstream id {u}", "u" to it) },
                    ).joinToString(" · ")
                }
                saveError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("$P.model.name", "Name")
                    value = draft.name
                    inputId = "$P-model-name"
                    autoComplete = "off"
                    error = errors["name"]
                    onChange = { v -> setDraft(draft.copy(name = v)) }
                }
                TextArea {
                    label = t("$P.model.description", "Description")
                    value = draft.description
                    inputId = "$P-model-description"
                    rows = 2
                    error = errors["description"]
                    onChange = { v -> setDraft(draft.copy(description = v)) }
                }
                div {
                    className = cx("$P-field-switch")
                    Toggle {
                        label = t("$P.model.enabled", "Turned on")
                        checked = draft.enabled
                        onChange = { v -> setDraft(draft.copy(enabled = v)) }
                    }
                    p {
                        className = cx("$P-hint")
                        +t("$P.model.enabled-hint", "Off: nobody can use it, admins included.")
                    }
                }
                div {
                    className = cx("$P-field-switch")
                    Toggle {
                        label = t("$P.model.hidden", "Hidden from the model picker")
                        checked = draft.hidden
                        onChange = { v -> setDraft(draft.copy(hidden = v)) }
                    }
                    p {
                        className = cx("$P-hint")
                        +t("$P.model.hidden-hint", "Still usable by its id (for example from a workspace model).")
                    }
                }
                TextField {
                    label = t("$P.model.tags", "Tags")
                    value = draft.tags
                    inputId = "$P-model-tags"
                    hint = t("$P.model.tags-hint", "Separated by commas.")
                    autoComplete = "off"
                    error = errors["tags"]
                    onChange = { v -> setDraft(draft.copy(tags = v)) }
                }
            }
            AccessEditor {
                value = draft.access
                defaultAccess = props.defaultAccess
                idPrefix = "$P-model"
                onChange = { a -> setDraft(draft.copy(access = a)) }
            }
            TextArea {
                label = t("$P.model.system", "System prompt")
                value = draft.systemPrompt
                inputId = "$P-model-system"
                rows = 4
                hint = t("$P.model.system-hint", "Put before every chat with this model. A workspace model's own prompt wins.")
                error = errors["systemPrompt"]
                onChange = { v -> setDraft(draft.copy(systemPrompt = v)) }
            }
            fieldset {
                className = cx("$P-fieldset")
                legend {
                    className = cx("ui-field-label")
                    +t("$P.model.params", "Parameters")
                }
                p {
                    className = cx("$P-hint")
                    +t("$P.model.params-hint", "Empty: the provider's default. Providers ignore what they don't support.")
                }
                div {
                    className = cx("$P-grid")
                    +num("temperature", t("$P.model.temperature", "Temperature"), draft.temperature, "0–2") { draft.copy(temperature = it) }
                    +num("maxTokens", t("$P.model.max-tokens", "Max tokens"), draft.maxTokens) { draft.copy(maxTokens = it) }
                    +num("topP", t("$P.model.top-p", "Top P"), draft.topP, "0–1") { draft.copy(topP = it) }
                    +num("topK", t("$P.model.top-k", "Top K"), draft.topK) { draft.copy(topK = it) }
                    +num(
                        "contextWindow",
                        t("$P.model.context", "Context window"),
                        draft.contextWindow,
                        contextWindowHint(m),
                    ) { draft.copy(contextWindow = it) }
                    TextField {
                        label = t("$P.model.keep-alive", "Keep loaded (Ollama)")
                        value = draft.keepAlive
                        inputId = "$P-model-keepAlive"
                        placeholder = "5m"
                        autoComplete = "off"
                        error = errors["keepAlive"]
                        onChange = { v -> setDraft(draft.copy(keepAlive = v)) }
                    }
                    SelectField {
                        label = t("$P.model.reasoning", "Reasoning effort")
                        value = draft.reasoningEffort
                        inputId = "$P-model-reasoningEffort"
                        options = REASONING_EFFORTS.map { (v, l) -> SelectOption(v, l) }
                        onChange = { v -> setDraft(draft.copy(reasoningEffort = v)) }
                    }
                }
            }
            fieldset {
                className = cx("$P-fieldset")
                asDynamic()["data-testid"] = "$P-model-capabilities"
                legend {
                    className = cx("ui-field-label")
                    +t("$P.model.capabilities", "What it can do")
                }
                div {
                    className = cx("$P-grid")
                    for ((key, label) in CAPABILITIES) {
                        div {
                            this.key = react.Key(key)
                            className = cx("$P-field-switch")
                            Toggle {
                                this.label = label
                                checked = draft.capabilities[key] == true
                                onChange = { v -> setDraft(draft.copy(capabilities = draft.capabilities + (key to v))) }
                            }
                        }
                    }
                }
            }
        }
    }

/** The window in use now and where it comes from (features/context-usage.md rule 14); empty uses the provider's. */
private fun contextWindowHint(m: Model): String {
    val w = m.contextWindow
    val source =
        when (m.contextWindowSource) {
            atrium.core.server.ContextWindowSource.Admin -> t("$P.model.window-admin", "set here")
            atrium.core.server.ContextWindowSource.Provider -> t("$P.model.window-provider", "reported by the connection")
            atrium.core.server.ContextWindowSource.Builtin -> t("$P.model.window-builtin", "from the known model families")
            else -> t("$P.model.window-unknown", "unknown")
        }
    return if (w == null) {
        t("$P.model.window-none", "Now unknown: long chats are neither summarised nor shortened. Ollama also gets it as num_ctx.")
    } else {
        t(
            "$P.model.window-now",
            "Now {n} tokens, {source}. Empty: what the connection reports. Ollama also gets it as num_ctx.",
            "n" to w.asDynamic().toLocaleString("en-US").unsafeCast<String>(),
            "source" to source,
        )
    }
}

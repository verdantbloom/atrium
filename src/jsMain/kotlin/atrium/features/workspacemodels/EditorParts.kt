package atrium.features.workspacemodels

import atrium.core.i18n.t
import atrium.core.server.Model
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

// Building blocks of the model editor.

external interface CardProps : PropsWithChildren {
    var heading: String
    var sub: String?
    var testId: String?
}

/** A titled section of the editor (a labelled region). */
val Card =
    FC<CardProps>("WorkspaceModelsCard") { props ->
        val headingId = "wm-" + react.useId()
        section {
            className = cx("ui-card", "workspace-models-card")
            asDynamic()["aria-labelledby"] = headingId
            props.testId?.let { asDynamic()["data-testid"] = it }
            h2 {
                id = id(headingId)
                className = cx("workspace-models-card-title")
                +props.heading
            }
            props.sub?.let {
                p {
                    className = cx("workspace-models-card-sub")
                    +it
                }
            }
            +props.children
        }
    }

external interface SwitchRowProps : Props {
    var label: String
    var hint: String?
    var checked: Boolean
    var disabled: Boolean
    var testId: String?
    var onChange: (Boolean) -> Unit
}

/** A labelled switch with a hint. */
val SwitchRow =
    FC<SwitchRowProps>("WorkspaceModelsSwitch") { props ->
        div {
            className = cx("workspace-models-switch")
            props.testId?.let { asDynamic()["data-testid"] = it }
            div {
                className = cx("workspace-models-switch-text")
                span {
                    className = cx("workspace-models-switch-label")
                    +props.label
                }
                props.hint?.let {
                    span {
                        className = cx("workspace-models-switch-hint")
                        +it
                    }
                }
            }
            Toggle {
                label = props.label
                hideLabel = true
                checked = props.checked
                disabled = props.disabled
                onChange = props.onChange
            }
        }
    }

/** Base model choices: the usable admin-connection base models, plus the current one when it is not among them. */
fun baseChoices(
    models: List<Model>?,
    current: String,
): List<SelectOption> {
    val list = models.orEmpty()
    val options = list.map { SelectOption(it.id, if (it.name != it.id) "${it.name} (${it.id})" else it.id) }
    val missing = current.isNotEmpty() && models != null && list.none { it.id == current }
    return listOf(SelectOption("", t("workspace-models.choose-base", "Choose a base model…"))) +
        (
            if (missing) {
                listOf(
                    SelectOption(current, t("workspace-models.unavailable", "{id} (unavailable)", "id" to current)),
                )
            } else {
                emptyList()
            }
        ) +
        options
}

external interface IdentityProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var creating: Boolean
    var disabled: Boolean
    var errors: Map<String, String>
    var baseModels: List<Model>?

    /** The icon to show: the stored `iconUrl`, a preview of the picked file, or null. */
    var iconSrc: String?
    var hasIcon: Boolean
    var iconError: String?
    var onPickIcon: (dynamic) -> Unit
    var onRemoveIcon: () -> Unit
}

/** Icon, name, id, base model, description and tags. */
val IdentityFields =
    FC<IdentityProps>("WorkspaceModelsIdentity") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        val fileInput = useRef<HTMLInputElement>(null)
        val (tagText, setTagText) = useState("")
        val noBases = props.baseModels?.isEmpty() == true

        fun addTag() {
            change { it.withTag(tagText) }
            setTagText("")
        }

        div {
            className = cx("workspace-models-identity")
            div {
                className = cx("workspace-models-picture")
                ModelAvatar {
                    src = props.iconSrc
                    large = true
                }
                if (!off) {
                    div {
                        className = cx("workspace-models-picture-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Image
                            testId = "workspace-models-icon"
                            onClick = { fileInput.current?.click() }
                            +(
                                if (props.hasIcon) {
                                    t(
                                        "workspace-models.change-icon",
                                        "Change icon",
                                    )
                                } else {
                                    t("workspace-models.add-icon", "Add icon")
                                }
                            )
                        }
                        if (props.hasIcon) {
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                testId = "workspace-models-icon-remove"
                                ariaLabel = t("workspace-models.remove-icon-label", "Remove icon")
                                onClick = props.onRemoveIcon
                                +t("workspace-models.remove-icon", "Remove")
                            }
                        }
                    }
                }
                input {
                    ref = fileInput
                    type = "file".unsafeCast<InputType>()
                    accept = ICON_TYPES.joinToString(",")
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "workspace-models-icon-file"
                    onChange = { e ->
                        val f =
                            e.target
                                .asDynamic()
                                .files
                                ?.item(0)
                        e.target.value = ""
                        if (f != null) props.onPickIcon(f)
                    }
                }
                props.iconError?.let {
                    span {
                        className = cx("ui-field-error")
                        role = atrium.core.ui.role("alert")
                        asDynamic()["data-testid"] = "workspace-models-icon-error"
                        +it
                    }
                }
            }
            div {
                className = cx("workspace-models-identity-fields")
                TextField {
                    label = t("workspace-models.name", "Name")
                    inputId = "workspace-models-name"
                    value = d.name
                    required = true
                    disabled = off
                    autoComplete = "off"
                    autoFocus = props.creating
                    placeholder = t("workspace-models.name-placeholder", "Research helper")
                    error = props.errors["name"]
                    onChange = { v -> change { it.withName(v) } }
                }
                if (props.creating) {
                    TextField {
                        label = t("workspace-models.id", "Model ID")
                        inputId = "workspace-models-id"
                        value = d.id
                        required = true
                        autoComplete = "off"
                        hint = t("workspace-models.id-hint", "Used by the API and in chats. It can't be changed later.")
                        error = props.errors["id"]
                        onChange = { v -> change { it.withId(v) } }
                    }
                } else {
                    div {
                        className = cx("ui-field")
                        span {
                            className = cx("ui-field-label")
                            +t("workspace-models.id", "Model ID")
                        }
                        span {
                            className = cx("workspace-models-id-value")
                            asDynamic()["data-testid"] = "workspace-models-id-value"
                            +d.id
                        }
                    }
                }
                SelectField {
                    label = t("workspace-models.base", "Base model")
                    inputId = "workspace-models-base"
                    value = d.baseModelId
                    options = baseChoices(props.baseModels, d.baseModelId)
                    disabled = off
                    error = props.errors["baseModelId"]
                    hint =
                        if (noBases && !off) {
                            t("workspace-models.no-base", "No base models are shared with you yet. Ask an admin to share one.")
                        } else {
                            t("workspace-models.base-hint", "The connection model that answers.")
                        }
                    onChange = { v -> change { it.copy(baseModelId = v) } }
                }
            }
        }
        TextArea {
            label = t("workspace-models.description", "Description")
            inputId = "workspace-models-description"
            value = d.description
            rows = 2
            disabled = off
            error = props.errors["description"]
            placeholder = t("workspace-models.description-placeholder", "What it's good at, in a sentence.")
            onChange = { v -> change { it.copy(description = v) } }
        }
        div {
            className = cx("ui-field")
            if (off) {
                span {
                    className = cx("ui-field-label")
                    +t("workspace-models.tags", "Tags")
                }
            } else {
                label {
                    htmlFor = id("workspace-models-tag-input")
                    className = cx("ui-field-label")
                    +t("workspace-models.tags", "Tags")
                }
            }
            div {
                className = cx("workspace-models-tag-edit")
                for (tag in d.tags) {
                    Chip {
                        key = react.Key(tag)
                        label = tag
                        small = true
                        if (!off) onRemove = { change { it.copy(tags = it.tags - tag) } }
                    }
                }
                if (!off) {
                    input {
                        id = id("workspace-models-tag-input")
                        className = cx("ui-input", "workspace-models-tag-input")
                        value = tagText
                        placeholder = t("workspace-models.tag-placeholder", "Add a tag and press Enter")
                        autoComplete = "off".unsafeCast<web.autofill.AutoFill>()
                        onChange = { e -> setTagText(e.target.value) }
                        onKeyDown = { e ->
                            if (e.key == "Enter" || e.key == ",") {
                                e.preventDefault()
                                addTag()
                            } else if (e.key == "Backspace" && tagText.isEmpty() && d.tags.isNotEmpty()) {
                                change { it.copy(tags = it.tags.dropLast(1)) }
                            }
                        }
                        onBlur = { if (tagText.isNotBlank()) addTag() }
                    }
                } else if (d.tags.isEmpty()) {
                    span {
                        className = cx("workspace-models-muted")
                        +t("workspace-models.no-tags", "No tags")
                    }
                }
            }
        }
    }

external interface DraftProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var disabled: Boolean
    var errors: Map<String, String>
}

/** Suggested first prompts: a title and the prompt (and an optional subtitle). */
val Suggestions =
    FC<DraftProps>("WorkspaceModelsSuggestions") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled

        fun edit(
            i: Int,
            f: (SuggestionDraft) -> SuggestionDraft,
        ) = change { dd -> dd.copy(suggestions = dd.suggestions.mapIndexed { j, s -> if (j == i) f(s) else s }) }
        if (d.suggestions.isEmpty() && off) {
            p {
                className = cx("workspace-models-muted")
                +t("workspace-models.no-suggestions", "No suggested prompts.")
            }
        }
        ul {
            className = cx("workspace-models-suggestions")
            for ((i, s) in d.suggestions.withIndex()) {
                li {
                    key = react.Key("s$i")
                    className = cx("workspace-models-suggestion")
                    asDynamic()["data-testid"] = "workspace-models-suggestion"
                    div {
                        className = cx("workspace-models-suggestion-fields")
                        TextField {
                            label = t("workspace-models.suggestion-title", "Title {n}", "n" to (i + 1))
                            inputId = "workspace-models-suggestion-title-$i"
                            value = s.title
                            disabled = off
                            placeholder = t("workspace-models.suggestion-title-placeholder", "Summarise a paper")
                            error = props.errors["suggestions[$i].title"]
                            onChange = { v -> edit(i) { it.copy(title = v) } }
                        }
                        TextField {
                            label = t("workspace-models.suggestion-prompt", "Prompt {n}", "n" to (i + 1))
                            inputId = "workspace-models-suggestion-prompt-$i"
                            value = s.prompt
                            disabled = off
                            placeholder = t("workspace-models.suggestion-prompt-placeholder", "Summarise this paper in five bullet points")
                            error = props.errors["suggestions[$i].prompt"]
                            onChange = { v -> edit(i) { it.copy(prompt = v) } }
                        }
                    }
                    if (!off) {
                        IconButton {
                            icon = IconName.Close
                            label = t("workspace-models.suggestion-remove", "Remove prompt {n}", "n" to (i + 1))
                            onClick = { change { dd -> dd.copy(suggestions = dd.suggestions.filterIndexed { j, _ -> j != i }) } }
                        }
                    }
                }
            }
        }
        props.errors["suggestions"]?.let {
            span {
                className = cx("ui-field-error")
                +it
            }
        }
        if (!off && d.suggestions.size < MAX_SUGGESTIONS) {
            Button {
                variant = ButtonVariant.Secondary
                size = ButtonSize.Sm
                icon = IconName.Plus
                testId = "workspace-models-suggestion-add"
                onClick = { change { it.copy(suggestions = it.suggestions + SuggestionDraft()) } }
                +t("workspace-models.suggestion-add", "Add prompt")
            }
        }
    }

/** The generation parameters and `extra`. */
val ParamsFields =
    FC<DraftProps>("WorkspaceModelsParams") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        useStore(ModelCatalog)
        val windowHint = contextWindowHint(ModelCatalog.byId(d.id.ifBlank { null }), ModelCatalog.byId(d.baseModelId.ifBlank { null }))
        div {
            className = cx("workspace-models-params")
            for (p in PARAMS) {
                if (p.kind == ParamKind.Choice) {
                    SelectField {
                        key = react.Key(p.key)
                        label = p.label
                        inputId = "workspace-models-param-${p.key}"
                        value = d.params[p.key].orEmpty()
                        hint = p.hint
                        error = props.errors["params.${p.key}"]
                        disabled = off
                        options =
                            listOf(SelectOption("", t("workspace-models.param-default", "Default"))) +
                            p.choices.map { SelectOption(it, it) }
                        onChange = { v -> change { it.copy(params = it.params + (p.key to v)) } }
                    }
                } else {
                    TextField {
                        key = react.Key(p.key)
                        label = p.label
                        inputId = "workspace-models-param-${p.key}"
                        value = d.params[p.key].orEmpty()
                        hint = if (p.key == "contextWindow") windowHint else p.hint
                        error = props.errors["params.${p.key}"]
                        disabled = off
                        autoComplete = "off"
                        placeholder = t("workspace-models.param-default", "Default")
                        onChange = { v -> change { it.copy(params = it.params + (p.key to v)) } }
                    }
                }
            }
        }
        TextArea {
            label = t("workspace-models.extra", "Extra request fields (JSON)")
            inputId = "workspace-models-extra"
            value = d.extra
            rows = 3
            disabled = off
            placeholder = "{\"repeat_penalty\": 1.1}"
            hint = t("workspace-models.extra-hint", "Added to every request to the provider, as they are.")
            error = props.errors["extra"]
            onChange = { v -> change { it.copy(extra = v) } }
        }
    }

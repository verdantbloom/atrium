package atrium.features.workspacemodels

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.api.Model
import atrium.core.api.jsonObject
import atrium.core.api.str
import atrium.core.auth.Session
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** `/workspace/models/new` (`?clone=<id>` copies a model) and `/workspace/models/edit/:id`. */
val ModelEditorPage =
    FC<RouteProps>("WorkspaceModelsEditorPage") { props ->
        val editId = props.params["id"]
        val cloneId = if (editId == null) props.location.query("clone") else null
        val creating = editId == null
        val user = useStore(Session).user
        val perms = ModelPerms.of(user)
        val (draft, setDraft) = useState<ModelDraft?>(if (creating && cloneId == null) ModelDraft() else null)
        val (original, setOriginal) = useState<WorkspaceModel?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        val (saveError, setSaveError) = useState<String?>(null)
        val (showErrors, setShowErrors) = useState(false)
        val (saving, setSaving) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (deleting, setDeleting) = useState(false)

        useEffect(editId, cloneId) {
            val source = editId ?: cloneId ?: return@useEffect
            setDraft(null)
            setLoadError(null)
            try {
                val m = WorkspaceModelsApi.get(source)
                setOriginal(m)
                setDraft(if (editId != null) ModelDraft.fromModel(m) else ModelDraft.cloneOf(m))
            } catch (e: ApiError) {
                setLoadError(
                    when {
                        e.status == 404 -> t("workspace-models.not-found", "This model doesn't exist. It may have been deleted.")
                        e.status == 401 || e.status == 403 -> t("workspace-models.no-access", "You don't have access to this model.")
                        else -> e.detail
                    },
                )
            }
        }

        val writable = creating || original?.writeAccess == true
        val pageTitle =
            when {
                editId != null -> original?.name ?: t("workspace-models.model", "Model")
                cloneId != null -> t("workspace-models.clone-title", "Clone model")
                else -> t("workspace-models.new", "New model")
            }

        fun update(change: (ModelDraft) -> ModelDraft) = setDraft { it?.let(change) }

        fun save() {
            val d = draft ?: return
            val errors = d.errors(creating)
            setShowErrors(true)
            if (errors.isNotEmpty()) {
                setSaveError(null)
                return
            }
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                try {
                    if (creating) {
                        WorkspaceModelsApi.create(d.toForm())
                        toast(t("workspace-models.created", "Model created"), ToastKind.Ok)
                    } else {
                        WorkspaceModelsApi.update(d.toForm())
                        toast(t("workspace-models.saved", "Model saved"), ToastKind.Ok)
                    }
                    refreshPicker()
                    Nav.go("/workspace/models")
                } catch (e: Throwable) {
                    setSaveError(errorText(e))
                }
                setSaving(false)
            }
        }

        div {
            className = cx("ui-page", "workspace-models-editor")
            asDynamic()["data-testid"] = "workspace-models-editor"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("workspace-models-head-text")
                    Link {
                        to = "/workspace/models"
                        className = cx("workspace-models-back")
                        Icon { name = IconName.ArrowLeft }
                        +t("workspace-models.title", "Models")
                    }
                    h1 {
                        className = cx("ui-page-title", "workspace-models-editor-title")
                        +pageTitle
                    }
                }
                span { className = cx("spacer") }
                if (editId != null && draft != null && usableInChat(editId)) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Prompt
                        testId = "workspace-models-chat"
                        onClick = { chatWith(editId) }
                        +t("workspace-models.chat", "Chat with it")
                    }
                }
            }

            when {
                creating && !perms.create -> {
                    EmptyState {
                        icon = IconName.Lock
                        title = t("workspace-models.cant-create", "You can't create models")
                        body = t("workspace-models.cant-create-body", "Ask an admin for access to workspace models.")
                    }
                }

                loadError != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +loadError
                    }
                }

                draft == null -> {
                    Skeleton { lines = 8 }
                }

                else -> {
                    form {
                        className = cx("workspace-models-form")
                        noValidate = true
                        ariaLabel = pageTitle
                        onSubmit = { e ->
                            e.preventDefault()
                            if (writable) save()
                        }
                        if (!writable) {
                            Notice {
                                kind = NoticeKind.Info
                                +t(
                                    "workspace-models.reader",
                                    "You can use this model but not change it. Its instructions and parameters are only shown to people who can edit it.",
                                )
                            }
                        }
                        EditorSections {
                            this.draft = draft
                            onChange = ::update
                            this.creating = creating
                            disabled = !writable
                            errors = if (showErrors) draft.errors(creating) else emptyMap()
                            this.perms = perms
                        }
                        val fieldErrors = showErrors && draft.errors(creating).isNotEmpty()
                        (if (fieldErrors) t("workspace-models.fix-fields", "Check the highlighted fields.") else saveError)?.let {
                            Notice {
                                kind = NoticeKind.Error
                                +it
                            }
                        }
                        if (writable) {
                            div {
                                className = cx("workspace-models-form-foot")
                                if (editId != null) {
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        icon = IconName.Trash
                                        testId = "workspace-models-delete"
                                        extraClass = "workspace-models-danger-text"
                                        onClick = { setConfirmDelete(true) }
                                        +t("workspace-models.delete", "Delete")
                                    }
                                }
                                span { className = cx("spacer") }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    onClick = { Nav.go("/workspace/models") }
                                    +t("workspace-models.cancel", "Cancel")
                                }
                                Button {
                                    variant = ButtonVariant.Primary
                                    submit = true
                                    loading = saving
                                    testId = "workspace-models-save"
                                    +(
                                        if (creating) {
                                            t(
                                                "workspace-models.create",
                                                "Create model",
                                            )
                                        } else {
                                            t("workspace-models.save", "Save changes")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = t("workspace-models.delete-title", "Delete model?")
            message =
                t(
                    "workspace-models.delete-body",
                    "“{name}” will be deleted for everyone it is shared with. Chats that used it keep their messages.",
                    "name" to (original?.name ?: ""),
                )
            confirmLabel = t("workspace-models.delete", "Delete")
            danger = true
            busy = deleting
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                val target = editId
                if (target != null) {
                    setDeleting(true)
                    AppScope.launch {
                        try {
                            WorkspaceModelsApi.delete(target)
                            toast(t("workspace-models.deleted", "Model deleted"), ToastKind.Ok)
                            refreshPicker()
                            setConfirmDelete(false)
                            Nav.go("/workspace/models")
                        } catch (e: Throwable) {
                            toast(errorText(e), ToastKind.Error)
                        }
                        setDeleting(false)
                    }
                }
            }
        }
    }

private external interface SectionsProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var creating: Boolean
    var disabled: Boolean
    var errors: Map<String, String>
    var perms: ModelPerms
}

private val EditorSections =
    FC<SectionsProps>("WorkspaceModelsEditorSections") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        val models = useStore(Models)

        Card {
            heading = t("workspace-models.basics", "Basics")
            IdentityFields {
                draft = d
                onChange = change
                creating = props.creating
                disabled = off
                errors = props.errors
                baseModels = baseChoices(models, d.baseModelId)
            }
        }

        // Readers get the record without its parameters (the system prompt is one): nothing to show.
        if (!off) {
            Card {
                heading = t("workspace-models.instructions", "Instructions")
                sub = t("workspace-models.instructions-sub", "The system prompt: how the model should behave in every chat.")
                TextArea {
                    label = t("workspace-models.system", "System prompt")
                    hideLabel = true
                    inputId = "workspace-models-system"
                    value = d.system
                    rows = 8
                    disabled = off
                    placeholder = t("workspace-models.system-placeholder", "You are a careful reviewer. Answer in short bullet points…")
                    onChange = { v -> change { it.copy(system = v) } }
                }
            }
        }

        Card {
            heading = t("workspace-models.suggestions", "Suggested prompts")
            sub = t("workspace-models.suggestions-sub", "Starters shown on an empty chat with this model.")
            Suggestions {
                draft = d
                onChange = change
                disabled = off
            }
        }

        Card {
            heading = t("workspace-models.knowledge", "Knowledge")
            sub = t("workspace-models.knowledge-sub", "Knowledge bases it searches when answering.")
            KnowledgePicker {
                draft = d
                onChange = change
                disabled = off
            }
        }

        Card {
            heading = t("workspace-models.tools", "Tools")
            sub = t("workspace-models.tools-sub", "Tools switched on for every chat with this model.")
            ToolPicker {
                draft = d
                onChange = change
                disabled = off
            }
        }

        Card {
            heading = t("workspace-models.capabilities", "Capabilities")
            sub = t("workspace-models.capabilities-sub", "What the model can do. Turn off what the base model doesn't support.")
            div {
                className = cx("workspace-models-switches")
                for (c in CAPABILITIES) {
                    SwitchRow {
                        key = react.Key(c.key)
                        label = c.label
                        hint = c.hint
                        checked = d.capabilities[c.key] == true
                        disabled = off
                        testId = "workspace-models-cap-${c.key}"
                        onChange = { on -> change { it.withCapability(c.key, on) } }
                    }
                }
            }
        }

        Card {
            heading = t("workspace-models.defaults", "On by default")
            sub = t("workspace-models.defaults-sub", "Features a new chat with this model starts with.")
            div {
                className = cx("workspace-models-switches")
                for (f in DEFAULT_FEATURES) {
                    val capable = d.capabilities[f.key] == true
                    SwitchRow {
                        key = react.Key(f.key)
                        label = f.label
                        hint = if (capable) null else t("workspace-models.needs-capability", "Turn on the capability first.")
                        checked = capable && f.key in d.defaultFeatures
                        disabled = off || !capable
                        testId = "workspace-models-default-${f.key}"
                        onChange = { on -> change { it.withDefaultFeature(f.key, on) } }
                    }
                }
            }
        }

        if (!off) {
            Card {
                heading = t("workspace-models.params", "Parameters")
                sub = t("workspace-models.params-sub", "Leave a field empty to use the base model's default.")
                div {
                    className = cx("workspace-models-params")
                    for (p in PARAMS) {
                        TextField {
                            key = react.Key(p.key)
                            label = p.label
                            inputId = "workspace-models-param-${p.key}"
                            value = d.params[p.key].orEmpty()
                            hint = p.hint
                            error = props.errors["param.${p.key}"]
                            disabled = off
                            autoComplete = "off"
                            onChange = { v -> change { it.copy(params = it.params + (p.key to v)) } }
                        }
                    }
                }
            }
        }

        Card {
            heading = t("workspace-models.access", "Access")
            sub = t("workspace-models.access-sub", "Who can find and use this model.")
            AccessEditor {
                draft = d
                onChange = change
                perms = props.perms
                disabled = off
            }
        }

        Card {
            heading = t("workspace-models.availability", "Availability")
            div {
                className = cx("workspace-models-switches")
                SwitchRow {
                    label = t("workspace-models.in-picker", "Show in the model picker")
                    hint = t("workspace-models.in-picker-hint", "Hidden models still work in chats that already use them.")
                    checked = !d.hidden
                    disabled = off
                    testId = "workspace-models-visible"
                    onChange = { on -> change { it.copy(hidden = !on) } }
                }
                SwitchRow {
                    label = t("workspace-models.active", "Turned on")
                    hint = t("workspace-models.active-hint", "When off, nobody can chat with it.")
                    checked = d.isActive
                    disabled = off
                    testId = "workspace-models-active"
                    onChange = { on -> change { it.copy(isActive = on) } }
                }
            }
        }
    }

/** Base model choices: connection models (not presets, not the arena), plus the current one if it's gone. */
private fun baseChoices(
    models: List<Model>,
    current: String,
): List<SelectOption> {
    val bases = models.filter { !it.preset && !it.arena && it.info?.baseModelId == null }
    val options = bases.map { SelectOption(it.id, if (it.name != it.id) "${it.name} (${it.id})" else it.id) }
    val missing = current.isNotEmpty() && bases.none { it.id == current }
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

private external interface CardProps : PropsWithChildren {
    var heading: String
    var sub: String?
}

private val Card =
    FC<CardProps>("WorkspaceModelsCard") { props ->
        val headingId = "wm-" + react.useId()
        section {
            className = cx("ui-card", "workspace-models-card")
            asDynamic()["aria-labelledby"] = headingId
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

private external interface SwitchRowProps : Props {
    var label: String
    var hint: String?
    var checked: Boolean
    var disabled: Boolean
    var testId: String?
    var onChange: (Boolean) -> Unit
}

private val SwitchRow =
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

private external interface IdentityProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var creating: Boolean
    var disabled: Boolean
    var errors: Map<String, String>
    var baseModels: List<SelectOption>
}

private val IdentityFields =
    FC<IdentityProps>("WorkspaceModelsIdentity") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        val fileInput = useRef<HTMLInputElement>(null)
        val (pictureError, setPictureError) = useState<String?>(null)
        val (tagText, setTagText) = useState("")

        fun addTag() {
            change { it.withTag(tagText) }
            setTagText("")
        }

        div {
            className = cx("workspace-models-identity")
            div {
                className = cx("workspace-models-picture")
                ModelAvatar {
                    modelId = d.id
                    src = d.profileImageUrl ?: ""
                    large = true
                }
                if (!off) {
                    div {
                        className = cx("workspace-models-picture-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Image
                            testId = "workspace-models-picture"
                            onClick = { fileInput.current?.click() }
                            +(
                                if (d.profileImageUrl ==
                                    null
                                ) {
                                    t("workspace-models.add-picture", "Add picture")
                                } else {
                                    t("workspace-models.change-picture", "Change")
                                }
                            )
                        }
                        if (d.profileImageUrl != null) {
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                testId = "workspace-models-picture-remove"
                                onClick = { change { it.copy(profileImageUrl = null) } }
                                +t("workspace-models.remove-picture", "Remove")
                            }
                        }
                    }
                }
                input {
                    ref = fileInput
                    type = "file".unsafeCast<InputType>()
                    accept = "image/png,image/jpeg,image/gif,image/webp"
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "workspace-models-picture-file"
                    onChange = { e ->
                        val f =
                            e.target
                                .asDynamic()
                                .files
                                ?.item(0)
                        e.target.value = ""
                        if (f != null) {
                            AppScope.launch {
                                try {
                                    val url = pictureDataUrl(f)
                                    setPictureError(null)
                                    change { it.copy(profileImageUrl = url) }
                                } catch (e: PictureProblem) {
                                    setPictureError(e.message)
                                }
                            }
                        }
                    }
                }
                pictureError?.let {
                    span {
                        className = cx("ui-field-error")
                        role = atrium.core.ui.role("alert")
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
                    placeholder = t("workspace-models.name-placeholder", "Code reviewer")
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
                    value = d.baseModelId
                    options = props.baseModels
                    disabled = off
                    hint =
                        if (props.baseModels.size <= 1 && !off) {
                            t("workspace-models.no-base", "No base models are shared with you yet. Ask an admin to share one.")
                        } else {
                            t("workspace-models.base-hint", "The connection model that answers. Its settings fill in what you leave empty.")
                        }
                    onChange = { v -> change { it.copy(baseModelId = v) } }
                }
                if (props.errors["base"] != null) {
                    span {
                        className = cx("ui-field-error")
                        +props.errors["base"]!!
                    }
                }
            }
        }
        TextArea {
            label = t("workspace-models.description", "Description")
            inputId = "workspace-models-description"
            value = d.description
            rows = 2
            disabled = off
            placeholder = t("workspace-models.description-placeholder", "What it's good at, in a sentence.")
            onChange = { v -> change { it.copy(description = v) } }
        }
        div {
            className = cx("ui-field")
            label {
                htmlFor = id("workspace-models-tag-input")
                className = cx("ui-field-label")
                +t("workspace-models.tags", "Tags")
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

private external interface DraftProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var disabled: Boolean
}

private val Suggestions =
    FC<DraftProps>("WorkspaceModelsSuggestions") { props ->
        val d = props.draft
        val change = props.onChange
        if (d.suggestions.isEmpty() && props.disabled) {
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
                    TextField {
                        label = t("workspace-models.suggestion-n", "Prompt {n}", "n" to (i + 1))
                        hideLabel = true
                        inputId = "workspace-models-suggestion-$i"
                        value = s
                        disabled = props.disabled
                        placeholder = t("workspace-models.suggestion-placeholder", "Review this pull request for bugs")
                        onChange = { v -> change { it.copy(suggestions = it.suggestions.mapIndexed { j, old -> if (j == i) v else old }) } }
                    }
                    if (!props.disabled) {
                        IconButton {
                            icon = IconName.Close
                            label = t("workspace-models.suggestion-remove", "Remove prompt {n}", "n" to (i + 1))
                            onClick = { change { it.copy(suggestions = it.suggestions.filterIndexed { j, _ -> j != i }) } }
                        }
                    }
                }
            }
        }
        if (!props.disabled) {
            Button {
                variant = ButtonVariant.Secondary
                size = ButtonSize.Sm
                icon = IconName.Plus
                testId = "workspace-models-suggestion-add"
                onClick = { change { it.copy(suggestions = it.suggestions + "") } }
                +t("workspace-models.suggestion-add", "Add prompt")
            }
        }
    }

private val KnowledgePicker =
    FC<DraftProps>("WorkspaceModelsKnowledge") { props ->
        val d = props.draft
        val change = props.onChange
        val (bases, setBases) = useState<List<KnowledgeItem>?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(props.disabled) {
            if (props.disabled) return@useEffect
            try {
                setBases(WorkspaceModelsApi.knowledge().items)
            } catch (e: ApiError) {
                setError(e.detail)
                setBases(emptyList())
            }
        }
        val selectedIds = d.knowledge.map { it["id"].str }.toSet()
        div {
            className = cx("workspace-models-chips")
            asDynamic()["data-testid"] = "workspace-models-knowledge"
            if (d.knowledge.isEmpty()) {
                span {
                    className = cx("workspace-models-muted")
                    +t("workspace-models.no-knowledge", "None attached.")
                }
            }
            for (k in d.knowledge) {
                val kid = k["id"].str.orEmpty()
                val name = k["name"].str ?: kid
                Chip {
                    key = react.Key(kid)
                    label = name
                    icon = IconName.Book
                    small = true
                    if (!props.disabled) onRemove = { change { dd -> dd.copy(knowledge = dd.knowledge.filterNot { it["id"].str == kid }) } }
                }
            }
        }
        if (!props.disabled) {
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +error
                    }
                }

                bases == null -> {
                    Skeleton { lines = 1 }
                }

                bases.isEmpty() -> {
                    p {
                        className = cx("workspace-models-muted")
                        +t("workspace-models.no-bases", "You have no knowledge bases yet. ")
                        Link {
                            to = "/workspace/knowledge"
                            +t("workspace-models.create-base", "Create one")
                        }
                    }
                }

                else -> {
                    val free = bases.filter { it.id !in selectedIds }
                    if (free.isNotEmpty()) {
                        SelectField {
                            label = t("workspace-models.knowledge-add", "Attach a knowledge base")
                            value = ""
                            options =
                                listOf(SelectOption("", t("workspace-models.choose", "Choose…"))) +
                                free.map { SelectOption(it.id, it.name) }
                            onChange = { v ->
                                val kb = free.firstOrNull { it.id == v }
                                if (kb != null) {
                                    val item =
                                        jsonObject(
                                            "id" to kb.id,
                                            "name" to kb.name,
                                            "description" to (kb.description ?: ""),
                                            "type" to "collection",
                                        )
                                    change { it.copy(knowledge = it.knowledge + item) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private val ToolPicker =
    FC<DraftProps>("WorkspaceModelsTools") { props ->
        val d = props.draft
        val change = props.onChange
        val (tools, setTools) = useState<List<ToolItem>?>(null)
        useEffect(Unit) {
            try {
                setTools(WorkspaceModelsApi.tools())
            } catch (_: ApiError) {
                setTools(emptyList())
            }
        }
        // Tools that are selected but no longer listed stay visible so they can be removed.
        val listed = tools.orEmpty()
        val missing = d.toolIds.filter { id -> listed.none { it.id == id } }
        when {
            tools == null -> {
                Skeleton { lines = 2 }
            }

            listed.isEmpty() && missing.isEmpty() -> {
                p {
                    className = cx("workspace-models-muted")
                    asDynamic()["data-testid"] = "workspace-models-no-tools"
                    +t("workspace-models.no-tools", "No tools are available to you yet.")
                }
            }

            else -> {
                div {
                    className = cx("workspace-models-switches")
                    for (tool in listed) {
                        SwitchRow {
                            key = react.Key(tool.id)
                            label = tool.name
                            hint = tool.meta?.get("description").str
                            checked = tool.id in d.toolIds
                            disabled = props.disabled
                            onChange =
                                { on -> change { it.copy(toolIds = if (on) (it.toolIds - tool.id) + tool.id else it.toolIds - tool.id) } }
                        }
                    }
                    for (id in missing) {
                        SwitchRow {
                            key = react.Key("missing-$id")
                            label = id
                            hint = t("workspace-models.tool-missing", "Not available any more.")
                            checked = true
                            disabled = props.disabled
                            onChange = { _ -> change { it.copy(toolIds = it.toolIds - id) } }
                        }
                    }
                }
            }
        }
    }

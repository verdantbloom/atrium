package atrium.features.workspacemodels

import atrium.app.RouteProps
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.AccessControl
import atrium.core.server.ApiProblem
import atrium.core.server.Model
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

/** The picked icon, not uploaded yet: the file and a preview URL. */
private class PickedIcon(
    val file: dynamic,
    val previewUrl: String,
)

/** Same people, groups and levels (order does not matter). */
fun sameAccess(
    a: AccessControl?,
    b: AccessControl?,
): Boolean {
    if (a == null || b == null) return a == b
    if (a.everyone != b.everyone) return false

    fun key(x: AccessControl) = x.grants.map { Triple(it.principalType, it.principalId, it.level.value) }.toSet()
    return key(a) == key(b)
}

/** `/workspace/models/new` and `/workspace/models/edit/:id`. */
val ModelEditorPage =
    FC<RouteProps>("WorkspaceModelsEditorPage") { props ->
        val editId = props.params["id"]
        val creating = editId == null
        useStore(Auth)
        val perms = ModelPerms.current()
        val catalog = useStore(ModelCatalog)
        val (draft, setDraft) = useState<ModelDraft?>(if (creating) ModelDraft() else null)
        val (original, setOriginal) = useState<Model?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (serverErrors, setServerErrors) = useState<Map<String, String>>(emptyMap())
        val (saveError, setSaveError) = useState<String?>(null)
        val (showErrors, setShowErrors) = useState(false)
        val (saving, setSaving) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (deleting, setDeleting) = useState(false)
        val (baseModels, setBaseModels) = useState<List<Model>?>(null)
        val (picked, setPicked) = useState<PickedIcon?>(null)
        val (iconRemoved, setIconRemoved) = useState(false)
        val (iconError, setIconError) = useState<String?>(null)
        val (knowledge, setKnowledge) = useState<List<AttachOption>?>(null)
        val (knowledgeError, setKnowledgeError) = useState<String?>(null)
        val (servers, setServers) = useState<List<AttachOption>?>(null)
        val (serversError, setServersError) = useState<String?>(null)
        val (skills, setSkills) = useState<List<AttachOption>?>(null)
        val (skillsError, setSkillsError) = useState<String?>(null)

        useEffect(editId) {
            val id = editId ?: return@useEffect
            setDraft(null)
            setLoadError(null)
            try {
                val m = Server.models.getModel(id)
                setOriginal(m)
                setDraft(ModelDraft.fromModel(m))
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        useEffect(Unit) {
            try {
                setBaseModels(WorkspaceModelsApi.baseModels())
            } catch (_: ApiProblem) {
                setBaseModels(emptyList())
            }
        }
        useEffect(Unit) {
            try {
                setKnowledge(
                    WorkspaceModelsApi.knowledgeBases().map {
                        AttachOption(
                            it.id,
                            it.name,
                            it.description.takeIf { d ->
                                d.isNotBlank()
                            },
                        )
                    },
                )
            } catch (e: ApiProblem) {
                setKnowledgeError(problemText(e))
            }
        }
        useEffect(Unit) {
            try {
                setServers(WorkspaceModelsApi.toolServers().map { AttachOption(it.id, it.name, it.description) })
            } catch (e: ApiProblem) {
                setServersError(problemText(e))
            }
        }
        useEffect(Unit) {
            try {
                setSkills(WorkspaceModelsApi.skills().map { AttachOption(it.id, it.name, it.description.takeIf { d -> d.isNotBlank() }) })
            } catch (e: ApiProblem) {
                setSkillsError(problemText(e))
            }
        }
        // Free the preview URL of a picked icon.
        useSyncEffect(picked) {
            val url = picked?.previewUrl
            return@useSyncEffect { if (url != null) browser.URL.revokeObjectURL(url) }
        }

        val writable = creating || original?.canWrite() == true
        val ownerLevel = creating || original?.isOwnerLevel() == true
        val pageTitle =
            when {
                editId != null -> original?.name ?: t("workspace-models.model", "Model")
                else -> t("workspace-models.new", "New model")
            }
        val localErrors = if (showErrors && draft != null) draft.errors(creating) else emptyMap()
        val errors = serverErrors + localErrors

        fun update(change: (ModelDraft) -> ModelDraft) {
            setDraft { it?.let(change) }
        }

        fun pickIcon(file: dynamic) {
            val problem = iconProblem((file.type as? String).orEmpty(), (file.size as Number).toDouble())
            if (problem != null) {
                setIconError(problem)
                return
            }
            setIconError(null)
            setIconRemoved(false)
            setPicked(PickedIcon(file, browser.URL.createObjectURL(file) as String))
        }

        fun save() {
            val d = draft ?: return
            setShowErrors(true)
            setServerErrors(emptyMap())
            if (d.errors(creating).isNotEmpty()) {
                setSaveError(t("workspace-models.fix-fields", "Check the highlighted fields."))
                return
            }
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                var saved: Model? = null
                try {
                    saved =
                        if (creating) {
                            Server.models.createModel(d.toCreate())
                        } else {
                            val o = original!!
                            val withAccess = ownerLevel && !sameAccess(d.accessControl(), o.access)
                            WorkspaceModelsApi.update(o.id, d.toUpdate(withAccess), o.version)
                        }
                    val icon = picked
                    if (icon != null) {
                        saved = Server.models.setModelIcon(saved.id, icon.file, icon.file.name as? String)
                    } else if (iconRemoved && original?.iconUrl != null) {
                        Server.models.deleteModelIcon(saved.id)
                    }
                    refreshPicker()
                    toast(
                        if (creating) t("workspace-models.created", "Model created") else t("workspace-models.saved", "Model saved"),
                        ToastKind.Ok,
                    )
                    Nav.go("/workspace/models")
                } catch (e: ApiProblem) {
                    if (saved != null) {
                        // The model was stored; only the icon failed.
                        refreshPicker()
                        setOriginal(saved)
                        setIconError(problemText(e))
                        setSaveError(
                            t(
                                "workspace-models.icon-failed",
                                "The model was saved, but its icon wasn't: {error}",
                                "error" to problemText(e),
                            ),
                        )
                        if (creating) Nav.go(editorPath(saved.id), replace = true)
                    } else {
                        setServerErrors(fieldErrors(e))
                        setSaveError(problemText(e))
                    }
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
                if (editId != null && draft != null && catalog.models.any { it.id == editId }) {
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
                        heading = 2
                        title = t("workspace-models.cant-create", "You can't create models")
                        body = t("workspace-models.cant-create-body", "Ask an admin for access to workspace models.")
                    }
                }

                loadError != null -> {
                    EmptyState {
                        icon = IconName.Alert
                        heading = 2
                        title =
                            if (loadError.status == 404) {
                                t("workspace-models.not-found", "Model not found")
                            } else {
                                t("workspace-models.load-one-failed", "Couldn't load the model")
                            }
                        body =
                            if (loadError.status == 404) {
                                t("workspace-models.not-found-body", "It doesn't exist any more, or it isn't shared with you.")
                            } else {
                                problemText(loadError)
                            }
                        Button {
                            variant = ButtonVariant.Secondary
                            onClick = { Nav.go("/workspace/models") }
                            +t("workspace-models.back", "Back to models")
                        }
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
                                    "You can use this model but not change it. Its instructions, parameters and access are shown only to people who can edit it.",
                                )
                            }
                        }
                        original?.takeIf { !it.available }?.let {
                            Notice {
                                kind = NoticeKind.Warn
                                +t(
                                    "workspace-models.unavailable-notice",
                                    "Nobody can chat with this model right now: {reason}.",
                                    "reason" to unavailableText(it.unavailableReason).lowercase(),
                                )
                            }
                        }
                        Sections {
                            this.draft = draft
                            onChange = ::update
                            this.creating = creating
                            disabled = !writable
                            accessDisabled = !ownerLevel
                            this.errors = errors
                            this.perms = perms
                            this.baseModels = baseModels
                            iconSrc = if (iconRemoved) null else picked?.previewUrl ?: original?.iconUrl
                            this.iconError = iconError
                            onPickIcon = { f -> pickIcon(f) }
                            onRemoveIcon = {
                                setPicked(null)
                                setIconRemoved(true)
                            }
                            this.knowledge = knowledge
                            this.knowledgeError = knowledgeError
                            this.servers = servers
                            this.serversError = serversError
                            this.skills = skills
                            this.skillsError = skillsError
                            reader = !writable
                        }
                        saveError?.let {
                            Notice {
                                kind = NoticeKind.Error
                                +it
                            }
                        }
                        if (writable) {
                            div {
                                className = cx("workspace-models-form-foot")
                                if (editId != null && ownerLevel) {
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
                            Server.models.deleteModel(target)
                            toast(t("workspace-models.deleted", "Model deleted"), ToastKind.Ok)
                            refreshPicker()
                            setConfirmDelete(false)
                            Nav.go("/workspace/models")
                        } catch (e: ApiProblem) {
                            setConfirmDelete(false)
                            toast(problemText(e), ToastKind.Error)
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
    var accessDisabled: Boolean
    var errors: Map<String, String>
    var perms: ModelPerms
    var baseModels: List<Model>?
    var iconSrc: String?
    var iconError: String?
    var onPickIcon: (dynamic) -> Unit
    var onRemoveIcon: () -> Unit
    var knowledge: List<AttachOption>?
    var knowledgeError: String?
    var servers: List<AttachOption>?
    var serversError: String?
    var skills: List<AttachOption>?
    var skillsError: String?
    var reader: Boolean
}

private val Sections =
    FC<SectionsProps>("WorkspaceModelsEditorSections") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        val errors = props.errors

        Card {
            heading = t("workspace-models.basics", "Basics")
            testId = "workspace-models-basics"
            IdentityFields {
                draft = d
                onChange = change
                creating = props.creating
                disabled = off
                this.errors = errors
                baseModels = props.baseModels
                iconSrc = props.iconSrc
                hasIcon = props.iconSrc != null
                iconError = props.iconError
                onPickIcon = props.onPickIcon
                onRemoveIcon = props.onRemoveIcon
            }
        }

        // Readers get the model without its prompt, parameters and access (rule 25): nothing to show there.
        if (!off) {
            Card {
                heading = t("workspace-models.instructions", "Instructions")
                sub = t("workspace-models.instructions-sub", "The system prompt: how the model should behave in every chat.")
                TextArea {
                    label = t("workspace-models.system", "System prompt")
                    hideLabel = true
                    inputId = "workspace-models-system"
                    value = d.systemPrompt
                    rows = 8
                    error = errors["systemPrompt"]
                    placeholder = t("workspace-models.system-placeholder", "You are a careful research assistant. Cite your sources…")
                    onChange = { v -> change { it.copy(systemPrompt = v) } }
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
                this.errors = errors
            }
        }

        Card {
            heading = t("workspace-models.knowledge", "Knowledge")
            sub =
                t(
                    "workspace-models.knowledge-sub",
                    "Knowledge bases it searches when answering. People who use the model don't need access to them.",
                )
            AttachmentPicker {
                addLabel = t("workspace-models.knowledge-add", "Attach a knowledge base")
                icon = IconName.Book
                ids = d.knowledgeIds
                options = props.knowledge
                loadError = props.knowledgeError
                disabled = off
                reader = props.reader
                testId = "workspace-models-knowledge"
                error = errors["knowledgeIds"]
                noneText = t("workspace-models.no-knowledge", "None attached.")
                noChoicesText = t("workspace-models.no-knowledge-bases", "You have no knowledge bases yet.")
                onChange = { ids -> change { it.copy(knowledgeIds = ids) } }
            }
        }

        Card {
            heading = t("workspace-models.tools", "Tools")
            sub = t("workspace-models.tools-sub", "Tool servers it may call, and which built-in tools it may use.")
            AttachmentPicker {
                addLabel = t("workspace-models.tools-add", "Attach a tool server")
                icon = IconName.Plug
                ids = d.toolServerIds
                options = props.servers
                loadError = props.serversError
                disabled = off
                reader = props.reader
                testId = "workspace-models-tool-servers"
                error = errors["toolServerIds"]
                noneText = t("workspace-models.no-tool-servers", "No tool servers attached.")
                noChoicesText = t("workspace-models.no-tool-servers-available", "No tool servers are available to you yet.")
                onChange = { ids -> change { it.copy(toolServerIds = ids) } }
            }
            SwitchRow {
                label = t("workspace-models.builtins-all", "Every built-in tool")
                hint =
                    if (d.capabilities["builtinTools"] == true) {
                        t("workspace-models.builtins-all-hint", "Off: choose the families it may use.")
                    } else {
                        t("workspace-models.builtins-cap-off", "The “Built-in tools” capability is off, so none are offered.")
                    }
                checked = d.allBuiltins
                disabled = off
                testId = "workspace-models-builtins-all"
                onChange = { on -> change { it.copy(allBuiltins = on) } }
            }
            if (!d.allBuiltins) {
                div {
                    className = cx("workspace-models-switches")
                    asDynamic()["data-testid"] = "workspace-models-builtins"
                    for (b in BUILTIN_TOOLS) {
                        SwitchRow {
                            key = react.Key(b.key)
                            label = b.label
                            checked = b.key in d.builtinTools
                            disabled = off
                            testId = "workspace-models-builtin-${b.key}"
                            onChange = { on -> change { it.withBuiltin(b.key, on) } }
                        }
                    }
                }
            }
            errors["builtinTools"]?.let {
                span {
                    className = cx("ui-field-error")
                    +it
                }
            }
        }

        Card {
            heading = t("workspace-models.skills", "Skills")
            sub = t("workspace-models.skills-sub", "Instructions it can load when a task calls for them.")
            AttachmentPicker {
                addLabel = t("workspace-models.skills-add", "Attach a skill")
                icon = IconName.Spark
                ids = d.skillIds
                options = props.skills
                loadError = props.skillsError
                disabled = off
                reader = props.reader
                testId = "workspace-models-skills"
                error = errors["skillIds"]
                noneText = t("workspace-models.no-skills", "No skills attached.")
                noChoicesText = t("workspace-models.no-skills-available", "You have no skills yet.")
                onChange = { ids -> change { it.copy(skillIds = ids) } }
            }
        }

        Card {
            heading = t("workspace-models.voice", "Voice")
            sub = t("workspace-models.voice-sub", "How its replies are read aloud. Listeners can turn model voices off in their settings.")
            VoiceEditor {
                draft = d
                onChange = change
                disabled = off
                this.errors = errors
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
            errors["defaultFeatures"]?.let {
                span {
                    className = cx("ui-field-error")
                    +it
                }
            }
        }

        if (!off) {
            Card {
                heading = t("workspace-models.params", "Parameters")
                sub = t("workspace-models.params-sub", "Leave a field empty to use the base model's default.")
                ParamsFields {
                    draft = d
                    onChange = change
                    disabled = off
                    this.errors = errors
                }
            }
            Card {
                heading = t("workspace-models.access", "Access")
                sub = t("workspace-models.access-sub", "Who can find and use this model.")
                AccessEditor {
                    draft = d
                    onChange = change
                    perms = props.perms
                    disabled = props.accessDisabled
                    error = errors["access"]
                }
            }
        }

        Card {
            heading = t("workspace-models.availability", "Availability")
            div {
                className = cx("workspace-models-switches")
                SwitchRow {
                    label = t("workspace-models.in-picker", "Show in the model picker")
                    hint = t("workspace-models.in-picker-hint", "Hidden models still answer in chats that already use them.")
                    checked = !d.hidden
                    disabled = off
                    testId = "workspace-models-visible"
                    onChange = { on -> change { it.copy(hidden = !on) } }
                }
                SwitchRow {
                    label = t("workspace-models.active", "Turned on")
                    hint = t("workspace-models.active-hint", "When off, nobody can chat with it.")
                    checked = d.enabled
                    disabled = off
                    testId = "workspace-models-active"
                    onChange = { on -> change { it.copy(enabled = on) } }
                }
            }
        }
        if (d.tags.size >= MAX_TAGS && !off) {
            Notice {
                kind = NoticeKind.Plain
                +t("workspace-models.tags-full", "A model can have at most {n}.", "n" to plural(MAX_TAGS, "tag", "tags"))
            }
        }
    }

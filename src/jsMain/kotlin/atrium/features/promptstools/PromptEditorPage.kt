package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.details
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.summary
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** The prompt form's values. */
private data class PromptFormState(
    val name: String = "",
    val command: String = "",
    /** The command was typed (else it follows the name). */
    val commandTouched: Boolean = false,
    val content: String = "",
    val tags: List<String> = emptyList(),
    val access: AccessValue = AccessValue(),
    val note: String = "",
)

private fun formOf(p: Prompt) =
    PromptFormState(
        name = p.name,
        command = p.command,
        commandTouched = true,
        content = p.content,
        tags = p.tags.orEmpty(),
        access = AccessLogic.fromGrants(p.accessGrants),
    )

/** `/workspace/prompts/new`. */
val NewPromptPage = FC<RouteProps>("NewPromptPage") { PromptEditor { promptId = null } }

/** `/workspace/prompts/:id`. */
val EditPromptPage =
    FC<RouteProps>("EditPromptPage") { props ->
        PromptEditor {
            key = react.Key(props.params["id"] ?: "")
            promptId = props.params["id"]
        }
    }

private external interface PromptEditorProps : Props {
    var promptId: String?
}

private val PromptEditor =
    FC<PromptEditorProps>("PromptEditor") { props ->
        val user = useStore(Session).user ?: return@FC
        val id = props.promptId
        val (prompt, setPrompt) = useState<Prompt?>(null)
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (f, setF) = useState(PromptFormState())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (historyKey, setHistoryKey) = useState(0)
        val rules = AccessLogic.rules(user, "prompts")
        val ownerName = useOwnerName(user, prompt?.userId, prompt?.user)

        useEffect(id) {
            if (id == null) return@useEffect
            try {
                val p = PromptsApi.get(id)
                setPrompt(p)
                setF(formOf(p))
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }

        if (id == null && !canCreate(user, "prompts")) {
            div {
                className = cx("ui-page")
                BackLink {
                    to = "/workspace/prompts"
                    label = "Prompts"
                }
                EmptyState {
                    icon = IconName.Lock
                    title = "You can't create prompts"
                    body = "Ask an administrator for permission to create prompts."
                }
            }
            return@FC
        }
        if (loadError != null) {
            div {
                className = cx("ui-page")
                BackLink {
                    to = "/workspace/prompts"
                    label = "Prompts"
                }
                EmptyState {
                    icon = IconName.Prompt
                    title = if (loadError.isNotFound) "Prompt not found" else "Couldn't open this prompt"
                    body = if (loadError.isNotFound) "It was deleted, or it isn't shared with you." else loadError.detail
                }
            }
            return@FC
        }
        if (id != null && prompt == null) {
            div {
                className = cx("ui-page")
                Skeleton { lines = 8 }
            }
            return@FC
        }

        val readOnly = prompt != null && prompt.writeAccess != true
        val variables = PromptLogic.variables(f.content)

        fun update(change: (PromptFormState) -> PromptFormState) {
            setF { change(it) }
        }

        fun save() {
            if (saving || readOnly) return
            val command = PromptLogic.normalizeCommand(f.command)
            val errs = LinkedHashMap<String, String>()
            if (f.name.isBlank()) errs["name"] = "Give the prompt a name."
            PromptLogic.commandError(command)?.let { errs["command"] = it }
            if (f.content.isBlank()) errs["content"] = "Write the prompt text."
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            setSaving(true)
            val draft = PromptDraft(command, f.name.trim(), f.content, f.tags, f.note)
            val grants = if (rules.canShare) AccessLogic.toGrants(f.access) else emptyList()
            AppScope.launch {
                try {
                    if (prompt == null) {
                        PromptsApi.create(draft, grants)
                        Toasts.show("Prompt /$command created", ToastKind.Ok)
                        Nav.go("/workspace/prompts")
                    } else {
                        var saved = PromptsApi.update(prompt.id, draft)
                        if (rules.canShare && !AccessLogic.sameGrants(grants, prompt.accessGrants)) {
                            saved = PromptsApi.updateAccess(prompt.id, grants)
                        }
                        val merged = saved.copy(writeAccess = prompt.writeAccess, user = prompt.user)
                        setPrompt(merged)
                        setF(formOf(merged))
                        setHistoryKey { it + 1 }
                        Toasts.show("Saved", ToastKind.Ok)
                    }
                } catch (e: ApiError) {
                    if (e.status == 400 && "command" in e.detail) {
                        setErrors(mapOf("command" to "Another prompt already uses /$command."))
                        setFormError("Choose another command.")
                    } else {
                        setFormError(e.detail)
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        div {
            className = cx("ui-page", "prompts-tools-editor")
            asDynamic()["data-testid"] = "prompt-editor"
            BackLink {
                to = "/workspace/prompts"
                label = "Prompts"
            }
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +(prompt?.name?.ifBlank { null } ?: "New prompt")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +(
                            if (prompt == null) {
                                "Write it once, then type /command in a chat to insert it."
                            } else {
                                listOfNotNull(
                                    ownerName?.let { "By $it" },
                                    "updated ${Format.dateTime(prompt.updatedAt)}",
                                ).joinToString(" · ")
                            }
                        )
                    }
                }
                if (prompt != null && !prompt.isActive) {
                    Tag {
                        tone = TagTone.Warn
                        +"Off"
                    }
                }
            }
            if (readOnly) {
                Notice {
                    kind = NoticeKind.Info
                    +"This prompt is shared with you to use. Only people who can edit it can change it."
                }
            }
            form {
                className = cx("prompts-tools-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("prompts-tools-grid")
                    TextField {
                        label = "Name"
                        value = f.name
                        inputId = "prompt-name"
                        disabled = readOnly
                        error = errors["name"]
                        autoFocus = prompt == null
                        onChange = { v ->
                            update { s -> s.copy(name = v, command = if (s.commandTouched) s.command else PromptLogic.commandFrom(v)) }
                        }
                    }
                    TextField {
                        label = "Command"
                        value = f.command
                        inputId = "prompt-command"
                        disabled = readOnly
                        placeholder = "summarize"
                        hint = "Type /${PromptLogic.normalizeCommand(f.command).ifEmpty { "command" }} in a chat to insert this prompt."
                        error = errors["command"]
                        autoComplete = "off"
                        onChange = { v -> update { s -> s.copy(command = v.trimStart().removePrefix("/"), commandTouched = true) } }
                    }
                }
                TextArea {
                    label = "Prompt text"
                    value = f.content
                    inputId = "prompt-content"
                    rows = 10
                    disabled = readOnly
                    error = errors["content"]
                    hint = "Add {{variables}} for parts that change, like {{topic}}. {{CLIPBOARD}}, {{USER_NAME}} and " +
                        "{{CURRENT_DATE}} are filled in for you."
                    onChange = { v -> update { s -> s.copy(content = v) } }
                }
                if (variables.isNotEmpty()) {
                    div {
                        className = cx("prompts-tools-vars")
                        asDynamic()["data-testid"] = "prompt-variables"
                        span {
                            className = cx("prompts-tools-label")
                            +"Variables"
                        }
                        ul {
                            className = cx("prompts-tools-chiplist")
                            ariaLabel = "Variables in this prompt"
                            for (v in variables) {
                                li {
                                    key = react.Key(v.name)
                                    Tag {
                                        tone = if (v.auto) TagTone.Ok else TagTone.Accent
                                        +"{{${v.name}}}"
                                    }
                                    span {
                                        className = cx("prompts-tools-muted")
                                        +(if (v.auto) " filled in" else " you type it")
                                    }
                                }
                            }
                        }
                    }
                }
                TagEditor {
                    tags = f.tags
                    disabled = readOnly
                    onChange = { t -> update { s -> s.copy(tags = t) } }
                }
                if (prompt == null || !readOnly) {
                    AccessEditor {
                        value = f.access
                        onChange = { a -> update { s -> s.copy(access = a) } }
                        this.rules = rules
                        allowEdit = true
                        privateText = "Only you"
                    }
                } else {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Access: ${AccessLogic.summary(prompt.accessGrants)}."
                    }
                }
                if (prompt != null && !readOnly) {
                    TextField {
                        label = "Note for this version (optional)"
                        value = f.note
                        inputId = "prompt-note"
                        placeholder = "What changed"
                        onChange = { v -> update { s -> s.copy(note = v) } }
                    }
                }
                formError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                if (!readOnly) {
                    div {
                        className = cx("prompts-tools-actions")
                        Button {
                            variant = ButtonVariant.Primary
                            submit = true
                            loading = saving
                            testId = "prompt-save"
                            +(if (prompt == null) "Create prompt" else "Save")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            onClick = { Nav.go("/workspace/prompts") }
                            +"Cancel"
                        }
                        if (prompt != null) {
                            span { className = cx("prompts-tools-spacer") }
                            Button {
                                variant = ButtonVariant.Danger
                                icon = IconName.Trash
                                testId = "prompt-delete"
                                onClick = { setConfirmDelete(true) }
                                +"Delete"
                            }
                        }
                    }
                }
            }
            if (prompt != null) {
                PromptHistory {
                    this.prompt = prompt
                    reloadKey = historyKey
                    writable = !readOnly
                    onRestored = { p ->
                        val merged = p.copy(writeAccess = prompt.writeAccess, user = prompt.user)
                        setPrompt(merged)
                        setF(formOf(merged))
                        setHistoryKey { it + 1 }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = "Delete prompt?"
            message = "/${prompt?.command} and all its versions will be deleted for everyone it's shared with."
            confirmLabel = "Delete"
            danger = true
            busy = saving
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                val p = prompt
                if (p != null && !saving) {
                    setSaving(true)
                    AppScope.launch {
                        try {
                            PromptsApi.delete(p.id)
                            Toasts.show("Prompt deleted", ToastKind.Ok)
                            Nav.go("/workspace/prompts")
                        } catch (e: ApiError) {
                            setConfirmDelete(false)
                            Toasts.show(e.detail, ToastKind.Error)
                        } finally {
                            setSaving(false)
                        }
                    }
                }
            }
        }
    }

private external interface PromptHistoryProps : Props {
    var prompt: Prompt
    var reloadKey: Int
    var writable: Boolean
    var onRestored: (Prompt) -> Unit
}

/** The prompt's versions, newest first: which one is live, make an older one live, delete old ones. */
private val PromptHistory =
    FC<PromptHistoryProps>("PromptHistory") { props ->
        val prompt = props.prompt
        val (versions, setVersions) = useState<List<PromptVersion>?>(null)
        val (error, setError) = useState<String?>(null)
        val (busy, setBusy) = useState<String?>(null)
        val (deleting, setDeleting) = useState<PromptVersion?>(null)
        val (reload, setReload) = useState(0)

        useEffect(prompt.id, props.reloadKey, reload) {
            try {
                setVersions(PromptsApi.history(prompt.id))
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun makeLive(v: PromptVersion) {
            setBusy(v.id)
            AppScope.launch {
                try {
                    props.onRestored(PromptsApi.setVersion(prompt.id, v.id))
                    Toasts.show("That version is live now", ToastKind.Ok)
                } catch (e: ApiError) {
                    Toasts.show(e.detail, ToastKind.Error)
                } finally {
                    setBusy(null)
                }
            }
        }

        section {
            className = cx("prompts-tools-history")
            asDynamic()["data-testid"] = "prompt-history"
            ariaLabelledBy = id("prompt-history-title")
            h2 {
                id = id("prompt-history-title")
                className = cx("prompts-tools-section-title")
                +"Versions"
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +"Couldn't load the versions: $error"
                    }
                }

                versions == null -> {
                    Skeleton { lines = 2 }
                }

                versions.isEmpty() -> {
                    p {
                        className = cx("prompts-tools-hint")
                        +"No versions saved yet."
                    }
                }

                else -> {
                    ul {
                        className = cx("prompts-tools-versions")
                        for (v in versions) {
                            val live = v.id == prompt.versionId
                            li {
                                key = react.Key(v.id)
                                className = cx("prompts-tools-version")
                                asDynamic()["data-testid"] = "prompt-version"
                                div {
                                    className = cx("prompts-tools-version-head")
                                    span {
                                        className = cx("prompts-tools-version-title")
                                        +(v.commitMessage?.takeIf { it.isNotBlank() } ?: "Saved version")
                                    }
                                    if (live) {
                                        Tag {
                                            tone = TagTone.Ok
                                            +"Live"
                                        }
                                    }
                                    span {
                                        className = cx("prompts-tools-muted")
                                        +listOfNotNull(v.user?.name, Format.dateTime(v.createdAt)).joinToString(" · ")
                                    }
                                }
                                v.snapshot?.let { snap ->
                                    details {
                                        className = cx("prompts-tools-version-body")
                                        summary { +"/${snap.command} · ${snap.name}" }
                                        pre { +snap.content }
                                    }
                                }
                                if (props.writable && !live) {
                                    div {
                                        className = cx("prompts-tools-actions")
                                        Button {
                                            variant = ButtonVariant.Secondary
                                            size = ButtonSize.Sm
                                            loading = busy == v.id
                                            onClick = { makeLive(v) }
                                            +"Make live"
                                        }
                                        Button {
                                            variant = ButtonVariant.Ghost
                                            size = ButtonSize.Sm
                                            icon = IconName.Trash
                                            ariaLabel = "Delete the version \"${v.commitMessage ?: "Saved version"}\""
                                            onClick = { setDeleting(v) }
                                            +"Delete"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = "Delete version"
            message = "This version will be removed from the history. The live prompt doesn't change."
            confirmLabel = "Delete version"
            danger = true
            this.busy = busy != null
            onCancel = { setDeleting(null) }
            onConfirm = {
                val v = deleting
                if (v != null && busy == null) {
                    setBusy(v.id)
                    AppScope.launch {
                        try {
                            PromptsApi.deleteVersion(prompt.id, v.id)
                            setDeleting(null)
                            setReload { it + 1 }
                            Toasts.show("Version deleted", ToastKind.Ok)
                        } catch (e: ApiError) {
                            Toasts.show(e.detail, ToastKind.Error)
                        } finally {
                            setBusy(null)
                        }
                    }
                }
            }
        }
    }

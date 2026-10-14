package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Nav
import atrium.core.server.AccessControl
import atrium.core.server.ApiProblem
import atrium.core.server.Prompt
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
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
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** `/workspace/prompts/new`. */
val NewPromptPage =
    FC<RouteProps>("NewPromptPage") {
        val me = useStore(Auth).me
        if (!Rights.createPrompts(me)) {
            div {
                className = cx("ui-page")
                EmptyState {
                    icon = IconName.Lock
                    heading = 1
                    title = "You can't create prompts"
                    body = "Creating prompts needs an administrator's permission. Prompts shared with you are in the list."
                }
            }
            return@FC
        }
        PromptEditor { promptId = null }
    }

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

/** The stored prompt in a `412` answer (`current`), if it can be read. */
private fun currentOf(e: ApiProblem): Prompt? =
    e.current?.let { runCatching { ServerJson.decodeFromJsonElement(Prompt.serializer(), it) }.getOrNull() }

/**
 * Create or edit a prompt. Writers edit the command, name, text, tags and whether it shows in the `/` list; only the
 * owner (or an admin) changes access and deletes it; readers see it read-only. Saving sends `If-Match`: when someone
 * else saved in between, the page says so and offers their version.
 */
private val PromptEditor =
    FC<PromptEditorProps>("PromptEditor") { props ->
        val me = useStore(Auth).me ?: return@FC
        val id = props.promptId
        val (prompt, setPrompt) = useState<Prompt?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (f, setF) = useState(PromptForm())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (accessErrors, setAccessErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (conflict, setConflict) = useState<Prompt?>(null)
        val (saving, setSaving) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (historyKey, setHistoryKey) = useState(0)
        val rules = AccessLogic.rules(me, "prompts")

        useEffect(id) {
            if (id == null) return@useEffect
            try {
                val p = Server.prompts.getPrompt(id)
                setPrompt(p)
                setF(PromptForm.of(p))
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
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
                    body = if (loadError.isNotFound) "It was deleted, or it isn't shared with you." else problemText(loadError, "open it")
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

        val readOnly = prompt != null && !PromptLogic.canWrite(prompt)
        val owner = prompt == null || PromptLogic.isOwner(prompt)
        val shareable = owner && rules.canShare
        val variables = PromptLogic.variables(f.content)

        fun update(change: (PromptForm) -> PromptForm) = setF { change(it) }

        fun adopt(p: Prompt) {
            setPrompt(p)
            setF(PromptForm.of(p))
            setConflict(null)
            setErrors(emptyMap())
            setAccessErrors(emptyMap())
            setFormError(null)
            setHistoryKey { it + 1 }
        }

        fun reloadLatest() {
            val p = prompt ?: return
            AppScope.launch {
                try {
                    adopt(Server.prompts.getPrompt(p.id))
                    Toasts.show("Loaded the latest version", ToastKind.Info)
                } catch (e: ApiProblem) {
                    Toasts.show(problemText(e, "load it"), ToastKind.Error)
                }
            }
        }

        fun onProblem(
            e: ApiProblem,
            sentAccess: AccessControl?,
        ) {
            val fields = e.fieldMessages()
            when {
                e.code == "prompts.command_taken" -> {
                    setErrors(mapOf("command" to (e.detail ?: "You already have a prompt with this command.")))
                    setFormError("Choose another command.")
                }

                e.code == ApiProblem.VERSION_MISMATCH -> {
                    setConflict(currentOf(e) ?: prompt)
                    setFormError(null)
                }

                e.code == ApiProblem.VALIDATION_FAILED && fields.isNotEmpty() -> {
                    setErrors(fields.filterKeys { !it.startsWith("access") })
                    setAccessErrors(AccessLogic.errors(fields, sentAccess))
                    setFormError("Check the highlighted fields.")
                }

                e.code == ApiProblem.FORBIDDEN -> {
                    setFormError(e.detail ?: "You can use this prompt but not change it.")
                }

                else -> {
                    setFormError(problemText(e, if (prompt == null) "create prompts" else "change this prompt"))
                }
            }
        }

        fun save() {
            if (saving || readOnly) return
            val errs = f.validate()
            setErrors(errs)
            setAccessErrors(emptyMap())
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            AppScope.launch {
                setSaving(true)
                try {
                    if (prompt == null) {
                        val body = f.toCreate(withAccess = rules.canShare)
                        try {
                            val created = Server.prompts.createPrompt(body)
                            Toasts.show("Prompt /${created.command} created", ToastKind.Ok)
                            Nav.go("/workspace/prompts/${created.id}", replace = true)
                        } catch (e: ApiProblem) {
                            onProblem(e, body.access)
                        }
                    } else {
                        val body = f.toUpdate(prompt, withAccess = shareable)
                        if (body == null) {
                            Toasts.show("Nothing to save", ToastKind.Info)
                            return@launch
                        }
                        try {
                            adopt(Server.prompts.updatePrompt(prompt.id, body, ifMatch = prompt.version))
                            Toasts.show("Saved", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            onProblem(e, body.access)
                        }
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
                        +(prompt?.let { "/${it.command}" } ?: "New prompt")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +(
                            if (prompt == null) {
                                "Write it once, then type /command in a chat to insert it."
                            } else {
                                listOfNotNull(
                                    prompt.name,
                                    prompt.owner.name
                                        .takeIf { prompt.owner.id != me.id }
                                        ?.let { "by $it" },
                                    "updated ${Format.dateTime(Format.epochSeconds(prompt.updatedAt))}",
                                ).joinToString(" · ")
                            }
                        )
                    }
                }
                if (prompt != null && !prompt.active) {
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
            if (conflict != null) {
                div {
                    className = cx("prompts-tools-conflict")
                    asDynamic()["data-testid"] = "prompt-conflict"
                    Notice {
                        kind = NoticeKind.Warn
                        +"Someone else changed this prompt while you were editing"
                        +(conflict.let { " (now version ${it.version}, updated ${Format.dateTime(Format.epochSeconds(it.updatedAt))})" })
                        +". Load their version to continue; your unsaved changes here will be replaced."
                    }
                    div {
                        className = cx("prompts-tools-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Refresh
                            testId = "prompt-reload"
                            onClick = { reloadLatest() }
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
                        placeholder = "summarise"
                        hint = "Type /${PromptLogic.normalizeCommand(f.command).ifEmpty { "command" }} in a chat to insert this prompt."
                        error = errors["command"]
                        autoComplete = "off"
                        onChange = { v -> update { s -> s.copy(command = v, commandTouched = true) } }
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
                    error = errors.entries.firstOrNull { it.key.startsWith("tags") }?.value
                    onChange = { t -> update { s -> s.copy(tags = t) } }
                }
                if (!readOnly) {
                    Toggle {
                        label = "Show in the / list in chats"
                        checked = f.active
                        onChange = { on -> update { s -> s.copy(active = on) } }
                    }
                }
                when {
                    prompt == null || shareable -> {
                        AccessEditor {
                            value = f.access
                            onChange = { a -> update { s -> s.copy(access = a) } }
                            this.rules = rules
                            privateText = "Only you"
                            this.errors = accessErrors
                        }
                    }

                    prompt.access != null -> {
                        p {
                            className = cx("prompts-tools-hint")
                            asDynamic()["data-testid"] = "prompt-access-summary"
                            +"Access: ${AccessLogic.summary(prompt.access)}. Only the owner can change who has access."
                        }
                    }

                    else -> {}
                }
                if (!readOnly) {
                    TextField {
                        label = if (prompt == null) "Note for the first version (optional)" else "Note for this version (optional)"
                        value = f.note
                        inputId = "prompt-note"
                        placeholder = "What changed"
                        hint = if (prompt != null) "Saved with the new version when the command, name or text changes." else null
                        error = errors["versionNote"]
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
                        if (prompt != null && owner) {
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
                PromptVersions {
                    this.prompt = prompt
                    reloadKey = historyKey
                    writable = !readOnly
                    onChanged = { p -> adopt(p) }
                    onConflict = { p -> setConflict(p ?: prompt) }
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
                            Server.prompts.deletePrompt(p.id)
                            Toasts.show("Prompt /${p.command} deleted", ToastKind.Ok)
                            Nav.go("/workspace/prompts")
                        } catch (e: ApiProblem) {
                            setConfirmDelete(false)
                            Toasts.show(problemText(e, "delete this prompt"), ToastKind.Error)
                        } finally {
                            setSaving(false)
                        }
                    }
                }
            }
        }
    }

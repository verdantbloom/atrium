package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.nav.Nav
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
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

private data class SkillFormState(
    val name: String = "",
    val id: String = "",
    val idTouched: Boolean = false,
    val description: String = "",
    val content: String = "",
    val tags: List<String> = emptyList(),
    val active: Boolean = true,
    val access: AccessValue = AccessValue(),
)

private fun formOf(s: Skill) =
    SkillFormState(
        name = s.name,
        id = s.id,
        idTouched = true,
        description = s.description.orEmpty(),
        content = s.content.orEmpty(),
        tags = s.tags,
        active = s.isActive,
        access = AccessLogic.fromGrants(s.accessGrants),
    )

/** `/workspace/skills/new`. */
val NewSkillPage = FC<RouteProps>("NewSkillPage") { SkillEditor { skillId = null } }

/** `/workspace/skills/:id`. */
val EditSkillPage =
    FC<RouteProps>("EditSkillPage") { props ->
        SkillEditor {
            key = react.Key(props.params["id"] ?: "")
            skillId = props.params["id"]
        }
    }

private external interface SkillEditorProps : Props {
    var skillId: String?
}

private val SkillEditor =
    FC<SkillEditorProps>("SkillEditor") { props ->
        val user = useStore(Session).user ?: return@FC
        val id = props.skillId
        val (skill, setSkill) = useState<Skill?>(null)
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (f, setF) = useState(SkillFormState())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val rules = AccessLogic.rules(user, "skills")
        val ownerName = useOwnerName(user, skill?.userId, skill?.user)

        useEffect(id) {
            if (id == null) return@useEffect
            try {
                val s = SkillsApi.get(id)
                setSkill(s)
                setF(formOf(s))
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }

        if (id == null && !canCreate(user, "skills")) {
            div {
                className = cx("ui-page")
                BackLink {
                    to = "/workspace/skills"
                    label = "Skills"
                }
                EmptyState {
                    icon = IconName.Lock
                    title = "You can't create skills"
                    body = "Ask an administrator for permission to create skills."
                }
            }
            return@FC
        }
        if (loadError != null) {
            div {
                className = cx("ui-page")
                BackLink {
                    to = "/workspace/skills"
                    label = "Skills"
                }
                EmptyState {
                    icon = IconName.Spark
                    title = if (loadError.isNotFound || loadError.status == 401) "Skill not found" else "Couldn't open this skill"
                    body =
                        if (loadError.isNotFound || loadError.status == 401) {
                            "It was deleted, or it isn't shared with you."
                        } else {
                            loadError.detail
                        }
                }
            }
            return@FC
        }
        if (id != null && skill == null) {
            div {
                className = cx("ui-page")
                Skeleton { lines = 8 }
            }
            return@FC
        }

        val readOnly = skill != null && skill.writeAccess != true

        fun update(change: (SkillFormState) -> SkillFormState) {
            setF { change(it) }
        }

        fun save() {
            if (saving || readOnly) return
            val skillId = if (skill == null) f.id.trim() else skill.id
            val errs = LinkedHashMap<String, String>()
            if (f.name.isBlank()) errs["name"] = "Give the skill a name."
            if (skill == null) SkillLogic.idError(skillId)?.let { errs["id"] = it }
            if (f.content.isBlank()) errs["content"] = "Write the instructions."
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setFormError("Check the highlighted fields.")
                return
            }
            setFormError(null)
            setSaving(true)
            val draft = SkillDraft(skillId, f.name.trim(), f.description, f.content, f.tags, f.active, skill?.meta)
            val grants = if (rules.canShare) AccessLogic.toGrants(f.access) else emptyList()
            AppScope.launch {
                try {
                    if (skill == null) {
                        SkillsApi.create(draft, grants)
                        Toasts.show("Skill ${draft.name} created", ToastKind.Ok)
                        Nav.go("/workspace/skills")
                    } else {
                        var saved = SkillsApi.update(draft)
                        if (rules.canShare && !AccessLogic.sameGrants(grants, skill.accessGrants)) {
                            saved = SkillsApi.updateAccess(skill.id, grants)
                        }
                        val merged = saved.copy(writeAccess = skill.writeAccess, user = skill.user)
                        setSkill(merged)
                        setF(formOf(merged))
                        Toasts.show("Saved", ToastKind.Ok)
                    }
                } catch (e: ApiError) {
                    when {
                        e.status == 400 && "id is already registered" in e.detail -> {
                            setErrors(mapOf("id" to "Another skill already uses this id."))
                            setFormError("Choose another id.")
                        }

                        e.status == 400 && ("Error creating skill" in e.detail || "Error updating skill" in e.detail) -> {
                            setErrors(mapOf("name" to "Another skill may already use this name."))
                            setFormError("The server couldn't save the skill. Try another name.")
                        }

                        else -> {
                            setFormError(e.detail)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        div {
            className = cx("ui-page", "prompts-tools-editor")
            asDynamic()["data-testid"] = "skill-editor"
            BackLink {
                to = "/workspace/skills"
                label = "Skills"
            }
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +(skill?.name?.ifBlank { null } ?: "New skill")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +(
                            if (skill == null) {
                                "Describe when to use it, then write the steps in Markdown."
                            } else {
                                listOfNotNull(
                                    ownerName?.let { "By $it" },
                                    "updated ${Format.dateTime(skill.updatedAt)}",
                                ).joinToString(" · ")
                            }
                        )
                    }
                }
            }
            if (readOnly) {
                Notice {
                    kind = NoticeKind.Info
                    +"This skill is shared with you to use. Only people who can edit it can change it."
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
                        inputId = "skill-name"
                        disabled = readOnly
                        error = errors["name"]
                        autoFocus = skill == null
                        onChange = { v -> update { s -> s.copy(name = v, id = if (s.idTouched) s.id else SkillLogic.idFrom(v)) } }
                    }
                    if (skill == null) {
                        TextField {
                            label = "Id"
                            value = f.id
                            inputId = "skill-id"
                            error = errors["id"]
                            hint = "Used to refer to the skill. It can't be changed later."
                            autoComplete = "off"
                            onChange = { v -> update { s -> s.copy(id = v.trim().lowercase(), idTouched = true) } }
                        }
                    } else {
                        div {
                            className = cx("prompts-tools-readonly")
                            span {
                                className = cx("prompts-tools-label")
                                +"Id"
                            }
                            span {
                                className = cx("prompts-tools-id")
                                +skill.id
                            }
                        }
                    }
                }
                TextField {
                    label = "Description"
                    value = f.description
                    inputId = "skill-description"
                    disabled = readOnly
                    placeholder = "When a model should use this skill"
                    onChange = { v -> update { s -> s.copy(description = v) } }
                }
                TextArea {
                    label = "Instructions"
                    value = f.content
                    inputId = "skill-content"
                    rows = 14
                    disabled = readOnly
                    error = errors["content"]
                    hint = "Markdown. Steps, checks and examples the model should follow."
                    onChange = { v -> update { s -> s.copy(content = v) } }
                }
                TagEditor {
                    tags = f.tags
                    disabled = readOnly
                    onChange = { t -> update { s -> s.copy(tags = t) } }
                }
                Toggle {
                    label = "Turned on"
                    checked = f.active
                    disabled = readOnly
                    onChange = { on -> update { s -> s.copy(active = on) } }
                }
                if (skill == null || !readOnly) {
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
                        +"Access: ${AccessLogic.summary(skill.accessGrants)}."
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
                            testId = "skill-save"
                            +(if (skill == null) "Create skill" else "Save")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            onClick = { Nav.go("/workspace/skills") }
                            +"Cancel"
                        }
                        if (skill != null) {
                            span { className = cx("prompts-tools-spacer") }
                            Button {
                                variant = ButtonVariant.Danger
                                icon = IconName.Trash
                                testId = "skill-delete"
                                onClick = { setConfirmDelete(true) }
                                +"Delete"
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = "Delete skill?"
            message = "\"${skill?.name}\" will be deleted for everyone it's shared with."
            confirmLabel = "Delete"
            danger = true
            busy = saving
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                val s = skill
                if (s != null && !saving) {
                    setSaving(true)
                    AppScope.launch {
                        try {
                            SkillsApi.delete(s.id)
                            Toasts.show("Skill deleted", ToastKind.Ok)
                            Nav.go("/workspace/skills")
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

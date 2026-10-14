package atrium.features.skills

import atrium.app.RouteProps
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.Skill
import atrium.core.server.SkillCreate
import atrium.core.server.SkillUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.useEffect
import react.useState

private fun formOf(s: Skill) =
    SkillForm(
        name = s.name,
        slug = s.slug,
        slugTouched = true,
        description = s.description,
        instructions = s.instructions,
        tags = s.tags.joinToString(", "),
        enabled = s.enabled,
    )

/** `/workspace/skills/new` (needs `workspace.skills`: the route says "Not allowed" without it). */
val NewSkillPage =
    FC<RouteProps>("NewSkillPage") {
        val me = useStore(Auth).me
        if (me?.permissions?.get(SkillsLogic.PERM_SKILLS) != true) {
            div {
                className = cx("ui-page")
                EmptyState {
                    icon = IconName.Lock
                    heading = 1
                    title = "You can't create skills"
                    body = "Creating skills needs an admin's permission. Skills shared with you are in the list."
                }
            }
            return@FC
        }
        SkillEditor { skillId = null }
    }

/** `/workspace/skills/:id/edit` (writers). */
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
        val id = props.skillId
        val (skill, setSkill) = useState<Skill?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (f, setF) = useState(SkillForm())
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (failure, setFailure) = useState<String?>(null)
        val (stale, setStale) = useState(false)
        val (saving, setSaving) = useState(false)

        useEffect(id, reload) {
            if (id == null) return@useEffect
            try {
                val s = Server.skills.getSkill(id)
                setSkill(s)
                setF(formOf(s))
                setStale(false)
                setFailure(null)
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }

        if (loadError != null) {
            div {
                className = cx("ui-page", "skills-page")
                BackLink {}
                if (loadError.isNotFound) {
                    EmptyState {
                        icon = IconName.Spark
                        title = "Skill not found"
                        body = "It was deleted, or it isn't shared with you."
                        heading = 1
                    }
                } else {
                    h1 {
                        className = cx("ui-page-title")
                        +"Edit skill"
                    }
                    LoadFailed {
                        message = "Couldn't open this skill: ${loadError.text}"
                        onRetry = { setReload(reload + 1) }
                    }
                }
            }
            return@FC
        }
        if (id != null && skill == null) {
            div {
                className = cx("ui-page", "skills-page")
                Skeleton { lines = 8 }
            }
            return@FC
        }
        if (skill != null && !SkillsLogic.canWrite(skill.myAccess)) {
            div {
                className = cx("ui-page", "skills-page")
                BackLink {}
                EmptyState {
                    icon = IconName.Lock
                    title = "You can't edit this skill"
                    body = "It's shared with you to use and read. Ask its owner for edit access."
                    heading = 1
                }
            }
            return@FC
        }

        fun update(change: (SkillForm) -> SkillForm) = setF { change(it) }

        fun save() {
            if (saving) return
            val errs = SkillsLogic.validate(f, creating = skill == null)
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setFailure("Check the highlighted fields.")
                return
            }
            setFailure(null)
            setSaving(true)
            AppScope.launch {
                try {
                    val tags = SkillsLogic.parseTags(f.tags)
                    val saved =
                        if (skill == null) {
                            Server.skills.createSkill(
                                SkillCreate(
                                    slug = f.slug,
                                    name = f.name.trim(),
                                    description = f.description.trim(),
                                    instructions = f.instructions,
                                    tags = tags,
                                    enabled = f.enabled,
                                ),
                            )
                        } else {
                            Server.skills.updateSkill(
                                skill.id,
                                SkillUpdate(
                                    name = f.name.trim(),
                                    description = f.description.trim(),
                                    instructions = f.instructions,
                                    tags = tags,
                                ),
                                ifMatch = skill.version,
                            )
                        }
                    toast(if (skill == null) "Skill ${saved.name} created" else "Saved", ToastKind.Ok)
                    Nav.go("/workspace/skills/${saved.id}")
                } catch (e: ApiProblem) {
                    when {
                        e.code == "skills.slug_taken" -> {
                            setErrors(mapOf("slug" to "Another skill already uses this id."))
                            setFailure("Choose another id.")
                        }

                        e.code == ApiProblem.VERSION_MISMATCH -> {
                            setStale(true)
                            setFailure(SkillsLogic.saveErrorText(e))
                        }

                        e.code == ApiProblem.VALIDATION_FAILED -> {
                            setErrors(e.errors.associate { it.field to it.message })
                            setFailure(e.errors.firstOrNull()?.message ?: e.text)
                        }

                        else -> {
                            setFailure(SkillsLogic.saveErrorText(e))
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        div {
            className = cx("ui-page", "skills-page", "skills-editor")
            asDynamic()["data-testid"] = "skill-editor"
            BackLink {}
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("skills-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +(if (skill == null) "New skill" else "Edit ${skill.name}")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Say when a model should use it, then write the steps in Markdown."
                    }
                }
            }
            form {
                className = cx("skills-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("skills-grid")
                    TextField {
                        label = "Name"
                        value = f.name
                        inputId = "skill-name"
                        error = errors["name"]
                        autoFocus = skill == null
                        onChange = { v -> update { s -> s.copy(name = v, slug = if (s.slugTouched) s.slug else SkillsLogic.slugFrom(v)) } }
                    }
                    TextField {
                        label = "Id"
                        value = f.slug
                        inputId = "skill-slug"
                        error = errors["slug"]
                        disabled = skill != null
                        hint =
                            if (skill ==
                                null
                            ) {
                                "How models refer to it. Lowercase letters, digits and hyphens; it can't change later."
                            } else {
                                "The id can't change."
                            }
                        autoComplete = "off"
                        onChange = { v -> update { s -> s.copy(slug = v.trim(), slugTouched = true) } }
                    }
                }
                TextArea {
                    label = "Description"
                    value = f.description
                    inputId = "skill-description"
                    rows = 2
                    error = errors["description"]
                    placeholder = "Use when the user asks for release notes or a changelog entry."
                    hint = "Models read this to decide when to load the skill. Up to 1024 characters."
                    onChange = { v -> update { s -> s.copy(description = v) } }
                }
                TextArea {
                    label = "Instructions"
                    value = f.instructions
                    inputId = "skill-instructions"
                    rows = 14
                    error = errors["instructions"]
                    hint = "Markdown. The steps, checks and examples the model should follow."
                    onChange = { v -> update { s -> s.copy(instructions = v) } }
                }
                TextField {
                    label = "Tags"
                    value = f.tags
                    inputId = "skill-tags"
                    placeholder = "writing, release"
                    hint = "Separate tags with commas."
                    onChange = { v -> update { s -> s.copy(tags = v) } }
                }
                if (skill == null) {
                    Toggle {
                        label = "Turned on"
                        checked = f.enabled
                        onChange = { on -> update { s -> s.copy(enabled = on) } }
                    }
                }
                failure?.let { msg ->
                    div {
                        asDynamic()["data-testid"] = "skill-form-error"
                        Notice {
                            kind = NoticeKind.Error
                            +msg
                        }
                    }
                }
                div {
                    className = cx("skills-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        testId = "skill-save"
                        +(if (skill == null) "Create skill" else "Save")
                    }
                    if (stale) {
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Refresh
                            testId = "skill-reload"
                            onClick = { setReload(reload + 1) }
                            +"Reload (drops your changes)"
                        }
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = { Nav.go(if (skill == null) "/workspace/skills" else "/workspace/skills/${skill.id}") }
                        +"Cancel"
                    }
                }
            }
        }
    }

package atrium.features.skills

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.Skill
import atrium.core.server.SkillFile
import atrium.core.server.SkillUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SafeHtml
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** `/workspace/skills/:id`: one skill (instructions, files, sharing) and what the caller may do with it. */
val SkillPage =
    FC<RouteProps>("SkillPage") { props ->
        val id = props.params["id"] ?: return@FC
        val me = useStore(Auth).me
        val (skill, setSkill) = useState<Skill?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (deletingFile, setDeletingFile) = useState<SkillFile?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(id, reload) {
            try {
                setSkill(Server.skills.getSkill(id))
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }
        val html = useMemo(skill?.instructions) { skill?.let { renderMarkdown(it.instructions) } ?: "" }

        if (loadError != null && skill == null) {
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
                        +"Skill"
                    }
                    LoadFailed {
                        message = "Couldn't open this skill: ${loadError.text}"
                        onRetry = { setReload(reload + 1) }
                    }
                }
            }
            return@FC
        }
        if (skill == null) {
            div {
                className = cx("ui-page", "skills-page")
                Skeleton { lines = 8 }
            }
            return@FC
        }

        val writable = SkillsLogic.canWrite(skill.myAccess)
        val owner = SkillsLogic.isOwner(skill.myAccess)
        val canExport = me?.permissions?.get(SkillsLogic.PERM_EXPORT) == true

        fun toggle(on: Boolean) {
            AppScope.launch {
                try {
                    setSkill(Server.skills.updateSkill(skill.id, SkillUpdate(enabled = on), ifMatch = skill.version))
                    toast(if (on) "Turned on" else "Turned off", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(SkillsLogic.saveErrorText(e), ToastKind.Error)
                    if (e.code == ApiProblem.VERSION_MISMATCH) setReload(reload + 1)
                }
            }
        }

        div {
            className = cx("ui-page", "skills-page", "skills-view")
            asDynamic()["data-testid"] = "skill-page"
            BackLink {}
            div {
                className = cx("ui-page-head", "skills-head")
                div {
                    className = cx("skills-heading")
                    h1 {
                        className = cx("ui-page-title", "skills-title")
                        +skill.name
                        if (!skill.enabled) {
                            Tag {
                                tone = TagTone.Warn
                                +"Off"
                            }
                        }
                    }
                    p {
                        className = cx("ui-page-sub")
                        code {
                            className = cx("skills-slug")
                            asDynamic()["data-testid"] = "skill-slug"
                            +skill.slug
                        }
                        +" · "
                        +listOf(
                            if (skill.owner.id == me?.id) "yours" else "by ${skill.owner.name}",
                            "updated ${Format.dateTime(Format.epochSeconds(skill.updatedAt))}",
                            "version ${skill.version}",
                        ).joinToString(" · ")
                    }
                }
                div {
                    className = cx("skills-actions")
                    if (writable) {
                        Toggle {
                            label = "Turned on"
                            checked = skill.enabled
                            onChange = { toggle(it) }
                        }
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Pencil
                            testId = "skill-edit"
                            onClick = { Nav.go("/workspace/skills/${skill.id}/edit") }
                            +"Edit"
                        }
                    }
                    if (canExport) {
                        a {
                            className = cx("ui-btn", "skills-link-btn")
                            href = Server.skills.exportSkillUrl(skill.id)
                            download = "${skill.slug}.zip"
                            asDynamic()["data-testid"] = "skill-export"
                            +"Export"
                        }
                    }
                    if (owner) {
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
            if (!writable) {
                Notice {
                    kind = NoticeKind.Info
                    +"This skill is shared with you to use and read. Only people who can edit it can change it."
                }
            }
            p {
                className = cx("skills-description")
                asDynamic()["data-testid"] = "skill-description"
                +skill.description
            }
            if (skill.tags.isNotEmpty()) {
                div {
                    className = cx("skills-row-meta")
                    for (t in skill.tags) {
                        Tag {
                            key = react.Key(t)
                            tone = TagTone.Muted
                            +"#$t"
                        }
                    }
                }
            }
            section {
                className = cx("skills-section")
                ariaLabel = "Instructions"
                h2 {
                    className = cx("ui-section-label")
                    +"Instructions"
                }
                div {
                    className = cx("ui-card", "skills-instructions")
                    asDynamic()["data-testid"] = "skill-instructions"
                    SafeHtml {
                        this.html = html
                        extraClass = "skills-markdown"
                    }
                }
            }
            section {
                className = cx("skills-section")
                ariaLabel = "Files"
                h2 {
                    className = cx("ui-section-label")
                    +"Files"
                    span {
                        className = cx("count")
                        +skill.fileCount.toString()
                    }
                }
                if (skill.files.isEmpty()) {
                    p {
                        className = cx("skills-hint")
                        +"No files. Templates, examples and reference text the instructions mention go here."
                    }
                } else {
                    ul {
                        className = cx("skills-files")
                        ariaLabel = "Files"
                        for (f in skill.files) {
                            li {
                                key = react.Key(f.path)
                                className = cx("skills-file")
                                asDynamic()["data-testid"] = "skill-file"
                                asDynamic()["data-path"] = f.path
                                a {
                                    className = cx("skills-file-path")
                                    href = Server.skills.getSkillFileContentUrl(skill.id, f.path)
                                    download = f.path.substringAfterLast('/')
                                    title = "Download ${f.path}"
                                    +f.path
                                }
                                span {
                                    className = cx("skills-hint")
                                    +"${Format.bytes(f.sizeBytes.toLong())} · ${f.mediaType}"
                                }
                                if (writable) {
                                    IconButton {
                                        icon = IconName.Trash
                                        label = "Delete ${f.path}"
                                        size = ButtonSize.Sm
                                        testId = "skill-file-delete"
                                        onClick = { setDeletingFile(f) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (writable) {
                    AddFile {
                        this.skill = skill
                        onSaved = { setReload(reload + 1) }
                    }
                }
            }
            section {
                className = cx("skills-section")
                ariaLabel = "Sharing"
                h2 {
                    className = cx("ui-section-label")
                    +"Sharing"
                }
                if (owner) {
                    SkillAccessEditor {
                        this.skill = skill
                        onSaved = { setSkill(it) }
                    }
                } else {
                    p {
                        className = cx("skills-hint")
                        +"${SkillsLogic.accessSummary(skill.access)}. Only the owner can change who has access."
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmDelete
            title = "Delete skill?"
            message = "\"${skill.name}\" and its files will be deleted for everyone it's shared with. Models that use it go on without it."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setConfirmDelete(false) }
            onConfirm = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.skills.deleteSkill(skill.id)
                            toast("Skill deleted", ToastKind.Ok)
                            Nav.go("/workspace/skills")
                        } catch (e: ApiProblem) {
                            toast(SkillsLogic.saveErrorText(e), ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setConfirmDelete(false)
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = deletingFile != null
            title = "Delete this file?"
            message = "\"${deletingFile?.path}\" will be removed from the skill."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeletingFile(null) }
            onConfirm = {
                val f = deletingFile
                if (f != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.skills.deleteSkillFile(skill.id, f.path, ifMatch = skill.version)
                            toast("File deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toast(SkillsLogic.saveErrorText(e), ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setDeletingFile(null)
                            setReload(reload + 1)
                        }
                    }
                }
            }
        }
    }

private external interface AddFileProps : Props {
    var skill: Skill
    var onSaved: () -> Unit
}

/** Upload a file at a path (`PUT /skills/{id}/files/{path}`, replacing one that is there). */
private val AddFile =
    FC<AddFileProps>("SkillAddFile") { props ->
        val (path, setPath) = useState("")
        val (file, setFile) = useState<dynamic>(null)
        val (failure, setError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val fileRef = useRef<HTMLInputElement>(null)

        fun submit() {
            if (busy) return
            val p = path.trim()
            val why =
                when {
                    file == null -> "Choose the file to add."
                    (file.size as Number).toLong() > SkillsLogic.MAX_FILE_BYTES -> "That file is larger than 10 MB."
                    else -> SkillsLogic.filePathError(p)
                }
            setError(why)
            if (why != null) return
            setBusy(true)
            AppScope.launch {
                try {
                    val saved =
                        Server.skills.putSkillFile(
                            props.skill.id,
                            p,
                            file.unsafeCast<web.blob.Blob>(),
                            fileName = p.substringAfterLast('/'),
                            ifMatch = props.skill.version,
                        )
                    toast("Saved ${saved.path}", ToastKind.Ok)
                    setPath("")
                    setFile(null)
                    props.onSaved()
                } catch (e: ApiProblem) {
                    setError(SkillsLogic.saveErrorText(e))
                } finally {
                    setBusy(false)
                }
            }
        }

        form {
            className = cx("skills-add-file")
            noValidate = true
            asDynamic()["data-testid"] = "skill-add-file"
            onSubmit = { e ->
                e.preventDefault()
                submit()
            }
            div {
                className = cx("skills-add-file-path")
                TextField {
                    label = "Add a file at"
                    value = path
                    onChange = {
                        setPath(it)
                        setError(null)
                    }
                    placeholder = "templates/report.md"
                    error = failure
                    autoComplete = "off"
                    inputId = "skill-file-path"
                }
            }
            Button {
                variant = ButtonVariant.Secondary
                icon = IconName.Clip
                testId = "skill-file-choose"
                onClick = { fileRef.current?.click() }
                +(if (file == null) "Choose file" else (file.name as String))
            }
            input {
                ref = fileRef
                type = "file".unsafeCast<InputType>()
                asDynamic().hidden = true
                tabIndex = -1
                ariaHidden = true
                asDynamic()["data-testid"] = "skill-file-input"
                onChange = { e ->
                    val el = e.target.asDynamic()
                    val f = el.files?.item(0)
                    el.value = ""
                    if (f != null) {
                        setFile(f)
                        if (path.isBlank()) setPath(f.name as String)
                        setError(null)
                    }
                }
            }
            Button {
                variant = ButtonVariant.Primary
                submit = true
                loading = busy
                testId = "skill-file-save"
                +"Upload"
            }
        }
    }

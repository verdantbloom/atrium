package atrium.features.sidebar

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.FileAttachment
import atrium.core.server.FilePurpose
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.KnowledgeBase
import atrium.core.server.Project
import atrium.core.server.ProjectKnowledgeItem
import atrium.core.server.ProjectUpdate
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** Instructions are at most this long (features/projects.md Rule 4). */
private const val MAX_INSTRUCTIONS = 20_000

/** Knowledge items per project (Rule 5). */
private const val MAX_KNOWLEDGE = 50

external interface ProjectDialogProps : Props {
    var projectId: String
    var onClose: () -> Unit
}

/** A knowledge item's display name and kind. */
internal fun knowledgeLabel(item: ProjectKnowledgeItem): Pair<String, IconName> =
    when (item) {
        is FileAttachment -> (item.name ?: "File") to IconName.Clip
        is KnowledgeAttachment -> (item.name ?: "Knowledge base") to IconName.Book
        else -> (item.name ?: item.type) to IconName.Info
    }

/** The identity of a knowledge item (to avoid adding one twice). */
internal fun knowledgeKey(item: ProjectKnowledgeItem): String =
    when (item) {
        is FileAttachment -> "file:${item.fileId}"
        is KnowledgeAttachment -> "kb:${item.knowledgeBaseId}"
        else -> "other:${item.type}:${item.name}"
    }

/**
 * A project's settings: its name, the instructions added to every chat directly in it, and its knowledge (files and
 * knowledge bases used like attachments on every message of those chats).
 */
val ProjectDialog =
    FC<ProjectDialogProps>("SidebarProjectDialog") { props ->
        val (project, setProject) = useState<Project?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        val (projectName, setProjectName) = useState("")
        val (instructions, setInstructions) = useState("")
        val (knowledge, setKnowledge) = useState<List<ProjectKnowledgeItem>>(emptyList())
        val (bases, setBases) = useState<List<KnowledgeBase>?>(null)
        val (formError, setFormError) = useState<String?>(null)
        val (nameError, setNameError) = useState<String?>(null)
        val (uploading, setUploading) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        val fileInput = useRef<HTMLInputElement>(null)
        val canUpload = Auth.can("chat.file_upload")

        useEffect(props.projectId) {
            try {
                val p = Server.projects.getProject(props.projectId)
                setProject(p)
                setProjectName(p.name)
                setInstructions(p.instructions.orEmpty())
                setKnowledge(p.knowledge)
            } catch (e: ApiProblem) {
                setLoadError(friendly(e))
            }
            try {
                setBases(Server.knowledge.listKnowledgeBases(limit = 100, sort = "name").items)
            } catch (_: ApiProblem) {
                setBases(emptyList())
            }
        }

        fun upload(file: dynamic) {
            if (file == null) return
            val fileName: String = file.name.unsafeCast<String>()
            setUploading(fileName)
            setFormError(null)
            AppScope.launch {
                try {
                    val f =
                        Server.files.uploadFile(
                            file.unsafeCast<web.blob.Blob>(),
                            fileName = fileName,
                            purpose = FilePurpose.ChatAttachment,
                        )
                    setKnowledge { it + FileAttachment(fileId = f.id, name = f.name, mediaType = f.mediaType, sizeBytes = f.sizeBytes) }
                } catch (e: ApiProblem) {
                    setFormError(friendly(e))
                }
                setUploading(null)
            }
        }

        fun save() {
            val p = project ?: return
            val n = projectName.trim()
            if (n.isEmpty()) {
                setNameError(t("sidebar.project-name-needed", "Give the project a name."))
                return
            }
            setBusy(true)
            setFormError(null)
            AppScope.launch {
                try {
                    val text = instructions.trim()
                    val saved =
                        Server.projects.updateProject(
                            p.id,
                            ProjectUpdate(
                                name = n.takeIf { it != p.name },
                                instructions = text.ifEmpty { null },
                                knowledge = knowledge,
                            ),
                            clear = if (text.isEmpty()) setOf("instructions") else emptySet(),
                        )
                    SidebarStore.projectSaved(saved)
                    props.onClose()
                } catch (e: ApiProblem) {
                    val field = e.errors.firstOrNull()?.field
                    when {
                        e.code == "projects.name_taken" || field == "name" -> {
                            setNameError(friendly(e))
                        }

                        field?.startsWith("knowledge") == true -> {
                            val i = field.substringAfter('[').substringBefore(']').toIntOrNull()
                            val label = i?.let { knowledge.getOrNull(it) }?.let { knowledgeLabel(it).first }
                            setFormError(
                                if (label != null) {
                                    t("sidebar.knowledge-unreadable", "“{name}” can't be used: you can no longer read it.", "name" to label)
                                } else {
                                    friendly(e)
                                },
                            )
                        }

                        else -> {
                            setFormError(friendly(e))
                        }
                    }
                }
                setBusy(false)
            }
        }

        Modal {
            open = true
            title = t("sidebar.project-settings", "Project settings")
            onClose = props.onClose
            wide = true
            testId = "sidebar-project-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("sidebar.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        disabled = project == null || uploading != null
                        testId = "sidebar-project-save"
                        onClick = { save() }
                        +t("sidebar.save", "Save")
                    }
                }
            when {
                loadError != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +loadError
                    }
                }

                project == null -> {
                    Skeleton { lines = 5 }
                }

                else -> {
                    div {
                        className = cx("sidebar-project-form")
                        TextField {
                            label = t("sidebar.project-name", "Project name")
                            value = projectName
                            onChange = {
                                setProjectName(it)
                                setNameError(null)
                            }
                            error = nameError
                            inputId = "sidebar-project-name-field"
                            autoComplete = "off"
                        }
                        TextArea {
                            label = t("sidebar.project-instructions", "Instructions")
                            value = instructions
                            onChange = { setInstructions(it.take(MAX_INSTRUCTIONS)) }
                            rows = 6
                            inputId = "sidebar-project-instructions"
                            placeholder =
                                t("sidebar.project-instructions-placeholder", "For example: answer as a financial analyst, use tables.")
                            hint =
                                t(
                                    "sidebar.project-instructions-hint",
                                    "Added to every chat directly in this project (not its subprojects). {n} / {max}",
                                    "n" to "${instructions.length}",
                                    "max" to "$MAX_INSTRUCTIONS",
                                )
                        }
                        div {
                            className = cx("ui-field-label")
                            +t("sidebar.project-knowledge", "Knowledge")
                        }
                        p {
                            className = cx("sidebar-hint", "sidebar-flush")
                            +t(
                                "sidebar.project-knowledge-hint",
                                "Files and knowledge bases every chat in this project can use, without attaching them again.",
                            )
                        }
                        if (knowledge.isNotEmpty()) {
                            ul {
                                className = cx("sidebar-knowledge")
                                asDynamic()["data-testid"] = "sidebar-project-knowledge"
                                for (item in knowledge) {
                                    val (itemLabel, itemIcon) = knowledgeLabel(item)
                                    li {
                                        key = react.Key(knowledgeKey(item))
                                        className = cx("sidebar-knowledge-row")
                                        asDynamic()["data-testid"] = "sidebar-knowledge-item"
                                        Icon { name = itemIcon }
                                        span {
                                            className = cx("truncate", "sidebar-knowledge-name")
                                            +itemLabel
                                        }
                                        if (item is FileAttachment) {
                                            item.sizeBytes?.let {
                                                span {
                                                    className = cx("sidebar-meta")
                                                    +Format.bytes(it.toLong())
                                                }
                                            }
                                        }
                                        if (item.deleted == true) {
                                            Tag { +t("sidebar.knowledge-gone", "unavailable") }
                                        }
                                        IconButton {
                                            icon = IconName.Close
                                            label = t("sidebar.knowledge-remove", "Remove {name}", "name" to itemLabel)
                                            size = ButtonSize.Sm
                                            onClick = { setKnowledge { list -> list.filterNot { knowledgeKey(it) == knowledgeKey(item) } } }
                                        }
                                    }
                                }
                            }
                        }
                        uploading?.let {
                            p {
                                className = cx("sidebar-hint", "sidebar-flush")
                                role = atrium.core.ui.role("status")
                                +t("sidebar.uploading", "Uploading {name}…", "name" to it)
                            }
                        }
                        val full = knowledge.size >= MAX_KNOWLEDGE
                        div {
                            className = cx("sidebar-knowledge-add")
                            if (canUpload) {
                                input {
                                    ref = fileInput
                                    type = "file".unsafeCast<InputType>()
                                    className = cx("sr-only")
                                    tabIndex = -1
                                    ariaHidden = true
                                    asDynamic()["data-testid"] = "sidebar-project-file"
                                    onChange = { e ->
                                        val f =
                                            e.target
                                                .asDynamic()
                                                .files
                                                ?.item(0)
                                        e.target.value = ""
                                        upload(f)
                                    }
                                }
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    icon = IconName.Upload
                                    disabled = full || uploading != null
                                    testId = "sidebar-project-upload"
                                    onClick = { fileInput.current?.click() }
                                    +t("sidebar.add-file", "Add a file")
                                }
                            }
                            val addable =
                                bases.orEmpty().filter { b ->
                                    knowledge.none {
                                        it is KnowledgeAttachment &&
                                            it.knowledgeBaseId == b.id
                                    }
                                }
                            if (addable.isNotEmpty() && !full) {
                                div {
                                    className = cx("sidebar-knowledge-pick")
                                    SelectField {
                                        label = t("sidebar.add-knowledge-base", "Add a knowledge base")
                                        hideLabel = true
                                        value = ""
                                        inputId = "sidebar-project-kb"
                                        options =
                                            listOf(SelectOption("", t("sidebar.add-knowledge-base-choose", "Add a knowledge base…"))) +
                                            addable.map { SelectOption(it.id, it.name) }
                                        onChange = { id ->
                                            addable.firstOrNull { it.id == id }?.let { b ->
                                                setKnowledge { it + KnowledgeAttachment(knowledgeBaseId = b.id, name = b.name) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        formError?.let {
                            Notice {
                                kind = NoticeKind.Error
                                +it
                            }
                        }
                    }
                }
            }
        }
    }

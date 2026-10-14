package atrium.features.sidebar

import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.ChatImportResult
import atrium.core.server.ChatSummary
import atrium.core.server.ChatTagUpdate
import atrium.core.server.JobStatus
import atrium.core.server.Server
import atrium.core.server.ServerJson
import atrium.core.server.TagCount
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLInputElement
import web.html.InputType

/** Download one chat in [format]; failures become a toast. */
fun downloadChat(
    chatId: String,
    title: String?,
    format: ExportFormat,
) {
    AppScope.launch {
        try {
            SidebarApi.downloadChat(chatId, title, format)
        } catch (e: ApiProblem) {
            toast(friendly(e), ToastKind.Error)
        }
    }
}

/** At most this many tags on one chat (features/chats.md Rule 9). */
private const val MAX_TAGS = 30
private const val MAX_TAG_LENGTH = 50

external interface TagsDialogProps : Props {
    var chat: ChatSummary
    var onClose: () -> Unit
}

/** Edit a chat's tags: chips to remove, a field to add (Enter), suggestions from the user's other tags. */
val TagsDialog =
    FC<TagsDialogProps>("SidebarTagsDialog") { props ->
        val (tags, setTags) = useState(props.chat.tags)
        val (text, setText) = useState("")
        val (known, setKnown) = useState<List<TagCount>>(emptyList())
        val (error, setError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)
        useEffect(Unit) {
            try {
                setKnown(Server.chats.listChatTags().items)
            } catch (_: ApiProblem) {
                // Suggestions only.
            }
        }

        fun add(name: String) {
            val n = SidebarLogic.normalizeTag(name)
            when {
                n.isEmpty() -> {}

                n.length > MAX_TAG_LENGTH -> {
                    setError(t("sidebar.tag-long", "A tag has at most {n} characters.", "n" to "$MAX_TAG_LENGTH"))
                }

                tags.size >= MAX_TAGS && tags.none { it.lowercase() == n.lowercase() } -> {
                    setError(t("sidebar.tag-many", "A chat has at most {n} tags.", "n" to "$MAX_TAGS"))
                }

                else -> {
                    setTags(SidebarLogic.addTag(tags, n))
                    setText("")
                    setError(null)
                }
            }
        }

        fun save() {
            if (busy) return
            val pending = SidebarLogic.normalizeTag(text)
            val all = if (pending.isEmpty()) tags else SidebarLogic.addTag(tags, pending)
            setBusy(true)
            AppScope.launch {
                val err = SidebarStore.setTags(props.chat, all)
                setBusy(false)
                if (err == null) props.onClose() else setError(err)
            }
        }
        val q = SidebarLogic.normalizeTag(text).lowercase()
        val suggestions =
            known
                .filter { k -> tags.none { it.lowercase() == k.name.lowercase() } && (q.isEmpty() || k.name.lowercase().contains(q)) }
                .take(8)
        Modal {
            open = true
            title = t("sidebar.tags-title", "Tags")
            onClose = props.onClose
            testId = "sidebar-tags-dialog"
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
                        testId = "sidebar-tags-save"
                        onClick = { save() }
                        +t("sidebar.save", "Save")
                    }
                }
            div {
                className = cx("sidebar-tags")
                p {
                    className = cx("sidebar-dialog-sub", "truncate")
                    +SidebarLogic.titleOf(props.chat.title)
                }
                if (tags.isEmpty()) {
                    p {
                        className = cx("sidebar-hint")
                        +t("sidebar.tags-none", "No tags yet.")
                    }
                } else {
                    div {
                        className = cx("sidebar-tag-chips")
                        asDynamic()["data-testid"] = "sidebar-tags-current"
                        for (tag in tags) {
                            Chip {
                                key = react.Key(tag)
                                label = tag
                                icon = IconName.Tag
                                small = true
                                onRemove = { setTags(tags - tag) }
                            }
                        }
                    }
                }
                label {
                    htmlFor = atrium.core.ui.id("sidebar-tag-input")
                    className = cx("ui-field-label")
                    +t("sidebar.add-tag", "Add a tag")
                }
                input {
                    id = atrium.core.ui.id("sidebar-tag-input")
                    className = cx("ui-input")
                    value = text
                    maxLength = MAX_TAG_LENGTH
                    placeholder = t("sidebar.tag-placeholder", "Type a tag and press Enter")
                    autoFocus = true
                    asDynamic().autoComplete = "off"
                    asDynamic()["data-testid"] = "sidebar-tag-input"
                    if (error != null) {
                        ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                        asDynamic()["aria-describedby"] = "sidebar-tag-error"
                    }
                    onChange = { e ->
                        setText(e.target.value)
                        setError(null)
                    }
                    onKeyDown = { e ->
                        if (e.key == "Enter" || e.key == ",") {
                            e.preventDefault()
                            if (text.isBlank() && e.key == "Enter") save() else add(text)
                        }
                    }
                }
                if (error != null) {
                    span {
                        id = atrium.core.ui.id("sidebar-tag-error")
                        className = cx("ui-field-error")
                        role = atrium.core.ui.role("alert")
                        +error
                    }
                }
                if (suggestions.isNotEmpty()) {
                    div {
                        className = cx("sidebar-tag-suggest")
                        span {
                            className = cx("sidebar-hint")
                            +t("sidebar.tag-suggest", "Your tags:")
                        }
                        for (k in suggestions) {
                            Chip {
                                key = react.Key(k.name)
                                label = k.name
                                small = true
                                onClick = { add(k.name) }
                                testId = "sidebar-tag-suggestion"
                            }
                        }
                    }
                }
            }
        }
    }

external interface ManageTagsProps : Props {
    var onClose: () -> Unit
}

/** Every tag with its number of chats: show its chats, rename (merges with an existing tag), delete everywhere. */
val ManageTagsDialog =
    FC<ManageTagsProps>("SidebarManageTags") { props ->
        val (tags, setTags) = useState<List<TagCount>?>(null)
        val (error, setError) = useState<String?>(null)
        val (version, setVersion) = useState(0)
        val (renaming, setRenaming) = useState<String?>(null)
        val (deleting, setDeleting) = useState<TagCount?>(null)
        useEffect(version) {
            try {
                setTags(Server.chats.listChatTags().items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(friendly(e))
            }
        }
        Modal {
            open = true
            title = t("sidebar.manage-tags", "Tags")
            onClose = props.onClose
            testId = "sidebar-manage-tags"
            val list = tags
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +error
                    }
                }

                list == null -> {
                    Skeleton { lines = 3 }
                }

                list.isEmpty() -> {
                    p {
                        className = cx("sidebar-hint")
                        +t("sidebar.tags-empty", "No tags yet. Add tags to a chat from its menu.")
                    }
                }

                else -> {
                    ul {
                        className = cx("sidebar-tag-list")
                        for (tag in list) {
                            li {
                                key = react.Key(tag.name)
                                className = cx("sidebar-tag-row")
                                asDynamic()["data-testid"] = "sidebar-tag-row"
                                asDynamic()["data-tag"] = tag.name
                                if (renaming == tag.name) {
                                    NameField {
                                        label = t("sidebar.tag-name", "Tag name")
                                        initial = tag.name
                                        testId = "sidebar-tag-rename-input"
                                        onSubmit = { name ->
                                            try {
                                                Server.chats.renameChatTag(tag.name, ChatTagUpdate(name = SidebarLogic.normalizeTag(name)))
                                                setVersion { it + 1 }
                                                null
                                            } catch (e: ApiProblem) {
                                                friendly(e)
                                            }
                                        }
                                        onDone = { setRenaming(null) }
                                    }
                                } else {
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("sidebar-tag-open")
                                        title = t("sidebar.tag-show", "Show chats tagged {tag}", "tag" to tag.name)
                                        asDynamic()["data-testid"] = "sidebar-tag-open"
                                        onClick = {
                                            props.onClose()
                                            SidebarSearch.setQuery(SidebarLogic.tagFilter(tag.name))
                                        }
                                        atrium.core.ui.Icon { name = IconName.Tag }
                                        span {
                                            className = cx("truncate")
                                            +tag.name
                                        }
                                        span {
                                            className = cx("sidebar-meta")
                                            +plural(tag.count, "chat", "chats")
                                        }
                                    }
                                    IconButton {
                                        icon = IconName.Pencil
                                        label = t("sidebar.tag-rename", "Rename tag {tag}", "tag" to tag.name)
                                        size = ButtonSize.Sm
                                        testId = "sidebar-tag-rename"
                                        onClick = { setRenaming(tag.name) }
                                    }
                                    IconButton {
                                        icon = IconName.Trash
                                        label = t("sidebar.tag-delete", "Delete tag {tag}", "tag" to tag.name)
                                        size = ButtonSize.Sm
                                        testId = "sidebar-tag-delete"
                                        onClick = { setDeleting(tag) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val target = deleting
        ConfirmDialog {
            open = target != null
            title = t("sidebar.tag-delete-title", "Delete tag?")
            message =
                t(
                    "sidebar.tag-delete-body",
                    "“{tag}” is removed from every chat. The chats stay.",
                    "tag" to (target?.name ?: ""),
                )
            confirmLabel = t("sidebar.delete", "Delete")
            danger = true
            onConfirm = {
                setDeleting(null)
                if (target != null) {
                    AppScope.launch {
                        try {
                            Server.chats.deleteChatTag(target.name)
                            setVersion { it + 1 }
                        } catch (e: ApiProblem) {
                            toast(friendly(e), ToastKind.Error)
                        }
                    }
                }
            }
            onCancel = { setDeleting(null) }
        }
    }

external interface ImportDialogProps : Props {
    var onClose: () -> Unit
}

/** What an import did, for the dialog. */
private data class ImportOutcome(
    val result: ChatImportResult?,
    val error: String?,
)

/**
 * Import chats from a file: Atrium's own export, a history-map export or ChatGPT's `conversations.json`. Large files
 * run as a job; the dialog follows it.
 */
val ImportDialog =
    FC<ImportDialogProps>("SidebarImportDialog") { props ->
        val fileInput = useRef<HTMLInputElement>(null)
        val (busy, setBusy) = useState(false)
        val (progress, setProgress) = useState<String?>(null)
        val (outcome, setOutcome) = useState<ImportOutcome?>(null)

        fun import(file: dynamic) {
            if (file == null || busy) return
            setBusy(true)
            setOutcome(null)
            setProgress(t("sidebar.import-uploading", "Uploading…"))
            AppScope.launch {
                try {
                    val name: String = file.name.unsafeCast<String>()
                    val answer = Server.chats.importChats(file.unsafeCast<web.blob.Blob>(), fileName = name)
                    val result =
                        answer.ok ?: answer.accepted?.let { job ->
                            setProgress(t("sidebar.import-running", "Importing…"))
                            var j = job
                            var waited = 0
                            while (j.status == JobStatus.Queued || j.status == JobStatus.Running) {
                                delay(1000)
                                waited++
                                if (waited > 600) break
                                j = Server.platform.getJob(j.id)
                                j.progress?.let { p ->
                                    setProgress(
                                        t(
                                            "sidebar.import-progress",
                                            "Importing… {done} of {total}",
                                            "done" to "${p.done}",
                                            "total" to "${p.total ?: "?"}",
                                        ),
                                    )
                                }
                            }
                            val error = j.error
                            if (error != null) throw ApiProblem(status = 422, code = error.code, title = error.title, detail = error.detail)
                            j.result?.let { ServerJson.decodeFromJsonElement(ChatImportResult.serializer(), it) }
                        }
                    setOutcome(ImportOutcome(result, null))
                    SidebarStore.reload()
                } catch (e: ApiProblem) {
                    setOutcome(ImportOutcome(null, importProblem(e)))
                }
                setProgress(null)
                setBusy(false)
            }
        }
        Modal {
            open = true
            title = t("sidebar.import-title", "Import chats")
            onClose = props.onClose
            testId = "sidebar-import-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("sidebar.close", "Close")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Upload
                        loading = busy
                        testId = "sidebar-import-choose"
                        onClick = { fileInput.current?.click() }
                        +t("sidebar.import-choose", "Choose a file…")
                    }
                }
            p {
                className = cx("sidebar-dialog-sub")
                +t(
                    "sidebar.import-body",
                    "A file exported from Atrium (.jsonl or .json), a history export with a messages map, or ChatGPT's conversations.json. Imported chats are added to the ones you have.",
                )
            }
            input {
                ref = fileInput
                type = "file".unsafeCast<InputType>()
                accept = ".json,.jsonl,.ndjson,application/json,application/x-ndjson"
                className = cx("sr-only")
                tabIndex = -1
                ariaHidden = true
                asDynamic()["data-testid"] = "sidebar-import-file"
                onChange = { e ->
                    val f =
                        e.target
                            .asDynamic()
                            .files
                            ?.item(0)
                    e.target.value = ""
                    import(f)
                }
            }
            progress?.let {
                p {
                    className = cx("sidebar-hint")
                    role = atrium.core.ui.role("status")
                    +it
                }
            }
            outcome?.let { o ->
                val r = o.result
                when {
                    o.error != null -> {
                        Notice {
                            kind = NoticeKind.Error
                            +o.error
                        }
                    }

                    r != null -> {
                        div {
                            asDynamic()["data-testid"] = "sidebar-import-result"
                            role = atrium.core.ui.role("status")
                            Notice {
                                kind = if (r.failed.isEmpty()) NoticeKind.Info else NoticeKind.Warn
                                +t("sidebar.import-done", "Imported {n}.", "n" to plural(r.created.size, "chat", "chats"))
                                if (r.failed.isNotEmpty()) {
                                    +(
                                        " " +
                                            t(
                                                "sidebar.import-failed",
                                                "{n} could not be read.",
                                                "n" to plural(r.failed.size, "chat", "chats"),
                                            )
                                    )
                                }
                            }
                            if (r.failed.isNotEmpty() || r.warnings.isNotEmpty()) {
                                ul {
                                    className = cx("sidebar-import-notes")
                                    for (f in r.failed) {
                                        li {
                                            key = react.Key("f${f.index}")
                                            +"${SidebarLogic.titleOf(f.title)}: ${f.error.detail ?: f.error.title}"
                                        }
                                    }
                                    for (w in r.warnings.take(20)) {
                                        li {
                                            key = react.Key("w${w.index}-${w.code}")
                                            +w.detail
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** Our words for the import problems (features/chats.md Rule 30). */
fun importProblem(e: ApiProblem): String =
    when (e.code) {
        "chats.import_unreadable" -> "That file is not JSON or JSON Lines."
        "chats.import_format_unknown" -> "That file is not a chat export Atrium knows."
        "chats.import_too_large" -> "That file has too many chats or messages to import at once."
        else -> if (e.status == 413) "That file is too large to import." else friendly(e)
    }

package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Pager
import atrium.core.server.Prompt
import atrium.core.server.PromptExport
import atrium.core.server.PromptUpdate
import atrium.core.server.Server
import atrium.core.server.TagCount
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
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** List filters (`GET /prompts`): the server's `ownership`, `active` and `sort`. */
private enum class Ownership(
    val api: String,
    val label: String,
) {
    All("all", "All prompts"),
    Mine("mine", "Mine"),
    Shared("shared", "Shared with me"),
}

private enum class ActiveFilter(
    val api: Boolean?,
    val label: String,
) {
    Any(null, "On and off"),
    On(true, "On only"),
    Off(false, "Off only"),
}

private enum class PromptSort(
    val api: String,
    val label: String,
) {
    Updated("-updatedAt", "Recently updated"),
    Created("-createdAt", "Recently created"),
    Name("name", "Name"),
}

private const val PAGE_SIZE = 30

/** Workspace › Prompts: search, filter, sort and page; turn prompts on or off; open, create, delete, export, import. */
val PromptsPage =
    FC<RouteProps>("PromptsPage") {
        val me = useStore(Auth).me ?: return@FC
        val (typed, setTyped) = useState("")
        val (query, setQuery) = useState("")
        val (ownership, setOwnership) = useState(Ownership.All)
        val (active, setActive) = useState(ActiveFilter.Any)
        val (tag, setTag) = useState("")
        val (sort, setSort) = useState(PromptSort.Updated)
        val (tags, setTags) = useState<List<TagCount>>(emptyList())
        val (deleting, setDeleting) = useState<Prompt?>(null)
        val (busy, setBusy) = useState(false)
        val (importNote, setImportNote) = useState<Pair<NoticeKind, String>?>(null)
        val (reloadKey, setReloadKey) = useState(0)
        val fileInput = useRef<HTMLInputElement>(null)
        val mayCreate = Rights.createPrompts(me)
        val mayImport = Rights.importPrompts(me)
        val mayExport = Rights.exportPrompts(me)

        // The search is sent from 2 characters on (`q` needs 2–200), a moment after typing stops.
        useEffect(typed) {
            val q = typed.trim()
            if (q.isNotEmpty()) delay(250)
            setQuery(if (q.length >= 2) q.take(200) else "")
        }

        val filterKey = "$query|$ownership|$active|$tag|$sort|$reloadKey"
        val pager =
            useMemo(filterKey) {
                Pager(
                    { cursor ->
                        Server.prompts.listPrompts(
                            cursor = cursor,
                            limit = PAGE_SIZE,
                            q = query.ifEmpty { null },
                            ownership = ownership.api,
                            tag = tag.takeIf { it.isNotEmpty() }?.let { listOf(it) },
                            active = active.api,
                            sort = sort.api,
                        )
                    },
                    key = { it.id },
                )
            }
        useEffect(pager) { pager.reload() }
        val list = useStore(pager)

        useEffect(reloadKey) {
            try {
                setTags(Server.prompts.listPromptTags().items)
            } catch (_: ApiProblem) {
                setTags(emptyList())
            }
        }

        fun replace(p: Prompt) = pager.edit { items -> items.map { if (it.id == p.id) p else it } }

        fun toggle(p: Prompt) {
            replace(p.copy(active = !p.active))
            AppScope.launch {
                try {
                    replace(Server.prompts.updatePrompt(p.id, PromptUpdate(active = !p.active), ifMatch = p.version))
                    Toasts.show(if (p.active) "/${p.command} is off" else "/${p.command} is on", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    replace(p)
                    if (e.code == ApiProblem.VERSION_MISMATCH) {
                        Toasts.show("Someone else changed /${p.command} meanwhile. The list shows their version now.", ToastKind.Error)
                        setReloadKey { it + 1 }
                    } else {
                        Toasts.show(problemText(e, "change this prompt"), ToastKind.Error)
                    }
                }
            }
        }

        fun export() {
            AppScope.launch {
                try {
                    val file = Server.prompts.exportPrompts()
                    downloadJson("atrium-prompts", PromptExport.serializer(), file)
                    Toasts.show(
                        if (file.items.size == 1) "Exported 1 prompt" else "Exported ${file.items.size} prompts",
                        ToastKind.Ok,
                    )
                } catch (e: ApiProblem) {
                    Toasts.show(problemText(e, "export prompts"), ToastKind.Error)
                }
            }
        }

        fun importFile(file: dynamic) {
            setImportNote(null)
            AppScope.launch {
                val parsed = PromptFiles.parse(readFileText(file))
                val export =
                    parsed.getOrElse {
                        setImportNote(NoticeKind.Error to (it.message ?: "This file can't be imported."))
                        return@launch
                    }
                try {
                    val created = Server.prompts.importPrompts(export).items
                    val renamed = PromptFiles.renamed(export, created)
                    val head = if (created.size == 1) "Imported 1 prompt." else "Imported ${created.size} prompts."
                    val tail =
                        if (renamed.isEmpty()) {
                            ""
                        } else {
                            " Renamed because you already use them: " + renamed.joinToString(", ") { (a, b) -> "/$a → /$b" } + "."
                        }
                    setImportNote(NoticeKind.Info to head + tail)
                    setReloadKey { it + 1 }
                } catch (e: ApiProblem) {
                    val fields = e.fieldMessages()
                    val msg =
                        if (e.code == ApiProblem.VALIDATION_FAILED && fields.isNotEmpty()) {
                            "Nothing was imported: " + fields.entries.take(3).joinToString("; ") { (f, m) -> "$f: $m" }
                        } else {
                            "Nothing was imported: " + problemText(e, "import prompts")
                        }
                    setImportNote(NoticeKind.Error to msg)
                }
            }
        }

        val filtered = query.isNotEmpty() || ownership != Ownership.All || active != ActiveFilter.Any || tag.isNotEmpty()

        div {
            className = cx("ui-page", "prompts-tools-page")
            asDynamic()["data-testid"] = "prompts-page"
            div {
                className = cx("ui-page-head", "prompts-tools-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +"Prompts"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Text you use often. Type / and the command in a chat to insert it."
                    }
                }
                div {
                    className = cx("prompts-tools-actions")
                    if (mayExport) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Download
                            testId = "prompts-export"
                            onClick = { export() }
                            +"Export"
                        }
                    }
                    if (mayImport) {
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            icon = IconName.Upload
                            testId = "prompts-import"
                            onClick = { fileInput.current?.click() }
                            +"Import"
                        }
                    }
                    if (mayCreate) {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "prompts-new"
                            onClick = { Nav.go("/workspace/prompts/new") }
                            +"New prompt"
                        }
                    }
                }
                input {
                    ref = fileInput
                    type = "file".unsafeCast<InputType>()
                    accept = "application/json,.json"
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                    asDynamic()["data-testid"] = "prompts-import-file"
                    onChange = { e ->
                        val f =
                            e.target
                                .asDynamic()
                                .files
                                ?.item(0)
                        e.target.value = ""
                        if (f != null) importFile(f)
                    }
                }
            }
            importNote?.let { (kind, text) ->
                div {
                    className = cx("prompts-tools-banner")
                    asDynamic()["data-testid"] = "prompts-import-result"
                    Notice {
                        this.kind = kind
                        +text
                    }
                }
            }
            div {
                className = cx("prompts-tools-toolbar")
                div {
                    className = cx("prompts-tools-search")
                    TextField {
                        label = "Search prompts"
                        hideLabel = true
                        type = "search"
                        value = typed
                        placeholder = "Search name, command or text"
                        inputId = "prompts-search"
                        autoComplete = "off"
                        hint = if (typed.trim().length == 1) "Type at least 2 characters to search." else null
                        onChange = { setTyped(it) }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Show"
                        hideLabel = true
                        inputId = "prompts-ownership"
                        value = ownership.name
                        options = Ownership.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setOwnership(Ownership.valueOf(it)) }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "On or off"
                        hideLabel = true
                        inputId = "prompts-active"
                        value = active.name
                        options = ActiveFilter.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setActive(ActiveFilter.valueOf(it)) }
                    }
                }
                if (tags.isNotEmpty() || tag.isNotEmpty()) {
                    div {
                        className = cx("prompts-tools-filter")
                        SelectField {
                            label = "Tag"
                            hideLabel = true
                            inputId = "prompts-tag"
                            value = tag
                            options = listOf(SelectOption("", "Any tag")) + tags.map { SelectOption(it.name, "#${it.name} (${it.count})") }
                            onChange = { setTag(it) }
                        }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Sort"
                        hideLabel = true
                        inputId = "prompts-sort"
                        value = sort.name
                        options = PromptSort.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setSort(PromptSort.valueOf(it)) }
                    }
                }
            }
            when {
                list.error != null && list.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load prompts: ${problemText(list.error, "list prompts")}"
                        onRetry = { pager.reload() }
                    }
                }

                !list.loaded -> {
                    Skeleton { lines = 5 }
                }

                list.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Prompt
                        heading = 2
                        title = if (filtered) "No prompts match" else "No prompts yet"
                        body =
                            when {
                                filtered -> "Try other words or clear the filters."
                                mayCreate -> "Save a prompt once and insert it in any chat by typing / and its command."
                                else -> "Prompts others share with you show up here. Creating prompts needs an administrator's permission."
                            }
                        if (!filtered && mayCreate) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                onClick = { Nav.go("/workspace/prompts/new") }
                                +"New prompt"
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("prompts-tools-list")
                        ariaLabel = "Prompts"
                        for (prompt in list.items) {
                            promptRow(prompt, me.id, onToggle = { toggle(it) }, onDelete = { setDeleting(it) })
                        }
                    }
                    list.error?.let {
                        Notice {
                            kind = NoticeKind.Error
                            +"Couldn't load more: ${problemText(it, "list prompts")}"
                        }
                    }
                    if (list.hasMore) {
                        div {
                            className = cx("prompts-tools-actions")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = list.loading
                                testId = "prompts-more"
                                onClick = { pager.loadMore() }
                                +"Show more"
                            }
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = deleting != null
            title = "Delete prompt?"
            message = "/${deleting?.command} and all its versions will be deleted for everyone it's shared with."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val p = deleting
                if (p != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.prompts.deletePrompt(p.id)
                            setDeleting(null)
                            pager.edit { items -> items.filterNot { it.id == p.id } }
                            setReloadKey { it + 1 }
                            Toasts.show("Prompt /${p.command} deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            setDeleting(null)
                            Toasts.show(problemText(e, "delete this prompt"), ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

/** One prompt in the list. */
private fun react.ChildrenBuilder.promptRow(
    prompt: Prompt,
    myId: String,
    onToggle: (Prompt) -> Unit,
    onDelete: (Prompt) -> Unit,
) {
    val writable = PromptLogic.canWrite(prompt)
    li {
        key = react.Key(prompt.id)
        className = cx("prompts-tools-row", "prompts-tools-row--off".takeIf { !prompt.active })
        asDynamic()["data-testid"] = "prompt-row"
        asDynamic()["data-command"] = prompt.command
        div {
            className = cx("prompts-tools-row-main")
            Link {
                to = "/workspace/prompts/${prompt.id}"
                className = cx("prompts-tools-row-title")
                span {
                    className = cx("prompts-tools-command")
                    +"/${prompt.command}"
                }
                span {
                    className = cx("prompts-tools-row-name", "truncate")
                    +prompt.name
                }
            }
            p {
                className = cx("prompts-tools-row-preview")
                +prompt.content.take(200)
            }
            div {
                className = cx("prompts-tools-row-meta")
                if (!prompt.active) {
                    Tag {
                        tone = TagTone.Warn
                        +"Off"
                    }
                }
                if (prompt.myAccess.value == "read") {
                    Tag {
                        tone = TagTone.Muted
                        +"Read only"
                    }
                }
                for (t in prompt.tags) {
                    Tag {
                        key = react.Key(t)
                        tone = TagTone.Muted
                        +"#$t"
                    }
                }
                span {
                    +listOfNotNull(
                        prompt.owner.name
                            .takeIf { prompt.owner.id != myId }
                            ?.let { "by $it" },
                        prompt.access?.let { AccessLogic.summary(it) },
                        "updated ${Format.age(Format.epochSeconds(prompt.updatedAt))}",
                    ).joinToString(" · ")
                }
            }
        }
        div {
            className = cx("prompts-tools-row-actions")
            if (writable) {
                Toggle {
                    label = "Use /${prompt.command} in chats"
                    hideLabel = true
                    checked = prompt.active
                    onChange = { onToggle(prompt) }
                }
            }
            IconButton {
                icon = if (writable) IconName.Pencil else IconName.Eye
                label = if (writable) "Edit /${prompt.command}" else "View /${prompt.command}"
                onClick = { Nav.go("/workspace/prompts/${prompt.id}") }
            }
            if (PromptLogic.isOwner(prompt)) {
                IconButton {
                    icon = IconName.Trash
                    label = "Delete /${prompt.command}"
                    testId = "prompt-delete"
                    onClick = { onDelete(prompt) }
                }
            }
        }
    }
}

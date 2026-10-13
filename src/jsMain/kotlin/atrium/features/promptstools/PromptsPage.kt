package atrium.features.promptstools

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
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
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Loaded rows of a paged list. */
internal data class Loaded<T>(
    val items: List<T>,
    val total: Int,
    val page: Int,
) {
    val more: Boolean get() = items.size < total
}

/** Workspace → Prompts: search, filter by owner and tag, sort; turn prompts on or off; open, create and delete. */
val PromptsPage =
    FC<RouteProps>("PromptsPage") {
        val user = useStore(Session).user ?: return@FC
        val (query, setQuery) = useState("")
        val (view, setView) = useState(ViewOption.All)
        val (tag, setTag) = useState("")
        val (sort, setSort) = useState(SortOption.Updated)
        val (data, setData) = useState<Loaded<Prompt>?>(null)
        val (error, setError) = useState<String?>(null)
        val (reload, setReload) = useState(0)
        val (tags, setTags) = useState<List<String>>(emptyList())
        val (loadingMore, setLoadingMore) = useState(false)
        val (deleting, setDeleting) = useState<Prompt?>(null)
        val (busy, setBusy) = useState(false)
        val mayCreate = canCreate(user, "prompts")

        useEffect(reload) {
            try {
                setTags(PromptsApi.tags())
            } catch (_: ApiError) {
                setTags(emptyList())
            }
        }

        useEffect(query, view, tag, sort, reload) {
            if (query.isNotEmpty()) delay(250)
            try {
                val page = PromptsApi.list(query, view, tag.ifEmpty { null }, sort, 1)
                setData(Loaded(page.items, page.total, 1))
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun replace(updated: Prompt) {
            setData { d -> d?.copy(items = d.items.map { if (it.id == updated.id) it.copy(isActive = updated.isActive) else it }) }
        }

        fun toggle(p: Prompt) {
            replace(p.copy(isActive = !p.isActive))
            AppScope.launch {
                try {
                    replace(PromptsApi.toggle(p.id))
                    Toasts.show(if (p.isActive) "/${p.command} is off" else "/${p.command} is on", ToastKind.Ok)
                } catch (e: ApiError) {
                    replace(p)
                    Toasts.show(e.detail, ToastKind.Error)
                }
            }
        }

        fun loadMore() {
            val current = data ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = PromptsApi.list(query, view, tag.ifEmpty { null }, sort, current.page + 1)
                    setData(Loaded((current.items + next.items).distinctBy { it.id }, next.total, current.page + 1))
                } catch (e: ApiError) {
                    Toasts.show(e.detail, ToastKind.Error)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        val filtered = query.isNotBlank() || view != ViewOption.All || tag.isNotEmpty()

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
                if (mayCreate) {
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        testId = "prompts-new"
                        onClick = { Nav.go("/workspace/prompts/new") }
                        +"New prompt"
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
                        value = query
                        placeholder = "Search name, command or text"
                        inputId = "prompts-search"
                        onChange = { setQuery(it) }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Show"
                        hideLabel = true
                        value = view.name
                        options = ViewOption.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setView(ViewOption.valueOf(it)) }
                    }
                }
                if (tags.isNotEmpty() || tag.isNotEmpty()) {
                    div {
                        className = cx("prompts-tools-filter")
                        SelectField {
                            label = "Tag"
                            hideLabel = true
                            value = tag
                            options = listOf(SelectOption("", "Any tag")) + tags.map { SelectOption(it, "#$it") }
                            onChange = { setTag(it) }
                        }
                    }
                }
                div {
                    className = cx("prompts-tools-filter")
                    SelectField {
                        label = "Sort"
                        hideLabel = true
                        value = sort.name
                        options = SortOption.entries.map { SelectOption(it.name, it.label) }
                        onChange = { setSort(SortOption.valueOf(it)) }
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +"Couldn't load prompts: $error"
                    }
                    div {
                        className = cx("prompts-tools-actions")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Refresh
                            onClick = { setReload(reload + 1) }
                            +"Try again"
                        }
                    }
                }

                data == null -> {
                    Skeleton { lines = 5 }
                }

                data.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Prompt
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
                    p {
                        className = cx("prompts-tools-count")
                        role = atrium.core.ui.role("status")
                        +(if (data.total == 1) "1 prompt" else "${data.total} prompts")
                    }
                    ul {
                        className = cx("prompts-tools-list")
                        ariaLabel = "Prompts"
                        for (prompt in data.items) {
                            val writable = prompt.writeAccess == true
                            val owner = ownerNote(user, prompt.userId, prompt.user)
                            li {
                                key = react.Key(prompt.id)
                                className = cx("prompts-tools-row", "prompts-tools-row--off".takeIf { !prompt.isActive })
                                asDynamic()["data-testid"] = "prompt-row"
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
                                        +prompt.content.take(160)
                                    }
                                    div {
                                        className = cx("prompts-tools-row-meta")
                                        if (!prompt.isActive) {
                                            Tag {
                                                tone = TagTone.Warn
                                                +"Off"
                                            }
                                        }
                                        for (t in prompt.tags.orEmpty()) {
                                            Tag {
                                                key = react.Key(t)
                                                tone = TagTone.Muted
                                                +"#$t"
                                            }
                                        }
                                        span {
                                            +listOfNotNull(
                                                owner,
                                                AccessLogic.summary(prompt.accessGrants),
                                                "updated ${Format.age(prompt.updatedAt)}",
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
                                            checked = prompt.isActive
                                            onChange = { toggle(prompt) }
                                        }
                                    }
                                    IconButton {
                                        icon = if (writable) IconName.Pencil else IconName.Eye
                                        label = if (writable) "Edit /${prompt.command}" else "View /${prompt.command}"
                                        onClick = { Nav.go("/workspace/prompts/${prompt.id}") }
                                    }
                                    if (writable) {
                                        IconButton {
                                            icon = IconName.Trash
                                            label = "Delete /${prompt.command}"
                                            testId = "prompt-delete"
                                            onClick = { setDeleting(prompt) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (data.more) {
                        div {
                            className = cx("prompts-tools-actions")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                onClick = { loadMore() }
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
                            PromptsApi.delete(p.id)
                            setDeleting(null)
                            setReload { it + 1 }
                            Toasts.show("Prompt deleted", ToastKind.Ok)
                        } catch (e: ApiError) {
                            Toasts.show(e.detail, ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

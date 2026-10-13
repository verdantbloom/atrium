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

/** Workspace → Skills: instructions a model can load in a chat. Search, filter, sort, turn on/off, delete. */
val SkillsPage =
    FC<RouteProps>("SkillsPage") {
        val user = useStore(Session).user ?: return@FC
        val (query, setQuery) = useState("")
        val (view, setView) = useState(ViewOption.All)
        val (sort, setSort) = useState(SortOption.Updated)
        val (data, setData) = useState<Loaded<Skill>?>(null)
        val (error, setError) = useState<String?>(null)
        val (reload, setReload) = useState(0)
        val (loadingMore, setLoadingMore) = useState(false)
        val (deleting, setDeleting) = useState<Skill?>(null)
        val (busy, setBusy) = useState(false)
        val mayCreate = canCreate(user, "skills")

        useEffect(query, view, sort, reload) {
            if (query.isNotEmpty()) delay(250)
            try {
                val page = SkillsApi.list(query, view, sort, 1)
                setData(Loaded(page.items, page.total, 1))
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun replace(updated: Skill) {
            setData { d -> d?.copy(items = d.items.map { if (it.id == updated.id) it.copy(isActive = updated.isActive) else it }) }
        }

        fun toggle(s: Skill) {
            replace(s.copy(isActive = !s.isActive))
            AppScope.launch {
                try {
                    replace(SkillsApi.toggle(s.id))
                    Toasts.show(if (s.isActive) "${s.name} is off" else "${s.name} is on", ToastKind.Ok)
                } catch (e: ApiError) {
                    replace(s)
                    Toasts.show(e.detail, ToastKind.Error)
                }
            }
        }

        fun loadMore() {
            val current = data ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = SkillsApi.list(query, view, sort, current.page + 1)
                    setData(Loaded((current.items + next.items).distinctBy { it.id }, next.total, current.page + 1))
                } catch (e: ApiError) {
                    Toasts.show(e.detail, ToastKind.Error)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        val filtered = query.isNotBlank() || view != ViewOption.All

        div {
            className = cx("ui-page", "prompts-tools-page")
            asDynamic()["data-testid"] = "skills-page"
            div {
                className = cx("ui-page-head", "prompts-tools-head")
                div {
                    className = cx("prompts-tools-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +"Skills"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Instructions a model can load when a chat needs them."
                    }
                }
                if (mayCreate) {
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        testId = "skills-new"
                        onClick = { Nav.go("/workspace/skills/new") }
                        +"New skill"
                    }
                }
            }
            div {
                className = cx("prompts-tools-toolbar")
                div {
                    className = cx("prompts-tools-search")
                    TextField {
                        label = "Search skills"
                        hideLabel = true
                        type = "search"
                        value = query
                        placeholder = "Search name, id or description"
                        inputId = "skills-search"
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
                        +"Couldn't load skills: $error"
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
                        icon = IconName.Spark
                        title = if (filtered) "No skills match" else "No skills yet"
                        body =
                            when {
                                filtered -> "Try other words or clear the filter."
                                mayCreate -> "Write down how to do something once, like reviewing code, and models can follow it."
                                else -> "Skills others share with you show up here. Creating skills needs an administrator's permission."
                            }
                        if (!filtered && mayCreate) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                onClick = { Nav.go("/workspace/skills/new") }
                                +"New skill"
                            }
                        }
                    }
                }

                else -> {
                    p {
                        className = cx("prompts-tools-count")
                        role = atrium.core.ui.role("status")
                        +(if (data.total == 1) "1 skill" else "${data.total} skills")
                    }
                    ul {
                        className = cx("prompts-tools-list")
                        ariaLabel = "Skills"
                        for (skill in data.items) {
                            val writable = skill.writeAccess == true
                            li {
                                key = react.Key(skill.id)
                                className = cx("prompts-tools-row", "prompts-tools-row--off".takeIf { !skill.isActive })
                                asDynamic()["data-testid"] = "skill-row"
                                div {
                                    className = cx("prompts-tools-row-main")
                                    Link {
                                        to = "/workspace/skills/${skill.id}"
                                        className = cx("prompts-tools-row-title")
                                        span {
                                            className = cx("prompts-tools-row-name", "truncate")
                                            +skill.name
                                        }
                                        span {
                                            className = cx("prompts-tools-id")
                                            +skill.id
                                        }
                                    }
                                    skill.description?.takeIf { it.isNotBlank() }?.let {
                                        p {
                                            className = cx("prompts-tools-row-preview")
                                            +it
                                        }
                                    }
                                    div {
                                        className = cx("prompts-tools-row-meta")
                                        if (!skill.isActive) {
                                            Tag {
                                                tone = TagTone.Warn
                                                +"Off"
                                            }
                                        }
                                        for (t in skill.tags) {
                                            Tag {
                                                key = react.Key(t)
                                                tone = TagTone.Muted
                                                +"#$t"
                                            }
                                        }
                                        span {
                                            +listOfNotNull(
                                                ownerNote(user, skill.userId, skill.user),
                                                AccessLogic.summary(skill.accessGrants),
                                                "updated ${Format.age(skill.updatedAt)}",
                                            ).joinToString(" · ")
                                        }
                                    }
                                }
                                div {
                                    className = cx("prompts-tools-row-actions")
                                    if (writable) {
                                        Toggle {
                                            label = "Turn ${skill.name} on"
                                            hideLabel = true
                                            checked = skill.isActive
                                            onChange = { toggle(skill) }
                                        }
                                    }
                                    IconButton {
                                        icon = if (writable) IconName.Pencil else IconName.Eye
                                        label = if (writable) "Edit ${skill.name}" else "View ${skill.name}"
                                        onClick = { Nav.go("/workspace/skills/${skill.id}") }
                                    }
                                    if (writable) {
                                        IconButton {
                                            icon = IconName.Trash
                                            label = "Delete ${skill.name}"
                                            testId = "skill-delete"
                                            onClick = { setDeleting(skill) }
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
            title = "Delete skill?"
            message = "\"${deleting?.name}\" will be deleted for everyone it's shared with."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val s = deleting
                if (s != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            SkillsApi.delete(s.id)
                            setDeleting(null)
                            setReload { it + 1 }
                            Toasts.show("Skill deleted", ToastKind.Ok)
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

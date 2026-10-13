package atrium.features.knowledge

import atrium.app.RouteProps
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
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
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Which bases the list shows (`view_option`). */
private enum class KbView(
    val id: String,
    val label: String,
    val param: String?,
) {
    All("all", "All", null),
    Mine("mine", "Created by me", "created"),
    Shared("shared", "Shared with me", "shared"),
}

/** `/workspace/knowledge`: every base the user can read, searchable, with create (and external sources for admins). */
val KnowledgeListPage =
    FC<RouteProps>("KnowledgeListPage") { props ->
        val user = useStoreSelect(Session) { it.user }
        val canCreate = KnowledgeLogic.canCreate(user)
        val (query, setQuery) = useState("")
        val (view, setView) = useState(KbView.All)
        val (sort, setSort) = useState(KbSort.Updated)
        val (rows, setRows) = useState<List<KnowledgeBase>?>(null)
        val (total, setTotal) = useState(0)
        val (page, setPage) = useState(1)
        val (error, setError) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (version, setVersion) = useState(0)
        val wantsNew = props.location.query("new") == "1"
        val (creating, setCreating) = useState(false)
        val (external, setExternal) = useState(false)

        // `?new=1` (command palette) opens the create dialog once.
        useEffect(wantsNew, canCreate) {
            if (wantsNew && canCreate) setCreating(true)
            if (wantsNew) Nav.go("/workspace/knowledge", replace = true)
        }

        useEffect(query, view, sort, version) {
            if (query.isNotBlank()) delay(250)
            try {
                val first = KnowledgeApi.search(query, view.param, null, sort, 1)
                setRows(first.items)
                setTotal(first.total)
                setPage(1)
                setError(null)
            } catch (e: ApiError) {
                setError(KnowledgeLogic.message(e))
                setRows(emptyList())
            }
        }

        fun loadMore() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = KnowledgeApi.search(query, view.param, null, sort, page + 1)
                    setRows { old -> (old.orEmpty() + next.items).distinctBy { it.id } }
                    setTotal(next.total)
                    setPage(page + 1)
                } catch (e: ApiError) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        div {
            className = cx("ui-page", "knowledge-page")
            asDynamic()["data-testid"] = "knowledge-list-page"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("knowledge-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("knowledge.title", "Knowledge")
                    }
                    span {
                        className = cx("ui-page-sub")
                        asDynamic()["data-testid"] = "knowledge-count"
                        +(
                            if (rows == null) {
                                ""
                            } else if (total == 1) {
                                t("knowledge.count-one", "1 knowledge base")
                            } else {
                                t("knowledge.count", "{n} knowledge bases", "n" to total)
                            }
                        )
                    }
                }
                span { className = cx("spacer") }
                div {
                    className = cx("knowledge-head-actions")
                    if (user?.isAdmin == true) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Plug
                            testId = "knowledge-external-new"
                            onClick = { setExternal(true) }
                            +t("knowledge.external-new", "External source")
                        }
                    }
                    if (canCreate) {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "knowledge-new"
                            onClick = { setCreating(true) }
                            +t("knowledge.new", "New knowledge base")
                        }
                    }
                }
            }
            p {
                className = cx("knowledge-lede")
                +t(
                    "knowledge.lede",
                    "Collections of documents a model can read from. Attach one to a chat with # in the composer.",
                )
            }
            if (user != null && !canCreate) {
                Notice {
                    kind = NoticeKind.Info
                    +t(
                        "knowledge.no-create",
                        "You can use the knowledge bases others share with you. Creating your own needs permission from an admin.",
                    )
                }
            }
            div {
                className = cx("knowledge-tools")
                div {
                    className = cx("knowledge-search")
                    TextField {
                        label = t("knowledge.search", "Search knowledge bases")
                        hideLabel = true
                        type = "search"
                        placeholder = t("knowledge.search-placeholder", "Search by name, description or owner…")
                        value = query
                        onChange = { setQuery(it) }
                        autoComplete = "off"
                        inputId = "knowledge-search"
                    }
                }
                SelectField {
                    label = t("knowledge.show", "Show")
                    hideLabel = true
                    value = view.id
                    options = KbView.entries.map { SelectOption(it.id, it.label) }
                    onChange = { v -> setView(KbView.entries.first { it.id == v }) }
                }
                SelectField {
                    label = t("knowledge.sort", "Sort by")
                    hideLabel = true
                    value = sort.id
                    options = KbSort.entries.map { SelectOption(it.id, it.label) }
                    onChange = { setSort(KbSort.parse(it)) }
                }
            }
            when {
                error != null -> {
                    LoadFailed {
                        message = t("knowledge.list-failed", "Couldn't load knowledge bases: {error}", "error" to error)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                rows == null -> {
                    div {
                        className = cx("knowledge-grid")
                        repeat(3) {
                            div {
                                key = react.Key("s$it")
                                className = cx("knowledge-card", "knowledge-card--skeleton")
                                Skeleton { lines = 3 }
                            }
                        }
                    }
                }

                rows.isEmpty() && query.isBlank() && view == KbView.All -> {
                    EmptyState {
                        icon = IconName.Book
                        title = t("knowledge.empty", "No knowledge bases yet")
                        body =
                            if (canCreate) {
                                t("knowledge.empty-body", "Create one, add documents to it, and attach it to a chat to answer from them.")
                            } else {
                                t("knowledge.empty-body-user", "When someone shares a knowledge base with you, it shows up here.")
                            }
                        if (canCreate) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                testId = "knowledge-empty-new"
                                onClick = { setCreating(true) }
                                +t("knowledge.new", "New knowledge base")
                            }
                        }
                    }
                }

                rows.isEmpty() && query.isBlank() && view == KbView.Mine -> {
                    EmptyState {
                        icon = IconName.Book
                        title = t("knowledge.mine-empty", "You haven't created a knowledge base yet")
                        body =
                            if (canCreate) {
                                t(
                                    "knowledge.empty-body",
                                    "Create one, add documents to it, and attach it to a chat to answer from them.",
                                )
                            } else {
                                null
                            }
                        if (canCreate) {
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Plus
                                testId = "knowledge-empty-new"
                                onClick = { setCreating(true) }
                                +t("knowledge.new", "New knowledge base")
                            }
                        }
                    }
                }

                rows.isEmpty() && query.isBlank() -> {
                    EmptyState {
                        icon = IconName.Users
                        title = t("knowledge.shared-empty", "Nothing is shared with you yet")
                    }
                }

                rows.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Search
                        title = t("knowledge.no-match", "No knowledge base matches “{q}”", "q" to query.trim())
                    }
                }

                else -> {
                    ul {
                        className = cx("knowledge-grid")
                        asDynamic()["data-testid"] = "knowledge-grid"
                        for (kb in rows) {
                            li {
                                key = react.Key(kb.id)
                                KnowledgeCard {
                                    this.kb = kb
                                    this.meId = user?.id
                                }
                            }
                        }
                    }
                    if (rows.size < total) {
                        div {
                            className = cx("knowledge-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                testId = "knowledge-more"
                                onClick = { loadMore() }
                                +t("knowledge.more", "Show more")
                            }
                        }
                    }
                }
            }
        }

        KnowledgeFormDialog {
            open = creating
            onClose = { setCreating(false) }
            onSaved = { kb ->
                setCreating(false)
                setVersion(version + 1)
                toast(t("knowledge.created", "Created “{name}”", "name" to kb.name), ToastKind.Ok)
                Nav.go("/workspace/knowledge/${kb.id}")
            }
        }
        if (user?.isAdmin == true) {
            ExternalSourceDialog {
                open = external
                onClose = { setExternal(false) }
                onSaved = { kb ->
                    setExternal(false)
                    toast(t("knowledge.external-created", "Connected “{name}”", "name" to kb.name), ToastKind.Ok)
                    Nav.go("/workspace/knowledge/${kb.id}")
                }
            }
        }
    }

private external interface KnowledgeCardProps : Props {
    var kb: KnowledgeBase
    var meId: String?
}

/** One base in the grid: a link to it with its description, size, owner and audience. */
private val KnowledgeCard =
    FC<KnowledgeCardProps>("KnowledgeCard") { props ->
        val kb = props.kb
        Link {
            to = "/workspace/knowledge/${kb.id}"
            className = cx("knowledge-card")
            testId = "knowledge-card"
            div {
                className = cx("knowledge-card-head")
                Icon { name = if (kb.isExternal) IconName.Plug else IconName.Book }
                h2 {
                    className = cx("knowledge-card-title")
                    +kb.name.ifBlank { t("knowledge.untitled", "Untitled") }
                }
            }
            p {
                className = cx("knowledge-card-desc")
                +kb.description.orEmpty().ifBlank { t("knowledge.no-description", "No description") }
            }
            div {
                className = cx("knowledge-card-tags")
                if (kb.isExternal) {
                    Tag {
                        icon = IconName.Plug
                        +t("knowledge.external", "External")
                    }
                }
                AudienceTag { grants = kb.accessGrants }
                if (kb.writeAccess == false) {
                    Tag {
                        tone = TagTone.Muted
                        icon = IconName.Eye
                        +t("knowledge.read-only", "Read only")
                    }
                }
            }
            div {
                className = cx("knowledge-card-meta")
                if (!kb.isExternal) span { +KnowledgeLogic.files(kb.fileCount ?: 0) }
                val owner = kb.user
                if (owner != null && owner.id != props.meId) {
                    span {
                        className = cx("truncate")
                        +t("knowledge.by", "by {name}", "name" to owner.name)
                    }
                }
                span {
                    title = Format.dateTime(kb.updatedAt)
                    +t("knowledge.updated", "updated {age}", "age" to Format.age(kb.updatedAt))
                }
            }
        }
    }

external interface AudienceTagProps : Props {
    var grants: List<AccessGrant>
}

/** Private / Everyone / Shared with N, as a tag. */
val AudienceTag =
    FC<AudienceTagProps>("KnowledgeAudienceTag") { props ->
        when (val a = KnowledgeLogic.audienceOf(props.grants)) {
            Audience.Private -> {
                Tag {
                    tone = TagTone.Muted
                    icon = IconName.Lock
                    +t("knowledge.private", "Private")
                }
            }

            Audience.Everyone -> {
                Tag {
                    icon = IconName.Globe
                    +t("knowledge.everyone", "Everyone")
                }
            }

            is Audience.Shared -> {
                Tag {
                    icon = IconName.Users
                    +t("knowledge.shared-n", "Shared · {n}", "n" to a.count)
                }
            }
        }
    }

package atrium.features.knowledge

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeBase
import atrium.core.server.KnowledgeBaseAudience
import atrium.core.server.MyAccess
import atrium.core.server.Server
import atrium.core.session.Auth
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

/** Which bases the list shows (`ownership`). */
private enum class Ownership(
    val id: String,
    val label: String,
) {
    All("all", "All"),
    Mine("mine", "Created by me"),
    Shared("shared", "Shared with me"),
}

/** The list's sorts (`sort`). */
private enum class BaseSort(
    val id: String,
    val label: String,
) {
    Updated("-updatedAt", "Last updated"),
    Created("-createdAt", "Newest"),
    Name("name", "Name"),
}

private const val PAGE = 30

/** `/workspace/knowledge`: every base the user can read; search, filter, sort, paging; create (and external bases for admins). */
val KnowledgeListPage =
    FC<RouteProps>("KnowledgeListPage") { props ->
        val me = useStoreSelect(Auth) { it.me }
        val canCreate = me != null && Auth.can("workspace.knowledge")
        val isAdmin = Auth.isAdmin
        val (query, setQuery) = useState("")
        val (ownership, setOwnership) = useState(Ownership.All)
        val (sort, setSort) = useState(BaseSort.Updated)
        val (rows, setRows) = useState<List<KnowledgeBase>?>(null)
        val (total, setTotal) = useState(0)
        val (cursor, setCursor) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (version, setVersion) = useState(0)
        val wantsNew = props.location.query("new") == "1"
        val (creating, setCreating) = useState(false)
        val (external, setExternal) = useState(false)
        val q = KnowledgeLogic.searchable(query)

        // `?new=1` (command palette) opens the create dialog once.
        useEffect(wantsNew, canCreate) {
            if (wantsNew && canCreate) setCreating(true)
            if (wantsNew) Nav.go("/workspace/knowledge", replace = true)
        }

        useEffect(q, ownership, sort, version) {
            if (q != null) delay(250)
            try {
                val page = Server.knowledge.listKnowledgeBases(limit = PAGE, q = q, ownership = ownership.id, sort = sort.id)
                setRows(page.items)
                setTotal(page.total)
                setCursor(page.nextCursor)
                setError(null)
            } catch (e: ApiProblem) {
                setError(KnowledgeLogic.message(e))
                setRows(emptyList())
            }
        }

        fun loadMore() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next =
                        Server.knowledge.listKnowledgeBases(
                            cursor = c,
                            limit = PAGE,
                            q = q,
                            ownership = ownership.id,
                            sort = sort.id,
                        )
                    setRows { old -> (old.orEmpty() + next.items).distinctBy { it.id } }
                    setTotal(next.total)
                    setCursor(next.nextCursor)
                } catch (e: ApiProblem) {
                    toast(KnowledgeLogic.message(e), ToastKind.Error)
                }
                setLoadingMore(false)
            }
        }

        div {
            className = cx("ui-page", "knowledge-page")
            asDynamic()["data-testid"] = "knowledge-list-page"
            div {
                className = cx("ui-page-head", "knowledge-head")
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
                            if (rows ==
                                null
                            ) {
                                ""
                            } else if (total ==
                                1
                            ) {
                                t("knowledge.count-one", "1 knowledge base")
                            } else {
                                t(
                                    "knowledge.count",
                                    "{n} knowledge bases",
                                    "n" to total,
                                )
                            }
                        )
                    }
                }
                div {
                    className = cx("knowledge-head-actions")
                    if (isAdmin) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Plug
                            testId = "knowledge-external-new"
                            onClick = { setExternal(true) }
                            +t("knowledge.external-new", "External base")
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
                    "Collections of documents a model can search. Attach one to a chat with # in the composer, or open it and choose “Chat with it”.",
                )
            }
            if (me != null && !canCreate) {
                Notice {
                    kind = NoticeKind.Info
                    span {
                        asDynamic()["data-testid"] = "knowledge-no-create"
                        +t(
                            "knowledge.no-create",
                            "You can use the knowledge bases others share with you. Creating your own needs permission from an admin.",
                        )
                    }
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
                    value = ownership.id
                    inputId = "knowledge-ownership"
                    options = Ownership.entries.map { SelectOption(it.id, it.label) }
                    onChange = { v -> setOwnership(Ownership.entries.first { it.id == v }) }
                }
                SelectField {
                    label = t("knowledge.sort", "Sort by")
                    hideLabel = true
                    value = sort.id
                    inputId = "knowledge-sort"
                    options = BaseSort.entries.map { SelectOption(it.id, it.label) }
                    onChange = { v -> setSort(BaseSort.entries.first { it.id == v }) }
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

                rows.isEmpty() -> {
                    EmptyState {
                        icon = if (q != null) IconName.Search else IconName.Book
                        title =
                            when {
                                q != null -> t("knowledge.no-match", "No knowledge base matches “{q}”", "q" to q)
                                ownership == Ownership.Shared -> t("knowledge.shared-empty", "Nothing is shared with you yet")
                                ownership == Ownership.Mine -> t("knowledge.mine-empty", "You haven't created a knowledge base yet")
                                else -> t("knowledge.empty", "No knowledge bases yet")
                            }
                        body =
                            when {
                                q != null -> {
                                    null
                                }

                                canCreate -> {
                                    t(
                                        "knowledge.empty-body",
                                        "Create one, add documents to it, and attach it to a chat to answer from them.",
                                    )
                                }

                                else -> {
                                    t("knowledge.empty-body-user", "When someone shares a knowledge base with you, it shows up here.")
                                }
                            }
                        if (canCreate && q == null && ownership != Ownership.Shared) {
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

                else -> {
                    ul {
                        className = cx("knowledge-grid")
                        asDynamic()["data-testid"] = "knowledge-grid"
                        for (kb in rows) {
                            li {
                                key = react.Key(kb.id)
                                KnowledgeCard {
                                    this.kb = kb
                                    this.meId = me?.id
                                }
                            }
                        }
                    }
                    if (cursor != null) {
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
        if (isAdmin) {
            ExternalBaseDialog {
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

/** One base in the grid: a link to it with its description, files, owner, audience and access. */
private val KnowledgeCard =
    FC<KnowledgeCardProps>("KnowledgeCard") { props ->
        val kb = props.kb
        val external = KnowledgeLogic.isExternal(kb)
        Link {
            to = "/workspace/knowledge/${kb.id}"
            className = cx("knowledge-card")
            testId = "knowledge-card"
            div {
                className = cx("knowledge-card-head")
                Icon { name = if (external) IconName.Plug else IconName.Book }
                h2 {
                    className = cx("knowledge-card-title")
                    +kb.name.ifBlank { t("knowledge.untitled", "Untitled") }
                }
            }
            p {
                className = cx("knowledge-card-desc")
                +kb.description.ifBlank { t("knowledge.no-description", "No description") }
            }
            div {
                className = cx("knowledge-card-tags")
                if (external) {
                    Tag {
                        icon = IconName.Plug
                        +t("knowledge.external", "External")
                    }
                }
                AudienceTag { audience = kb.audience }
                if (kb.myAccess == MyAccess.Read) {
                    Tag {
                        tone = TagTone.Muted
                        icon = IconName.Eye
                        +t("knowledge.read-only", "Read only")
                    }
                }
                if (kb.needsReindex) {
                    Tag {
                        tone = TagTone.Warn
                        icon = IconName.Alert
                        +t("knowledge.needs-reindex-tag", "Needs reindex")
                    }
                }
            }
            div {
                className = cx("knowledge-card-meta")
                kb.fileCount?.let { span { +KnowledgeLogic.files(it) } }
                if (kb.owner.id != props.meId) {
                    span {
                        className = cx("truncate")
                        +t("knowledge.by", "by {name}", "name" to kb.owner.name)
                    }
                }
                span {
                    title = Format.dateTime(Format.epochSeconds(kb.updatedAt))
                    +t("knowledge.updated", "updated {age}", "age" to Format.age(Format.epochSeconds(kb.updatedAt)))
                }
            }
        }
    }

external interface AudienceTagProps : Props {
    var audience: KnowledgeBaseAudience
}

/** Private / Everyone / Shared · N, as a tag. */
val AudienceTag =
    FC<AudienceTagProps>("KnowledgeAudienceTag") { props ->
        when (val a = KnowledgeLogic.audienceOf(props.audience)) {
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

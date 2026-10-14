package atrium.features.channels

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toastError
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Which channels the list shows (`ownership` of `GET /channels`). */
private enum class Scope(
    val value: String,
    val label: String,
) {
    All("all", "All"),
    Mine("mine", "Owned by me"),
    Shared("shared", "Shared with me"),
}

private data class Rows(
    val items: List<Channel>,
    val nextCursor: String?,
)

/**
 * `/channels`: every channel you can read (admins: every channel), searchable by name and description (rule 20),
 * active or archived (rule 4), with your role, access and unread count; "New channel" (`?new=1` opens it).
 */
val ChannelsIndexPage =
    FC<RouteProps>("ChannelsIndexPage") { props ->
        val (query, setQuery) = useState("")
        val (archived, setArchived) = useState(false)
        val (scope, setScope) = useState(Scope.All)
        val (rows, setRows) = useState<Rows?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (loadingMore, setLoadingMore) = useState(false)
        val (creating, setCreating) = useState(false)
        val canCreate = Auth.can("workspace.channels")
        val q = query.trim().takeIf { it.length >= 2 }

        // `?new=1` (the "New channel" command) opens the dialog once.
        useEffect(props.location.search) {
            if (props.location.query("new") == "1") {
                if (canCreate) setCreating(true)
                Nav.go("/channels", replace = true)
            }
        }

        useEffect(q, archived, scope, reload) {
            if (q != null) delay(250)
            try {
                val page =
                    Server.channels.listChannels(
                        limit = 50,
                        q = q,
                        ownership = scope.value,
                        archived = archived,
                        sort = if (archived) "name" else "-lastMessageAt",
                    )
                setRows(Rows(page.items, page.nextCursor))
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }

        useEffect(Unit) {
            val off = Realtime.onReconnect { setReload { it + 1 } }
            try {
                awaitCancellation()
            } finally {
                off()
            }
        }

        fun loadMore() {
            val current = rows ?: return
            val cursor = current.nextCursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val page =
                        Server.channels.listChannels(
                            cursor = cursor,
                            limit = 50,
                            q = q,
                            ownership = scope.value,
                            archived = archived,
                            sort = if (archived) "name" else "-lastMessageAt",
                        )
                    val seen = current.items.map { it.id }.toSet()
                    setRows(Rows(current.items + page.items.filterNot { it.id in seen }, page.nextCursor))
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        div {
            className = cx("ui-page", "channels-index")
            asDynamic()["data-testid"] = "channels-index"
            div {
                className = cx("ui-page-head", "channels-index-head")
                div {
                    className = cx("channels-index-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("channels.title", "Channels")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t("channels.sub", "Rooms for your team: talk in threads, react, pin, and mention people or models.")
                    }
                }
                if (canCreate) {
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        testId = "channels-new"
                        onClick = { setCreating(true) }
                        +t("channels.new", "New channel")
                    }
                }
            }
            div {
                className = cx("channels-index-tools")
                div {
                    className = cx("channels-index-search")
                    TextField {
                        label = t("channels.search", "Search channels")
                        value = query
                        onChange = { setQuery(it) }
                        type = "search"
                        placeholder = t("channels.search-ph", "Search names and descriptions")
                        inputId = "channels-search"
                        hideLabel = true
                        hint =
                            if (query.isNotBlank() &&
                                q == null
                            ) {
                                t("channels.search-short", "Type at least 2 characters to search.")
                            } else {
                                null
                            }
                    }
                }
                div {
                    className = cx("channels-index-chips")
                    role = role("group")
                    ariaLabel = t("channels.show", "Show")
                    for (s in Scope.entries) {
                        Chip {
                            label = s.label
                            pressed = scope == s
                            small = true
                            testId = "channels-scope-${s.name.lowercase()}"
                            onClick = { setScope(s) }
                        }
                    }
                    Chip {
                        label = t("channels.archived", "Archived")
                        icon = IconName.Archive
                        pressed = archived
                        small = true
                        testId = "channels-archived-toggle"
                        onClick = { setArchived(!archived) }
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("channels.load-failed", "Couldn't load channels: {detail}", "detail" to error.text)
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setReload(reload + 1) }
                        +t("channels.retry", "Try again")
                    }
                }

                rows == null -> {
                    Skeleton { lines = 4 }
                }

                rows.items.isEmpty() -> {
                    EmptyState {
                        icon = if (q != null) IconName.Search else IconName.Hash
                        title =
                            when {
                                q != null -> t("channels.no-match", "No channel matches \"{q}\"", "q" to q)
                                archived -> t("channels.none-archived", "No archived channels")
                                else -> t("channels.none", "No channels yet")
                            }
                        body =
                            if (q == null && !archived) {
                                if (canCreate) {
                                    t("channels.none-body", "Start one, then add the people who should be in it.")
                                } else {
                                    t(
                                        "channels.none-body-member",
                                        "When someone adds you to a channel, it shows up here and in the sidebar.",
                                    )
                                }
                            } else {
                                null
                            }
                        if (canCreate && q == null && !archived) {
                            Button {
                                variant = ButtonVariant.Secondary
                                icon = IconName.Plus
                                onClick = { setCreating(true) }
                                +t("channels.first", "Create the first channel")
                            }
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("channels-index-list")
                        asDynamic()["data-testid"] = "channels-index-list"
                        for (c in rows.items) {
                            li {
                                key = react.Key(c.id)
                                IndexRow { channel = c }
                            }
                        }
                    }
                    if (rows.nextCursor != null) {
                        div {
                            className = cx("channels-index-more")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = loadingMore
                                onClick = ::loadMore
                                +t("channels.more-load", "Show more")
                            }
                        }
                    }
                }
            }
        }
        CreateChannelDialog {
            open = creating
            onClose = { setCreating(false) }
        }
    }

private external interface IndexRowProps : Props {
    var channel: Channel
}

private val IndexRow =
    FC<IndexRowProps>("ChannelsIndexRow") { props ->
        val c = props.channel
        Link {
            to = "/channels/${c.id}"
            className = cx("channels-index-row")
            testId = "channels-index-row"
            Icon { name = if (c.access?.everyone?.value == "none") IconName.Lock else IconName.Hash }
            div {
                className = cx("channels-index-main")
                div {
                    className = cx("channels-index-name")
                    span {
                        className = cx("truncate")
                        +c.name
                    }
                    Tag {
                        tone = TagTone.Muted
                        +ChannelsLogic.roleLabel(c.myAccess)
                    }
                    c.access?.let { a ->
                        Tag {
                            tone = TagTone.Muted
                            +if (a.everyone.value ==
                                "none"
                            ) {
                                t("channels.private-tag", "Private")
                            } else {
                                t("channels.everyone-tag", "Everyone")
                            }
                        }
                    }
                    if (c.archived) {
                        Tag {
                            tone = TagTone.Warn
                            icon = IconName.Archive
                            +t("channels.archived-tag", "Archived")
                        }
                    }
                }
                if (c.description.isNotBlank()) {
                    span {
                        className = cx("channels-index-desc")
                        +c.description
                    }
                }
            }
            span {
                className = cx("channels-index-meta")
                if (c.unreadCount > 0) {
                    span {
                        className = cx("ui-badge")
                        +ChannelsLogic.countText(c.unreadCount)
                        span {
                            className = cx("sr-only")
                            +" unread"
                        }
                    }
                }
                span {
                    +(c.lastMessageAt?.let { Format.age(Format.epochSeconds(it)) } ?: t("channels.quiet", "no messages"))
                }
            }
        }
    }

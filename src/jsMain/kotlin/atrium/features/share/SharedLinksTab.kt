package atrium.features.share

import atrium.core.format.Format
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.ShareLink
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
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Sort orders of the links list (`GET /share-links?sort=`). */
enum class SharedOrder(
    val server: String,
    val label: String,
) {
    Updated("-updatedAt", "Last updated"),
    Created("-createdAt", "Newest first"),
    Title("title", "Title A–Z"),
}

/** What the list shows: the loaded rows and the cursor of the next page. */
private data class SharedPage(
    val items: List<ShareLink>,
    val cursor: String?,
) {
    val more: Boolean get() = cursor != null
}

/** Settings → Shared links: every link the user created, with copy, open, delete and "delete all". */
val SharedLinksTab =
    FC<Props>("SharedLinksTab") {
        val signal = useStore(ShareSignal)
        val (query, setQuery) = useState("")
        val (order, setOrder) = useState(SharedOrder.Updated)
        val (data, setData) = useState<SharedPage?>(null)
        val (error, setError) = useState<String?>(null)
        val (reload, setReload) = useState(0)
        val (loadingMore, setLoadingMore) = useState(false)
        val (deleting, setDeleting) = useState<ShareLink?>(null)
        val q = query.trim().takeIf { it.length >= 2 }
        val (confirmAll, setConfirmAll) = useState(false)
        val (busy, setBusy) = useState(false)

        useEffect(q, order, signal, reload) {
            if (q != null) delay(250)
            try {
                val page = Server.sharing.listShareLinks(q = q, sort = order.server)
                setData(SharedPage(page.items, page.nextCursor))
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        fun loadMore() {
            val current = data ?: return
            val cursor = current.cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = Server.sharing.listShareLinks(cursor = cursor, q = q, sort = order.server)
                    val seen = current.items.mapTo(HashSet()) { it.id }
                    setData(SharedPage(current.items + next.items.filter { seen.add(it.id) }, next.nextCursor))
                } catch (e: ApiProblem) {
                    Toasts.show(e.text, ToastKind.Error)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        div {
            className = cx("share-links")
            asDynamic()["data-testid"] = "shared-links"
            div {
                className = cx("share-links-head")
                div {
                    className = cx("share-links-heading")
                    h2 {
                        className = cx("ui-page-title")
                        +"Shared links"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Read-only links to your chats. Deleting a link doesn't delete the chat."
                    }
                }
                if (data?.items?.isNotEmpty() == true || query.isNotEmpty()) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        extraClass = "share-delete-btn"
                        testId = "shared-delete-all"
                        onClick = { setConfirmAll(true) }
                        +"Delete all links"
                    }
                }
            }
            div {
                className = cx("share-links-tools")
                div {
                    className = cx("share-links-search")
                    TextField {
                        label = "Search links"
                        value = query
                        onChange = { setQuery(it) }
                        placeholder = "Search by title"
                        type = "search"
                        inputId = "shared-search"
                        hideLabel = true
                    }
                }
                div {
                    className = cx("share-links-sort")
                    SelectField {
                        label = "Sort"
                        value = order.name
                        options = SharedOrder.entries.map { SelectOption(it.name, it.label) }
                        onChange = { v -> setOrder(SharedOrder.valueOf(v)) }
                        hideLabel = true
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +"Couldn't load your links: $error"
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setReload(reload + 1) }
                        +"Try again"
                    }
                }

                data == null -> {
                    Skeleton { lines = 4 }
                }

                data.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Link
                        title = if (q == null) "No shared links yet" else "No links match \"$q\""
                        body =
                            if (q == null) {
                                "Open a chat and use the share button at the top to create a link."
                            } else {
                                null
                            }
                    }
                }

                else -> {
                    ul {
                        className = cx("share-list")
                        ariaLabel = "Shared links"
                        for (item in data.items) {
                            val audience = Audience.of(item.effectiveAudience)
                            li {
                                key = react.Key(item.id)
                                className = cx("share-row")
                                asDynamic()["data-testid"] = "shared-row"
                                div {
                                    className = cx("share-row-main")
                                    Link {
                                        to = "/s/${item.token}"
                                        className = cx("share-row-title", "truncate")
                                        title = ShareLogic.titleOf(item.title)
                                        +ShareLogic.titleOf(item.title)
                                    }
                                    span {
                                        className = cx("share-row-meta")
                                        Tag {
                                            icon =
                                                if (audience ==
                                                    Audience.Public
                                                ) {
                                                    IconName.Globe
                                                } else if (audience ==
                                                    Audience.SignedIn
                                                ) {
                                                    IconName.Users
                                                } else {
                                                    IconName.Lock
                                                }
                                            +audience.label
                                        }
                                        if (item.expired) {
                                            Tag { +"Expired" }
                                        }
                                        span {
                                            +(
                                                " ${if (item.messageCount == 1) "1 message" else "${item.messageCount} messages"} · " +
                                                    "snapshot ${Format.age(Format.epochSeconds(item.snapshotAt))} · " +
                                                    "created ${Format.dateTime(Format.epochSeconds(item.createdAt))}"
                                            )
                                        }
                                    }
                                }
                                div {
                                    className = cx("share-row-actions")
                                    IconButton {
                                        icon = IconName.Copy
                                        label = "Copy link to ${ShareLogic.titleOf(item.title)}"
                                        testId = "shared-copy"
                                        onClick = { AppScope.launch { copyText(item.url) } }
                                    }
                                    IconButton {
                                        icon = IconName.Prompt
                                        label = "Open the chat ${ShareLogic.titleOf(item.title)}"
                                        testId = "shared-open-chat"
                                        onClick = { Nav.go("/c/${item.chatId}") }
                                    }
                                    IconButton {
                                        icon = IconName.Trash
                                        label = "Delete link to ${ShareLogic.titleOf(item.title)}"
                                        testId = "shared-delete"
                                        onClick = { setDeleting(item) }
                                    }
                                }
                            }
                        }
                    }
                    if (data.more) {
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

        ConfirmDialog {
            open = deleting != null
            title = "Delete link?"
            message =
                "People with the link to \"${ShareLogic.titleOf(deleting?.title)}\" will no longer be able to open it. " +
                "The chat itself stays."
            confirmLabel = "Delete link"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val item = deleting
                if (item != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.sharing.deleteShareLink(item.id)
                            setDeleting(null)
                            ShareSignal.bump()
                            Toasts.show("Link deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            Toasts.show(e.text, ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }

        ConfirmDialog {
            open = confirmAll
            title = "Delete all links"
            message = "Every link you have shared stops working. Your chats stay."
            confirmLabel = "Delete all"
            danger = true
            this.busy = busy
            onCancel = { setConfirmAll(false) }
            onConfirm = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.sharing.deleteAllShareLinks(confirm = true)
                            setConfirmAll(false)
                            setQuery("")
                            ShareSignal.bump()
                            Toasts.show("All links deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            Toasts.show(e.text, ToastKind.Error)
                        } finally {
                            setBusy(false)
                        }
                    }
                }
            }
        }
    }

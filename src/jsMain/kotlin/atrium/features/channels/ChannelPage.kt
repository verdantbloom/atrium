package atrium.features.channels

import atrium.app.RouteProps
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.Channel
import atrium.core.server.ChannelMessage
import atrium.core.server.UserRef
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.RefObject
import react.dom.html.ReactHTML.aside
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.useLayoutEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLDivElement

/** The top bar's title on a channel page: `#name` once known. */
val ChannelTopBar =
    FC<RouteProps>("ChannelsTopBar") { props ->
        val id = props.params["id"]
        val name = useStore(ChannelDirectory).channels.firstOrNull { it.id == id }?.name
        span {
            className = cx("channels-topbar", "truncate")
            +(name?.let { "#$it" } ?: t("channels.channel", "Channel"))
        }
    }

/** Scroll state of a message list that follows new messages while the reader is at the bottom. */
private class Sticky(
    val ref: RefObject<HTMLDivElement>,
    val atBottom: Boolean,
    val onScroll: () -> Unit,
    val toBottom: () -> Unit,
)

private fun useSticky(
    key: String,
    onBottom: () -> Unit,
): Sticky {
    val ref = useRef<HTMLDivElement>(null)
    val pinned = useRef(true)
    val (atBottom, setAtBottom) = useState(true)

    fun el(): dynamic = ref.current.asDynamic()

    // `el()` is dynamic: no `?.let` on it (that would call a JS method named `let`).
    fun scrollDown() {
        val e = el()
        if (e != null) e.scrollTop = e.scrollHeight
    }

    val toBottom = {
        scrollDown()
        pinned.current = true
        setAtBottom(true)
    }
    useLayoutEffect(key) {
        if (pinned.current == true) scrollDown()
    }
    val onScroll = {
        val e = el()
        if (e != null) {
            val gap = e.scrollHeight.unsafeCast<Double>() - e.scrollTop.unsafeCast<Double>() - e.clientHeight.unsafeCast<Double>()
            val bottom = gap < 48
            pinned.current = bottom
            if (bottom != atBottom) setAtBottom(bottom)
            if (bottom) onBottom()
        }
    }
    return Sticky(ref, atBottom, onScroll, toBottom)
}

/**
 * `/channels/<id>`: the channel. Header (name, description, search, pins, settings), the messages (newest at the
 * bottom, older ones on scroll), who is typing, the composer; the open thread (`?thread=<id>`) in a side panel.
 */
val ChannelPage =
    FC<RouteProps>("ChannelPage") { props ->
        val id = props.params.require("id")
        val me = useStore(Auth).me ?: return@FC
        val room = useMemo(id) { ChannelRoom(id, UserRef(me.id, me.name, me.avatarUrl)) }
        val st = useStore(room)
        val threadId = props.location.query("thread")
        val (panel, setPanel) = useState<String?>(null)
        val (visible, setVisible) = useState(room.visible)

        useSyncEffect(room) { room.open() }

        // A channel page shows the Channels sidebar tab, with this channel highlighted.
        useSyncEffect(Unit) {
            atrium.app.ShellState.selectTab("channels")
            null
        }

        // New messages here are read while the page is in front, not counted.
        useSyncEffect(id) {
            val sync: (dynamic) -> Unit = {
                val v = room.visible
                ChannelDirectory.reading = if (v) id else null
                setVisible(v)
            }
            sync(null)
            browser.document.addEventListener("visibilitychange", sync)
            val cleanup: () -> Unit = {
                browser.document.removeEventListener("visibilitychange", sync)
                if (ChannelDirectory.reading == id) ChannelDirectory.reading = null
            }
            cleanup
        }

        useSyncEffect(room, threadId) {
            if (threadId != null) room.openThread(threadId) else room.closeThread()
            null
        }

        val channel = st.channel
        when {
            st.loading -> {
                div {
                    className = cx("channels-page", "channels-page--loading")
                    Skeleton { lines = 6 }
                }
                return@FC
            }

            st.error != null && (st.error.status == 404 || st.error.status == 403) -> {
                div {
                    className = cx("ui-page")
                    asDynamic()["data-testid"] = "channels-not-found"
                    EmptyState {
                        icon = IconName.Hash
                        heading = 1
                        title = t("channels.not-found", "Channel not found")
                        body = t("channels.not-found-body", "It was deleted, or you don't have access to it.")
                        Link {
                            to = "/channels"
                            className = cx("ui-btn", "ui-btn--secondary")
                            +t("channels.all", "All channels")
                        }
                    }
                }
                return@FC
            }

            st.error != null || channel == null -> {
                div {
                    className = cx("ui-page")
                    LoadFailed {
                        message =
                            t("channels.load-channel-failed", "Couldn't open the channel: {detail}", "detail" to (st.error?.text ?: ""))
                        onRetry = {
                            atrium.core.state.AppScope
                                .launch { room.load() }
                        }
                    }
                }
                return@FC
            }
        }

        fun openThread(mid: String) = Nav.go("/channels/$id?thread=$mid")

        val live = st.ended == null
        val canPost = live && !channel.archived

        div {
            className = cx("channels-page", "channels-page--thread".takeIf { st.thread != null })
            asDynamic()["data-testid"] = "channels-page"
            section {
                className = cx("channels-main")
                ariaLabel = "#${channel.name}"
                ChannelHeader {
                    this.channel = channel
                    pins = st.pins?.size
                    onPanel = { p ->
                        if (p == "pins") room.loadPins()
                        setPanel(p)
                    }
                }
                EndedNotice {
                    reason = st.ended
                    this.channel = channel
                }
                MainList {
                    this.room = room
                    state = st
                    this.channel = channel
                    this.visible = visible
                    onOpenThread = ::openThread
                }
                Typing {
                    names = ChannelsLogic.typingLive(st.typing, null, kotlin.js.Date.now()).map { it.name }
                }
                if (canPost) {
                    div {
                        className = cx("channels-compose")
                        ChannelComposer {
                            key = react.Key("main-$id")
                            label = t("channels.message-label", "Message #{name}", "name" to channel.name)
                            placeholder = t("channels.message-ph", "Message #{name}", "name" to channel.name)
                            allowAttach = true
                            testId = "channels-composer"
                            onTyping = { room.typing(null) }
                            onSubmit = { content, files, picks ->
                                val sent = room.send(content, files, null, picks)
                                // A model mentioned in a new message answers in its thread: show it.
                                if (sent != null && sent.mentions.models.isNotEmpty()) openThread(sent.id)
                                true
                            }
                        }
                    }
                }
            }
            st.thread?.let { thread ->
                ThreadPanel {
                    this.room = room
                    state = st
                    this.thread = thread
                    this.channel = channel
                    this.visible = visible
                    onClose = { Nav.go("/channels/$id") }
                }
            }
        }
        ChannelSettingsDialog {
            open = panel == "settings" || panel == "members"
            tab = panel ?: "settings"
            this.room = room
            this.channel = channel
            onClose = { setPanel(null) }
        }
        PinsSheet {
            open = panel == "pins"
            pins = st.pins
            this.channel = channel
            onClose = { setPanel(null) }
            onOpen = { m ->
                setPanel(null)
                openThread(m.parentId ?: m.id)
            }
        }
        SearchSheet {
            open = panel == "search"
            this.channel = channel
            onClose = { setPanel(null) }
            onOpen = { m ->
                setPanel(null)
                openThread(m.parentId ?: m.id)
            }
        }
    }

private external interface HeaderProps : Props {
    var channel: Channel
    var pins: Int?
    var onPanel: (String) -> Unit
}

private val ChannelHeader =
    FC<HeaderProps>("ChannelsHeader") { props ->
        val c = props.channel
        div {
            className = cx("channels-head")
            div {
                className = cx("channels-head-text")
                h1 {
                    className = cx("channels-title")
                    asDynamic()["data-testid"] = "channels-title"
                    span {
                        className = cx("channels-title-hash")
                        ariaHidden = true
                        +"#"
                    }
                    span {
                        className = cx("truncate")
                        +c.name
                    }
                }
                if (c.description.isNotBlank()) {
                    p {
                        className = cx("channels-desc")
                        asDynamic()["data-testid"] = "channels-desc"
                        +c.description
                    }
                }
            }
            div {
                className = cx("channels-head-actions")
                IconButton {
                    icon = IconName.Search
                    label = t("channels.search-in", "Search this channel")
                    testId = "channels-open-search"
                    onClick = { props.onPanel("search") }
                }
                IconButton {
                    icon = IconName.Pin
                    label = t("channels.pinned-list", "Pinned messages")
                    testId = "channels-open-pins"
                    onClick = { props.onPanel("pins") }
                }
                IconButton {
                    icon = IconName.Users
                    label = t("channels.members", "Members")
                    testId = "channels-open-members"
                    onClick = { props.onPanel("members") }
                }
                IconButton {
                    icon = IconName.Sliders
                    label = t("channels.settings", "Channel settings")
                    testId = "channels-open-settings"
                    onClick = { props.onPanel("settings") }
                }
            }
        }
    }

private external interface EndedNoticeProps : Props {
    var reason: String?
    var channel: Channel
}

/** Why nothing can be posted: the channel went away while open, or it is archived (rule 4). */
private val EndedNotice =
    FC<EndedNoticeProps>("ChannelsEndedNotice") { props ->
        val reason = props.reason
        val text =
            when {
                reason == "deleted" -> t("channels.gone-deleted", "This channel was deleted.")
                reason == "feature_disabled" -> t("channels.gone-off", "Channels were turned off on this server.")
                reason != null -> t("channels.gone-access", "You no longer have access to this channel.")
                props.channel.archived -> t("channels.is-archived", "This channel is archived. You can read it, but not post.")
                else -> null
            } ?: return@FC
        div {
            className = cx("channels-ended")
            asDynamic()["data-testid"] = "channels-ended"
            Notice {
                kind = if (reason != null) NoticeKind.Warn else NoticeKind.Info
                +text
            }
        }
    }

private external interface ListProps : Props {
    var room: ChannelRoom
    var state: RoomState
    var channel: Channel
    var visible: Boolean
    var onOpenThread: (String) -> Unit
}

/** The channel's top-level messages, oldest first, with day headings and the "New" divider. */
private val MainList =
    FC<ListProps>("ChannelsMainList") { props ->
        val st = props.state
        val room = props.room
        val messages = st.messages
        val rows = useMemo(messages, st.firstUnreadId) { ChannelsLogic.rows(messages, st.firstUnreadId) }
        val last = messages.lastOrNull()
        val scrollKey = listOf(messages.size, last?.id, last?.content?.length, last?.reactions?.size, last?.replyCount).joinToString(":")
        val restore = useRef<Pair<String?, Double>>(null)
        val markSeen = { if (room.visible) room.markSeen(messages.map { it.id }) }
        val sticky = useSticky(scrollKey, markSeen)
        val replyingIn = useMemo(st.streaming) { st.streaming.values.associate { it.first to it.second } }

        // The reader is at the bottom: what is there has been seen.
        useSyncEffect(last?.id, props.visible, sticky.atBottom) {
            if (props.visible && sticky.atBottom) markSeen()
            null
        }
        // Opening on a "New" divider: show it rather than the very bottom.
        useLayoutEffect(st.channel?.id) {
            if (st.firstUnreadId == null) return@useLayoutEffect
            val el = sticky.ref.current.asDynamic() ?: return@useLayoutEffect
            val divider = el.querySelector("[data-testid=channels-new-divider]") ?: return@useLayoutEffect
            if (divider.offsetTop.unsafeCast<Double>() < el.scrollHeight.unsafeCast<Double>() - el.clientHeight.unsafeCast<Double>()) {
                el.scrollTop = divider.offsetTop.unsafeCast<Double>() - 24
                sticky.onScroll()
            }
        }
        // Keep the reader's place when older messages are added above.
        useLayoutEffect(messages.firstOrNull()?.id) {
            val r = restore.current ?: return@useLayoutEffect
            if (r.first == messages.firstOrNull()?.id) return@useLayoutEffect
            restore.current = null
            val el = sticky.ref.current.asDynamic() ?: return@useLayoutEffect
            el.scrollTop = el.scrollHeight.unsafeCast<Double>() - r.second
        }

        fun older() {
            val el = sticky.ref.current.asDynamic() ?: return
            restore.current = messages.firstOrNull()?.id to (el.scrollHeight.unsafeCast<Double>() - el.scrollTop.unsafeCast<Double>())
            room.loadOlder()
        }

        div {
            className = cx("channels-scroll")
            ref = sticky.ref
            onScroll = {
                sticky.onScroll()
                val el = sticky.ref.current.asDynamic()
                if (el != null && el.scrollTop.unsafeCast<Double>() < 120 && st.hasOlder && !st.loadingOlder) older()
            }
            div {
                className = cx("channels-list")
                role = role("log")
                ariaLabel = t("channels.messages", "Messages")
                asDynamic()["aria-relevant"] = "additions"
                asDynamic()["data-testid"] = "channels-list"
                if (st.hasOlder) {
                    div {
                        className = cx("channels-older")
                        if (st.loadingOlder) {
                            Spinner { small = true }
                        } else {
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                testId = "channels-older"
                                onClick = ::older
                                +t("channels.older", "Show older messages")
                            }
                        }
                    }
                } else if (messages.isNotEmpty()) {
                    div {
                        className = cx("channels-start")
                        h2 {
                            className = cx("channels-start-title")
                            +t("channels.start", "This is the start of #{name}", "name" to props.channel.name)
                        }
                        p {
                            className = cx("channels-start-sub")
                            +t(
                                "channels.start-sub",
                                "Created by {owner} · {date}",
                                "owner" to props.channel.owner.name,
                                "date" to Format.shortDate(Format.epochSeconds(props.channel.createdAt)),
                            )
                        }
                    }
                }
                if (messages.isEmpty()) {
                    EmptyState {
                        icon = IconName.Hash
                        title = t("channels.empty", "No messages yet")
                        body =
                            if (props.channel.archived) {
                                null
                            } else {
                                t("channels.empty-body", "Say hello. Mention someone with @ to let them know, or a model to get an answer.")
                            }
                    }
                }
                for (row in rows) {
                    when (row) {
                        is TimelineRow.Day -> {
                            div {
                                key = react.Key(row.key)
                                className = cx("channels-day")
                                role = role("separator")
                                span { +row.label }
                            }
                        }

                        is TimelineRow.NewDivider -> {
                            div {
                                key = react.Key(row.key)
                                className = cx("channels-new")
                                asDynamic()["data-testid"] = "channels-new-divider"
                                role = role("separator")
                                span { +t("channels.new-divider", "New") }
                            }
                        }

                        is TimelineRow.Item -> {
                            MessageItem {
                                key = react.Key(row.key)
                                message = row.message
                                channel = props.channel
                                this.room = room
                                compact = row.compact
                                inThread = false
                                pending = row.message.id in st.pending
                                failed = st.failed[row.message.id]
                                replying = replyingIn[row.message.id]
                                onOpenThread = props.onOpenThread
                            }
                        }
                    }
                }
            }
        }
        if (!sticky.atBottom) {
            div {
                className = cx("channels-jump")
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Down
                    testId = "channels-jump"
                    onClick = sticky.toBottom
                    +t("channels.jump", "Jump to latest")
                }
            }
        }
    }

private external interface TypingProps : Props {
    var names: List<String>
}

/** "Ada is typing…" (rule 17); an empty polite live region otherwise. */
private val Typing =
    FC<TypingProps>("ChannelsTyping") { props ->
        div {
            className = cx("channels-typing")
            asDynamic()["data-testid"] = "channels-typing"
            ariaLive = "polite".unsafeCast<react.dom.aria.AriaLive>()
            ChannelsLogic.typingLabel(props.names)?.let { +it }
        }
    }

private external interface ThreadPanelProps : Props {
    var room: ChannelRoom
    var state: RoomState
    var thread: ThreadState
    var channel: Channel
    var visible: Boolean
    var onClose: () -> Unit
}

/** The thread side panel: its top-level message, the replies oldest first, who is typing, and a reply composer. */
private val ThreadPanel =
    FC<ThreadPanelProps>("ChannelsThread") { props ->
        val t0 = props.thread
        val st = props.state
        val room = props.room
        val replies = t0.replies
        val last = replies.lastOrNull()
        val scrollKey = listOf(replies.size, last?.id, last?.content?.length, last?.status?.value, t0.loading).joinToString(":")
        val markSeen = { if (room.visible) room.markSeen(replies.map { it.id }) }
        val sticky = useSticky(scrollKey, markSeen)
        val canPost = st.ended == null && !props.channel.archived && !t0.gone && t0.parent?.deleted != true && t0.error == null

        useSyncEffect(last?.id, props.visible, sticky.atBottom) {
            if (props.visible && sticky.atBottom && replies.isNotEmpty()) markSeen()
            null
        }

        aside {
            className = cx("channels-thread")
            ariaLabel = t("channels.thread", "Thread")
            asDynamic()["data-testid"] = "channels-thread"
            div {
                className = cx("channels-thread-head")
                h2 {
                    className = cx("channels-thread-title")
                    +t("channels.thread", "Thread")
                    span {
                        className = cx("channels-thread-in", "truncate")
                        +" · #${props.channel.name}"
                    }
                }
                IconButton {
                    icon = IconName.Close
                    label = t("channels.close-thread", "Close thread")
                    testId = "channels-thread-close"
                    onClick = props.onClose
                }
            }
            div {
                className = cx("channels-scroll", "channels-thread-scroll")
                ref = sticky.ref
                onScroll = { sticky.onScroll() }
                when {
                    t0.error != null -> {
                        Notice {
                            kind = NoticeKind.Warn
                            +if (t0.error.status == 404) {
                                t("channels.thread-gone", "This message is no longer there.")
                            } else {
                                t0.error.text
                            }
                        }
                    }

                    t0.gone -> {
                        Notice {
                            kind = NoticeKind.Warn
                            +t("channels.thread-removed", "This thread was deleted.")
                        }
                    }

                    else -> {
                        t0.parent?.let { parent ->
                            MessageItem {
                                message = parent
                                channel = props.channel
                                this.room = room
                                compact = false
                                inThread = true
                                threadHead = true
                                pending = parent.id in st.pending
                                failed = st.failed[parent.id]
                                onOpenThread = {}
                            }
                        }
                        div {
                            className = cx("channels-thread-count")
                            role = role("separator")
                            span {
                                +if (t0.loading) {
                                    t("channels.loading-replies", "Loading replies…")
                                } else {
                                    atrium.core.i18n.plural(replies.size, "reply", "replies")
                                }
                            }
                        }
                        div {
                            className = cx("channels-list")
                            role = role("log")
                            ariaLabel = t("channels.replies", "Replies")
                            asDynamic()["aria-relevant"] = "additions"
                            asDynamic()["data-testid"] = "channels-replies"
                            var prev: ChannelMessage? = null
                            for (r in replies) {
                                val p = prev
                                val compact =
                                    p != null && p.author.type == r.author.type && p.author.id == r.author.id &&
                                        ChannelsLogic.atSeconds(r) - ChannelsLogic.atSeconds(p) < 300
                                MessageItem {
                                    key = react.Key(r.id)
                                    message = r
                                    channel = props.channel
                                    this.room = room
                                    this.compact = compact
                                    inThread = true
                                    pending = r.id in st.pending
                                    failed = st.failed[r.id]
                                    onOpenThread = {}
                                }
                                prev = r
                            }
                        }
                    }
                }
            }
            Typing {
                names = ChannelsLogic.typingLive(st.typing, t0.parentId, kotlin.js.Date.now()).map { it.name }
            }
            if (canPost) {
                div {
                    className = cx("channels-compose")
                    ChannelComposer {
                        key = react.Key("thread-${t0.parentId}")
                        label = t("channels.reply-label", "Reply in thread")
                        placeholder = t("channels.reply-ph", "Reply in thread")
                        allowAttach = true
                        autoFocus = !atrium.app.isPhone()
                        testId = "channels-thread-composer"
                        onTyping = { room.typing(t0.parentId) }
                        onSubmit = { content, files, picks ->
                            room.send(content, files, t0.parentId, picks)
                            sticky.toBottom()
                            true
                        }
                    }
                }
            }
        }
    }

package atrium.features.chatthread

import atrium.app.Backdrop
import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.auth.Session
import atrium.core.chat.MessageTree
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.seams.ChatState
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerPlacement
import atrium.core.state.useStore
import atrium.core.state.useSyncEffect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import react.FC
import react.Props
import react.ReactNode
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useLayoutEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.HTMLDivElement

/** How many messages of a long branch are drawn at first, and how many more each "show earlier" adds. */
const val THREAD_WINDOW = 60

/** Messages closer than this to the end are always laid out (the rest may skip layout while off screen). */
private const val NEAR_END = 8

/**
 * The chat page (`/` and `/c/:id`): the empty screen with the centred composer, or the thread with the composer
 * docked under it. `/?temporary=1` starts a temporary chat; `/?folder=<id>` a chat in a folder.
 */
val ChatPage =
    FC<RouteProps>("ChatThreadPage") { props ->
        val store = ThreadStore.instance
        val state = useStore(store.state)
        val extras = useStore(store.extras)
        val models = useStore(Models)
        val controller = useMemo(Unit) { ComposerController() }
        val routeId = props.params["id"]
        val temporaryQuery = props.location.query("temporary").let { it == "1" || it == "true" }
        val folder = props.location.query("folder")

        useEffect(routeId, props.location.search) {
            if (routeId == null) store.openNew(folder, temporaryQuery) else store.open(routeId)
        }
        // A new chat gets its id from the server: give it its URL. (Read the store, not this render's copy: on the
        // way from a chat to "/" the first render still shows the old chat until `open` above has reset it.)
        useEffect(state.chatId) {
            val now = store.state.value
            val id = now.chatId
            if (id != null && routeId != id && !now.temporary && !now.loading) Nav.go("/c/$id", replace = true)
        }
        useEffect(state.isEmpty, state.loading) { Backdrop.set(!state.isEmpty || state.loading) }
        val pageTitle =
            when {
                state.temporary -> t("chat-thread.temporary-title", "Temporary chat")
                state.chatId != null && state.title.isNotBlank() -> state.title
                else -> null
            }
        // The shell names pages after their route ("Chat"); a chat is named after its title. The shell may set its
        // title again whenever it re-renders, so keep ours while this page is open. The observer must go the moment
        // the title changes or the page closes (a plain React cleanup): the coroutine effects' cleanup runs a task
        // later, and two observers keeping different titles re-trigger each other in microtasks forever.
        useSyncEffect(pageTitle) {
            val wanted = pageTitle?.let { "$it · Atrium" }
            if (wanted == null) {
                null
            } else {
                val doc = browser.document
                if (doc.title != wanted) doc.title = wanted
                val keep = { _: dynamic -> if (doc.title != wanted) doc.title = wanted }
                val observer: dynamic = js("(function (f) { return new MutationObserver(f); })")(keep)
                observer.observe(doc.querySelector("title"), js("({childList: true, characterData: true, subtree: true})"))
                val disconnect: () -> Unit = { observer.disconnect() }
                disconnect
            }
        }

        val noModels = models.none { !it.isHidden }
        val config = useStore(Config)
        val suggestionModel = Models.byId(state.models.firstOrNull() ?: Models.defaultIds().firstOrNull())
        val promptSuggestions = ThreadLogic.suggestions(suggestionModel?.info?.meta?.suggestionPrompts, config?.defaultPromptSuggestions)
        val composer =
            Seams.composer.create {
                this.controller = controller
                onSend = { store.send(it) }
                onStop = { store.stop() }
                streaming = state.isStreaming
                disabled = noModels || state.loading || state.error != null
                placement = if (state.isEmpty) ComposerPlacement.Centered else ComposerPlacement.Docked
                placeholder = if (state.temporary) t("chat-thread.placeholder-temp", "Ask anything (not saved)…") else null
                extensions = Seams.composerExtensions
                autoFocus = true
            }

        when {
            state.error != null -> {
                div {
                    className = cx("chat-thread-error")
                    // The kit's empty state, with the title as the page's heading.
                    div {
                        className = cx("ui-empty")
                        asDynamic()["data-testid"] = "chat-unavailable"
                        Icon { name = IconName.Alert }
                        h1 {
                            className = cx("ui-empty-title", "chat-thread-error-title")
                            +t("chat-thread.unavailable", "Chat unavailable")
                        }
                        div {
                            className = cx("ui-empty-body")
                            +state.error
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Plus
                            testId = "chat-thread-new"
                            onClick = { Nav.go("/") }
                            +t("chat-thread.start-new", "Start a new chat")
                        }
                    }
                }
            }

            state.loading -> {
                div {
                    className = cx("chat-layout")
                    div {
                        className = cx("chat-layout-thread")
                        ariaBusy = true
                        div {
                            className = cx("chat-layout-thread-inner")
                            asDynamic()["data-testid"] = "chat-loading"
                            Skeleton { lines = 3 }
                            div { className = cx("chat-thread-gap") }
                            Skeleton { lines = 5 }
                        }
                    }
                }
            }

            state.isEmpty -> {
                EmptyChat {
                    temporary = state.temporary
                    this.noModels = noModels
                    this.composer = composer
                    suggestions = promptSuggestions
                    onSuggestion = { sg ->
                        controller.setText(sg.content)
                        browser.document.getElementById("composer-input")?.focus()
                    }
                }
            }

            else -> {
                Thread {
                    this.state = state
                    this.extras = extras
                    this.composer = composer
                }
            }
        }
    }

external interface EmptyChatProps : Props {
    var temporary: Boolean
    var noModels: Boolean
    var composer: ReactNode
    var suggestions: List<PromptSuggestion>
    var onSuggestion: (PromptSuggestion) -> Unit
}

private val EmptyChat =
    FC<EmptyChatProps>("ChatThreadEmpty") { props ->
        div {
            className = cx("chat-layout")
            div {
                className = cx("chat-layout-empty")
                asDynamic()["data-testid"] = "chat-empty"
                if (props.temporary) {
                    Icon {
                        name = IconName.Clock
                        extraClass = "chat-layout-mark"
                    }
                    h1 {
                        className = cx("chat-layout-hero", "chat-thread-hero")
                        +t("chat-thread.temporary-hero", "Temporary chat")
                    }
                    p {
                        className = cx("chat-thread-hero-sub")
                        asDynamic()["data-testid"] = "temporary-notice"
                        +t("chat-thread.temporary-sub", "Nothing you send here is saved or listed in your chats.")
                    }
                } else {
                    Icon {
                        name = IconName.Mark
                        extraClass = "chat-layout-mark"
                    }
                    h1 {
                        className = cx("chat-layout-hero")
                        +t("chat-thread.hero", "Ask anything")
                    }
                }
                if (props.noModels) {
                    div {
                        className = cx("chat-thread-hero-notice")
                        asDynamic()["data-testid"] = "no-models"
                        Notice {
                            kind = NoticeKind.Warn
                            +if (Session.user?.isAdmin == true) {
                                t("chat-thread.no-models-admin", "No models yet. Add a connection under Admin › Connections.")
                            } else {
                                t("chat-thread.no-models", "No models are available to you yet. Ask an administrator to add one.")
                            }
                        }
                    }
                }
                div {
                    className = cx("chat-layout-slot")
                    +props.composer
                }
                if (props.suggestions.isNotEmpty() && !props.noModels) {
                    div {
                        className = cx("chat-thread-suggestions")
                        role = atrium.core.ui.role("group")
                        ariaLabel = t("chat-thread.suggestions", "Suggestions")
                        asDynamic()["data-testid"] = "chat-suggestions"
                        for ((i, sg) in props.suggestions.withIndex()) {
                            button {
                                key = react.Key("s$i")
                                type = "button".unsafeCast<web.html.ButtonType>()
                                className = cx("chat-thread-suggestion")
                                asDynamic()["data-testid"] = "chat-suggestion"
                                onClick = { props.onSuggestion(sg) }
                                span {
                                    className = cx("chat-thread-suggestion-title")
                                    +sg.title
                                }
                                sg.detail?.let {
                                    span {
                                        className = cx("chat-thread-suggestion-detail")
                                        +it
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface ThreadProps : Props {
    var state: ChatState
    var extras: ThreadExtras
    var composer: ReactNode
}

private class Restore(
    val height: Double,
    val top: Double,
)

/**
 * The conversation: header (title, tags), the visible branch (the last [THREAD_WINDOW] messages first; more on
 * demand), the docked composer, and a "jump to latest" button when the reader has scrolled up. While pinned to the
 * bottom the view follows a streaming reply.
 */
private val Thread =
    FC<ThreadProps>("ChatThreadThread") { props ->
        val state = props.state
        val user = useStore(Session).user
        val scroller = useRef<HTMLDivElement>(null)
        val pinned = useRef(true)
        val touching = useRef(false)
        val (atBottom, setAtBottom) = useState(true)
        val (limit, setLimit) = useState(THREAD_WINDOW)
        val restore = useRef<Restore>(null)

        val messages = useMemo(state.history) { MessageTree.branch(state.history) }
        val hidden = (messages.size - limit).coerceAtLeast(0)
        val visible = if (hidden > 0) messages.subList(hidden, messages.size) else messages
        val last = messages.lastOrNull()
        val scrollKey =
            listOf(state.chatId, messages.size, last?.id, last?.content?.length, last?.followUps?.size, state.streaming.size)
                .joinToString(":")

        fun el(): dynamic = scroller.current.asDynamic()

        fun toBottom(smooth: Boolean) {
            val e = el() ?: return
            if (smooth) {
                val opts: dynamic = js("({})")
                opts.top = e.scrollHeight
                opts.behavior = "smooth"
                e.scrollTo(opts)
            } else {
                e.scrollTop = e.scrollHeight
            }
        }

        fun unpin() {
            pinned.current = false
            if (atBottom) setAtBottom(false)
        }

        fun showEarlier() {
            val e = el() ?: return
            restore.current = Restore(e.scrollHeight.unsafeCast<Double>(), e.scrollTop.unsafeCast<Double>())
            setLimit(limit + THREAD_WINDOW)
        }

        useEffect(state.chatId) { setLimit(THREAD_WINDOW) }
        // Follow the conversation while pinned to the bottom (new messages, streaming text).
        useLayoutEffect(scrollKey) {
            if (pinned.current == true && touching.current != true) toBottom(false)
        }
        // Sending always brings the view down and pins it.
        useLayoutEffect(props.extras.sent) {
            pinned.current = true
            setAtBottom(true)
            toBottom(false)
        }
        // Keep the reader's place when earlier messages are added above.
        useLayoutEffect(limit) {
            val r = restore.current ?: return@useLayoutEffect
            restore.current = null
            val e = el() ?: return@useLayoutEffect
            e.scrollTop = r.top + (e.scrollHeight.unsafeCast<Double>() - r.height)
        }

        val busy = state.isStreaming
        val canEdit = user?.can("chat", "edit") == true
        val canDelete = user?.can("chat", "delete_message") == true
        val canRegenerate = user?.can("chat", "regenerate_response") == true

        DeleteDialog()
        div {
            className = cx("chat-layout", "chat-thread")
            div {
                this.ref = scroller
                className = cx("chat-layout-thread")
                asDynamic()["data-testid"] = "chat-thread"
                tabIndex = 0
                ariaLabel = t("chat-thread.label", "Conversation")
                // The reader's own scrolling wins over following the reply (it happens before the scroll event).
                onWheel = { e -> if (e.deltaY < 0) unpin() }
                onTouchStart = { touching.current = true }
                onTouchEnd = { touching.current = false }
                onKeyDown = { e -> if (e.key == "PageUp" || e.key == "ArrowUp" || e.key == "Home") unpin() }
                onScroll = {
                    val e = el()
                    if (e != null) {
                        val gap = (e.scrollHeight - e.scrollTop - e.clientHeight).unsafeCast<Double>()
                        val bottom = gap < 80
                        pinned.current = bottom
                        if (bottom != atBottom) setAtBottom(bottom)
                        if (hidden > 0 && e.scrollTop.unsafeCast<Double>() < 80) showEarlier()
                    }
                }
                div {
                    className = cx("chat-layout-thread-inner")
                    ThreadHead {
                        title = state.title
                        temporary = state.temporary
                        tags = props.extras.tags
                    }
                    if (hidden > 0) {
                        div {
                            className = cx("chat-thread-earlier")
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Up
                                testId = "thread-earlier"
                                onClick = { showEarlier() }
                                +t("chat-thread.earlier", "Show earlier messages ({n})", "n" to hidden)
                            }
                        }
                    }
                    div {
                        role = atrium.core.ui.role("log")
                        ariaLabel = t("chat-thread.messages", "Messages")
                        asDynamic()["aria-live"] = "off"
                        className = cx("chat-thread-list")
                        for ((i, m) in visible.withIndex()) {
                            val sib = ThreadLogic.siblings(state.history, m.id)
                            MessageRow {
                                key = react.Key(m.id)
                                message = m
                                streaming = m.id in state.streaming
                                chatId = state.chatId
                                siblingIndex = sib.index
                                siblingCount = sib.count
                                this.busy = busy
                                this.last = m === last
                                far = i < visible.size - NEAR_END
                                this.canEdit = canEdit
                                this.canDelete = canDelete
                                this.canRegenerate = canRegenerate
                            }
                        }
                    }
                }
            }
            div {
                className = cx("chat-layout-dock")
                // Keyed: the jump button and the notice come and go above the composer, which must not mount again
                // (it would take the focus back from a reader moving through the thread with the keyboard).
                if (!atBottom) {
                    div {
                        key = react.Key("jump")
                        className = cx("chat-thread-jump")
                        IconButton {
                            icon = IconName.Down
                            label = t("chat-thread.jump", "Jump to latest")
                            testId = "thread-jump"
                            onClick = {
                                pinned.current = true
                                setAtBottom(true)
                                toBottom(true)
                            }
                        }
                    }
                }
                if (props.extras.direct && state.isStreaming) {
                    div {
                        key = react.Key("direct")
                        className = cx("chat-thread-direct")
                        asDynamic()["data-testid"] = "direct-notice"
                        role = atrium.core.ui.role("status")
                        +t("chat-thread.direct", "Live connection is down: streaming this reply over HTTP.")
                    }
                }
                div {
                    key = react.Key("composer")
                    className = cx("chat-layout-slot")
                    +props.composer
                }
            }
        }
    }

external interface ThreadHeadProps : Props {
    var title: String
    var temporary: Boolean
    var tags: List<String>
}

private val ThreadHead =
    FC<ThreadHeadProps>("ChatThreadHead") { props ->
        div {
            className = cx("chat-thread-head")
            h1 {
                className = cx("chat-thread-title")
                asDynamic()["data-testid"] = "chat-title"
                +when {
                    props.temporary -> t("chat-thread.temporary-title", "Temporary chat")
                    props.title.isBlank() -> t("chat-thread.new-title", "New chat")
                    else -> props.title
                }
            }
            if (props.temporary) {
                Tag {
                    tone = TagTone.Warn
                    icon = IconName.Clock
                    +t("chat-thread.not-saved", "not saved")
                }
            }
            for (tag in props.tags) {
                span {
                    key = react.Key(tag)
                    asDynamic()["data-testid"] = "chat-tag"
                    Tag {
                        tone = TagTone.Muted
                        icon = IconName.Tag
                        +tag
                    }
                }
            }
        }
    }

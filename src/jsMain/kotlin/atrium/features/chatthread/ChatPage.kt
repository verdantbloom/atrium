package atrium.features.chatthread

import atrium.app.Backdrop
import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.conversation.ComposerPlacement
import atrium.core.conversation.ConversationState
import atrium.core.conversation.DraftController
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.runs.CodeConsent
import atrium.core.server.ApiProblem
import atrium.core.server.ChatFeatures
import atrium.core.server.Message
import atrium.core.server.MessageProgressEvent
import atrium.core.server.MessageRole
import atrium.core.server.RunInputRequest
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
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
import atrium.core.ui.role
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

/** Messages closer than this to the end are always laid out (the rest may skip layout while off screen). */
private const val NEAR_END = 8

/**
 * The chat page (`/` and `/c/:id`): the empty screen with the centred composer, or the thread with the composer
 * docked under it. `/?temporary=1` starts a temporary chat; `/?project=<id>` a chat in a project.
 */
val ChatPage =
    FC<RouteProps>("ChatThreadPage") { props ->
        val store = ThreadStore.instance
        val state = useStore(store.state)
        val extras = useStore(store.extras)
        val catalog = useStore(ModelCatalog)
        val suggestionsList = useStore(ServerSuggestions)
        val controller = useMemo(Unit) { DraftController() }
        val routeId = props.params["id"]
        val temporaryQuery = props.location.query("temporary").let { it == "1" || it == "true" }
        val project = props.location.query("project") ?: props.location.query("folder")

        useEffect(routeId, props.location.search) {
            if (routeId == null) store.openNew(project, temporaryQuery) else store.open(routeId)
        }
        // A new chat gets its id from the server: give it its URL. (Read the store, not this render's copy: on the
        // way from a chat to "/" the first render still shows the old chat until `open` above has reset it.)
        useEffect(state.chatId) {
            val now = store.state.value
            val id = now.chatId
            if (id != null && routeId != id && !now.temporary && !now.loading) Nav.go("/c/$id", replace = true)
        }
        // `?message=<id>` (the usage panel's "by message" list): bring that message into view, then drop the parameter.
        val revealId = props.location.query("message")
        useEffect(revealId, state.chat?.id, state.loading) {
            val id = revealId ?: return@useEffect
            if (routeId == null || store.state.value.chat
                    ?.id != routeId || store.state.value.loading
            ) {
                return@useEffect
            }
            store.reveal(id)
            Nav.go("/c/$routeId", replace = true)
        }
        // The composer starts with the switches and tools last used in the chat.
        useEffect(state.chat?.id) {
            val chat = store.state.value.chat ?: return@useEffect
            if (controller.value.text.isEmpty()) {
                controller.setFeatures { chat.features ?: ChatFeatures() }
                controller.setToolIds(chat.toolIds)
            }
        }
        // A send the server refused: its text and attachments go back into the composer.
        useEffect(extras.restore) {
            val d = extras.restore ?: return@useEffect
            if (controller.value.text.isEmpty()) controller.set(d)
            store.restored()
        }
        useEffect(state.isEmpty, state.loading) { Backdrop.set(!state.isEmpty || state.loading) }
        val pageTitle =
            when {
                state.temporary -> t("chat-thread.temporary-title", "Temporary chat")
                state.chatId != null && !state.title.isNullOrBlank() -> state.title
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

        val noModels = catalog.loaded && catalog.models.none { !it.hidden }
        val firstModel = ModelCatalog.byId(state.models.firstOrNull() ?: ModelCatalog.defaultIds().firstOrNull())
        val promptSuggestions = ThreadLogic.suggestions(firstModel, suggestionsList)
        val composer =
            Seams.composerView.create {
                this.controller = controller
                onSend = { store.send(it) }
                onStop = { store.stop() }
                streaming = state.writing
                disabled = noModels || state.loading || state.error != null || extras.deleted
                placement = if (state.isEmpty) ComposerPlacement.Centered else ComposerPlacement.Docked
                placeholder =
                    when {
                        noModels -> t("chat-thread.placeholder-none", "No models available")
                        state.temporary -> t("chat-thread.placeholder-temp", "Ask anything (not saved)…")
                        else -> null
                    }
                extensions = Seams.draftExtensions
                autoFocus = true
            }

        when {
            state.error != null || extras.deleted -> {
                Unavailable {
                    problem = state.error
                    deleted = extras.deleted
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
                    problem = extras.problem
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

private external interface UnavailableProps : Props {
    var problem: ApiProblem?
    var deleted: Boolean
}

/** A chat that is not there: missing, someone else's (both 404), deleted while open, or the server failed. */
private val Unavailable =
    FC<UnavailableProps>("ChatThreadUnavailable") { props ->
        val p = props.problem
        div {
            className = cx("chat-thread-error")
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
                    +when {
                        props.deleted -> t("chat-thread.deleted", "This chat was deleted.")
                        p == null || p.isNotFound -> t("chat-thread.no-access", "This chat doesn't exist, or you don't have access to it.")
                        p.isNetwork -> t("chat-thread.offline", "Can't reach the server. Check your connection and try again.")
                        else -> p.text
                    }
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

external interface EmptyChatProps : Props {
    var temporary: Boolean
    var noModels: Boolean
    var composer: ReactNode
    var suggestions: List<PromptSuggestion>
    var onSuggestion: (PromptSuggestion) -> Unit
    var problem: ApiProblem?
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
                            +if (Auth.isAdmin) {
                                t("chat-thread.no-models-admin", "No models yet. Add a connection under Admin › Connections.")
                            } else {
                                t("chat-thread.no-models", "No models are available to you yet. Ask an administrator to add one.")
                            }
                        }
                    }
                }
                props.problem?.let { p ->
                    div {
                        className = cx("chat-thread-hero-notice")
                        ProblemNotice { problem = p }
                    }
                }
                div {
                    className = cx("chat-layout-slot")
                    +props.composer
                }
                if (props.suggestions.isNotEmpty() && !props.noModels) {
                    div {
                        className = cx("chat-thread-suggestions")
                        role = role("group")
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
    var state: ConversationState
    var extras: ThreadExtras
    var composer: ReactNode
}

private class Restore(
    val firstId: String?,
    val height: Double,
    val top: Double,
)

private val NO_WARNINGS = emptyList<atrium.core.runs.RunWarning>()
private val NO_INPUTS = emptyList<RunInputRequest>()
private val NO_MESSAGES = emptyList<atrium.core.server.Message>()

/**
 * The conversation: header (title, tags), the branch (the newest page first; older pages on demand), the docked
 * composer, and "jump to latest" when the reader scrolled up. While pinned to the bottom the view follows a reply
 * being written.
 */
private val Thread =
    FC<ThreadProps>("ChatThreadThread") { props ->
        val state = props.state
        val extras = props.extras
        val store = ThreadStore.instance
        useStore(Auth)
        val scroller = useRef<HTMLDivElement>(null)
        val pinned = useRef(true)
        val touching = useRef(false)

        // "Jump to latest" scrolls down smoothly: the positions on the way don't unpin the view.
        val jumping = useRef(false)
        val (atBottom, setAtBottom) = useState(true)
        val restore = useRef<Restore>(null)

        val messages = state.messages
        val last = messages.lastOrNull()
        val scrollKey =
            listOf(
                state.chatId,
                messages.size,
                last?.id,
                last?.content?.length,
                last?.parts?.size,
                last?.followUps?.size,
                state.writing,
            ).joinToString(":")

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
            jumping.current = false
            pinned.current = false
            if (atBottom) setAtBottom(false)
        }

        fun showEarlier() {
            val e = el() ?: return
            if (state.earlierCount == 0 || extras.loadingEarlier) return
            restore.current = Restore(messages.firstOrNull()?.id, e.scrollHeight.unsafeCast<Double>(), e.scrollTop.unsafeCast<Double>())
            store.loadEarlier()
        }

        // Follow the conversation while pinned to the bottom (new messages, streaming text).
        useLayoutEffect(scrollKey) {
            if (pinned.current == true && touching.current != true) toBottom(false)
        }
        // Sending always brings the view down and pins it.
        useLayoutEffect(extras.sent) {
            pinned.current = true
            setAtBottom(true)
            toBottom(false)
        }
        // A message asked for by `?message=`: scroll it into view and mark it for a moment.
        useEffect(extras.revealSeq) {
            val id = extras.reveal ?: return@useEffect
            val e = el() ?: return@useEffect
            val target = e.querySelector("[data-message-id=\"$id\"]") ?: return@useEffect
            unpin()
            val opts: dynamic = js("({})")
            opts.block = "center"
            target.scrollIntoView(opts)
            target.classList.add("chat-thread-msg--found")
            kotlinx.coroutines.delay(2400)
            target.classList.remove("chat-thread-msg--found")
        }
        // Keep the reader's place when earlier messages are added above.
        useLayoutEffect(messages.firstOrNull()?.id) {
            val r = restore.current ?: return@useLayoutEffect
            if (r.firstId == messages.firstOrNull()?.id) return@useLayoutEffect
            restore.current = null
            val e = el() ?: return@useLayoutEffect
            e.scrollTop = r.top + (e.scrollHeight.unsafeCast<Double>() - r.height)
        }

        val busy = state.writing
        val rights =
            Rights(
                edit = Auth.can("chat.edit"),
                delete = Auth.can("chat.delete_message"),
                regenerate = Auth.can("chat.regenerate"),
                continueReply = Auth.can("chat.continue"),
            )
        val streamingIds = state.writingIds
        val drafts = state.argumentDrafts
        val codeQuestions = useStore(CodeConsent)
        val inputs = state.pendingInputs.filter { it.kind == "tool_confirmation" || (it.kind == "browser_code" && it.id in codeQuestions) }
        val warnings =
            state.runs.values
                .flatMap { r ->
                    r.warnings.entries
                }.groupBy({ it.key }, { it.value })
                .mapValues { it.value.flatten() }
        val progressEvents = state.runs.values.fold(emptyMap<String, MessageProgressEvent>()) { acc, r -> acc + r.progress }

        val contextState = useStore(ContextStore)
        val mark = summaryMark(state, contextState, busy)
        val currency = state.chat?.usageSummary?.currency
        val summariesOn = state.chat?.contextSummaryEnabled ?: true

        DeleteDialog()
        SummaryDialogHost()
        div {
            className = cx("chat-layout", "chat-thread")
            div {
                this.ref = scroller
                className = cx("chat-layout-thread")
                asDynamic()["data-testid"] = "chat-thread"
                tabIndex = 0
                role = role("region")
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
                        // Following stays on near the bottom, but comes back only at the very bottom: the first
                        // scroll events of a smooth scroll up are still close to it and must not pin the view again.
                        if (jumping.current == true && gap < 80) jumping.current = false
                        val bottom = jumping.current == true || if (pinned.current == true) gap < 80 else gap < 4
                        pinned.current = bottom
                        if (bottom != atBottom) setAtBottom(bottom)
                        if (state.earlierCount > 0 && e.scrollTop.unsafeCast<Double>() < 80) showEarlier()
                    }
                }
                div {
                    className = cx("chat-layout-thread-inner")
                    ThreadHead {
                        title = state.title
                        temporary = state.temporary
                        tags = state.chat?.tags.orEmpty()
                    }
                    if (state.earlierCount > 0) {
                        div {
                            className = cx("chat-thread-earlier")
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Up
                                loading = extras.loadingEarlier
                                testId = "thread-earlier"
                                onClick = { showEarlier() }
                                +t("chat-thread.earlier", "Show earlier messages ({n})", "n" to state.earlierCount)
                            }
                        }
                    }
                    div {
                        role = role("log")
                        ariaLabel = t("chat-thread.messages", "Messages")
                        asDynamic()["aria-live"] = "off"
                        className = cx("chat-thread-list")
                        for ((i, m) in messages.withIndex()) {
                            val streaming = m.id in streamingIds
                            val compare = ThreadLogic.compareGroup(state, extras.known, m)
                            MessageRow {
                                key = react.Key(m.id)
                                message = m
                                this.streaming = streaming || compare.any { it.id in streamingIds }
                                chatId = state.chatId
                                versions = state.siblings[m.id] ?: listOf(m.id)
                                this.busy = busy
                                this.last = m === last
                                far = i < messages.size - NEAR_END
                                this.rights = rights
                                temporary = state.temporary
                                interrupted = ThreadLogic.interrupted(m, state)
                                argumentDrafts = if (streaming || compare.isNotEmpty()) drafts else null
                                this.progress = progressEvents[m.id]
                                this.inputs =
                                    inputs.filter { r -> r.messageId == m.id || compare.any { it.id == r.messageId } }.ifEmpty { NO_INPUTS }
                                this.warnings = (warnings[m.id] ?: NO_WARNINGS)
                                this.compare = compare.ifEmpty { NO_MESSAGES }
                                this.currency = currency
                                this.summariesOn = summariesOn
                            }
                            if (mark != null && mark.coversUpTo == m.id && m !== last) {
                                SummaryDivider {
                                    key = react.Key("summary-${m.id}")
                                    this.mark = mark
                                }
                            }
                        }
                        if (last?.role == MessageRole.User && busy && !state.runs.values.any { r -> r.userMessage?.id == last.id }) {
                            // Sent, the run has not answered yet.
                            div {
                                className = cx("chat-thread-msg", "chat-thread-msg--ai", "chat-thread-waiting")
                                asDynamic()["data-testid"] = "message-pending"
                                span { className = cx("chat-thread-dot") }
                                span { className = cx("chat-thread-dot") }
                                span { className = cx("chat-thread-dot") }
                                span {
                                    className = cx("sr-only")
                                    +t("chat-thread.thinking", "Waiting for the reply")
                                }
                            }
                        }
                    }
                    if (state.reconnecting) {
                        div {
                            className = cx("chat-thread-reconnecting")
                            role = role("status")
                            asDynamic()["data-testid"] = "thread-reconnecting"
                            +t("chat-thread.reconnecting", "Connection lost. Reconnecting to the reply…")
                        }
                    }
                    extras.problem?.let { p ->
                        div {
                            className = cx("chat-thread-problem")
                            ProblemNotice { problem = p }
                        }
                    }
                }
            }
            div {
                className = cx("chat-layout-dock")
                // Keyed: the jump button comes and goes above the composer, which must not mount again (it would take
                // the focus back from a reader moving through the thread with the keyboard).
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
                                jumping.current = true
                                setAtBottom(true)
                                toBottom(true)
                            }
                        }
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

private external interface ProblemNoticeProps : Props {
    var problem: ApiProblem
}

/** Something the user did failed: what happened, and a way to dismiss it. */
private val ProblemNotice =
    FC<ProblemNoticeProps>("ChatThreadProblem") { props ->
        val p = props.problem
        div {
            className = cx("chat-thread-problem-row")
            asDynamic()["data-testid"] = "thread-problem"
            asDynamic()["data-code"] = p.code
            Notice {
                kind = NoticeKind.Error
                +problemText(p)
            }
            IconButton {
                icon = IconName.Close
                label = t("chat-thread.dismiss", "Dismiss")
                size = ButtonSize.Sm
                onClick = { ThreadStore.instance.dismissProblem() }
            }
        }
    }

/** A refused action in plain words. */
fun problemText(p: ApiProblem): String =
    when {
        p.code == "runs.already_running" -> {
            t("chat-thread.problem.running", "A reply is still being written here. Wait for it, or stop it.")
        }

        p.code == "chats.archived" -> {
            t("chat-thread.problem.archived", "This chat is archived. Restore it to continue.")
        }

        p.code == ApiProblem.RATE_LIMITED -> {
            t("chat-thread.problem.rate", "Too many replies at once. Try again in a few seconds.")
        }

        p.code == "chats.run_in_progress" -> {
            t("chat-thread.problem.in-progress", "Wait until the reply is finished, or stop it first.")
        }

        p.status == 403 && p.permission != null -> {
            t(
                "chat-thread.problem.permission",
                "You don't have permission to do this ({key}).",
                "key" to p.permission,
            )
        }

        p.isNetwork -> {
            t("chat-thread.offline", "Can't reach the server. Check your connection and try again.")
        }

        else -> {
            p.text
        }
    }

external interface ThreadHeadProps : Props {
    var title: String?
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
                    props.title.isNullOrBlank() -> t("chat-thread.new-title", "New chat")
                    else -> props.title.orEmpty()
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

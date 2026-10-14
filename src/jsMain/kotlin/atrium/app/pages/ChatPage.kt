package atrium.app.pages

import atrium.app.ChatLayout
import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.conversation.ConversationState
import atrium.core.conversation.DefaultMessageView
import atrium.core.conversation.DraftController
import atrium.core.nav.Nav
import atrium.core.seams.ComposerPlacement
import atrium.core.seams.MessageImage
import atrium.core.server.FilePart
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useMemo

/**
 * The shell's plain chat page (`/` and `/c/:id`) on the conversation seams ([Seams.conversationStore],
 * [Seams.composerView], [Seams.messageView]), used until the `chat-thread` feature provides its own. A new chat moves
 * to `/c/<id>` once the server created it.
 */
val DefaultChatPage =
    FC<RouteProps>("DefaultChatPage") { props ->
        val store = Seams.conversationStore
        val state = useStore(store.state)
        val catalog = useStore(ModelCatalog)
        val routeId = props.params["id"]
        val draft = useMemo(routeId ?: "new") { DraftController() }
        useEffect(routeId) { store.open(routeId) }
        useEffect(state.chatId, routeId) {
            val id = state.chatId
            if (routeId == null && id != null && !state.temporary) Nav.go("/c/$id", replace = true)
        }
        val composer =
            Seams.composerView.create {
                controller = draft
                onSend = { d -> store.send(d) }
                onStop = { store.stop() }
                streaming = state.isStreaming
                disabled = catalog.loaded && catalog.models.isEmpty()
                placement = if (state.isEmpty) ComposerPlacement.Centered else ComposerPlacement.Docked
                placeholder = if (catalog.loaded && catalog.models.isEmpty()) "No models available" else null
                autoFocus = true
                extensions = Seams.draftExtensions
            }
        if (state.error?.isNotFound == true && state.isEmpty && routeId != null) {
            div {
                className = cx("ui-page")
                EmptyState {
                    icon = IconName.Alert
                    title = "Chat unavailable"
                    body = "This chat does not exist or was deleted."
                    heading = 1
                    Button {
                        variant = ButtonVariant.Primary
                        icon = IconName.Plus
                        onClick = { Nav.go("/") }
                        +"New chat"
                    }
                }
            }
            return@FC
        }
        if (state.loading && state.isEmpty) {
            div {
                className = cx("chat-layout-thread-inner")
                Skeleton { lines = 4 }
            }
            return@FC
        }
        ChatLayout {
            empty = state.isEmpty
            this.composer = composer
            scrollKey = state.messages.lastOrNull()?.let { it.id + it.content.length + it.parts.size }
            if (!state.isEmpty) {
                h1 {
                    className = cx("sr-only")
                    +(state.title?.ifEmpty { null } ?: "Chat")
                }
            }
            for (m in state.messages) {
                ThreadMessage {
                    key = react.Key(m.id)
                    message = m
                    conversation = state
                }
            }
            for (input in state.pendingInputs.filter { it.kind == "tool_confirmation" }) {
                div {
                    key = react.Key(input.id)
                    className = cx("seam-input")
                    Notice {
                        kind = NoticeKind.Warn
                        +input.prompt
                    }
                    div {
                        className = cx("row")
                        Button {
                            size = ButtonSize.Sm
                            variant = ButtonVariant.Primary
                            onClick = { store.answer(input, approve = true) }
                            +"Allow"
                        }
                        Button {
                            size = ButtonSize.Sm
                            onClick = { store.answer(input, approve = false) }
                            +"Deny"
                        }
                    }
                }
            }
            if (state.reconnecting) {
                div {
                    className = cx("seam-msg-status")
                    role = atrium.core.ui.role("status")
                    +"Reconnecting…"
                }
            }
            state.error?.let { e ->
                Notice {
                    kind = NoticeKind.Error
                    +e.text
                }
            }
        }
    }

private external interface ThreadMessageProps : Props {
    var message: Message
    var conversation: ConversationState
}

private val ThreadMessage =
    FC<ThreadMessageProps>("ThreadMessage") { props ->
        val m = props.message
        val s = props.conversation
        if (m.role == MessageRole.User) {
            div {
                className = cx("seam-msg-user")
                asDynamic()["data-testid"] = "message-user"
                +m.content
            }
        } else {
            div {
                className = cx("seam-msg-ai")
                asDynamic()["data-testid"] = "message-assistant"
                asDynamic()["data-status"] = m.status.value
                div {
                    className = cx("seam-msg-meta")
                    span { +(m.modelName ?: ModelCatalog.byId(m.model)?.name ?: m.model ?: "Assistant") }
                    val versions = s.siblings[m.id].orEmpty()
                    if (versions.size > 1) span { +" · ${versions.indexOf(m.id) + 1}/${versions.size}" }
                }
                Seams.messageView {
                    message = m
                    streaming = m.id in s.streamingIds
                    chatId = s.chatId
                    argumentDrafts = s.argumentDrafts
                }
                // The default message view draws no files: show the reply's images through the images seam.
                val imagesView = Seams.replyImages
                if (Seams.messageView === DefaultMessageView && imagesView != null) {
                    val images =
                        m.parts
                            .filterIsInstance<FilePart>()
                            .filter { it.file.mediaType.startsWith("image/") }
                            .map { MessageImage(it.file.contentUrl, it.file.name, it.file.id) }
                    if (images.isNotEmpty()) {
                        imagesView {
                            this.images = images
                            message = m
                        }
                    }
                }
            }
        }
    }

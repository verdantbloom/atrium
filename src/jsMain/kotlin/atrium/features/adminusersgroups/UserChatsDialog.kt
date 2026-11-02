package atrium.features.adminusersgroups

import atrium.app.Seams
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.server.ChatThreadMessage
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.Server
import atrium.core.server.User
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.article
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

/** Rows per page of `GET /users/{id}/chats`. */
private const val CHAT_PAGE = 50

/** Messages per page of a chat's branch. */
private const val THREAD_PAGE = 100

external interface UserChatsDialogProps : Props {
    /** Whose chats; null = closed. */
    var user: User?
    var onClose: () -> Unit
}

/**
 * An admin reads a user's chats for support (`GET /users/{id}/chats`, `GET /users/{id}/chats/{chatId}/thread`;
 * read-only and audited; only while the server allows it, feature `admin_chat_access`).
 */
val UserChatsDialog =
    FC<UserChatsDialogProps>("AdminUserChatsDialog") { props ->
        val u = props.user ?: return@FC
        UserChatsBody {
            key = react.Key(u.id)
            user = u
            onClose = props.onClose
        }
    }

private external interface UserChatsBodyProps : Props {
    var user: User
    var onClose: () -> Unit
}

private val UserChatsBody =
    FC<UserChatsBodyProps>("AdminUserChatsBody") { props ->
        val u = props.user
        val (text, setText) = useState("")
        val (rows, setRows) = useState<List<ChatSummary>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (openChat, setOpenChat) = useState<ChatSummary?>(null)
        val q = UserPaging.query(text)

        useEffect(q) {
            if (q != null) delay(250)
            try {
                val first = Server.chats.listUserChats(u.id, limit = CHAT_PAGE, q = q, sort = "-updatedAt")
                setRows(first.items)
                setCursor(first.nextCursor)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
                setRows(emptyList())
            }
        }

        fun more() {
            val c = cursor ?: return
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = Server.chats.listUserChats(u.id, cursor = c, limit = CHAT_PAGE, q = q, sort = "-updatedAt")
                    setRows { prev -> (prev.orEmpty() + next.items).distinctBy { it.id } }
                    setCursor(next.nextCursor)
                } catch (e: ApiProblem) {
                    setError(e.text)
                }
                setLoadingMore(false)
            }
        }

        Modal {
            open = true
            wide = true
            title = t("admin-users-groups.chats-title", "Chats of {name}", "name" to u.name)
            onClose = props.onClose
            testId = "aug-chats-dialog"
            val chat = openChat
            if (chat != null) {
                ChatTranscript {
                    key = react.Key(chat.id)
                    userId = u.id
                    this.chat = chat
                    onBack = { setOpenChat(null) }
                }
            } else {
                p {
                    className = cx("admin-users-groups-dialog-note")
                    Icon {
                        name = IconName.Eye
                        size = 14
                    }
                    span {
                        +t(
                            "admin-users-groups.chats-note",
                            "Read-only, and every look is recorded in the audit log. Archived chats are included.",
                        )
                    }
                }
                div {
                    className = cx("admin-users-groups-chats-search")
                    TextField {
                        label = t("admin-users-groups.chats-search", "Search chat titles")
                        hideLabel = true
                        type = "search"
                        placeholder = t("admin-users-groups.chats-search-placeholder", "Search titles…")
                        value = text
                        onChange = { setText(it) }
                        autoComplete = "off"
                        inputId = "aug-chats-search"
                    }
                }
                when {
                    error != null -> {
                        Notice {
                            kind = NoticeKind.Error
                            +t("admin-users-groups.chats-failed", "Couldn't load chats: {error}", "error" to error)
                        }
                    }

                    rows == null -> {
                        Skeleton { lines = 5 }
                    }

                    rows.isEmpty() -> {
                        EmptyState {
                            icon = IconName.Prompt
                            title =
                                if (q == null) {
                                    t("admin-users-groups.no-chats", "No chats yet")
                                } else {
                                    t("admin-users-groups.no-chats-match", "No chats match")
                                }
                        }
                    }

                    else -> {
                        ul {
                            className = cx("admin-users-groups-chat-list")
                            asDynamic()["data-testid"] = "aug-chat-list"
                            for (c in rows) {
                                li {
                                    key = react.Key(c.id)
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("admin-users-groups-chat-row")
                                        asDynamic()["data-testid"] = "aug-chat-row"
                                        onClick = { setOpenChat(c) }
                                        span {
                                            className = cx("admin-users-groups-chat-title", "truncate")
                                            +(c.title?.takeIf { it.isNotBlank() } ?: t("admin-users-groups.untitled", "Untitled chat"))
                                        }
                                        if (c.archived) {
                                            Tag {
                                                tone = TagTone.Muted
                                                icon = IconName.Archive
                                                +t("admin-users-groups.archived", "Archived")
                                            }
                                        }
                                        val at = Format.epochSeconds(c.updatedAt)
                                        span {
                                            className = cx("admin-users-groups-chat-age")
                                            title = Format.dateTime(at)
                                            +Format.age(at)
                                        }
                                    }
                                }
                            }
                        }
                        if (cursor != null) {
                            div {
                                className = cx("admin-users-groups-more-row")
                                Button {
                                    variant = ButtonVariant.Secondary
                                    size = ButtonSize.Sm
                                    loading = loadingMore
                                    onClick = { more() }
                                    +t("admin-users-groups.more", "Show more")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface ChatTranscriptProps : Props {
    var userId: String
    var chat: ChatSummary
    var onBack: () -> Unit
}

/** A thread message as the message view seam takes it (the tree links are not needed here). */
private fun ChatThreadMessage.forView(): Message =
    Message(
        id = id,
        chatId = chatId,
        parentId = parentId,
        role = role,
        content = content,
        parts = parts,
        attachments = attachments,
        model = model,
        modelName = modelName,
        arena = arena,
        status = status,
        finishReason = finishReason,
        error = error,
        citations = citations,
        statusSteps = statusSteps,
        usage = usage,
        followUps = followUps,
        rating = rating,
        runId = runId,
        edited = edited,
        createdAt = createdAt,
        updatedAt = updatedAt,
        completedAt = completedAt,
    )

/** One chat, read-only: the branch its owner last had on screen, newest page first, "Show earlier" above. */
private val ChatTranscript =
    FC<ChatTranscriptProps>("AdminChatTranscript") { props ->
        val (messages, setMessages) = useState<List<ChatThreadMessage>?>(null)
        val (earlier, setEarlier) = useState(0)
        val (leafId, setLeafId) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        val (loadingEarlier, setLoadingEarlier) = useState(false)
        useEffect(props.chat.id) {
            try {
                val thread = Server.chats.getUserChatThread(props.userId, props.chat.id, limit = THREAD_PAGE)
                setMessages(thread.items)
                setEarlier(thread.earlierCount)
                setLeafId(thread.leafId)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        fun showEarlier() {
            val first = messages?.firstOrNull() ?: return
            setLoadingEarlier(true)
            AppScope.launch {
                try {
                    val page =
                        Server.chats.getUserChatThread(
                            props.userId,
                            props.chat.id,
                            leafId = leafId,
                            before = first.id,
                            limit = THREAD_PAGE,
                        )
                    setMessages { prev -> (page.items + prev.orEmpty()).distinctBy { it.id } }
                    setEarlier(page.earlierCount)
                } catch (e: ApiProblem) {
                    setError(e.text)
                }
                setLoadingEarlier(false)
            }
        }

        div {
            className = cx("admin-users-groups-transcript-head")
            Button {
                variant = ButtonVariant.Ghost
                size = ButtonSize.Sm
                icon = IconName.ArrowLeft
                testId = "aug-chat-back"
                onClick = props.onBack
                +t("admin-users-groups.back-to-chats", "All chats")
            }
        }
        h3 {
            className = cx("admin-users-groups-transcript-title")
            +(props.chat.title?.takeIf { it.isNotBlank() } ?: t("admin-users-groups.untitled", "Untitled chat"))
        }
        when {
            error != null -> {
                Notice {
                    kind = NoticeKind.Error
                    +t("admin-users-groups.chat-failed", "Couldn't open this chat: {error}", "error" to error)
                }
            }

            messages == null -> {
                Skeleton { lines = 6 }
            }

            else -> {
                p {
                    className = cx("admin-users-groups-transcript-meta")
                    +listOfNotNull(
                        plural(props.chat.messageCount, "message", "messages"),
                        Format.dateTime(Format.epochSeconds(props.chat.updatedAt)),
                    ).joinToString(" · ")
                }
                if (messages.isEmpty()) {
                    p {
                        className = cx("admin-users-groups-transcript-meta")
                        +t("admin-users-groups.chat-empty", "This chat has no messages.")
                    }
                }
                if (earlier > 0) {
                    div {
                        className = cx("admin-users-groups-more-row")
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = loadingEarlier
                            onClick = { showEarlier() }
                            +t("admin-users-groups.earlier", "Show {n} earlier", "n" to plural(earlier, "message", "messages"))
                        }
                    }
                }
                article {
                    className = cx("admin-users-groups-transcript")
                    ariaLabel = t("admin-users-groups.conversation", "Conversation")
                    asDynamic()["data-testid"] = "aug-transcript"
                    for (m in messages) {
                        if (m.role == MessageRole.User) {
                            div {
                                key = react.Key(m.id)
                                className = cx("admin-users-groups-msg-user")
                                asDynamic()["data-testid"] = "aug-msg-user"
                                span {
                                    className = cx("sr-only")
                                    +t("admin-users-groups.they-asked", "They asked: ")
                                }
                                +m.content
                            }
                        } else {
                            div {
                                key = react.Key(m.id)
                                className = cx("admin-users-groups-msg-ai")
                                asDynamic()["data-testid"] = "aug-msg-assistant"
                                Seams.messageView {
                                    message = m.forView()
                                    streaming = false
                                    chatId = null
                                    argumentDrafts = null
                                    progress = null
                                }
                                m.modelName?.takeIf { it.isNotBlank() }?.let { name ->
                                    p {
                                        className = cx("admin-users-groups-msg-meta")
                                        +name
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

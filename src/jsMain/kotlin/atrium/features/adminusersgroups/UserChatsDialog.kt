package atrium.features.adminusersgroups

import atrium.app.Seams
import atrium.core.api.ApiError
import atrium.core.api.Chat
import atrium.core.chat.MessageTree
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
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

/** Rows per page of `GET /api/v1/chats/list/user/{id}`. */
private const val CHAT_PAGE = 60

external interface UserChatsDialogProps : Props {
    /** Whose chats; null = closed. */
    var user: AdminUser?
    var onClose: () -> Unit
}

/** An admin reads a user's chats (when the server allows admin chat access): a searchable list, then a read-only thread. */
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
    var user: AdminUser
    var onClose: () -> Unit
}

private val UserChatsBody =
    FC<UserChatsBodyProps>("AdminUserChatsBody") { props ->
        val u = props.user
        val (query, setQuery) = useState("")
        val (rows, setRows) = useState<List<UserChat>?>(null)
        val (page, setPage) = useState(1)
        val (hasMore, setHasMore) = useState(false)
        val (loadingMore, setLoadingMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (openChat, setOpenChat) = useState<UserChat?>(null)

        useEffect(query) {
            if (query.isNotBlank()) delay(250)
            try {
                val first = AdminApi.userChats(u.id, query, 1)
                setRows(first)
                setPage(1)
                setHasMore(first.size >= CHAT_PAGE)
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
                setRows(emptyList())
            }
        }

        fun more() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = AdminApi.userChats(u.id, query, page + 1)
                    setRows { prev -> (prev.orEmpty() + next).distinctBy { it.id } }
                    setPage(page + 1)
                    setHasMore(next.size >= CHAT_PAGE)
                } catch (e: ApiError) {
                    setError(e.detail)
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
                        +t("admin-users-groups.chats-note", "Read-only. Archived chats are included.")
                    }
                }
                div {
                    className = cx("admin-users-groups-chats-search")
                    TextField {
                        label = t("admin-users-groups.chats-search", "Search chat titles")
                        hideLabel = true
                        type = "search"
                        placeholder = t("admin-users-groups.chats-search-placeholder", "Search titles…")
                        value = query
                        onChange = { setQuery(it) }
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
                                if (query.isBlank()) {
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
                                        type = "button".unsafeCast<web.html.ButtonType>()
                                        className = cx("admin-users-groups-chat-row")
                                        asDynamic()["data-testid"] = "aug-chat-row"
                                        onClick = { setOpenChat(c) }
                                        span {
                                            className = cx("admin-users-groups-chat-title", "truncate")
                                            +c.title.ifBlank { t("admin-users-groups.untitled", "Untitled chat") }
                                        }
                                        if (c.archived) {
                                            Tag {
                                                tone = TagTone.Muted
                                                icon = IconName.Archive
                                                +t("admin-users-groups.archived", "Archived")
                                            }
                                        }
                                        span {
                                            className = cx("admin-users-groups-chat-age")
                                            title = Format.dateTime(c.updatedAt)
                                            +Format.age(c.updatedAt)
                                        }
                                    }
                                }
                            }
                        }
                        if (hasMore) {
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
    var chat: UserChat
    var onBack: () -> Unit
}

/** One chat, read-only: the branch on screen when its owner last looked at it. */
private val ChatTranscript =
    FC<ChatTranscriptProps>("AdminChatTranscript") { props ->
        val (full, setFull) = useState<Chat?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(props.chat.id) {
            try {
                setFull(AdminApi.chat(props.chat.id))
            } catch (e: ApiError) {
                setError(e.detail)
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
            +props.chat.title.ifBlank { t("admin-users-groups.untitled", "Untitled chat") }
        }
        when {
            error != null -> {
                Notice {
                    kind = NoticeKind.Error
                    +t("admin-users-groups.chat-failed", "Couldn't open this chat: {error}", "error" to error)
                }
            }

            full == null -> {
                Skeleton { lines = 6 }
            }

            else -> {
                val history = full.chat.history
                val messages = MessageTree.branch(history, history.currentId ?: full.currentMessageId)
                p {
                    className = cx("admin-users-groups-transcript-meta")
                    +listOfNotNull(
                        plural(messages.size, "message", "messages"),
                        full.chat.models
                            .joinToString(", ")
                            .takeIf { it.isNotEmpty() },
                        Format.dateTime(full.updatedAt).takeIf { full.updatedAt > 0 },
                    ).joinToString(" · ")
                }
                if (messages.isEmpty()) {
                    p {
                        className = cx("admin-users-groups-transcript-meta")
                        +t("admin-users-groups.chat-empty", "This chat has no messages.")
                    }
                }
                article {
                    className = cx("admin-users-groups-transcript")
                    ariaLabel = t("admin-users-groups.conversation", "Conversation")
                    asDynamic()["data-testid"] = "aug-transcript"
                    for (m in messages) {
                        if (m.isUser) {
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
                                Seams.messageRenderer {
                                    message = m
                                    streaming = false
                                    chatId = null
                                }
                                (m.modelName ?: m.model)?.takeIf { it.isNotBlank() }?.let { name ->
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

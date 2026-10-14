package atrium.features.share

import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.conversation.ConversationSignals
import atrium.core.format.Format
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Message
import atrium.core.server.MessageRole
import atrium.core.server.Server
import atrium.core.server.SharedChat
import atrium.core.session.Auth
import atrium.core.session.AuthStatus
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Skeleton
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.article
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.footer
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.header
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

/** The load result of a shared page. */
private sealed interface Loaded {
    data class Ok(
        val chat: SharedChat,
    ) : Loaded

    data class Failed(
        val problem: ShareLogic.Problem,
        val detail: String,
    ) : Loaded
}

/**
 * `/s/<token>`: the read-only snapshot behind a link (`GET /shared/{token}`). Public: it works signed out when the
 * link is open to anyone; otherwise it asks to sign in. Readers who may continue get a copy in their own chats.
 */
val SharedChatPage =
    FC<RouteProps>("SharedChatPage") { props ->
        val token = props.params["token"].orEmpty()
        val auth = useStore(Auth)
        val signedIn = auth.status == AuthStatus.SignedIn
        val settled = auth.status != AuthStatus.Unknown
        val (loaded, setLoaded) = useState<Loaded?>(null)
        val (attempt, setAttempt) = useState(0)

        useEffect(token, signedIn, settled, attempt) {
            if (!settled) return@useEffect
            setLoaded(null)
            try {
                val chat = Server.sharing.getSharedChat(token)
                setLoaded(Loaded.Ok(chat))
                browser.document.title = "${ShareLogic.titleOf(chat.title)} · Atrium"
            } catch (e: ApiProblem) {
                setLoaded(Loaded.Failed(ShareLogic.problemOf(e), e.text))
            }
        }

        val ok = loaded as? Loaded.Ok
        div {
            className = cx("share-page")
            asDynamic()["data-testid"] = "share-page"
            SharedHeader {
                this.token = token
                chat = ok?.chat
            }
            div {
                className = cx("share-page-body")
                when (loaded) {
                    null -> {
                        div {
                            className = cx("share-page-loading")
                            Skeleton { lines = 8 }
                        }
                    }

                    is Loaded.Failed -> {
                        ProblemCard {
                            problem = loaded.problem
                            detail = loaded.detail
                            this.token = token
                            onRetry = { setAttempt(attempt + 1) }
                        }
                    }

                    is Loaded.Ok -> {
                        Transcript { chat = loaded.chat }
                        div {
                            className = cx("share-page-end")
                            ContinueButton {
                                this.token = token
                                chat = loaded.chat
                                placement = "end"
                            }
                        }
                    }
                }
            }
        }
    }

private external interface SharedHeaderProps : Props {
    var token: String
    var chat: SharedChat?
}

/** Atrium's header on the shared page: the brand, and the continue / sign-in action. */
private val SharedHeader =
    FC<SharedHeaderProps>("SharedHeader") { props ->
        val signedIn = useStore(Auth).status == AuthStatus.SignedIn
        val chat = props.chat
        header {
            className = cx("share-page-head")
            Link {
                to = "/"
                className = cx("share-brand")
                ariaLabel = "Atrium home"
                Icon { name = IconName.Mark }
                span { +"Atrium" }
            }
            span { className = cx("spacer") }
            if (chat != null) {
                ContinueButton {
                    token = props.token
                    this.chat = chat
                    placement = "head"
                }
            } else if (!signedIn) {
                Link {
                    to = signInPath(props.token)
                    className = cx("ui-btn", "ui-btn--ghost", "ui-btn--sm")
                    testId = "share-sign-in"
                    +"Sign in"
                }
            }
        }
    }

private fun signInPath(token: String) = "/auth?redirect=" + encodeURIComponent("/s/$token")

private external interface ContinueButtonProps : Props {
    var token: String
    var chat: SharedChat

    /** `head` (compact, in the header) or `end` (under the conversation, with an explanation). */
    var placement: String
}

/** "Continue this chat": copy it into your chats and open the copy; signed out, a link to sign in first. */
private val ContinueButton =
    FC<ContinueButtonProps>("ShareContinueButton") { props ->
        val auth = useStore(Auth)
        val (busy, setBusy) = useState(false)
        val end = props.placement == "end"
        if (auth.status != AuthStatus.SignedIn || auth.me == null) {
            if (end) {
                p {
                    className = cx("share-meta")
                    +"Sign in to continue this conversation in your own chats."
                }
            }
            Link {
                to = signInPath(props.token)
                className = cx("ui-btn", if (end) "ui-btn--primary" else "ui-btn--ghost", "ui-btn--sm".takeUnless { end })
                testId = if (end) "share-sign-in-continue" else "share-sign-in"
                +(if (end) "Sign in to continue" else "Sign in")
            }
            return@FC
        }
        val allowed = props.chat.canContinue && !Auth.can("chat.temporary_enforced")
        if (end) {
            p {
                className = cx("share-meta")
                +(
                    if (allowed) {
                        "Continue makes a copy in your chats. The original stays as it is."
                    } else {
                        "Copying chats into your account is turned off for you."
                    }
                )
            }
        }
        if (!allowed && !end) return@FC
        Button {
            variant = if (end) ButtonVariant.Primary else ButtonVariant.Secondary
            size = if (end) null else ButtonSize.Sm
            icon = IconName.Prompt
            disabled = !allowed
            loading = busy
            testId = if (end) "share-continue" else "share-continue-head"
            onClick = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            val copy = Server.sharing.continueSharedChat(props.token)
                            ConversationSignals.bump()
                            Toasts.show("Copied to your chats", ToastKind.Ok)
                            Nav.go("/c/${copy.id}")
                        } catch (e: ApiProblem) {
                            Toasts.show(
                                if (e.permission ==
                                    "chat.temporary_enforced"
                                ) {
                                    "Your chats are temporary, so this one can't be copied."
                                } else {
                                    e.text
                                },
                                ToastKind.Error,
                            )
                            setBusy(false)
                        }
                    }
                }
            }
            +"Continue this chat"
        }
    }

private external interface TranscriptProps : Props {
    var chat: SharedChat
}

/** The conversation, read-only: user turns as bubbles, replies through the message view. */
private val Transcript =
    FC<TranscriptProps>("ShareTranscript") { props ->
        val chat = props.chat
        val messages = chat.messages.filter { it.role != MessageRole.System }
        div {
            className = cx("share-page-intro")
            h1 {
                className = cx("share-page-title")
                asDynamic()["data-testid"] = "share-title"
                +ShareLogic.titleOf(chat.title)
            }
            p {
                className = cx("share-meta")
                asDynamic()["data-testid"] = "share-page-meta"
                val parts =
                    listOfNotNull(
                        chat.owner?.let { "Shared by ${it.name}" },
                        "Snapshot ${Format.dateTime(Format.epochSeconds(chat.snapshotAt))}",
                        if (chat.messageCount == 1) "1 message" else "${chat.messageCount} messages",
                        chat.models.joinToString(", ").takeIf { it.isNotEmpty() },
                    )
                +parts.joinToString(" · ")
            }
            p {
                className = cx("share-readonly")
                Icon {
                    name = IconName.Eye
                    size = 14
                }
                span { +"Read-only copy" }
            }
        }
        if (messages.isEmpty()) {
            p {
                className = cx("share-meta")
                +"This chat has no messages."
            }
        }
        article {
            className = cx("share-thread")
            ariaLabel = "Conversation"
            for (m in messages) {
                SharedMessage {
                    key = react.Key(m.id)
                    message = m
                    this.chat = chat
                }
            }
        }
    }

private external interface SharedMessageProps : Props {
    var message: Message
    var chat: SharedChat
}

private val SharedMessage =
    FC<SharedMessageProps>("ShareMessage") { props ->
        val m = props.message
        if (m.role == MessageRole.User) {
            div {
                className = cx("share-msg-user")
                asDynamic()["data-testid"] = "share-message-user"
                span {
                    className = cx("sr-only")
                    +"You asked: "
                }
                +m.content
                if (m.attachments.isNotEmpty()) {
                    div {
                        className = cx("share-attachments")
                        for ((i, a) in m.attachments.withIndex()) {
                            val file = ShareLogic.readableFile(a, props.chat.files)
                            if (file != null && file.mediaType.startsWith("image/")) {
                                a {
                                    key = react.Key("a$i")
                                    href = file.contentUrl
                                    asDynamic().target = "_blank"
                                    rel = "noopener noreferrer"
                                    className = cx("share-attachment-image")
                                    img {
                                        src = file.contentUrl
                                        alt = file.name
                                        asDynamic()["data-testid"] = "share-image"
                                        asDynamic().loading = "lazy"
                                    }
                                }
                            } else {
                                span {
                                    key = react.Key("a$i")
                                    className = cx("share-attachment")
                                    asDynamic()["data-testid"] = "share-attachment"
                                    Icon {
                                        name = IconName.Clip
                                        size = 12
                                    }
                                    +ShareLogic.attachmentName(a)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            div {
                className = cx("share-msg-ai")
                asDynamic()["data-testid"] = "share-message-assistant"
                Seams.messageView {
                    message = m
                    streaming = false
                    chatId = null
                }
                (m.modelName ?: m.model)?.takeIf { it.isNotBlank() }?.let { name ->
                    footer {
                        className = cx("share-msg-meta")
                        +name
                        +" · ${Format.dateTime(Format.epochSeconds(m.createdAt))}"
                    }
                }
            }
        }
    }

private external interface ProblemCardProps : Props {
    var problem: ShareLogic.Problem
    var detail: String
    var token: String
    var onRetry: () -> Unit
}

/** Why the chat can't be shown, and what to do about it. */
private val ProblemCard =
    FC<ProblemCardProps>("ShareProblemCard") { props ->
        val signedIn = useStore(Auth).status == AuthStatus.SignedIn
        val (problemIcon, problemTitle, problemBody) =
            when (props.problem) {
                ShareLogic.Problem.NotFound -> {
                    Triple(
                        IconName.Link,
                        "This link doesn't work",
                        "The link was deleted, or it is wrong. Ask the person who sent it for a new one.",
                    )
                }

                ShareLogic.Problem.Expired -> {
                    Triple(IconName.Clock, "This link has expired", "Ask the person who shared this chat to open it again.")
                }

                ShareLogic.Problem.SignInNeeded -> {
                    Triple(IconName.Lock, "Sign in to read this chat", "This link is only open to people with an account.")
                }

                ShareLogic.Problem.NoAccess -> {
                    Triple(IconName.Lock, "You don't have access", "Ask the person who shared this chat to add you.")
                }

                ShareLogic.Problem.Pending -> {
                    Triple(
                        IconName.Lock,
                        "Your account is waiting for approval",
                        "You can read shared chats once an administrator approves it.",
                    )
                }

                ShareLogic.Problem.Offline -> {
                    Triple(IconName.Alert, "Can't reach the server", props.detail)
                }

                ShareLogic.Problem.Failed -> {
                    Triple(IconName.Alert, "Couldn't open this chat", props.detail)
                }
            }
        div {
            className = cx("share-problem", "ui-card")
            role = atrium.core.ui.role(if (props.problem == ShareLogic.Problem.Failed) "alert" else "status")
            asDynamic()["data-testid"] = "share-problem"
            asDynamic()["data-problem"] = props.problem.name
            if (props.problem == ShareLogic.Problem.NotFound || props.problem == ShareLogic.Problem.Expired) {
                span {
                    className = cx("share-problem-code")
                    ariaHidden = true
                    +(if (props.problem == ShareLogic.Problem.Expired) "410" else "404")
                }
            }
            Icon {
                name = problemIcon
                size = 28
            }
            h1 {
                className = cx("share-problem-title")
                +problemTitle
            }
            p {
                className = cx("share-meta")
                +problemBody
            }
            div {
                className = cx("share-problem-actions")
                when (props.problem) {
                    ShareLogic.Problem.Offline, ShareLogic.Problem.Failed -> {
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Refresh
                            onClick = props.onRetry
                            +"Try again"
                        }
                    }

                    ShareLogic.Problem.SignInNeeded -> {
                        Link {
                            to = signInPath(props.token)
                            className = cx("ui-btn", "ui-btn--primary")
                            testId = "share-problem-sign-in"
                            +"Sign in"
                        }
                    }

                    else -> {}
                }
                Link {
                    to = "/"
                    className = cx("ui-btn", "ui-btn--ghost")
                    +(if (signedIn) "Go to your chats" else "Go to Atrium")
                }
            }
        }
    }

private external fun encodeURIComponent(s: String): String

package atrium.features.share

import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.api.ApiError
import atrium.core.api.Chat
import atrium.core.api.ChatMessage
import atrium.core.auth.Session
import atrium.core.auth.SessionStatus
import atrium.core.format.Format
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.seams.ChatListSignal
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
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
import react.dom.html.ReactHTML.article
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.footer
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.header
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

/** The load result of a shared page. */
private sealed interface Loaded {
    data class Ok(
        val chat: Chat,
    ) : Loaded

    data class Failed(
        val problem: ShareLogic.Problem,
        val detail: String,
    ) : Loaded
}

/**
 * `/s/<share id>`: the read-only snapshot behind a link. Public: it works signed out when the link is open to
 * anyone; otherwise it asks to sign in. Signed-in readers can continue the chat (a copy in their own chats).
 */
val SharedChatPage =
    FC<RouteProps>("SharedChatPage") { props ->
        val shareId = props.params["id"].orEmpty()
        val session = useStore(Session)
        val signedIn = session.status == SessionStatus.SignedIn
        val (loaded, setLoaded) = useState<Loaded?>(null)
        val (attempt, setAttempt) = useState(0)

        useEffect(shareId, signedIn, attempt) {
            setLoaded(null)
            try {
                val chat = ShareApi.snapshot(shareId)
                setLoaded(Loaded.Ok(chat))
                browser.document.title = "${ShareLogic.titleOf(chat.title)} · Atrium"
            } catch (e: ApiError) {
                setLoaded(Loaded.Failed(ShareLogic.problemOf(e, signedIn), e.detail))
            }
        }

        div {
            className = cx("share-page")
            SharedHeader {
                this.shareId = shareId
                showContinue = loaded is Loaded.Ok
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
                            this.shareId = shareId
                            onRetry = { setAttempt(attempt + 1) }
                        }
                    }

                    is Loaded.Ok -> {
                        Transcript { chat = loaded.chat }
                        div {
                            className = cx("share-page-end")
                            ContinueButton {
                                this.shareId = shareId
                                placement = "end"
                            }
                        }
                    }
                }
            }
        }
    }

private external interface SharedHeaderProps : Props {
    var shareId: String
    var showContinue: Boolean
}

/** Atrium's header on the shared page: the brand, and the continue / sign-in action. */
private val SharedHeader =
    FC<SharedHeaderProps>("SharedHeader") { props ->
        val signedIn = useStore(Session).status == SessionStatus.SignedIn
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
            if (props.showContinue) {
                ContinueButton {
                    shareId = props.shareId
                    placement = "head"
                }
            } else if (!signedIn) {
                Link {
                    to = signInPath(props.shareId)
                    className = cx("ui-btn", "ui-btn--ghost", "ui-btn--sm")
                    testId = "share-sign-in"
                    +"Sign in"
                }
            }
        }
    }

private fun signInPath(shareId: String) = "/auth?redirect=" + encodeURIComponent("/s/$shareId")

private external interface ContinueButtonProps : Props {
    var shareId: String

    /** `head` (compact, in the header) or `end` (under the conversation, with an explanation). */
    var placement: String
}

/** Copy the shared chat into your chats and open it; signed out, a link to sign in first. */
private val ContinueButton =
    FC<ContinueButtonProps>("ShareContinueButton") { props ->
        val session = useStore(Session)
        val user = session.user
        val (busy, setBusy) = useState(false)
        val end = props.placement == "end"
        if (session.status != SessionStatus.SignedIn || user == null) {
            if (end) {
                p {
                    className = cx("share-meta")
                    +"Sign in to continue this conversation in your own chats."
                }
            }
            Link {
                to = signInPath(props.shareId)
                className = cx("ui-btn", if (end) "ui-btn--primary" else "ui-btn--ghost", "ui-btn--sm".takeUnless { end })
                testId = if (end) "share-sign-in-continue" else "share-sign-in"
                +(if (end) "Sign in to continue" else "Sign in")
            }
            return@FC
        }
        val allowed = user.can("chat", "import")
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
        Button {
            variant = if (end) ButtonVariant.Primary else ButtonVariant.Secondary
            size = if (end) null else atrium.core.ui.ButtonSize.Sm
            icon = IconName.Prompt
            disabled = !allowed
            loading = busy
            testId = if (end) "share-continue" else "share-continue-head"
            onClick = {
                if (!busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            val copy = ShareApi.cloneShared(props.shareId)
                            ChatListSignal.bump()
                            Toasts.show("Copied to your chats", ToastKind.Ok)
                            Nav.go("/c/${copy.id}")
                        } catch (e: ApiError) {
                            Toasts.show(e.detail, ToastKind.Error)
                            setBusy(false)
                        }
                    }
                }
            }
            +"Continue this chat"
        }
    }

private external interface TranscriptProps : Props {
    var chat: Chat
}

/** The conversation, read-only: user turns as bubbles, replies through the message renderer. */
private val Transcript =
    FC<TranscriptProps>("ShareTranscript") { props ->
        val chat = props.chat
        val messages = ShareLogic.transcript(chat)
        val models = ShareLogic.modelsOf(messages)
        div {
            className = cx("share-page-intro")
            h1 {
                className = cx("share-page-title")
                asDynamic()["data-testid"] = "share-title"
                +ShareLogic.titleOf(chat.title)
            }
            p {
                className = cx("share-meta")
                val parts =
                    listOfNotNull(
                        "Shared ${Format.dateTime(chat.updatedAt)}".takeIf { chat.updatedAt > 0 },
                        if (messages.size == 1) "1 message" else "${messages.size} messages",
                        models.joinToString(", ").takeIf { it.isNotEmpty() },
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
                }
            }
        }
    }

private external interface SharedMessageProps : Props {
    var message: ChatMessage
}

private val SharedMessage =
    FC<SharedMessageProps>("ShareMessage") { props ->
        val m = props.message
        if (m.isUser) {
            div {
                className = cx("share-msg-user")
                asDynamic()["data-testid"] = "share-message-user"
                span {
                    className = cx("sr-only")
                    +"You asked: "
                }
                +m.content
            }
        } else {
            div {
                className = cx("share-msg-ai")
                asDynamic()["data-testid"] = "share-message-assistant"
                Seams.messageRenderer {
                    message = m
                    streaming = false
                    chatId = null
                }
                (m.modelName ?: m.model)?.takeIf { it.isNotBlank() }?.let { name ->
                    footer {
                        className = cx("share-msg-meta")
                        +name
                        m.timestamp?.let { +" · ${Format.dateTime(it)}" }
                    }
                }
            }
        }
    }

private external interface ProblemCardProps : Props {
    var problem: ShareLogic.Problem
    var detail: String
    var shareId: String
    var onRetry: () -> Unit
}

/** Why the chat can't be shown, and what to do about it. */
private val ProblemCard =
    FC<ProblemCardProps>("ShareProblemCard") { props ->
        val signedIn = useStore(Session).status == SessionStatus.SignedIn
        val (problemIcon, problemTitle, problemBody) =
            when (props.problem) {
                ShareLogic.Problem.NotFound -> {
                    Triple(
                        IconName.Link,
                        "This link doesn't work",
                        "The chat was unshared, or the link is wrong. Ask the person who sent it for a new one.",
                    )
                }

                ShareLogic.Problem.SignInNeeded -> {
                    Triple(IconName.Lock, "Sign in to read this chat", "This link is only open to people with an account.")
                }

                ShareLogic.Problem.NoAccess -> {
                    Triple(IconName.Lock, "You don't have access", "Ask the person who shared this chat to add you.")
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
            if (props.problem == ShareLogic.Problem.NotFound) {
                span {
                    className = cx("share-problem-code")
                    ariaHidden = true
                    +"404"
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
                            to = signInPath(props.shareId)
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

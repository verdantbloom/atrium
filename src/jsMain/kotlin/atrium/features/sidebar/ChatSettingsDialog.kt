package atrium.features.sidebar

import atrium.core.conversation.ConversationSignals
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Chat
import atrium.core.server.ChatUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Skeleton
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.p
import react.useEffect
import react.useState

external interface ChatSettingsDialogProps : Props {
    var chatId: String
    var chatTitle: String
    var onClose: () -> Unit
}

/**
 * A chat's settings from its row menu: automatic summaries of older messages (`contextSummaryEnabled`,
 * features/context-usage.md rule 19). Saved as soon as the switch moves.
 */
val ChatSettingsDialog =
    FC<ChatSettingsDialogProps>("SidebarChatSettings") { props ->
        val (chat, setChat) = useState<Chat?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (saving, setSaving) = useState(false)
        val (attempt, setAttempt) = useState(0)
        useEffect(props.chatId, attempt) {
            try {
                setChat(Server.chats.getChat(props.chatId))
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }
        Modal {
            open = true
            title = t("sidebar.settings-title", "Settings of “{title}”", "title" to props.chatTitle)
            onClose = props.onClose
            testId = "chat-settings-dialog"
            footer =
                Button.create {
                    variant = ButtonVariant.Primary
                    testId = "chat-settings-done"
                    onClick = { props.onClose() }
                    +t("sidebar.settings-done", "Done")
                }
            val c = chat
            when {
                problem != null && c == null -> {
                    LoadFailed {
                        message = problem.text
                        onRetry = { setAttempt(attempt + 1) }
                    }
                }

                c == null -> {
                    Skeleton { lines = 2 }
                }

                else -> {
                    div {
                        className = cx("sidebar-settings")
                        asDynamic()["data-testid"] = "chat-settings-summaries"
                        Toggle {
                            label = t("sidebar.settings-summaries", "Summarise older messages automatically")
                            checked = c.contextSummaryEnabled
                            disabled = saving
                            onChange = { on ->
                                setSaving(true)
                                AppScope.launch {
                                    try {
                                        setChat(Server.chats.updateChat(c.id, ChatUpdate(contextSummaryEnabled = on)))
                                        ConversationSignals.bump()
                                    } catch (e: ApiProblem) {
                                        toastError(e)
                                    } finally {
                                        setSaving(false)
                                    }
                                }
                            }
                        }
                        p {
                            className = cx("sidebar-settings-hint")
                            +t(
                                "sidebar.settings-summaries-hint",
                                "When the conversation no longer fits the model, older messages are folded into a summary. Off: the oldest messages are left out instead.",
                            )
                        }
                    }
                }
            }
        }
    }

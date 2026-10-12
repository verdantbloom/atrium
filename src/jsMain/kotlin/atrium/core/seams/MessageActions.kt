package atrium.core.seams

import atrium.core.api.ChatMessage
import react.FC
import react.Props

external interface MessageActionProps : Props {
    /** The finished reply the action belongs to. */
    var message: ChatMessage

    /** The chat it belongs to (null for a new or temporary chat). */
    var chatId: String?
}

/**
 * A button a feature adds to the action row of finished replies (read aloud, ...), registered through
 * `Feature.messageActions`. The thread renders `Seams.messageActions` next to its own actions (copy, regenerate).
 */
data class MessageAction(
    val id: String,
    val component: FC<MessageActionProps>,
    val order: Int = 100,
)

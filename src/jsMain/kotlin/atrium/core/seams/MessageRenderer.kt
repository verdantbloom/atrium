package atrium.core.seams

import atrium.core.api.ChatMessage
import atrium.core.streaming.MessageEvents
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div

/**
 * SEAM: how one message's body is drawn. Implemented by the `message-render` feature (markdown, code, math,
 * sources, reasoning, tool calls); the chat thread calls whichever renderer is registered (`Seams.messageRenderer`).
 *
 * The renderer draws the **body** only (content, sources, status, errors, attachments). The thread draws the
 * frame around it (user bubble, model name, actions such as copy/regenerate).
 */
external interface MessageRenderProps : Props {
    /** The message: `content`, `output` items, `sources`, `statusHistory`, `error`, `files`, `role`. */
    var message: ChatMessage

    /** True while this message is still streaming (show a caret, don't run expensive work on every token). */
    var streaming: Boolean

    /** The chat it belongs to (null for a new or temporary chat). */
    var chatId: String?
}

typealias MessageRenderer = FC<MessageRenderProps>

/** Default renderer: plain text (whitespace kept), the latest status line, the error. */
val DefaultMessageRenderer: MessageRenderer =
    FC("DefaultMessageRenderer") { props ->
        val m = props.message
        val status = m.statusHistory?.lastOrNull()
        if (status != null && !MessageEvents.statusDone(status)) {
            MessageEvents.statusText(status)?.let { text ->
                div {
                    className = cx("seam-msg-status")
                    +text
                }
            }
        }
        div {
            className = cx("seam-msg-text")
            +m.content
            if (props.streaming) {
                react.dom.html.ReactHTML.span {
                    className = cx("seam-caret")
                    ariaHidden = true
                }
            }
        }
        m.errorText?.let { err ->
            div {
                className = cx("seam-msg-error")
                role = atrium.core.ui.role("alert")
                +err
            }
        }
    }

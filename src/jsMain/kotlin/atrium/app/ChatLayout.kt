package atrium.app

import atrium.core.state.Store
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.PropsWithChildren
import react.ReactNode
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.useEffect
import react.useRef
import web.html.HTMLDivElement

/** Dims the water backdrop (a chat with messages); the chat view sets it. */
object Backdrop : Store<Boolean>(false)

external interface ChatLayoutProps : PropsWithChildren {
    /** No messages yet: the centred hero with the composer under it. */
    var empty: Boolean

    /** The hero line (default "Ask anything"). */
    var hero: String?

    /** The composer element (centred when [empty], docked under the thread otherwise). */
    var composer: ReactNode

    /** Changes whenever the thread content grows (e.g. last message length): keeps the view pinned to the bottom. */
    var scrollKey: Any?
}

/**
 * The chat page layout from the mockup: an empty chat shows the mark, "Ask anything" and the composer in the middle;
 * a thread scrolls above a docked composer. Children are the thread's messages.
 */
val ChatLayout =
    FC<ChatLayoutProps>("ChatLayout") { props ->
        val scroller = useRef<HTMLDivElement>(null)
        val pinned = useRef(true)
        useEffect(props.empty) {
            Backdrop.set(!props.empty)
        }
        useEffect(props.scrollKey, props.empty) {
            val el = scroller.current.asDynamic() ?: return@useEffect
            if (pinned.current == true) el.scrollTop = el.scrollHeight
        }
        div {
            className = cx("chat-layout")
            if (props.empty) {
                div {
                    className = cx("chat-layout-empty")
                    Icon {
                        name = IconName.Mark
                        extraClass = "chat-layout-mark"
                    }
                    h1 {
                        className = cx("chat-layout-hero")
                        +(props.hero ?: "Ask anything")
                    }
                    div {
                        className = cx("chat-layout-slot")
                        +props.composer
                    }
                }
            } else {
                div {
                    this.ref = scroller
                    className = cx("chat-layout-thread")
                    asDynamic()["data-testid"] = "chat-thread"
                    // The thread scrolls by itself: reachable with the keyboard (arrows, Page Up/Down) like any page.
                    tabIndex = 0
                    role = atrium.core.ui.role("region")
                    ariaLabel = "Conversation"
                    onScroll = {
                        val el = scroller.current.asDynamic()
                        if (el != null) {
                            val gap = el.scrollHeight - el.scrollTop - el.clientHeight
                            pinned.current = gap.unsafeCast<Double>() < 80
                        }
                    }
                    div {
                        className = cx("chat-layout-thread-inner")
                        +props.children
                    }
                }
                div {
                    className = cx("chat-layout-dock")
                    div {
                        className = cx("chat-layout-slot")
                        +props.composer
                    }
                }
            }
        }
    }

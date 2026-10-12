package atrium.core.seams

import atrium.core.api.ApiError
import atrium.core.api.ChatListItem
import atrium.core.api.ChatsApi
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.useStore
import atrium.core.ui.IconName
import atrium.core.ui.ListRow
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useState

/**
 * SEAM: the sidebar's content areas. Implemented by the `sidebar` feature (`Feature.sidebarSlots`).
 *
 * The shell draws the frame (brand, collapse, tabs, the navigation entries features register with
 * `Feature.sidebarEntries`, the user footer). The slots fill the rest.
 */
interface SidebarSlots {
    /** Under the navigation entries of the Chats tab: search, pinned chats, folders/projects, the chat history. */
    val chatsPanel: FC<Props>
}

/** Default: the 60 most recent chats, newest first. */
object DefaultSidebarSlots : SidebarSlots {
    override val chatsPanel: FC<Props> = DefaultChatsPanel
}

private val DefaultChatsPanel =
    FC<Props>("DefaultChatsPanel") {
        val signal = useStore(ChatListSignal)
        val location = useStore(Nav)
        val (chats, setChats) = useState<List<ChatListItem>?>(null)
        val (error, setError) = useState<String?>(null)
        useEffect(signal) {
            try {
                setChats(ChatsApi.list(page = 1, includePinned = true, includeFolders = true))
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }
        div {
            className = cx("ui-section-label")
            +t("sidebar.recent", "Recent")
        }
        when {
            error != null -> {
                div {
                    className = cx("ui-field-hint")
                    asDynamic().style = js("({margin: '0 8px'})")
                    +error
                }
            }

            chats == null -> {
                div {
                    asDynamic().style = js("({padding: '4px 8px'})")
                    Skeleton { lines = 4 }
                }
            }

            chats.isEmpty() -> {
                div {
                    className = cx("ui-field-hint")
                    asDynamic().style = js("({margin: '0 8px'})")
                    +t("sidebar.empty", "No chats yet")
                }
            }

            else -> {
                for (c in chats) {
                    ListRow {
                        key = react.Key(c.id)
                        label = c.title.ifEmpty { "New Chat" }
                        href = "/c/${c.id}"
                        meta = Format.age(c.updatedAt)
                        active = location.path == "/c/${c.id}"
                        title = c.title
                        icon = if (c.pinned == true) IconName.Pin else null
                    }
                }
            }
        }
    }

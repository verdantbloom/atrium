package atrium.core.seams

import atrium.core.conversation.ConversationSignals
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.server.Server
import atrium.core.state.useStore
import atrium.core.ui.IconName
import atrium.core.ui.ListRow
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useEffectOnce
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

/** Default: the 60 most recently updated chats (Atrium API v1), newest first, kept fresh by realtime events. */
object DefaultSidebarSlots : SidebarSlots {
    override val chatsPanel: FC<Props> = DefaultChatsPanel
}

private val DefaultChatsPanel =
    FC<Props>("DefaultChatsPanel") {
        val signal = useStore(ConversationSignals)
        val location = useStore(Nav)
        val (chats, setChats) = useState<List<ChatSummary>?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        useEffectOnce {
            val bump = { setTick { it + 1 } }
            val offs =
                listOf(
                    Realtime.on(RealtimeEvents.ChatCreated) { _, _ -> bump() },
                    Realtime.on(RealtimeEvents.ChatUpdated) { _, _ -> bump() },
                    Realtime.on(RealtimeEvents.ChatDeleted) { _, _ -> bump() },
                    Realtime.on(RealtimeEvents.ChatsBulkChanged) { _, _ -> bump() },
                    Realtime.onReconnect { bump() },
                )
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                offs.forEach { it() }
            }
        }
        useEffect(signal, tick) {
            try {
                setChats(Server.chats.listChats(limit = 60, archived = "false", sort = "-updatedAt").items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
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
                        label = c.title?.ifEmpty { null } ?: "Untitled"
                        href = "/c/${c.id}"
                        meta = Format.age(Format.epochSeconds(c.updatedAt))
                        active = location.path == "/c/${c.id}"
                        title = c.title ?: "Untitled"
                        icon = if (c.pinned) IconName.Pin else null
                    }
                }
            }
        }
    }

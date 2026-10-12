package atrium.features.chatthread

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.Shortcut
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.app.TopBarItem
import atrium.core.nav.Nav
import atrium.core.seams.ChatStore
import atrium.core.ui.IconName

/**
 * Feature `chat-thread`: the chat page (new chat, `/c/<id>`), sending and streaming replies, stop, regenerate,
 * edit as a new branch, sibling versions, copy, delete, titles/tags/follow-ups, temporary chats. Implements the
 * `ChatStore` seam with [ThreadStore].
 */
object ChatThreadFeature : Feature {
    override val id = "chat-thread"

    override val routes =
        listOf(
            RouteDef("/", "New chat", ChatPage, topBar = ModelPicker, fill = true),
            RouteDef("/c/:id", "Chat", ChatPage, topBar = ModelPicker, fill = true, inPalette = false),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "chat-thread.new",
                "New chat",
                IconName.Plus,
                "/",
                SidebarSection.Main,
                order = 0,
                shortcut = "Mod+Shift+O",
                matchPrefix = false,
            ),
        )

    override val shortcuts =
        listOf(
            Shortcut("chat-thread.new", "Mod+Shift+O", "New chat") { Nav.go("/") },
        )

    override val commands =
        listOf(
            Command(
                "chat-thread.temporary",
                "New temporary chat",
                { Nav.go("/?temporary=1") },
                IconName.Clock,
                keywords = listOf("incognito", "private", "unsaved"),
                visible = { it.can("chat", "temporary") },
            ),
        )

    override val topBarItems =
        listOf(
            TopBarItem("chat-thread.temporary", TemporaryToggle, showOn = { it.path == "/" }, order = 10),
        )

    override val chatStore: (() -> ChatStore) = { ThreadStore.instance }
}

package atrium.features.chatthread

import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.Shortcut
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.app.chat.DefaultChatView
import atrium.app.chat.DefaultModelPicker
import atrium.core.nav.Nav
import atrium.core.seams.ChatStore
import atrium.core.ui.IconName

/**
 * Feature `chat-thread`: The chat page: the conversation, sending, streaming, branches. Implements the ChatStore seam.
 *
 * STUB written by the foundation. The `chat-thread` task replaces this body (and adds files in this package).
 */
object ChatThreadFeature : Feature {
    override val id = "chat-thread"

    override val routes =
        listOf(
            RouteDef("/", "New chat", DefaultChatView, topBar = DefaultModelPicker, fill = true),
            RouteDef("/c/:id", "Chat", DefaultChatView, topBar = DefaultModelPicker, fill = true, inPalette = false),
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

    // Until this feature provides its own: the default chat view and DefaultChatStore (see atrium.core.seams).
    override val chatStore: (() -> ChatStore)? = null
}

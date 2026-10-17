package atrium.features.chatthread

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.Shortcut
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.app.TopBarItem
import atrium.core.conversation.ComposerSlot
import atrium.core.conversation.ConversationStore
import atrium.core.conversation.DraftExtension
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.server.Server
import atrium.core.server.Suggestion
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.IconName
import kotlinx.coroutines.launch

/**
 * Feature `chat-thread`: the chat page (new chat, `/c/<id>`) on Atrium API v1: sending and streaming replies over the
 * run stream, stop, regenerate, continue, versions (branches), edit as a new version or in place, delete, copy,
 * follow-ups, several models side by side, tool confirmations, resuming after a reload and following replies written
 * in other tabs, temporary chats. Implements the `ConversationStore` seam with [ThreadStore].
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
                permission = "chat.temporary",
            ),
        )

    override val topBarItems =
        listOf(
            TopBarItem("chat-thread.temporary", TemporaryToggle, showOn = { it.path == "/" }, order = 10),
        )

    override val draftExtensions = listOf(DraftExtension("chat-thread.context", ComposerSlot.Trailing, ContextMeter, order = 5))

    override val conversationStore: (() -> ConversationStore) = { ThreadStore.instance }

    override fun onSignedIn(me: Me) {
        ServerSuggestions.load()
    }

    override fun onSignedOut() {
        ServerSuggestions.set(emptyList())
    }
}

/** The server's suggestions for a new chat (`GET /suggestions`); a model's own suggestions replace them. */
object ServerSuggestions : Store<List<Suggestion>>(emptyList()) {
    fun load() {
        AppScope.launch {
            try {
                set(Server.adminSettings.listSuggestions().items)
            } catch (_: ApiProblem) {
                set(emptyList())
            }
        }
    }
}

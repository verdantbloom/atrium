package atrium.app

import atrium.core.api.SessionUser
import atrium.core.nav.Location
import atrium.core.seams.ChatStore
import atrium.core.seams.ComposerComponent
import atrium.core.seams.ComposerExtension
import atrium.core.seams.MessageAction
import atrium.core.seams.MessageImagesRenderer
import atrium.core.seams.MessageRenderer
import atrium.core.seams.SidebarSlots
import atrium.core.ui.IconName
import react.FC
import react.Props

/**
 * One feature of Atrium (one package under `atrium.features`). Everything a feature adds to the app is declared
 * here; the shell, router, sidebar, settings, admin, command palette and composer read it from [Registry].
 * Feature tasks edit only their own `Feature` object: every list has an empty default.
 */
interface Feature {
    /** Manifest id (`chat-thread`, `notes`, ...): also the CSS file (`features/<id>.css`) and e2e folder name. */
    val id: String

    /** Pages, matched by [RouteDef.path]. */
    val routes: List<RouteDef> get() = emptyList()

    /** Navigation rows in the sidebar ([SidebarSection]). */
    val sidebarEntries: List<SidebarEntry> get() = emptyList()

    /** Tabs of the user settings page (`/settings/<id>`). */
    val settingsTabs: List<SettingsTab> get() = emptyList()

    /** Tabs of the admin page (`/admin/<id>`, admins only). */
    val adminTabs: List<AdminTab> get() = emptyList()

    /** Actions in the command palette (Ctrl+/). */
    val commands: List<Command> get() = emptyList()

    /** UI added to the message composer. */
    val composerExtensions: List<ComposerExtension> get() = emptyList()

    /** Buttons added to the actions of finished replies (read aloud). */
    val messageActions: List<MessageAction> get() = emptyList()

    /** Buttons in the top bar (right side), shown on matching locations. */
    val topBarItems: List<TopBarItem> get() = emptyList()

    /** Global keyboard shortcuts. */
    val shortcuts: List<Shortcut> get() = emptyList()

    // Seam implementations: a feature that implements a seam returns it here (null keeps the default).

    /** `message-render` provides the message body renderer. */
    val messageRenderer: MessageRenderer? get() = null

    /** `images` provides how a message's images are drawn (viewer, download, copy). */
    val messageImages: MessageImagesRenderer? get() = null

    /** `composer` provides the composer component. */
    val composer: ComposerComponent? get() = null

    /** `composer` provides the chat page's model picker (the top bar; see [Seams.modelPicker]). */
    val modelPicker: FC<RouteProps>? get() = null

    /** `chat-thread` provides the chat store (created once, on first use). */
    val chatStore: (() -> ChatStore)? get() = null

    /** `sidebar` provides the sidebar content. */
    val sidebarSlots: SidebarSlots? get() = null

    /** `auth-screens` provides the screen of a signed-in account that awaits approval (`pending`). */
    val pendingScreen: FC<Props>? get() = null

    /** Shown above the page inside the shell, under the top bar (announcement banners). */
    val shellBanner: FC<Props>? get() = null

    /** After sign-in (socket connected, config and models loaded): start background work, subscribe to events. */
    fun onSessionStart(user: SessionUser) {}

    /** After sign-out: drop cached data. */
    fun onSessionEnd() {}
}

/** Who may open a route. */
enum class Access {
    /** Anyone, signed in or not (shared pages, licences). */
    Public,

    /** Only when signed out (sign-in screen); signed-in users are sent on to the app. */
    Guest,

    /** Signed-in users (the default). Pending users see the "awaiting approval" screen instead. */
    User,

    /** Admins only. */
    Admin,
}

/** How a route is framed. */
enum class Layout {
    /** Inside the app shell (sidebar, top bar, status bar). */
    Shell,

    /** Full screen, no shell (sign-in, onboarding). */
    Bare,
}

/** Route parameters (`:id` segments and the `*` rest as `"*"`). */
class RouteParams(
    private val values: Map<String, String>,
) {
    operator fun get(name: String): String? = values[name]

    fun require(name: String): String = values[name] ?: error("missing route parameter $name")

    override fun equals(other: Any?): Boolean = other is RouteParams && other.values == values

    override fun hashCode(): Int = values.hashCode()

    override fun toString(): String = values.toString()
}

external interface RouteProps : Props {
    var params: RouteParams
    var location: Location
}

/**
 * A page. [path] is `/literal/:param` with an optional last segment `*` (the rest of the path); more specific paths win over params and
 * splats, so `/workspace/models/new` beats `/workspace/models/:id`.
 */
data class RouteDef(
    val path: String,
    /** Page title (document title "<title> · Atrium", command palette). */
    val title: String,
    val component: FC<RouteProps>,
    val access: Access = Access.User,
    val layout: Layout = Layout.Shell,
    /** Replaces the title in the top bar (model picker on the chat page). */
    val topBar: FC<RouteProps>? = null,
    /** The page fills the main area and scrolls itself (chat); otherwise the shell scrolls it. */
    val fill: Boolean = false,
    /** Offer "Go to <title>" in the command palette (only for routes without parameters). */
    val inPalette: Boolean = true,
)

/** Sidebar sections, top to bottom. */
enum class SidebarSection {
    /** Top of the Chats tab: New chat, Notes, Images, ... */
    Main,

    /** The Workspace tab, "Build" group: models, knowledge, prompts, tools. */
    Workspace,

    /** The Workspace tab, "Admin" group (admins only). */
    Admin,
}

data class SidebarEntry(
    val id: String,
    val label: String,
    val icon: IconName,
    val href: String,
    val section: SidebarSection,
    /** Lower comes first. */
    val order: Int = 100,
    /** Shortcut hint shown on the row (`Mod+Shift+O`); register the shortcut itself in [Feature.shortcuts]. */
    val shortcut: String? = null,
    /** Active when the location starts with [href] (else exact match only). */
    val matchPrefix: Boolean = true,
    val visible: (SessionUser) -> Boolean = { true },
)

data class SettingsTab(
    val id: String,
    val label: String,
    val icon: IconName,
    val component: FC<Props>,
    val order: Int = 100,
    val visible: (SessionUser) -> Boolean = { true },
)

data class AdminTab(
    val id: String,
    val label: String,
    val icon: IconName,
    val component: FC<Props>,
    val order: Int = 100,
)

data class Command(
    val id: String,
    val label: String,
    val run: () -> Unit,
    val icon: IconName? = null,
    /** Extra words that match the search. */
    val keywords: List<String> = emptyList(),
    val shortcut: String? = null,
    val visible: (SessionUser) -> Boolean = { true },
)

external interface TopBarItemProps : Props {
    var location: Location
}

data class TopBarItem(
    val id: String,
    val component: FC<TopBarItemProps>,
    /** Where it shows (default everywhere). */
    val showOn: (Location) -> Boolean = { true },
    val order: Int = 100,
)

/**
 * A keyboard shortcut. [keys] is `Mod+Shift+O` style: `Mod` is Ctrl (⌘ on macOS); then `Shift`, `Alt`, and the key
 * (`O`, `/`, `Escape`, `ArrowUp`). Shortcuts with `Mod` or `Alt` also fire while typing in a field.
 */
data class Shortcut(
    val id: String,
    val keys: String,
    val label: String,
    /** Whether the keys do something right now; when not, the key press is left to the page (not prevented). */
    val active: () -> Boolean = { true },
    val run: () -> Unit,
)

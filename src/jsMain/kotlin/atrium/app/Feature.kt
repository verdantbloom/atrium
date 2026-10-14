package atrium.app

import atrium.core.api.SessionUser
import atrium.core.conversation.ComposerView
import atrium.core.conversation.ConversationStore
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.MessageView
import atrium.core.conversation.ReplyAction
import atrium.core.conversation.ReplyImagesView
import atrium.core.nav.Location
import atrium.core.seams.ChatStore
import atrium.core.seams.ComposerComponent
import atrium.core.seams.ComposerExtension
import atrium.core.seams.MessageAction
import atrium.core.seams.MessageImagesRenderer
import atrium.core.seams.MessageRenderer
import atrium.core.seams.SidebarSlots
import atrium.core.server.Me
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

    /**
     * True once the feature runs on Atrium API v1 (`atrium.core.server`, `core.session`, `core.realtime`,
     * `core.runs`, `core.conversation`) and no longer calls the old client (`atrium.core.api`, `core.auth`,
     * `core.config`, `core.socket`, `core.streaming`, `core.seams` models). Until then the shell does not mount it:
     * none of its routes, entries, tabs, commands, shortcuts, seams or hooks are used, because its requests would fail
     * against atrium-server. The shell's defaults (sign-in page, chat page, chats list) stand in. The integration task
     * removes this flag when every feature has moved.
     */
    val usesServerApi: Boolean get() = false

    /** Pages, matched by [RouteDef.path]. */
    val routes: List<RouteDef> get() = emptyList()

    /** Navigation rows in the sidebar ([SidebarSection]). */
    val sidebarEntries: List<SidebarEntry> get() = emptyList()

    /** Sidebar tabs of their own after Chats and Workspace (`channels`: the Channels list with unread badges). */
    val sidebarTabs: List<SidebarTab> get() = emptyList()

    /** Tabs of the user settings page (`/settings/<id>`). */
    val settingsTabs: List<SettingsTab> get() = emptyList()

    /** Tabs of the admin page (`/admin/<id>`, admins only). */
    val adminTabs: List<AdminTab> get() = emptyList()

    /** Actions in the command palette (Ctrl+/). */
    val commands: List<Command> get() = emptyList()

    /** LEGACY (old composer model): use [draftExtensions]. */
    val composerExtensions: List<ComposerExtension> get() = emptyList()

    /** LEGACY (old message model): use [replyActions]. */
    val messageActions: List<MessageAction> get() = emptyList()

    /** Buttons in the top bar (right side), shown on matching locations. */
    val topBarItems: List<TopBarItem> get() = emptyList()

    /** Global keyboard shortcuts. */
    val shortcuts: List<Shortcut> get() = emptyList()

    // Seam implementations: a feature that implements a seam returns it here (null keeps the default).

    /** LEGACY (old message model): use [messageView]. */
    val messageRenderer: MessageRenderer? get() = null

    /** LEGACY (old message model): use [replyImages]. */
    val messageImages: MessageImagesRenderer? get() = null

    /** LEGACY (old composer model): use [composerView]. */
    val composer: ComposerComponent? get() = null

    /** `composer` provides the chat page's model picker (the top bar; see [Seams.modelPicker]). */
    val modelPicker: FC<RouteProps>? get() = null

    /** LEGACY (old chat model): use [conversationStore]. */
    val chatStore: (() -> ChatStore)? get() = null

    /** `sidebar` provides the sidebar content. */
    val sidebarSlots: SidebarSlots? get() = null

    /** `auth-screens` provides the screen of a signed-in account that awaits approval (`pending`). */
    val pendingScreen: FC<Props>? get() = null

    /** LEGACY, not rendered: the shell draws the announcement banners itself (`GET /banners`). */
    val shellBanner: FC<Props>? get() = null

    /** LEGACY hook (old user record): use [onSignedIn]. Still called for features with [usesServerApi]. */
    fun onSessionStart(user: SessionUser) {}

    /** LEGACY hook: use [onSignedOut]. */
    fun onSessionEnd() {}

    // Atrium API v1 seams and hooks (core.conversation). A feature that implements a seam returns it here.

    /** `chat-thread` provides the conversation store (created once, on first use). */
    val conversationStore: (() -> ConversationStore)? get() = null

    /** `message-render` provides how a message body is drawn. */
    val messageView: MessageView? get() = null

    /** `images` provides how a message's images are drawn. */
    val replyImages: ReplyImagesView? get() = null

    /** `composer` provides the composer. */
    val composerView: ComposerView? get() = null

    /** UI added to the composer (attach, voice, knowledge, tools). */
    val draftExtensions: List<DraftExtension> get() = emptyList()

    /** Buttons added to the actions of finished replies (read aloud). */
    val replyActions: List<ReplyAction> get() = emptyList()

    /**
     * After sign-in, once `/me`, `/me/settings` and the model catalogue are loaded and the realtime connection is
     * opening: start background work, subscribe to events ([atrium.core.realtime.Realtime]). Not called for
     * pending accounts.
     */
    fun onSignedIn(me: Me) {}

    /** After sign-out: drop cached data and unsubscribe. */
    fun onSignedOut() {}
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
    /** The route exists only while this instance feature is on (`notes`, `channels`; permissions.md §5); else 404. */
    val feature: String? = null,
    /** Signed-in users without this permission key (`workspace.models`) see "Not allowed". */
    val permission: String? = null,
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
    /** LEGACY (old user record); use [feature], [permission] and [show]. */
    val visible: (SessionUser) -> Boolean = { true },
    /** Shown only while this instance feature is on. */
    val feature: String? = null,
    /** Shown only with this permission key. */
    val permission: String? = null,
    /** Any other rule on the signed-in user. */
    val show: (Me) -> Boolean = { true },
    /** A live count at the end of the row ([SidebarTab.badge]); hidden in the collapsed rail. */
    val badge: FC<Props>? = null,
)

external interface SidebarTabProps : Props {
    var user: Me
    var location: Location
}

/**
 * A sidebar tab of a feature's own (`channels`), after Chats and Workspace. The shell draws the tab and its panel
 * (scrolling, the tabpanel role); [component] fills the panel: section labels (`ui-section-label`), lists, rows. The
 * collapsed rail shows only the Chats tab.
 */
data class SidebarTab(
    val id: String,
    val label: String,
    val component: FC<SidebarTabProps>,
    /** Lower comes first. */
    val order: Int = 100,
    /**
     * A live count next to the label (unread messages): a component that reads its own store and renders a
     * `span.ui-badge` with a screen-reader text (`3 unread`), or nothing when there is nothing to show.
     */
    val badge: FC<Props>? = null,
    /** Shown only while this instance feature is on. */
    val feature: String? = null,
    /** Shown only with this permission key. */
    val permission: String? = null,
    val show: (Me) -> Boolean = { true },
)

data class SettingsTab(
    val id: String,
    val label: String,
    val icon: IconName,
    val component: FC<Props>,
    val order: Int = 100,
    /** LEGACY (old user record); use [feature], [permission] and [show]. */
    val visible: (SessionUser) -> Boolean = { true },
    val feature: String? = null,
    val permission: String? = null,
    val show: (Me) -> Boolean = { true },
)

/**
 * A tab of the admin page at `/admin/<id>`. Deeper paths (`/admin/<id>/<rest>`: a dashboard's detail, one rating)
 * open the same tab inside the frame; the tab reads the rest from the location (`useStore(Nav).path`).
 */
data class AdminTab(
    val id: String,
    val label: String,
    val icon: IconName,
    val component: FC<Props>,
    val order: Int = 100,
    val feature: String? = null,
)

data class Command(
    val id: String,
    val label: String,
    val run: () -> Unit,
    val icon: IconName? = null,
    /** Extra words that match the search. */
    val keywords: List<String> = emptyList(),
    val shortcut: String? = null,
    /** LEGACY (old user record); use [feature], [permission] and [show]. */
    val visible: (SessionUser) -> Boolean = { true },
    val feature: String? = null,
    val permission: String? = null,
    val show: (Me) -> Boolean = { true },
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

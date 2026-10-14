package atrium.app

import atrium.app.pages.AdminFrame
import atrium.app.pages.DefaultChatPage
import atrium.app.pages.DefaultSignInPage
import atrium.app.pages.DevKitPage
import atrium.app.pages.LicencesPage
import atrium.app.pages.SettingsFrame
import atrium.app.pages.WorkspacePage
import atrium.core.nav.Nav
import atrium.core.server.UserRole
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.IconName
import kotlinx.coroutines.launch
import react.FC

/** The chat page's top bar: the model picker seam. */
private val ChatTopBar =
    FC<RouteProps>("ChatTopBar") { props ->
        Seams.modelPicker {
            params = props.params
            location = props.location
        }
    }

/** The shell's own routes, commands and shortcuts (features add theirs through [Feature]). */
object Builtins {
    val routes: List<RouteDef> =
        listOf(
            RouteDef("/settings", "Settings", SettingsFrame),
            RouteDef("/settings/:tab", "Settings", SettingsFrame, inPalette = false),
            RouteDef("/admin", "Admin", AdminFrame, access = Access.Admin),
            // `/admin/<tab>` and its sub-pages (`/admin/usage/users`): the frame shows the tab, the tab reads the rest.
            RouteDef("/admin/:tab/*", "Admin", AdminFrame, access = Access.Admin, inPalette = false),
            RouteDef("/workspace", "Workspace", WorkspacePage),
            RouteDef("/dev/kit", "Component kit", DevKitPage),
            RouteDef("/licences", "Licences", LicencesPage, access = Access.Public),
        )

    /**
     * Stand-ins used only while no active feature serves the path: a plain chat page on the conversation seams
     * (`chat-thread` replaces it) and a plain sign-in page (`auth-screens` replaces it).
     */
    val fallbackRoutes: List<RouteDef> =
        listOf(
            RouteDef("/", "New chat", DefaultChatPage, topBar = ChatTopBar, fill = true, inPalette = false),
            RouteDef("/c/:id", "Chat", DefaultChatPage, topBar = ChatTopBar, fill = true, inPalette = false),
            RouteDef("/auth", "Sign in", DefaultSignInPage, access = Access.Guest, layout = Layout.Bare, inPalette = false),
        )

    val commands: List<Command> =
        listOf(
            Command("shell.toggle-sidebar", "Toggle sidebar", { ShellState.toggleSidebar() }, IconName.Panel, shortcut = "Mod+Shift+S"),
            Command("shell.shortcuts", "Keyboard shortcuts", { ShellState.showShortcuts() }, IconName.Keyboard, listOf("keys", "help")),
            Command("shell.settings", "Open settings", { ShellState.openSettings() }, IconName.Sliders, listOf("preferences")),
            Command("shell.admin", "Open admin", { Nav.go("/admin") }, IconName.Shield, show = { it.role == UserRole.Admin }),
            Command("shell.licences", "Licences", { Nav.go("/licences") }, IconName.Info, listOf("about", "third-party")),
            Command("shell.sign-out", "Sign out", { AppScope.launch { Auth.signOut() } }, IconName.SignOut, listOf("log out")),
        )

    val shortcuts: List<Shortcut> =
        listOf(
            Shortcut("shell.palette", "Mod+/", "Command palette") { ShellState.openPalette() },
            Shortcut("shell.toggle-sidebar", "Mod+Shift+S", "Toggle sidebar") { ShellState.toggleSidebar() },
            Shortcut("shell.escape", "Escape", "Close the menu or drawer", active = { ShellState.value.drawerOpen }) {
                ShellState.closeDrawer()
            },
        )
}

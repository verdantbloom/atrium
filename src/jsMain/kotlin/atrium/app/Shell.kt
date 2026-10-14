package atrium.app

import atrium.core.nav.Link
import atrium.core.nav.Location
import atrium.core.nav.Nav
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeStatus
import atrium.core.server.Me
import atrium.core.server.UserRole
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Kbd
import atrium.core.ui.ListRow
import atrium.core.ui.Menu
import atrium.core.ui.MenuItem
import atrium.core.ui.MenuSeparator
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.aside
import react.dom.html.ReactHTML.b
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.footer
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.main
import react.dom.html.ReactHTML.nav
import react.dom.html.ReactHTML.small
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/** Atrium's version (shown in the status bar). */
const val ATRIUM_VERSION = "0.1.0"

external interface ShellProps : Props {
    var route: RouteDef
    var params: RouteParams
    var location: Location
    var user: Me
}

/** The app frame: sidebar, top bar, the page, the status bar. */
val Shell =
    FC<ShellProps>("Shell") { props ->
        val ui = useStore(ShellState)
        val phone = useStore(PhoneLayout)
        useEffect(props.location.path) { ShellState.closeDrawer() }
        div {
            className = cx("shell")
            asDynamic()["data-collapsed"] = (ui.collapsed && !phone).toString()
            asDynamic()["data-drawer"] = if (ui.drawerOpen) "open" else "closed"
            if (phone && ui.drawerOpen) {
                onClick = { e ->
                    val inSide = e.target.asDynamic().closest(".shell-side") != null
                    val onMenu = e.target.asDynamic().closest(".shell-menu-btn") != null
                    if (!inSide && !onMenu) ShellState.closeDrawer()
                }
            }
            SideBar {
                user = props.user
                location = props.location
            }
            main {
                id = atrium.core.ui.id("main")
                className = cx("shell-main")
                TopBar {
                    route = props.route
                    params = props.params
                    location = props.location
                    user = props.user
                }
                BannerStrip()
                div {
                    className = cx("shell-content", "shell-content--fill".takeIf { props.route.fill })
                    ErrorBoundary {
                        key = react.Key(props.location.path)
                        props.route.component {
                            params = props.params
                            location = props.location
                        }
                    }
                }
            }
        }
        StatusBar()
    }

external interface SideBarProps : Props {
    var user: Me
    var location: Location
}

private val SideBar =
    FC<SideBarProps>("SideBar") { props ->
        val ui = useStore(ShellState)
        val phone = useStore(PhoneLayout)
        val user = props.user
        val collapsed = ui.collapsed && !phone
        val workspaceEntries = Registry.sidebarEntries(SidebarSection.Workspace, user)
        val adminEntries = Registry.sidebarEntries(SidebarSection.Admin, user)
        val featureTabs = Registry.sidebarTabs(user)
        val tabs =
            buildList {
                add(TabItem("chats", "Chats"))
                if (workspaceEntries.isNotEmpty() || adminEntries.isNotEmpty()) add(TabItem("workspace", "Workspace"))
                for (t in featureTabs) add(TabItem(t.id, t.label, t.badge))
            }
        val tab = if (collapsed) "chats" else ui.sideTab.takeIf { t -> tabs.any { it.id == t } } ?: "chats"
        aside {
            className = cx("shell-side")
            ariaLabel = "Sidebar"
            asDynamic()["data-testid"] = "sidebar"
            div {
                className = cx("shell-side-head")
                Link {
                    to = "/"
                    className = cx("shell-brand")
                    ariaLabel = "Atrium home"
                    Icon { name = IconName.Mark }
                    span {
                        className = cx("shell-brand-word")
                        +"Atrium"
                    }
                }
                span { className = cx("spacer") }
                IconButton {
                    icon = IconName.Panel
                    label = if (collapsed) "Expand sidebar" else "Collapse sidebar"
                    extraClass = "shell-collapse-btn"
                    testId = "sidebar-collapse"
                    onClick = { ShellState.toggleSidebar() }
                }
                if (phone) {
                    IconButton {
                        icon = IconName.Close
                        label = "Close menu"
                        onClick = { ShellState.closeDrawer() }
                    }
                }
            }
            if (tabs.size > 1) {
                div {
                    className = cx("shell-side-tabs")
                    Tabs {
                        items = tabs
                        selected = tab
                        onSelect = { ShellState.selectTab(it) }
                        ariaLabel = "Sidebar sections"
                        idPrefix = "side"
                    }
                }
            }
            div {
                className = cx("shell-panel")
                id = atrium.core.ui.id("side-panel-$tab")
                if (tabs.size > 1) {
                    role = atrium.core.ui.role("tabpanel")
                    asDynamic()["aria-labelledby"] = "side-tab-$tab"
                }
                if (tab == "chats") {
                    NavList {
                        entries = Registry.sidebarEntries(SidebarSection.Main, user)
                        location = props.location
                        label = "Main"
                    }
                    if (!collapsed) {
                        div {
                            className = cx("shell-hide-rail")
                            Seams.sidebar.chatsPanel()
                        }
                    }
                } else if (tab == "workspace") {
                    if (workspaceEntries.isNotEmpty()) {
                        div {
                            className = cx("ui-section-label")
                            +"Build"
                        }
                        NavList {
                            entries = workspaceEntries
                            location = props.location
                            label = "Workspace"
                        }
                    }
                    if (adminEntries.isNotEmpty()) {
                        div {
                            className = cx("ui-section-label")
                            +"Admin"
                        }
                        NavList {
                            entries = adminEntries
                            location = props.location
                            label = "Admin"
                        }
                    }
                } else {
                    val featureTab = featureTabs.firstOrNull { it.id == tab }
                    featureTab?.component {
                        this.user = user
                        location = props.location
                    }
                }
            }
            UserFooter { this.user = user }
        }
    }

external interface NavListProps : Props {
    var entries: List<SidebarEntry>
    var location: Location
    var label: String
}

private val NavList =
    FC<NavListProps>("NavList") { props ->
        nav {
            ariaLabel = props.label
            ul {
                className = cx("shell-nav")
                for (e in props.entries) {
                    val path = props.location.path
                    val active = if (e.matchPrefix && e.href != "/") path == e.href || path.startsWith(e.href + "/") else path == e.href
                    li {
                        key = react.Key(e.id)
                        ListRow {
                            label = e.label
                            icon = e.icon
                            href = e.href
                            this.active = active
                            title = e.label
                            testId = "nav-${e.id}"
                            e.shortcut?.let { keys -> Kbd { this.keys = Shortcuts.caps(keys) } }
                            e.badge?.let { badge ->
                                span {
                                    className = cx("shell-nav-badge")
                                    badge()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface UserFooterProps : Props {
    var user: Me
}

private val UserFooter =
    FC<UserFooterProps>("UserFooter") { props ->
        val user = props.user
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        div {
            className = cx("shell-side-foot")
            button {
                this.ref = anchor
                type = "button".unsafeCast<ButtonType>()
                className = cx("shell-who")
                ariaHasPopup = atrium.core.ui.popupMenu
                ariaExpanded = open
                asDynamic()["data-testid"] = "user-menu"
                onClick = { setOpen(!open) }
                Avatar {
                    name = user.name
                    imageUrl = avatarImage(user.avatarUrl)
                }
                span {
                    className = cx("shell-who-text")
                    b { +user.name }
                    small { +user.role.value }
                }
                span {
                    className = cx("sr-only")
                    +", account menu"
                }
            }
            IconButton {
                icon = IconName.Sliders
                label = "Settings"
                extraClass = "shell-foot-extra"
                onClick = { ShellState.openSettings() }
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.TopStart
            surfaceRole = "presentation"
            Menu {
                ariaLabel = "Account"
                onDone = { setOpen(false) }
                items =
                    buildList {
                        add(MenuItem("Settings", { ShellState.openSettings() }, IconName.Sliders))
                        if (user.role == UserRole.Admin) add(MenuItem("Admin", { Nav.go("/admin") }, IconName.Shield))
                        add(MenuItem("Keyboard shortcuts", { ShellState.showShortcuts() }, IconName.Keyboard))
                        add(MenuItem("Licences", { Nav.go("/licences") }, IconName.Info))
                        add(MenuSeparator)
                        add(MenuItem("Sign out", { AppScope.launch { Auth.signOut() } }, IconName.SignOut, testId = "sign-out"))
                    }
            }
        }
    }

private val TopBar =
    FC<ShellProps>("TopBar") { props ->
        div {
            className = cx("shell-topbar")
            IconButton {
                icon = IconName.Menu
                label = "Open menu"
                extraClass = "shell-menu-btn"
                testId = "drawer-open"
                onClick = { ShellState.toggleSidebar() }
            }
            val custom = props.route.topBar
            if (custom != null) {
                custom {
                    params = props.params
                    location = props.location
                }
            } else {
                // A label, not a heading: every page has its own h1.
                div {
                    className = cx("shell-topbar-title")
                    +props.route.title
                }
            }
            span { className = cx("spacer") }
            for (item in Registry.topBarItems(props.location)) {
                item.component {
                    key = react.Key(item.id)
                    location = props.location
                }
            }
        }
    }

private val StatusBar =
    FC<Props>("StatusBar") {
        val realtime = useStore(Realtime)
        val auth = useStore(Auth)
        footer {
            className = cx("shell-status")
            val (state, text) =
                when (realtime.status) {
                    RealtimeStatus.Connected -> "ok" to "Connected"
                    RealtimeStatus.Connecting, RealtimeStatus.Idle -> "busy" to "Connecting…"
                    RealtimeStatus.Offline -> "off" to "Offline"
                }
            span {
                className = cx("shell-status-dot")
                asDynamic()["data-state"] = state
                asDynamic()["data-testid"] = "socket-status"
                role = atrium.core.ui.role("status")
                +text
            }
            span { className = cx("spacer") }
            span {
                className = cx("shell-status-extra")
                +"Atrium $ATRIUM_VERSION"
                auth.instance
                    ?.serverVersion
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { +" · server $it · API ${auth.instance.apiVersion}" }
            }
        }
    }

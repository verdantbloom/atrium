package atrium.app.pages

import atrium.app.Registry
import atrium.app.RouteProps
import atrium.app.SidebarSection
import atrium.core.nav.Nav
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.ListRow
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.nav
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.useEffect

/** One tab of a [TabbedFrame]. */
private data class FrameTab(
    val id: String,
    val label: String,
    val icon: IconName,
    val component: FC<Props>,
)

private external interface TabbedFrameProps : Props {
    var base: String
    var title: String
    var tabs: List<FrameTab>
    var selected: String?
    var emptyText: String

    /** Give the page an h1 ("Settings: Account") for its tabs that have none of their own. */
    var heading: Boolean?
}

/** Settings and admin pages: a list of tabs on the left (on top on phones), the selected tab's page on the right. */
private val TabbedFrame =
    FC<TabbedFrameProps>("TabbedFrame") { props ->
        val tabs = props.tabs
        val current = tabs.firstOrNull { it.id == props.selected } ?: tabs.firstOrNull()
        useEffect(props.selected, current?.id) {
            if (current != null && props.selected != current.id) Nav.go("${props.base}/${current.id}", replace = true)
        }
        if (current == null) {
            EmptyState {
                icon = IconName.Sliders
                title = props.title
                body = props.emptyText
                heading = 1
            }
            return@FC
        }
        div {
            className = cx("shell-frame")
            if (props.heading == true) {
                h1 {
                    className = cx("sr-only")
                    +"${props.title}: ${current.label}"
                }
            }
            nav {
                className = cx("shell-frame-nav")
                ariaLabel = props.title
                for (t in tabs) {
                    ListRow {
                        key = react.Key(t.id)
                        label = t.label
                        icon = t.icon
                        href = "${props.base}/${t.id}"
                        active = t.id == current.id
                        testId = "frame-tab-${t.id}"
                    }
                }
            }
            section {
                className = cx("shell-frame-body")
                // "Settings: Chats": unique, though a tab's own sections may carry the tab's name too.
                ariaLabel = "${props.title}: ${current.label}"
                current.component()
            }
        }
    }

/** `/settings/:tab`: the user settings tabs registered by features. */
val SettingsFrame =
    FC<RouteProps>("SettingsFrame") { props ->
        val session = useStore(Auth)
        val user = session.me ?: return@FC
        TabbedFrame {
            base = "/settings"
            title = "Settings"
            heading = true
            selected = props.params["tab"]
            emptyText = "No settings yet."
            tabs = Registry.settingsTabs(user).map { FrameTab(it.id, it.label, it.icon, it.component) }
        }
    }

/** `/admin/<tab>` and its sub-pages: the admin tabs registered by features (admins only). */
val AdminFrame =
    FC<RouteProps>("AdminFrame") { props ->
        TabbedFrame {
            base = "/admin"
            title = "Admin"
            selected = props.params["tab"]
            emptyText = "No admin pages yet."
            tabs = (Auth.me?.let { Registry.adminTabs(it) } ?: emptyList()).map { FrameTab(it.id, it.label, it.icon, it.component) }
        }
    }

/** `/workspace`: an index of the workspace (and admin) sections. */
val WorkspacePage =
    FC<RouteProps>("WorkspacePage") {
        val session = useStore(Auth)
        val user = session.me ?: return@FC
        div {
            className = cx("ui-page")
            div {
                className = cx("ui-page-head")
                h1 {
                    className = cx("ui-page-title")
                    +"Workspace"
                }
            }
            p {
                className = cx("ui-page-sub")
                +"Models, knowledge, prompts and tools you build on."
            }
            val sections = listOf(SidebarSection.Workspace to "Build", SidebarSection.Admin to "Admin")
            for ((section, label) in sections) {
                val entries = Registry.sidebarEntries(section, user)
                if (entries.isEmpty()) continue
                div {
                    key = react.Key(label)
                    className = cx("ui-section-label")
                    +label
                }
                div {
                    key = react.Key("$label-list")
                    className = cx("workspace-grid")
                    for (e in entries) {
                        ListRow {
                            key = react.Key(e.id)
                            this.label = e.label
                            icon = e.icon
                            href = e.href
                            extraClass = "ui-card"
                        }
                    }
                }
            }
            if (Registry.sidebarEntries(SidebarSection.Workspace, user).isEmpty()) {
                EmptyState {
                    icon = IconName.Grid
                    title = "Nothing here yet"
                }
            }
        }
    }

/** 404 inside the shell. */
val NotFoundPage =
    FC<Props>("NotFoundPage") {
        EmptyState {
            icon = IconName.Question
            heading = 1
            title = "Page not found"
            body = "There's nothing at this address. Check the link, or start a new chat."
            atrium.core.ui.Button {
                variant = atrium.core.ui.ButtonVariant.Primary
                onClick = { Nav.go("/") }
                +"Go to chats"
            }
        }
    }

/** Shown to signed-in users without admin rights on an admin page. */
val ForbiddenPage =
    FC<Props>("ForbiddenPage") {
        EmptyState {
            icon = IconName.Lock
            heading = 1
            title = "Admins only"
            body = "You need an administrator account to open this page."
        }
    }

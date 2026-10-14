package atrium.features.sidebar

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.ShellState
import atrium.app.Shortcut
import atrium.app.TopBarItem
import atrium.core.seams.SidebarSlots
import atrium.core.server.Me
import atrium.core.state.Store
import atrium.core.ui.IconName

/**
 * Feature `sidebar`: the Chats panel of the sidebar (implements the `SidebarSlots` seam) on Atrium API v1: search with
 * snippets, pinned chats, projects (nested, drag and drop, instructions and knowledge), chats grouped by time with
 * cursor paging, unread and "writing" dots, live over realtime; row actions (pin, rename, tags, move, copy, download,
 * archive, delete); tags, import and export; the Ctrl+K search palette; the archived chats page.
 */
object SidebarFeature : Feature {
    override val id = "sidebar"

    override val usesServerApi = true

    override val sidebarSlots: SidebarSlots = SidebarPanels

    override val routes = listOf(RouteDef("/archived", "Archived chats", ArchivedPage))

    override val commands =
        listOf(
            Command("sidebar.search", "Search chats", { SearchPalette.open() }, IconName.Search, listOf("find", "history"), PALETTE_KEYS),
            Command(
                "sidebar.new-project",
                "New project",
                { NewProjectRequest.ask() },
                IconName.Folder,
                listOf("folder", "create"),
                feature = "projects",
                permission = "features.projects",
            ),
            Command(
                "sidebar.import",
                "Import chats",
                { ImportRequest.set(true) },
                IconName.Upload,
                listOf("upload", "chatgpt"),
                permission = "chat.import",
            ),
            Command(
                "sidebar.export",
                "Export all chats",
                { exportAll() },
                IconName.Download,
                listOf("download", "backup"),
                permission = "chat.export",
            ),
        )

    override val shortcuts = listOf(Shortcut("sidebar.search", PALETTE_KEYS, "Search chats and features") { SearchPalette.open() })

    override val topBarItems = listOf(TopBarItem("sidebar.palette", SearchPaletteHost, order = 1000))

    override fun onSignedIn(me: Me) = SidebarStore.start()

    override fun onSignedOut() {
        SidebarStore.stop()
        SidebarSearch.clear()
        SearchPalette.close()
        NewProjectRequest.set(false)
        ImportRequest.set(false)
    }
}

/** "New project" from the command palette: show the sidebar and open the name field. */
object NewProjectRequest : Store<Boolean>(false) {
    fun ask() {
        ShellState.reveal("chats")
        SidebarSearch.clear()
        set(true)
    }
}

/** "Import chats" from the command palette: the import dialog is open. */
object ImportRequest : Store<Boolean>(false)

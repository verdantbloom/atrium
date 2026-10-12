package atrium.features.sidebar

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.ShellState
import atrium.app.Shortcut
import atrium.app.TopBarItem
import atrium.core.api.SessionUser
import atrium.core.seams.SidebarSlots
import atrium.core.state.Store
import atrium.core.ui.IconName

/**
 * Feature `sidebar`: the Chats panel of the sidebar (implements the `SidebarSlots` seam): search, pinned chats,
 * projects (folders, nested, drag and drop), chats grouped by time with infinite scroll, sort, row actions; the
 * Ctrl+K search palette over chats and features; the archived chats page.
 */
object SidebarFeature : Feature {
    override val id = "sidebar"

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
                visible = { SidebarStore.foldersAllowed() },
            ),
        )

    override val shortcuts = listOf(Shortcut("sidebar.search", PALETTE_KEYS, "Search chats and features") { SearchPalette.open() })

    override val topBarItems = listOf(TopBarItem("sidebar.palette", SearchPaletteHost, order = 1000))

    override fun onSessionStart(user: SessionUser) = SidebarStore.start()

    override fun onSessionEnd() {
        SidebarStore.stop()
        SidebarSearch.clear()
        SearchPalette.close()
        NewProjectRequest.set(false)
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

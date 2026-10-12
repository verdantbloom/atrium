package atrium.app

import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.state.Store
import web.storage.localStorage

/** Shell UI state: sidebar collapsed (remembered), phone drawer, palette and dialogs. */
data class ShellUi(
    val collapsed: Boolean = false,
    val drawerOpen: Boolean = false,
    val paletteOpen: Boolean = false,
    val shortcutsOpen: Boolean = false,
    /** Selected sidebar tab: `chats` or `workspace`. */
    val sideTab: String = "chats",
)

object ShellState : Store<ShellUi>(ShellUi(collapsed = localStorage.getItem("atrium.sidebar.collapsed") == "true")) {
    fun toggleSidebar() {
        if (isPhone()) {
            update { it.copy(drawerOpen = !it.drawerOpen) }
        } else {
            val next = !value.collapsed
            localStorage.setItem("atrium.sidebar.collapsed", next.toString())
            update { it.copy(collapsed = next) }
        }
    }

    fun closeDrawer() = update { it.copy(drawerOpen = false) }

    fun openPalette() = update { it.copy(paletteOpen = true, drawerOpen = false) }

    fun closePalette() = update { it.copy(paletteOpen = false) }

    fun showShortcuts(open: Boolean = true) = update { it.copy(shortcutsOpen = open, paletteOpen = false) }

    fun selectTab(tab: String) = update { it.copy(sideTab = tab) }

    /**
     * Open the user settings on [tab] (null = the first tab): a dialog over the current page (the location hash
     * `#settings/<tab>`, so Back closes it), or the `/settings/<tab>` page on phones and on the settings page itself.
     */
    fun openSettings(tab: String? = null) {
        val here = Nav.value
        if (isPhone() || here.path == "/settings" || here.path.startsWith("/settings/")) {
            Nav.go(if (tab == null) "/settings" else "/settings/$tab")
        } else {
            Nav.go(here.path + here.search + SettingsHash.of(tab))
        }
    }

    /** Expand the sidebar (or open the drawer on phones) on the given tab, e.g. before focusing its search. */
    fun reveal(tab: String = "chats") {
        if (isPhone()) {
            update { it.copy(drawerOpen = true, sideTab = tab) }
        } else {
            localStorage.setItem("atrium.sidebar.collapsed", "false")
            update { it.copy(collapsed = false, sideTab = tab) }
        }
    }
}

/** Phone layout (≤ 760 px, the mockup's breakpoint). */
fun isPhone(): Boolean = PhoneLayout.value

/** Whether the phone layout applies; updates when the window crosses the breakpoint (read with `useStore`). */
object PhoneLayout : Store<Boolean>(browser.matchMedia("(max-width: 760px)").matches == true) {
    init {
        val query = browser.matchMedia("(max-width: 760px)")
        query.addEventListener("change", { e: dynamic -> set(e.matches == true) })
    }
}

/** The location hash that opens the settings dialog over a page: `#settings` or `#settings/<tab>`. */
object SettingsHash {
    fun of(tab: String?): String = if (tab.isNullOrEmpty()) "#settings" else "#settings/$tab"

    /** The tab named by [hash] ("" = the first tab), or null when the hash doesn't open the settings. */
    fun tabOf(hash: String): String? =
        when {
            hash == "#settings" -> ""
            hash.startsWith("#settings/") -> hash.removePrefix("#settings/")
            else -> null
        }
}

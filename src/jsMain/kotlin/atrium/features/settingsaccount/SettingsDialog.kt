package atrium.features.settingsaccount

import atrium.app.PhoneLayout
import atrium.app.Registry
import atrium.app.SettingsHash
import atrium.app.SettingsTab
import atrium.app.TopBarItemProps
import atrium.core.auth.Session
import atrium.core.js.browser
import atrium.core.nav.Location
import atrium.core.nav.Nav
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.Modal
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import web.html.ButtonType

/**
 * The settings dialog: shown over the current page while the location hash is `#settings[/<tab>]`
 * ([atrium.app.ShellState.openSettings] sets it). Back closes it. Phones get the `/settings/<tab>` page instead.
 */
object SettingsDialog {
    /** `path + search` of the page the dialog was opened over by a history push (so closing can go back). */
    private var pushedOver: String? = null
    private var previous: Location? = null
    private var unsubscribe: (() -> Unit)? = null

    /** Where focus goes back to when the dialog closes (the menu button, not the menu item that's gone by then). */
    private var opener: dynamic = null

    fun start() {
        stop()
        previous = Nav.value
        unsubscribe = Nav.subscribe { track(it) }
    }

    fun stop() {
        unsubscribe?.invoke()
        unsubscribe = null
        pushedOver = null
    }

    private fun track(next: Location) {
        val before = previous
        previous = next
        val page = next.path + next.search
        if (SettingsHash.tabOf(next.hash) != null && (before == null || SettingsHash.tabOf(before.hash) == null)) opener = focusOwner()
        pushedOver =
            when {
                SettingsHash.tabOf(next.hash) == null -> null
                before != null && SettingsHash.tabOf(before.hash) == null && before.path + before.search == page -> page
                before != null && before.path + before.search != page -> null
                else -> pushedOver
            }
    }

    private fun focusOwner(): dynamic {
        val active = browser.document.activeElement ?: return null
        val inMenu = active.closest("[role=\"menu\"]") != null
        return if (inMenu) browser.document.querySelector("[aria-haspopup=\"menu\"][aria-expanded=\"true\"]") else active
    }

    /** After the dialog closed: focus what opened it, if it's still on the page and nothing else has taken focus. */
    fun restoreFocus() {
        val target = opener ?: return
        opener = null
        browser.setTimeout({
            val active = browser.document.activeElement
            val idle = active == null || active == browser.document.body
            if (idle && target.isConnected == true) target.focus()
        }, 0)
    }

    /** Show [tab] in the open dialog (no new history entry). */
    fun select(tab: String) {
        val here = Nav.value
        Nav.go(here.path + here.search + SettingsHash.of(tab), replace = true)
    }

    fun close() {
        val here = Nav.value
        val page = here.path + here.search
        if (pushedOver == page) {
            pushedOver = null
            browser.history.back()
        } else {
            Nav.go(page, replace = true)
        }
    }
}

/** Mounted in the top bar of every page (renders nothing there): hosts the settings dialog. */
val SettingsDialogHost =
    FC<TopBarItemProps>("SettingsDialogHost") { props ->
        val session = useStore(Session)
        val phone = useStore(PhoneLayout)
        val user = session.user
        val requested = SettingsHash.tabOf(props.location.hash)
        useEffect(requested, phone) {
            if (requested != null && phone) Nav.go(if (requested.isEmpty()) "/settings" else "/settings/$requested", replace = true)
        }
        val tabs = if (requested == null || phone || user == null) emptyList() else Registry.settingsTabs(user)
        val current = tabs.firstOrNull { it.id == requested } ?: tabs.firstOrNull()
        useEffect(requested == null) { if (requested == null) SettingsDialog.restoreFocus() }
        // `#settings` (or an unknown tab) shows the first tab: name it in the URL
        useEffect(requested, current?.id) {
            if (current != null && requested != current.id) SettingsDialog.select(current.id)
        }
        if (current == null) return@FC
        Modal {
            open = true
            title = "Settings"
            wide = true
            testId = "settings-dialog"
            onClose = { SettingsDialog.close() }
            SettingsTabs {
                this.tabs = tabs
                selected = current.id
                onSelect = { SettingsDialog.select(it) }
            }
        }
    }

external interface SettingsTabsProps : Props {
    var tabs: List<SettingsTab>
    var selected: String
    var onSelect: (String) -> Unit
}

/** Vertical tabs (arrow keys move between them) and the selected tab's panel. */
val SettingsTabs =
    FC<SettingsTabsProps>("SettingsTabs") { props ->
        val tabs = props.tabs
        val current = tabs.first { it.id == props.selected }

        fun focusTab(id: String) {
            props.onSelect(id)
            browser.setTimeout({ browser.document.getElementById("settings-tab-$id")?.focus() }, 0)
        }
        div {
            className = cx("settings-account-layout")
            div {
                className = cx("settings-account-nav")
                role = atrium.core.ui.role("tablist")
                ariaLabel = "Settings sections"
                asDynamic()["aria-orientation"] = "vertical"
                for ((i, t) in tabs.withIndex()) {
                    val selected = t.id == current.id
                    button {
                        key = react.Key(t.id)
                        type = "button".unsafeCast<ButtonType>()
                        id = atrium.core.ui.id("settings-tab-${t.id}")
                        role = atrium.core.ui.role("tab")
                        className = cx("settings-account-tab")
                        ariaSelected = selected
                        asDynamic()["aria-controls"] = "settings-panel"
                        asDynamic()["data-testid"] = "settings-tab-${t.id}"
                        tabIndex = if (selected) 0 else -1
                        if (selected) asDynamic()["data-autofocus"] = "true"
                        onClick = { props.onSelect(t.id) }
                        onKeyDown = { e ->
                            val target =
                                when (e.key) {
                                    "ArrowDown", "ArrowRight" -> tabs[(i + 1) % tabs.size]
                                    "ArrowUp", "ArrowLeft" -> tabs[(i - 1 + tabs.size) % tabs.size]
                                    "Home" -> tabs.first()
                                    "End" -> tabs.last()
                                    else -> null
                                }
                            if (target != null) {
                                e.preventDefault()
                                focusTab(target.id)
                            }
                        }
                        Icon { name = t.icon }
                        span { +t.label }
                    }
                }
            }
            div {
                id = atrium.core.ui.id("settings-panel")
                className = cx("settings-account-panel")
                role = atrium.core.ui.role("tabpanel")
                asDynamic()["aria-labelledby"] = "settings-tab-${current.id}"
                asDynamic()["data-testid"] = "settings-panel-${current.id}"
                current.component { key = react.Key(current.id) }
            }
        }
    }

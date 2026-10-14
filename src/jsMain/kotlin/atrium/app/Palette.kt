package atrium.app

import atrium.core.nav.Nav
import atrium.core.server.UserRole
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Kbd
import atrium.core.ui.Modal
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.tr
import react.useEffect
import react.useState
import web.html.ButtonType

/** One palette row. */
data class PaletteItem(
    val id: String,
    val label: String,
    val icon: IconName?,
    val keywords: List<String>,
    val shortcut: String?,
    val run: () -> Unit,
)

/** Matching for the palette: every word of the query appears in the label or keywords (case-insensitive). */
fun paletteMatches(
    item: PaletteItem,
    query: String,
): Boolean {
    val hay = (listOf(item.label) + item.keywords).joinToString(" ").lowercase()
    return query
        .lowercase()
        .split(' ')
        .filter { it.isNotBlank() }
        .all { it in hay }
}

/** Every palette item for the user: feature and built-in commands, then "Go to" every page and tab. */
fun paletteItems(): List<PaletteItem> {
    val user = Auth.me ?: return emptyList()
    val isAdmin = user.role == UserRole.Admin
    val legacy = user.toLegacyUser()
    val items = mutableListOf<PaletteItem>()
    for (c in Registry.commands(user)) items += PaletteItem(c.id, c.label, c.icon, c.keywords, c.shortcut, c.run)
    val seen = mutableSetOf<String>()
    for (section in SidebarSection.entries) {
        for (e in Registry.sidebarEntries(section, user)) {
            if (seen.add(e.href)) {
                items +=
                    PaletteItem("go:${e.href}", "Go to ${e.label}", e.icon, listOf("open"), e.shortcut) { Nav.go(e.href) }
            }
        }
    }
    for (t in Registry.settingsTabs(user)) {
        val href = "/settings/${t.id}"
        if (seen.add(href)) {
            items +=
                PaletteItem("go:$href", "Settings: ${t.label}", t.icon, listOf("preferences"), null) { ShellState.openSettings(t.id) }
        }
    }
    if (isAdmin) {
        for (t in Registry.adminTabs(user)) {
            val href = "/admin/${t.id}"
            if (seen.add(href)) items += PaletteItem("go:$href", "Admin: ${t.label}", t.icon, listOf("admin"), null) { Nav.go(href) }
        }
    }
    // Pages whose sidebar entry is hidden for this user (a feature turned off, a missing permission) stay out too.
    val hidden =
        Registry.active
            .flatMap { it.sidebarEntries }
            .filter { !it.visible(legacy) || !it.show(user) || !Registry.allowed(user, it.feature, it.permission) }
            .map { it.href }
            .toSet()
    for (r in Registry.routes) {
        if (!r.inPalette || ':' in r.path || '*' in r.path || r.path in hidden) continue
        if (r.access == Access.Admin && !isAdmin) continue
        if (!Registry.allowed(user, r.feature, r.permission)) continue
        if (r.access == Access.Guest) continue
        if (seen.add(r.path)) items += PaletteItem("go:${r.path}", "Go to ${r.title}", null, emptyList(), null) { Nav.go(r.path) }
    }
    return items
}

/** The command palette (Ctrl+/): type to filter, arrows to move, Enter to run. */
val CommandPalette =
    FC<Props>("CommandPalette") {
        val ui = useStore(ShellState)
        val (query, setQuery) = useState("")
        val (index, setIndex) = useState(0)
        useEffect(ui.paletteOpen) {
            setQuery("")
            setIndex(0)
        }
        if (!ui.paletteOpen) return@FC
        val all = paletteItems()
        val matches = all.filter { paletteMatches(it, query) }.take(30)
        val selected = index.coerceIn(0, (matches.size - 1).coerceAtLeast(0))

        fun run(item: PaletteItem) {
            ShellState.closePalette()
            item.run()
        }
        Modal {
            open = true
            title = "Command palette"
            onClose = { ShellState.closePalette() }
            testId = "command-palette"
            div {
                className = cx("shell-palette-input")
                Icon { name = IconName.Search }
                label {
                    className = cx("sr-only")
                    htmlFor = atrium.core.ui.id("palette-input")
                    +"Search commands"
                }
                input {
                    id = atrium.core.ui.id("palette-input")
                    asDynamic()["data-autofocus"] = "true"
                    placeholder = "Type a command or page…"
                    value = query
                    role = atrium.core.ui.role("combobox")
                    ariaExpanded = true
                    asDynamic()["aria-controls"] = "palette-list"
                    asDynamic()["aria-activedescendant"] = matches.getOrNull(selected)?.let { "palette-${it.id}" } ?: ""
                    asDynamic().autoComplete = "off"
                    onChange = { e ->
                        setQuery(e.target.value)
                        setIndex(0)
                    }
                    onKeyDown = { e ->
                        when (e.key) {
                            "ArrowDown" -> {
                                e.preventDefault()
                                setIndex((selected + 1).coerceAtMost(matches.size - 1))
                            }

                            "ArrowUp" -> {
                                e.preventDefault()
                                setIndex((selected - 1).coerceAtLeast(0))
                            }

                            "Enter" -> {
                                e.preventDefault()
                                matches.getOrNull(selected)?.let { run(it) }
                            }
                        }
                    }
                }
            }
            div {
                id = atrium.core.ui.id("palette-list")
                className = cx("shell-palette-list")
                role = atrium.core.ui.role("listbox")
                ariaLabel = "Commands"
                if (matches.isEmpty()) {
                    div {
                        className = cx("ui-field-hint")
                        asDynamic().style = js("({padding: '10px'})")
                        +"No matching commands"
                    }
                }
                for ((i, item) in matches.withIndex()) {
                    button {
                        key = react.Key(item.id)
                        id = atrium.core.ui.id("palette-${item.id}")
                        type = "button".unsafeCast<ButtonType>()
                        role = atrium.core.ui.role("option")
                        ariaSelected = i == selected
                        tabIndex = -1
                        className = cx("ui-menu-item", "shell-palette-item")
                        onMouseMove = { if (i != selected) setIndex(i) }
                        onClick = { run(item) }
                        Icon { name = item.icon ?: IconName.Right }
                        span {
                            className = cx("truncate")
                            +item.label
                        }
                        item.shortcut?.let { keys ->
                            span {
                                className = cx("ui-menu-item-meta")
                                Kbd { this.keys = Shortcuts.caps(keys) }
                            }
                        }
                    }
                }
            }
        }
    }

/** The keyboard shortcuts list (from the palette, the account menu, or `?`). */
val ShortcutsDialog =
    FC<Props>("ShortcutsDialog") {
        val ui = useStore(ShellState)
        Modal {
            open = ui.shortcutsOpen
            title = "Keyboard shortcuts"
            onClose = { ShellState.showShortcuts(false) }
            table {
                asDynamic().style = js("({width: '100%', borderCollapse: 'collapse'})")
                tbody {
                    for (s in Registry.shortcuts) {
                        tr {
                            key = react.Key(s.id)
                            td {
                                asDynamic().style = js("({padding: '6px 0'})")
                                +s.label
                            }
                            td {
                                asDynamic().style = js("({textAlign: 'right'})")
                                Kbd { keys = Shortcuts.caps(s.keys) }
                            }
                        }
                    }
                }
            }
        }
    }

package atrium.features.sidebar

import atrium.app.PaletteItem
import atrium.app.ShellState
import atrium.app.TopBarItemProps
import atrium.app.paletteItems
import atrium.app.paletteMatches
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSummary
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState
import web.html.ButtonType

/** The palette's shortcut. */
const val PALETTE_KEYS = "Mod+K"

/** Whether the search palette (Ctrl+K) is open. */
object SearchPalette : Store<Boolean>(false) {
    fun open() {
        ShellState.closeDrawer()
        ShellState.closePalette()
        set(true)
    }

    fun close() = set(false)
}

/** One palette row. [group] is `chats` or `features`. */
data class PaletteRow(
    val id: String,
    val label: String,
    val sub: String?,
    val icon: IconName,
    val group: String,
    val run: () -> Unit,
)

/** Building the palette's rows (unit-tested). */
object PaletteLogic {
    const val MAX_CHATS = 8
    const val MAX_FEATURES = 8

    /** Chats first (recent ones when [query] is blank, else [found]), then the matching features and pages. */
    fun rows(
        query: String,
        recent: List<ChatSummary>,
        found: List<ChatSummary>?,
        features: List<PaletteItem>,
        nowMs: Double = kotlin.js.Date.now(),
    ): List<PaletteRow> {
        val q = query.trim()
        val chats = (
            if (q.isEmpty()) {
                recent.distinctBy { it.id }.sortedByDescending { Format.epochSeconds(it.updatedAt) }.take(6)
            } else {
                found.orEmpty().take(MAX_CHATS)
            }
        )
        val chatRows =
            chats.map { c ->
                PaletteRow(
                    id = "chat:${c.id}",
                    label = SidebarLogic.titleOf(c.title),
                    sub =
                        c.snippet
                            ?.takeIf { it.messageId != null }
                            ?.text
                            ?.takeIf { it.isNotBlank() }
                            ?: Format.age(Format.epochSeconds(c.updatedAt), nowMs),
                    icon = if (c.archived) IconName.Archive else IconName.Prompt,
                    group = "chats",
                    run = { Nav.go("/c/${c.id}") },
                )
            }
        val seeAll =
            if (q.isNotEmpty() && found != null && found.size > MAX_CHATS) {
                listOf(
                    PaletteRow("search:all", "See all results for “$q”", null, IconName.Search, "chats") {
                        SidebarSearch.setQuery(q)
                        ShellState.reveal("chats")
                    },
                )
            } else {
                emptyList()
            }
        val featureRows =
            features
                .filter { it.id != "sidebar.search" && paletteMatches(it, q) }
                .take(if (q.isEmpty()) 6 else MAX_FEATURES)
                .map { PaletteRow("cmd:${it.id}", it.label, null, it.icon ?: IconName.Right, "features", it.run) }
        return chatRows + seeAll + featureRows
    }
}

/** Mounts the palette (a top-bar item that draws nothing until the palette opens). */
val SearchPaletteHost =
    FC<TopBarItemProps>("SidebarSearchPaletteHost") {
        val open = useStore(SearchPalette)
        val importing = useStore(ImportRequest)
        if (open) PaletteDialog()
        if (importing) ImportDialog { onClose = { ImportRequest.set(false) } }
    }

private val PaletteDialog =
    FC<Props>("SidebarSearchPalette") {
        val sidebar = useStore(SidebarStore)
        val (query, setQuery) = useState("")
        val (index, setIndex) = useState(0)
        val (found, setFound) = useState<List<ChatSummary>?>(null)
        val (searching, setSearching) = useState(false)
        useEffect(query) {
            val q = query.trim()
            if (!SidebarLogic.searchable(q)) {
                setFound(null)
                setSearching(false)
                return@useEffect
            }
            setSearching(true)
            delay(150)
            val result =
                try {
                    SidebarApi
                        .page(
                            null,
                            sidebar.sort,
                            archived = SidebarLogic.archivedParam(q),
                            q = q,
                            limit = PaletteLogic.MAX_CHATS + 1,
                        ).items
                } catch (_: ApiProblem) {
                    emptyList()
                }
            setFound(result)
            setSearching(false)
        }
        val rows = PaletteLogic.rows(query, sidebar.pinned.items + sidebar.chats.items, found, paletteItems())
        val selected = index.coerceIn(0, (rows.size - 1).coerceAtLeast(0))

        fun run(row: PaletteRow) {
            SearchPalette.close()
            row.run()
        }
        Modal {
            open = true
            title = t("sidebar.palette", "Search")
            onClose = { SearchPalette.close() }
            testId = "search-palette"
            div {
                className = cx("shell-palette-input")
                Icon { name = IconName.Search }
                label {
                    className = cx("sr-only")
                    htmlFor = atrium.core.ui.id("sidebar-palette-input")
                    +t("sidebar.palette-label", "Search chats and features")
                }
                input {
                    id = atrium.core.ui.id("sidebar-palette-input")
                    asDynamic()["data-autofocus"] = "true"
                    asDynamic()["data-testid"] = "search-palette-input"
                    placeholder = t("sidebar.palette-placeholder", "Search chats and features…")
                    value = query
                    role = atrium.core.ui.role("combobox")
                    ariaExpanded = true
                    asDynamic()["aria-controls"] = "sidebar-palette-chats sidebar-palette-features"
                    asDynamic()["aria-activedescendant"] = rows.getOrNull(selected)?.let { "sp-${it.id}" } ?: ""
                    asDynamic().autoComplete = "off"
                    onChange = { e ->
                        setQuery(e.target.value)
                        setIndex(0)
                    }
                    onKeyDown = { e ->
                        when (e.key) {
                            "ArrowDown" -> {
                                e.preventDefault()
                                setIndex((selected + 1).coerceAtMost(rows.size - 1))
                            }

                            "ArrowUp" -> {
                                e.preventDefault()
                                setIndex((selected - 1).coerceAtLeast(0))
                            }

                            "Enter" -> {
                                e.preventDefault()
                                rows.getOrNull(selected)?.let { run(it) }
                            }
                        }
                    }
                }
                if (searching) Spinner { small = true }
            }
            div {
                className = cx("shell-palette-list", "sidebar-palette-list")
                if (rows.isEmpty() && !searching) {
                    div {
                        className = cx("ui-field-hint", "sidebar-palette-empty")
                        role = atrium.core.ui.role("status")
                        +t("sidebar.palette-empty", "Nothing matches “{q}”", "q" to query.trim())
                    }
                }
                for ((group, heading) in listOf(
                    "chats" to if (query.isBlank()) t("sidebar.recent", "Recent chats") else t("sidebar.chats", "Chats"),
                    "features" to t("sidebar.features", "Go to"),
                )) {
                    val inGroup = rows.withIndex().filter { it.value.group == group }
                    if (inGroup.isEmpty()) continue
                    div {
                        key = react.Key("h-$group")
                        id = atrium.core.ui.id("sidebar-palette-h-$group")
                        className = cx("ui-menu-group")
                        +heading
                    }
                    div {
                        key = react.Key("g-$group")
                        id = atrium.core.ui.id("sidebar-palette-$group")
                        role = atrium.core.ui.role("listbox")
                        asDynamic()["aria-labelledby"] = "sidebar-palette-h-$group"
                        for ((i, row) in inGroup) {
                            button {
                                key = react.Key(row.id)
                                id = atrium.core.ui.id("sp-${row.id}")
                                type = "button".unsafeCast<ButtonType>()
                                role = atrium.core.ui.role("option")
                                ariaSelected = i == selected
                                tabIndex = -1
                                className = cx("ui-menu-item", "shell-palette-item", "sidebar-palette-item")
                                asDynamic()["data-testid"] = "search-palette-row"
                                asDynamic()["data-row-id"] = row.id
                                onMouseMove = { if (i != selected) setIndex(i) }
                                onClick = { run(row) }
                                Icon { name = row.icon }
                                span {
                                    className = cx("sidebar-palette-text")
                                    span {
                                        className = cx("truncate")
                                        +row.label
                                    }
                                    row.sub?.let {
                                        span {
                                            className = cx("sidebar-palette-sub", "truncate")
                                            +it
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

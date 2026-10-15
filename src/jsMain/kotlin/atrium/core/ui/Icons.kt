package atrium.core.ui

import react.FC
import react.Props
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.svg

/**
 * Atrium's line icons (24×24 grid, 1.6 stroke, round caps). Many follow the geometry of Feather's icons (MIT,
 * © Cole Bemis; e.g. [Search], [Note], [Book], [Terminal], [Prompt] = `message-square`, [Image], [Users], [Link],
 * [Clip], [Globe]), redrawn as shorter path data; the licence is in `licences/feather-MIT.txt` and on the licences
 * page (NOTICES.md). [Mark] (the logo, 32×32) and the others are our own. Add an icon by appending an entry with its
 * path data. Render with `Icon { name = IconName.Plus }`.
 */
enum class IconName(
    vararg val paths: String,
) {
    Plus("M12 5v14M5 12h14"),
    Search("M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.3-4.3"),
    Image(
        "M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 11a2 2 0 1 0 0-4 2 2 0 0 0 0 4zM21 15l-3.1-3.1a2 2 0 0 0-2.8 0L6 21",
    ),
    Note("M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9zM14 3v6h6M8 13h8M8 17h5"),
    Book("M4 19.5A2.5 2.5 0 0 1 6.5 17H20V3H6.5A2.5 2.5 0 0 0 4 5.5zM4 19.5A2.5 2.5 0 0 0 6.5 22H20v-5"),
    Bot("M12 8V4H8M4 8h16v12H4zM2 14h2M20 14h2M9 13v2M15 13v2"),
    Terminal("M4 17l6-6-6-6M12 19h8"),
    Plug("M9 2v6M15 2v6M6 8h12v4a6 6 0 0 1-12 0zM12 18v4"),
    Prompt("M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2zM8 8h8M8 12h5"),
    Funnel("M3 4h18l-7 8v6l-4 2v-8z"),
    Hash("M4 9h16M4 15h16M10 3 8 21M16 3l-2 18"),
    Folder("M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"),
    Home("M3 11l9-7 9 7M5 10v10h14V10"),
    Sliders("M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1M15 4v4M9 10v4M17 16v4"),
    Clip("M21.4 11.1l-9.2 9.2a6 6 0 0 1-8.5-8.5l9.2-9.2a4 4 0 0 1 5.7 5.7l-9.2 9.2a2 2 0 0 1-2.8-2.8l8.5-8.5"),
    Up("M12 19V5M5 12l7-7 7 7"),
    Mic("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM19 11a7 7 0 0 1-14 0M12 18v3"),
    Globe("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"),
    Down("M6 9l6 6 6-6"),
    Right("M9 6l6 6-6 6"),
    Left("M15 6l-6 6 6 6"),
    ArrowLeft("M19 12H5M11 6l-6 6 6 6"),
    Panel("M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 3v18"),
    Pin("M12 17v5M9 3h6l-1 6 3 3v2H7v-2l3-3z"),
    Users("M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM22 21v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8"),
    User("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0"),
    Link("M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7"),
    Server("M3 4h18v6H3zM3 14h18v6H3zM7 7h.01M7 17h.01"),
    Menu("M4 6h16M4 12h16M4 18h16"),
    Share("M4 12v8h16v-8M12 3v13M7 8l5-5 5 5"),
    Clock("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3 2"),
    Calendar("M3 6h18v15H3zM3 10h18M8 3v4M16 3v4"),
    Code("M8 7l-5 5 5 5M16 7l5 5-5 5"),
    Sort("M4 6h16M7 12h10M10 18h4"),
    Close("M6 6l12 12M18 6L6 18"),
    Check("M5 12.5l4.5 4.5L19 7"),
    Trash("M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"),
    Pencil("M4 20h4L19 9l-4-4L4 16zM13 7l4 4"),
    Copy("M9 9h11v11H9zM5 15H4V4h11v1"),
    More("M5 11a1 1 0 1 0 0 2 1 1 0 1 0 0-2zM12 11a1 1 0 1 0 0 2 1 1 0 1 0 0-2zM19 11a1 1 0 1 0 0 2 1 1 0 1 0 0-2z"),
    SignOut("M15 4h4v16h-4M10 8l-4 4 4 4M6 12h11"),
    Refresh("M20 11a8 8 0 1 0-2.3 5.7M20 4v7h-7"),
    Stop("M7 7h10v10H7z"),
    Alert("M12 3l9.5 17H2.5zM12 10v4M12 17h.01"),
    Info("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v6M12 7.5h.01"),
    Question("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9.5 9a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6V14M12 17.5h.01"),
    Eye("M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z"),
    EyeOff(
        "M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-3.2 4M6.6 6.6C3.9 8.4 2 12 2 12s3.6 7 10 7a9.6 9.6 0 0 0 5.4-1.6M9.9 9.9a3 3 0 0 0 4.2 4.2",
    ),
    Keyboard("M3 6h18v12H3zM7 10h.01M11 10h.01M15 10h.01M7 14h10"),
    Command("M9 6a3 3 0 1 0-3 3h12a3 3 0 1 0-3-3v12a3 3 0 1 0 3-3H6a3 3 0 1 0 3 3z"),
    Spark("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM19 16l.7 2.3L22 19l-2.3.7L19 22l-.7-2.3L16 19l2.3-.7z"),
    Mail("M3 5h18v14H3zM3 6l9 7 9-7"),
    Lock("M6 11h12v10H6zM8 11V7a4 4 0 0 1 8 0v4"),
    Upload("M12 16V4M7 9l5-5 5 5M4 20h16"),
    Download("M12 4v12M7 11l5 5 5-5M4 20h16"),
    External("M14 4h6v6M20 4l-9 9M18 14v6H4V6h6"),
    Archive("M3 4h18v4H3zM5 8v12h14V8M10 12h4"),
    Star("M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3l-5.6 2.9 1.1-6.2L3 9.6l6.2-.9z"),
    Tag("M3 12V3h9l9 9-9 9zM7.5 7.5h.01"),
    Volume("M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12"),
    Grid("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"),
    List("M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"),
    Shield("M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"),
    Memory("M12 4a8 8 0 1 0 8 8M12 8v4l3 2M17 3v4h4"),
    Wave("M3 12h2M7 8v8M11 5v14M15 9v6M19 7v10M21 12h0"),
    Bell("M6 9a6 6 0 0 1 12 0c0 6.5 2.5 8 2.5 8h-17S6 15.5 6 9zM10.3 20.5a2 2 0 0 0 3.4 0"),
    Chart("M4 20h16M7 20v-6M12 20V5M17 20v-10"),
    Mark("M4 26C4 14 9 6 16 6s12 8 12 20M10 26c0-8 2.7-13 6-13s6 5 6 13M16 6v4"),
}

external interface IconProps : Props {
    var name: IconName

    /** Pixel size (default 16; CSS can override through the `ui-icon` class). */
    var size: Int?

    /** Extra class names. */
    var extraClass: String?

    /** Accessible label; without it the icon is decorative (`aria-hidden`). */
    var label: String?
}

val Icon =
    FC<IconProps>("Icon") { props ->
        svg {
            className = cx("ui-icon", props.extraClass)
            viewBox = if (props.name == IconName.Mark) "0 0 32 32" else "0 0 24 24"
            props.size?.let {
                width = it.toDouble()
                height = it.toDouble()
            }
            val label = props.label
            if (label != null) {
                role = role("img")
                ariaLabel = label
            } else {
                ariaHidden = true
            }
            asDynamic().focusable = "false"
            for (d in props.name.paths) {
                path { this.d = d }
            }
        }
    }

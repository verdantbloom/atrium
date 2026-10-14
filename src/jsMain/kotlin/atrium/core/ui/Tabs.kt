package atrium.core.ui

import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useRef
import web.html.ButtonType
import web.html.HTMLDivElement

/** One tab of [Tabs]. */
data class TabItem(
    val id: String,
    val label: String,
    /** A live count after the label (`span.ui-badge`), or null. */
    val badge: FC<Props>? = null,
)

external interface TabsProps : Props {
    var items: List<TabItem>
    var selected: String
    var onSelect: (String) -> Unit
    var ariaLabel: String

    /** Prefix for tab/panel ids: tab `<prefix>-tab-<id>` controls panel `<prefix>-panel-<id>`. */
    var idPrefix: String?
    var extraClass: String?
}

/**
 * A tab list (`role="tablist"`) with roving focus: arrow keys move between tabs and select them. Render the panel
 * yourself with `id = "<prefix>-panel-<id>"`, `role = tabpanel` and `aria-labelledby = "<prefix>-tab-<id>"`.
 */
val Tabs =
    FC<TabsProps>("Tabs") { props ->
        val ref = useRef<HTMLDivElement>(null)
        val prefix = props.idPrefix ?: "tabs"
        div {
            this.ref = ref
            className = cx("ui-tabs", props.extraClass)
            role = role("tablist")
            ariaLabel = props.ariaLabel
            onKeyDown = { e ->
                val ids = props.items.map { it.id }
                val i = ids.indexOf(props.selected)
                val next =
                    when (e.key) {
                        "ArrowRight" -> (i + 1) % ids.size
                        "ArrowLeft" -> (i - 1 + ids.size) % ids.size
                        "Home" -> 0
                        "End" -> ids.size - 1
                        else -> null
                    }
                if (next != null && ids.isNotEmpty()) {
                    e.preventDefault()
                    props.onSelect(ids[next])
                    ref.current
                        .asDynamic()
                        ?.querySelector("#$prefix-tab-${ids[next]}")
                        ?.focus()
                }
            }
            for (t in props.items) {
                button {
                    key = react.Key(t.id)
                    id = id("$prefix-tab-${t.id}")
                    type = "button".unsafeCast<ButtonType>()
                    role = role("tab")
                    className = cx("ui-tab")
                    ariaSelected = t.id == props.selected
                    asDynamic()["aria-controls"] = "$prefix-panel-${t.id}"
                    tabIndex = if (t.id == props.selected) 0 else -1
                    onClick = { props.onSelect(t.id) }
                    +t.label
                    t.badge?.let { badge ->
                        span {
                            className = cx("ui-tab-badge")
                            badge()
                        }
                    }
                }
            }
        }
    }

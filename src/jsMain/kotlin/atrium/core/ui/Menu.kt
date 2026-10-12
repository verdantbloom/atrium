package atrium.core.ui

import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement
import web.html.HTMLDivElement

/** An entry of a [Menu]. */
sealed interface MenuEntry

data class MenuItem(
    val label: String,
    val onSelect: () -> Unit,
    val icon: IconName? = null,
    /** Right-aligned hint (a shortcut, a size). */
    val meta: String? = null,
    val danger: Boolean = false,
    val disabled: Boolean = false,
    /** Non-null makes it a radio item (`menuitemradio`) with this checked state. */
    val checked: Boolean? = null,
    val testId: String? = null,
) : MenuEntry

data class MenuGroup(
    val label: String,
) : MenuEntry

data object MenuSeparator : MenuEntry

external interface MenuProps : Props {
    var items: List<MenuEntry>

    /** Called after an item was chosen (close the popover here). */
    var onDone: () -> Unit
    var ariaLabel: String?
}

/** A list of actions with arrow-key navigation (`role="menu"`). Usually rendered by [MenuButton]. */
val Menu =
    FC<MenuProps>("Menu") { props ->
        val ref = useRef<HTMLDivElement>(null)
        useEffect(Unit) {
            // The popover is invisible until it has been positioned; focus the first item once it can take focus.
            repeat(20) {
                kotlinx.coroutines.delay(16)
                val root = ref.current.asDynamic() ?: return@useEffect
                if (root.contains(web.dom.document.activeElement) == true) return@useEffect
                focusables(root).firstOrNull()?.focus()
            }
        }
        div {
            this.ref = ref
            className = cx("ui-menu")
            role = role("menu")
            props.ariaLabel?.let { ariaLabel = it }
            onKeyDown = { e ->
                val items = focusables(ref.current)
                val active = web.dom.document.activeElement
                val i = items.indexOfFirst { it === active }
                val next =
                    when (e.key) {
                        "ArrowDown" -> if (i < 0) 0 else (i + 1) % items.size
                        "ArrowUp" -> if (i <= 0) items.size - 1 else i - 1
                        "Home" -> 0
                        "End" -> items.size - 1
                        else -> null
                    }
                if (next != null && items.isNotEmpty()) {
                    e.preventDefault()
                    items[next].focus()
                }
            }
            for ((index, entry) in props.items.withIndex()) {
                when (entry) {
                    is MenuGroup -> {
                        div {
                            key = react.Key("g$index")
                            className = cx("ui-menu-group")
                            role = role("presentation")
                            +entry.label
                        }
                    }

                    is MenuSeparator -> {
                        div {
                            key = react.Key("s$index")
                            className = cx("ui-menu-sep")
                            role = role("separator")
                        }
                    }

                    is MenuItem -> {
                        button {
                            key = react.Key("i$index")
                            type = "button".unsafeCast<ButtonType>()
                            className = cx("ui-menu-item", "ui-menu-item--danger".takeIf { entry.danger })
                            role = role(if (entry.checked != null) "menuitemradio" else "menuitem")
                            entry.checked?.let { ariaChecked = ariaChecked(it) }
                            disabled = entry.disabled
                            tabIndex = -1
                            entry.testId?.let { asDynamic()["data-testid"] = it }
                            onClick = {
                                entry.onSelect()
                                props.onDone()
                            }
                            entry.icon?.let { Icon { name = it } }
                            span {
                                className = cx("truncate")
                                +entry.label
                            }
                            entry.meta?.let {
                                span {
                                    className = cx("ui-menu-item-meta")
                                    +it
                                }
                            }
                        }
                    }
                }
            }
        }
    }

external interface MenuButtonProps : Props {
    var items: List<MenuEntry>

    /** Accessible name of the trigger (and of the menu). */
    var label: String

    /** Icon trigger (default [IconName.More]); ignored when [text] is set. */
    var icon: IconName?

    /** Text trigger instead of an icon button. */
    var text: String?
    var placement: Placement?
    var testId: String?
    var size: ButtonSize?
}

/** A button that opens a [Menu] in a [Popover]. */
val MenuButton =
    FC<MenuButtonProps>("MenuButton") { props ->
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        val wrapper = useRef<HTMLDivElement>(null)
        div {
            this.ref = wrapper
            asDynamic().style = js("({display: 'inline-flex'})")
            if (props.text != null) {
                button {
                    this.ref = anchor
                    type = "button".unsafeCast<ButtonType>()
                    className = cx("ui-btn", "ui-btn--ghost", "ui-btn--sm")
                    ariaHasPopup = popupMenu
                    ariaExpanded = open
                    props.testId?.let { asDynamic()["data-testid"] = it }
                    onClick = { setOpen(!open) }
                    +props.text!!
                    Icon { name = IconName.Down }
                }
            } else {
                IconButton {
                    icon = props.icon ?: IconName.More
                    label = props.label
                    hasPopup = true
                    expanded = open
                    size = props.size
                    testId = props.testId
                    onClick = { setOpen(!open) }
                }
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = (anchor.current ?: wrapper.current?.asDynamic()?.firstElementChild).unsafeCast<web.dom.Element?>()
            placement = props.placement ?: Placement.BottomEnd
            surfaceRole = "presentation"
            Menu {
                items = props.items
                ariaLabel = props.label
                onDone = {
                    setOpen(false)
                    // `dynamic` already: calling asDynamic() on it would be a JS method call (and throw).
                    val trigger: dynamic = anchor.current ?: wrapper.current?.asDynamic()?.firstElementChild
                    trigger?.focus()
                }
            }
        }
    }

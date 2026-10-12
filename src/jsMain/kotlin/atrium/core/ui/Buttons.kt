package atrium.core.ui

import react.FC
import react.PropsWithChildren
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.span
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement
import web.html.submit

/** Button variants (`ui-btn--<variant>`). */
enum class ButtonVariant(
    val css: String?,
) {
    Secondary(null),
    Primary("ui-btn--primary"),
    Ghost("ui-btn--ghost"),
    Danger("ui-btn--danger"),
}

enum class ButtonSize(
    val css: String?,
) {
    Sm("ui-btn--sm"),
    Md(null),
    Lg("ui-btn--lg"),
}

external interface ButtonProps : PropsWithChildren {
    var variant: ButtonVariant?
    var size: ButtonSize?
    var icon: IconName?

    /** Shows a spinner and disables the button. */
    var loading: Boolean?
    var disabled: Boolean?

    /** `submit` inside forms; default `button`. */
    var submit: Boolean?
    var block: Boolean?
    var onClick: (() -> Unit)?
    var ariaLabel: String?
    var testId: String?
    var extraClass: String?
}

/** A text button. `Button { variant = ButtonVariant.Primary; icon = IconName.Plus; +"New" ; onClick = {...} }` */
val Button =
    FC<ButtonProps>("Button") { props ->
        val loading = props.loading == true
        button {
            type = if (props.submit == true) ButtonType.submit else "button".unsafeCast<ButtonType>()
            className = cx("ui-btn", props.variant?.css, props.size?.css, "ui-btn--block".takeIf { props.block == true }, props.extraClass)
            disabled = props.disabled == true || loading
            props.ariaLabel?.let { ariaLabel = it }
            if (loading) ariaBusy = true
            props.testId?.let { asDynamic()["data-testid"] = it }
            onClick = { props.onClick?.invoke() }
            when {
                loading -> Spinner { small = true }
                props.icon != null -> Icon { name = props.icon!! }
            }
            +props.children
        }
    }

external interface IconButtonProps : PropsWithChildren {
    var icon: IconName

    /** Required: the accessible name, also shown as a tooltip. */
    var label: String
    var onClick: (() -> Unit)?
    var pressed: Boolean?
    var disabled: Boolean?
    var size: ButtonSize?

    /** Hide the tooltip (when the label is visible elsewhere). */
    var noTooltip: Boolean?
    var hasPopup: Boolean?
    var expanded: Boolean?
    var extraClass: String?
    var testId: String?
    var submit: Boolean?
}

/** A square icon-only button with an accessible label and a tooltip. */
val IconButton =
    FC<IconButtonProps>("IconButton") { props ->
        val ref = useRef<HTMLButtonElement>(null)
        val (tip, setTip) = useState(false)
        button {
            this.ref = ref
            type = if (props.submit == true) ButtonType.submit else "button".unsafeCast<ButtonType>()
            className =
                cx(
                    "ui-icon-btn",
                    when (props.size) {
                        ButtonSize.Sm -> "ui-icon-btn--sm"
                        ButtonSize.Lg -> "ui-icon-btn--lg"
                        else -> null
                    },
                    props.extraClass,
                )
            ariaLabel = props.label
            props.pressed?.let { ariaPressed = ariaPressed(it) }
            if (props.hasPopup == true) ariaHasPopup = popupMenu
            props.expanded?.let { ariaExpanded = it }
            disabled = props.disabled == true
            props.testId?.let { asDynamic()["data-testid"] = it }
            onClick = { props.onClick?.invoke() }
            if (props.noTooltip != true) {
                onMouseEnter = { setTip(true) }
                onMouseLeave = { setTip(false) }
                onFocus = { e -> if (e.target.asDynamic().matches(":focus-visible") == true) setTip(true) }
                onBlur = { setTip(false) }
            }
            Icon { name = props.icon }
            +props.children
        }
        if (tip && props.expanded != true) {
            TooltipBubble {
                text = props.label
                anchor = ref.current
            }
        }
    }

external interface KbdProps : react.Props {
    /** Key caps, e.g. `listOf("Ctrl", "⇧", "O")`. See [atrium.app.Shortcuts.caps]. */
    var keys: List<String>
}

/** Keyboard hint caps (`Ctrl ⇧ O`). */
val Kbd =
    FC<KbdProps>("Kbd") { props ->
        span {
            className = cx("ui-kbd")
            ariaHidden = true
            for (k in props.keys) span { +k }
        }
    }

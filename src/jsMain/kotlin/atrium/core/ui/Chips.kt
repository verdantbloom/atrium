package atrium.core.ui

import react.FC
import react.PropsWithChildren
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.span
import web.html.ButtonType

external interface ChipProps : PropsWithChildren {
    var label: String
    var icon: IconName?

    /** Toggle chips (the composer's tool chips) set this; plain chips leave it null. */
    var pressed: Boolean?
    var onClick: (() -> Unit)?

    /** Shows a remove (×) button. */
    var onRemove: (() -> Unit)?
    var small: Boolean?
    var testId: String?
}

/** A rounded chip: a toggle (with [ChipProps.pressed]), an action, or a removable token. */
val Chip =
    FC<ChipProps>("Chip") { props ->
        val cls = cx("ui-chip", "ui-chip--sm".takeIf { props.small == true })
        if (props.onClick != null || props.pressed != null) {
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cls
                props.pressed?.let { ariaPressed = ariaPressed(it) }
                props.testId?.let { asDynamic()["data-testid"] = it }
                onClick = { props.onClick?.invoke() }
                props.icon?.let { Icon { name = it } }
                +props.label
                +props.children
            }
        } else {
            span {
                className = cls
                props.testId?.let { asDynamic()["data-testid"] = it }
                props.icon?.let { Icon { name = it } }
                span {
                    className = cx("truncate")
                    +props.label
                }
                +props.children
                props.onRemove?.let { remove ->
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("ui-chip-remove")
                        ariaLabel = "Remove ${props.label}"
                        onClick = { remove() }
                        Icon {
                            name = IconName.Close
                            size = 12
                        }
                    }
                }
            }
        }
    }

/** Tag colours ([TagProps.tone]). */
enum class TagTone(
    val css: String?,
) {
    Accent(null),
    Muted("ui-tag--muted"),
    Ok("ui-tag--ok"),
    Warn("ui-tag--warn"),
    Danger("ui-tag--danger"),
}

external interface TagProps : PropsWithChildren {
    var icon: IconName?
    var tone: TagTone?
}

/** A small label (`ui-tag`): active composer toggles, statuses, roles. */
val Tag =
    FC<TagProps>("Tag") { props ->
        span {
            className = cx("ui-tag", props.tone?.css)
            props.icon?.let { Icon { name = it } }
            +props.children
        }
    }

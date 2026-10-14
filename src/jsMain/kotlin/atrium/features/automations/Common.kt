package atrium.features.automations

import atrium.core.nav.Link
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.id
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useId
import web.html.InputType

external interface BackLinkProps : Props {
    var to: String
    var label: String
}

/** "← Automations" above a page. */
val BackLink =
    FC<BackLinkProps>("AutomationsBackLink") { props ->
        Link {
            to = props.to
            className = cx("automations-back")
            Icon { name = IconName.ArrowLeft }
            +props.label
        }
    }

/** One choice of a [PickList]. */
data class PickItem(
    val id: String,
    val label: String,
    val sub: String? = null,
)

external interface PickListProps : Props {
    var label: String
    var items: List<PickItem>
    var selected: List<String>
    var onChange: (List<String>) -> Unit
    var emptyText: String
    var hint: String?
    var error: String?
    var max: Int
    var testId: String
}

/**
 * Checkboxes for tool servers or knowledge bases. Selected ids that are not offered anymore (no longer readable)
 * stay listed as unavailable, so they can be removed before saving.
 */
val PickList =
    FC<PickListProps>("AutomationsPickList") { props ->
        val generated = useId()
        val base = "pick$generated"
        val known = props.items.map { it.id }.toSet()
        val missing = props.selected.filter { it !in known }.map { PickItem(it, "Not available to you anymore", it) }
        val all = props.items + missing
        val full = props.selected.size >= props.max
        div {
            className = cx("automations-pick")
            role = atrium.core.ui.role("group")
            ariaLabelledBy = id("$base-label")
            asDynamic()["data-testid"] = props.testId
            span {
                id = id("$base-label")
                className = cx("ui-field-label")
                +props.label
            }
            if (all.isEmpty()) {
                span {
                    className = cx("automations-hint")
                    +props.emptyText
                }
            } else {
                ul {
                    className = cx("automations-pick-list")
                    for ((i, item) in all.withIndex()) {
                        val checked = item.id in props.selected
                        li {
                            key = react.Key(item.id)
                            className = cx("automations-pick-item", "automations-pick-item--missing".takeIf { item.id !in known })
                            input {
                                id = id("$base-$i")
                                type = "checkbox".unsafeCast<InputType>()
                                this.checked = checked
                                disabled = !checked && (full || item.id !in known)
                                onChange = { e ->
                                    val on = e.target.checked
                                    props.onChange(if (on) props.selected + item.id else props.selected - item.id)
                                }
                            }
                            label {
                                htmlFor = id("$base-$i")
                                span {
                                    className = cx("automations-pick-name")
                                    +item.label
                                }
                                item.sub?.takeIf { it.isNotBlank() }?.let {
                                    span {
                                        className = cx("automations-pick-sub")
                                        +it
                                    }
                                }
                            }
                        }
                    }
                }
            }
            props.hint?.let {
                span {
                    className = cx("automations-hint")
                    +it
                }
            }
            props.error?.let {
                span {
                    className = cx("ui-field-error")
                    role = atrium.core.ui.role("alert")
                    +it
                }
            }
        }
    }

package atrium.features.adminconnectionsmodels

import atrium.core.api.Model
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useState

internal external interface OrderDialogProps : Props {
    /** The models of the picker, in their current order. */
    var models: List<Model>

    /** Store the new order (empty = the connections' own order). */
    var onSave: suspend (List<String>) -> Unit
    var onClose: () -> Unit
}

/** Put the model picker in order with move up / move down buttons. */
internal val OrderDialog =
    FC<OrderDialogProps>("AdminModelsOrderDialog") { props ->
        val names = props.models.associate { it.id to it.name }
        val (ids, setIds) = useState { props.models.map { it.id } }
        val (saving, setSaving) = useState(false)
        val (error, setError) = useState<String?>(null)

        fun save(order: List<String>) {
            setSaving(true)
            setError(null)
            AppScope.launch {
                try {
                    props.onSave(order)
                } catch (e: Throwable) {
                    setError(ConnectionsLogic.errorText(e))
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = t("$P.order.title", "Model order")
            testId = "$P-order-dialog"
            onClose = { if (!saving) props.onClose() }
            footer =
                div.create {
                    className = cx("$P-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        testId = "$P-order-reset"
                        onClick = { save(emptyList()) }
                        +t("$P.order.reset", "Use the connections' order")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "$P-order-save"
                        onClick = { save(ids) }
                        +t("$P.order.save", "Save order")
                    }
                }
            p {
                className = cx("$P-hint")
                +t("$P.order.hint", "The model picker lists models in this order, for everyone.")
            }
            div {
                className = cx("$P-order-tools")
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Sort
                    testId = "$P-order-az"
                    onClick = { setIds { list -> list.sortedBy { (names[it] ?: it).lowercase() } } }
                    +t("$P.order.az", "Sort A–Z")
                }
            }
            ol {
                className = cx("$P-order-list")
                asDynamic()["data-testid"] = "$P-order-list"
                for ((i, id) in ids.withIndex()) {
                    val name = names[id] ?: id
                    li {
                        key = react.Key(id)
                        className = cx("$P-order-row")
                        asDynamic()["data-model-id"] = id
                        span {
                            className = cx("$P-order-pos")
                            +"${i + 1}"
                        }
                        div {
                            className = cx("$P-order-name")
                            span {
                                className = cx("truncate")
                                +name
                            }
                            if (name != id) {
                                span {
                                    className = cx("$P-hint", "truncate")
                                    +id
                                }
                            }
                        }
                        IconButton {
                            icon = IconName.Up
                            label = t("$P.order.up", "Move {name} up", "name" to name)
                            size = ButtonSize.Sm
                            disabled = i == 0
                            testId = "$P-order-up"
                            onClick = { setIds { ModelsLogic.move(it, i, -1) } }
                        }
                        IconButton {
                            icon = IconName.Down
                            label = t("$P.order.down", "Move {name} down", "name" to name)
                            size = ButtonSize.Sm
                            disabled = i == ids.lastIndex
                            testId = "$P-order-down"
                            onClick = { setIds { ModelsLogic.move(it, i, 1) } }
                        }
                    }
                }
            }
            error?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
        }
    }

package atrium.app.chat

import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.session.ModelCatalog
import atrium.core.state.useStore
import atrium.core.ui.IconName
import atrium.core.ui.Menu
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.cx
import react.FC
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.small
import react.dom.html.ReactHTML.span
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/** A plain model menu (the fallback when no feature provides a picker). */
val BasicModelPicker =
    FC<RouteProps>("BasicModelPicker") {
        val store = Seams.conversationStore
        val state = useStore(store.state)
        val catalog = useStore(ModelCatalog)
        val models = catalog.models
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        val selected = ModelCatalog.byId(state.models.firstOrNull()) ?: ModelCatalog.byId(ModelCatalog.defaultIds().firstOrNull())
        button {
            this.ref = anchor
            type = "button".unsafeCast<ButtonType>()
            className = cx("seam-model-btn")
            ariaHasPopup = atrium.core.ui.popupMenu
            ariaExpanded = open
            asDynamic()["data-testid"] = "model-picker"
            onClick = { setOpen(!open) }
            span {
                className = cx("sr-only")
                +"Model: "
            }
            span { +(selected?.name ?: "No model") }
            selected?.connection?.name?.let { small { +it } }
            atrium.core.ui.Icon {
                name = IconName.Down
                size = 14
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.BottomStart
            surfaceRole = "presentation"
            Menu {
                ariaLabel = "Models"
                onDone = { setOpen(false) }
                items =
                    listOf(MenuGroup("Models")) +
                    models.filter { !it.hidden }.map { mdl ->
                        MenuItem(
                            label = mdl.name,
                            meta = mdl.connection?.name,
                            checked = mdl.id == selected?.id,
                            onSelect = { store.selectModels(listOf(mdl.id)) },
                        )
                    }
            }
        }
    }

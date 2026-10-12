package atrium.app.chat

import atrium.app.ChatLayout
import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.api.ChatMessage
import atrium.core.config.Models
import atrium.core.nav.Nav
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerPlacement
import atrium.core.state.useStore
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Menu
import atrium.core.ui.MenuGroup
import atrium.core.ui.MenuItem
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.small
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useMemo
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/**
 * The default chat page, built only from the seams (chat store, composer, message renderer). The `chat-thread`
 * feature replaces it with the full thread (actions, branches, edit, regenerate).
 */
val DefaultChatView =
    FC<RouteProps>("DefaultChatView") { props ->
        val store = Seams.chatStore
        val state = useStore(store.state)
        val controller = useMemo(Unit) { ComposerController() }
        val routeId = props.params["id"]
        useEffect(routeId) { store.open(routeId) }
        useEffect(state.chatId) {
            // The store's current id, not this render's: `open(routeId)` above may just have reset it (New chat
            // from an open chat would otherwise bounce back to the old chat).
            val id = store.state.value.chatId
            if (id != null && routeId != id) Nav.go("/c/$id", replace = true)
        }
        val composer =
            Seams.composer.create {
                this.controller = controller
                onSend = { store.send(it) }
                onStop = { store.stop() }
                streaming = state.isStreaming
                placement = if (state.isEmpty) ComposerPlacement.Centered else ComposerPlacement.Docked
                extensions = Seams.composerExtensions
                autoFocus = true
            }
        when {
            state.error != null -> {
                EmptyState {
                    icon = IconName.Alert
                    title = "Chat unavailable"
                    body = state.error
                }
            }

            state.loading -> {
                div {
                    className = cx("chat-layout-thread-inner")
                    asDynamic().style = js("({width: '100%'})")
                    Skeleton { lines = 6 }
                }
            }

            else -> {
                val messages = state.messages
                ChatLayout {
                    empty = state.isEmpty
                    this.composer = composer
                    scrollKey = messages.lastOrNull()?.let { it.id + it.content.length }
                    for (m in messages) {
                        DefaultMessage {
                            key = react.Key(m.id)
                            message = m
                            streaming = m.id in state.streaming
                            chatId = state.chatId
                        }
                    }
                }
            }
        }
    }

external interface DefaultMessageProps : Props {
    var message: ChatMessage
    var streaming: Boolean
    var chatId: String?
}

private val DefaultMessage =
    FC<DefaultMessageProps>("DefaultMessage") { props ->
        val m = props.message
        if (m.isUser) {
            div {
                className = cx("seam-msg-user")
                asDynamic()["data-testid"] = "message-user"
                +m.content
            }
        } else {
            div {
                className = cx("seam-msg-ai")
                asDynamic()["data-testid"] = "message-assistant"
                Seams.messageRenderer {
                    message = m
                    streaming = props.streaming
                    chatId = props.chatId
                }
                if (!props.streaming) {
                    div {
                        className = cx("seam-msg-meta")
                        span { +(m.modelName ?: m.model ?: "") }
                    }
                }
            }
        }
    }

/** The chat page's top-bar model picker: the `composer` feature's ([Seams.modelPicker]), else [BasicModelPicker]. */
val DefaultModelPicker =
    FC<RouteProps>("DefaultModelPicker") { props ->
        Seams.modelPicker {
            params = props.params
            location = props.location
        }
    }

/** A plain model menu (the fallback when no feature provides a picker). */
val BasicModelPicker =
    FC<RouteProps>("BasicModelPicker") {
        val store = Seams.chatStore
        val state = useStore(store.state)
        val models = useStore(Models)
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        val selected = Models.byId(state.models.firstOrNull()) ?: Models.byId(Models.defaultIds().firstOrNull())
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
            selected?.ownedBy?.let { small { +it } }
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
                    models.filter { !it.isHidden }.map { mdl ->
                        MenuItem(
                            label = mdl.name,
                            meta = mdl.ownedBy,
                            checked = mdl.id == selected?.id,
                            onSelect = { store.selectModels(listOf(mdl.id)) },
                        )
                    }
            }
        }
    }

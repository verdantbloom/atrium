package atrium.features.composer

import atrium.app.RouteProps
import atrium.app.Seams
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Model
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.Placement
import atrium.core.ui.Popover
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.popupDialog
import atrium.core.ui.role
import atrium.core.ui.toast
import atrium.core.ui.toastError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.small
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement
import web.html.HTMLInputElement
import web.html.InputType

private const val LIST_ID = "composer-models"

/**
 * The chat's model picker (top bar): search, recently used models, the user's default models, and several models at
 * once ("Compare") when the user may (`chat.multiple_models`). Drives `ConversationStore.selectModels`.
 */
val ModelPicker =
    FC<RouteProps>("ModelPicker") {
        val store = Seams.conversationStore
        val chat = useStore(store.state)
        val catalog = useStore(ModelCatalog)
        val models = catalog.models
        val settings = useStore(MySettings)
        useStore(Auth)
        val defaultModels = settings?.defaultModelIds.orEmpty()
        val (open, setOpen) = useState(false)
        val anchor = useRef<HTMLButtonElement>(null)
        val picked = useRef(false)

        // A new chat starts with the user's default models (until they pick another one).
        useEffect(chat.chatId) { picked.current = false }
        useEffect(chat.chatId, chat.isEmpty, defaultModels, models) {
            if (chat.chatId != null || !chat.isEmpty || picked.current == true) return@useEffect
            // `/?model=<id>` ("Chat with it" in Workspace › Models) starts the new chat with that model instead.
            val linked =
                atrium.core.nav.Nav.value
                    .query("model")
                    ?.takeIf { ModelCatalog.byId(it) != null }
            val defaults = linked?.let { listOf(it) } ?: ModelCatalog.defaultIds()
            if (defaults.isNotEmpty() && store.state.value.models != defaults) store.selectModels(defaults)
        }

        val selected = chat.models.ifEmpty { ModelCatalog.defaultIds() }
        val first = ModelCatalog.byId(selected.firstOrNull())
        button {
            this.ref = anchor
            type = "button".unsafeCast<ButtonType>()
            className = cx("composer-model-btn")
            ariaHasPopup = popupDialog
            ariaExpanded = open
            asDynamic()["data-testid"] = "model-picker"
            onClick = { setOpen(!open) }
            span {
                className = cx("sr-only")
                +"Model: "
            }
            span {
                className = cx("composer-model-name")
                +(
                    when {
                        first != null -> first.name
                        selected.isEmpty() -> "No model"
                        else -> "Model unavailable"
                    }
                )
            }
            if (selected.size > 1) {
                span {
                    className = cx("composer-model-more")
                    +"+${selected.size - 1}"
                }
            }
            first?.ownedBy?.let {
                small {
                    className = cx("composer-model-src")
                    +it
                }
            }
            Icon {
                name = IconName.Down
                size = 14
            }
        }
        Popover {
            this.open = open
            onClose = { setOpen(false) }
            this.anchor = anchor.current
            placement = Placement.BottomStart
            ariaLabel = "Choose a model"
            extraClass = "composer-models"
            ModelPanel {
                this.selected = selected
                multiAllowed = Auth.can("chat.multiple_models")
                isAdmin = Auth.isAdmin
                onPick = { ids, close ->
                    picked.current = true
                    store.selectModels(ids)
                    if (close) {
                        setOpen(false)
                        anchor.current?.focus()
                    }
                }
                onClose = {
                    setOpen(false)
                    anchor.current?.focus()
                }
            }
        }
    }

external interface ModelPanelProps : Props {
    var selected: List<String>
    var multiAllowed: Boolean
    var isAdmin: Boolean

    /** New selection; `close` when the panel should close. */
    var onPick: (List<String>, Boolean) -> Unit
    var onClose: () -> Unit
}

private val ModelPanel =
    FC<ModelPanelProps>("ModelPanel") { props ->
        val models = useStore(ModelCatalog).models
        val recent = useStore(RecentModels)
        val settings = useStore(MySettings)
        val (query, setQuery) = useState("")
        val (active, setActive) = useState(0)
        val (compare, setCompare) = useState(props.multiAllowed && props.selected.size > 1)
        val (saving, setSaving) = useState(false)
        val inputRef = useRef<HTMLInputElement>(null)
        val sections = ComposerLogic.modelSections(models, query, recent)
        val flat = sections.flat
        val saved = settings?.defaultModelIds.orEmpty()
        val defaults = saved.ifEmpty { ModelCatalog.defaultIds() }

        useEffect(Unit) {
            // The popover is invisible until positioned: focus the search field once it can take focus.
            repeat(20) {
                delay(16)
                val el = inputRef.current ?: return@useEffect
                if (web.dom.document.activeElement === el) return@useEffect
                el.focus()
            }
        }
        useEffect(query) { setActive(0) }

        fun choose(m: Model) {
            RecentModels.push(m.id)
            val add = compare && props.multiAllowed
            props.onPick(ComposerLogic.pickModel(props.selected, m.id, add), !add)
        }

        div {
            className = cx("composer-models-body")
            asDynamic()["data-testid"] = "model-panel"
            div {
                className = cx("composer-models-search")
                Icon { name = IconName.Search }
                label {
                    className = cx("sr-only")
                    htmlFor = id("composer-models-q")
                    +"Search models"
                }
                input {
                    this.ref = inputRef
                    id = id("composer-models-q")
                    type = "text".unsafeCast<InputType>()
                    placeholder = "Search models"
                    value = query
                    asDynamic().autoComplete = "off"
                    role = role("combobox")
                    ariaExpanded = true
                    ariaAutoComplete = "list".unsafeCast<react.dom.aria.AriaAutoComplete>()
                    asDynamic()["aria-controls"] = LIST_ID
                    if (flat.isNotEmpty()) ariaActiveDescendant = id("$LIST_ID-${active.coerceIn(0, flat.size - 1)}")
                    asDynamic()["data-testid"] = "model-search"
                    onChange = { e -> setQuery(e.target.value) }
                    onKeyDown = { e ->
                        when (e.key) {
                            "ArrowDown" -> {
                                e.preventDefault()
                                if (flat.isNotEmpty()) setActive((active + 1) % flat.size)
                            }

                            "ArrowUp" -> {
                                e.preventDefault()
                                if (flat.isNotEmpty()) setActive(if (active <= 0) flat.size - 1 else active - 1)
                            }

                            "Enter" -> {
                                e.preventDefault()
                                flat.getOrNull(active)?.let { choose(it) }
                            }
                        }
                    }
                }
            }
            if (props.multiAllowed && compare && props.selected.size > 1) {
                div {
                    className = cx("composer-models-selected")
                    asDynamic()["data-testid"] = "model-selected"
                    for (sid in props.selected) {
                        val m = ModelCatalog.byId(sid)
                        span {
                            key = react.Key(sid)
                            className = cx("ui-chip", "ui-chip--sm")
                            span {
                                className = cx("truncate")
                                +(m?.name ?: sid)
                            }
                            button {
                                type = "button".unsafeCast<ButtonType>()
                                className = cx("ui-chip-remove")
                                ariaLabel = "Remove ${m?.name ?: sid}"
                                onClick = { props.onPick(props.selected - sid, false) }
                                Icon {
                                    name = IconName.Close
                                    size = 12
                                }
                            }
                        }
                    }
                }
            }
            div {
                id = id(LIST_ID)
                className = cx("composer-models-list")
                role = role("listbox")
                ariaLabel = "Models"
                if (compare) ariaMultiSelectable = true
                var index = 0

                fun group(
                    title: String,
                    rows: List<Model>,
                ) {
                    if (rows.isEmpty()) return
                    div {
                        key = react.Key(title)
                        role = role("group")
                        ariaLabel = title
                        div {
                            className = cx("composer-models-group")
                            ariaHidden = true
                            +title
                        }
                        for (m in rows) {
                            val i = index++
                            val isSelected = m.id in props.selected
                            div {
                                key = react.Key("$title:${m.id}")
                                id = id("$LIST_ID-$i")
                                role = role("option")
                                ariaSelected = isSelected
                                className =
                                    cx(
                                        "composer-models-row",
                                        "composer-models-row--active".takeIf { i == active },
                                        "composer-models-row--selected".takeIf { isSelected },
                                    )
                                asDynamic()["data-testid"] = "model-option"
                                asDynamic()["data-model"] = m.id
                                onMouseDown = { it.preventDefault() }
                                onMouseEnter = { setActive(i) }
                                onClick = { choose(m) }
                                span {
                                    className = cx("composer-models-check")
                                    ariaHidden = true
                                    if (isSelected) Icon { name = IconName.Check }
                                }
                                span {
                                    className = cx("composer-models-text")
                                    span {
                                        className = cx("composer-models-name", "truncate")
                                        +m.name
                                    }
                                    m.description?.takeIf { it.isNotBlank() }?.let {
                                        span {
                                            className = cx("composer-models-desc", "truncate")
                                            +it
                                        }
                                    }
                                    m.price?.let {
                                        span {
                                            className = cx("composer-models-price", "truncate")
                                            asDynamic()["data-testid"] = "model-price"
                                            +PriceLabel.text(it)
                                        }
                                    }
                                }
                                if (m.id in defaults) {
                                    span {
                                        className = cx("ui-tag", "ui-tag--muted")
                                        +"Default"
                                    }
                                }
                                (m.ownedBy ?: m.connection?.name)?.let {
                                    span {
                                        className = cx("composer-models-meta")
                                        +it
                                    }
                                }
                            }
                        }
                    }
                }
                group("Recent", sections.recent)
                group(if (sections.recent.isEmpty()) "Models" else "All models", sections.all)
            }
            if (flat.isEmpty()) {
                div {
                    className = cx("composer-models-empty")
                    role = role("status")
                    when {
                        models.none { !it.hidden } -> {
                            span { +"No models yet." }
                            if (props.isAdmin) {
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    onClick = {
                                        props.onClose()
                                        Nav.go("/admin")
                                    }
                                    +"Add a connection"
                                }
                            } else {
                                span { +" Ask an administrator to add one." }
                            }
                        }

                        else -> {
                            +"No models match “$query”."
                        }
                    }
                }
            }
            div {
                className = cx("composer-models-foot")
                if (props.multiAllowed) {
                    Toggle {
                        label = "Compare models"
                        checked = compare
                        onChange = { on ->
                            setCompare(on)
                            if (!on && props.selected.size > 1) props.onPick(props.selected.take(1), false)
                        }
                    }
                }
                span { className = cx("spacer") }
                val isDefault = props.selected.isNotEmpty() && props.selected == saved
                Button {
                    variant = ButtonVariant.Ghost
                    size = ButtonSize.Sm
                    loading = saving
                    disabled = isDefault || props.selected.isEmpty()
                    testId = "model-set-default"
                    onClick = {
                        setSaving(true)
                        AppScope.launch {
                            try {
                                MySettings.patch(UserSettingsUpdate(defaultModelIds = props.selected))
                                toast("Default model saved", ToastKind.Ok)
                            } catch (e: ApiProblem) {
                                toastError(e)
                            } finally {
                                setSaving(false)
                            }
                        }
                    }
                    +(if (isDefault) "Your default" else "Set as default")
                }
            }
        }
    }

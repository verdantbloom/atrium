package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.api.Model
import atrium.core.api.str
import atrium.core.config.Models
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useEffectOnce
import react.useState

/** What the page loaded: the connections' models, the admin's rows for them, and the models config. */
private data class Loaded(
    val provider: List<ProviderModel>,
    val records: List<ModelRecord>,
    val config: JsonObject,
) {
    val rows: List<AdminModel> get() = ModelsLogic.merge(provider, records)
    val order: List<String> get() = ModelsLogic.orderOf(config)
    val defaults: List<String> get() = ModelsLogic.parseDefaults(config["DEFAULT_MODELS"].str)
}

/**
 * Admin → Models: every model the connections offer, with on/off, name, description, picker visibility and access;
 * the order of the model picker, the default models for new chats, and arena models.
 */
val ModelsPage =
    FC<Props>("AdminModelsPage") {
        val picker = useStore(Models)
        val (loaded, setLoaded) = useState<Loaded?>(null)
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (reload, setReload) = useState(0)
        val (query, setQuery) = useState("")
        val (filter, setFilter) = useState(ModelFilter.All)
        val (editing, setEditing) = useState<AdminModel?>(null)
        val (resetting, setResetting) = useState<AdminModel?>(null)
        val (resetAll, setResetAll) = useState(false)
        val (ordering, setOrdering) = useState(false)
        val (busy, setBusy) = useState(false)

        useEffect(reload) {
            try {
                val next =
                    coroutineScope {
                        val p = async { ConnectionsApi.providerModels() }
                        val r = async { AdminModelsApi.records() }
                        val c = async { AdminModelsApi.modelsConfig() }
                        Loaded(p.await(), r.await(), c.await())
                    }
                setLoaded(next)
                setLoadError(null)
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }
        // The pickers below (defaults, order, arena) use the app's model list; read the connections again.
        useEffectOnce { refreshAppModels() }

        /** Re-read the admin's rows after a change, and let the model pickers catch up. */
        suspend fun afterChange() {
            val records = AdminModelsApi.records()
            setLoaded { it?.copy(records = records) }
            refreshAppModels()
        }

        fun act(
            done: String,
            block: suspend () -> Unit,
        ) {
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                    toast(done, ToastKind.Ok)
                } catch (e: Throwable) {
                    toast(ConnectionsLogic.errorText(e), ToastKind.Error)
                }
                setBusy(false)
            }
        }

        fun toggle(
            m: AdminModel,
            on: Boolean,
        ) = act(
            if (on) {
                t("$P.models.on-done", "{name} turned on", "name" to m.name)
            } else {
                t(
                    "$P.models.off-done",
                    "{name} turned off",
                    "name" to m.name,
                )
            },
        ) {
            if (m.record == null) {
                AdminModelsApi.create(ModelsLogic.createBody(m, on))
            } else if (m.record.isActive != on) {
                AdminModelsApi.toggle(m.id)
            }
            afterChange()
        }

        suspend fun saveConfig(
            defaults: List<String>? = null,
            order: List<String>? = null,
        ) {
            val current = loaded?.config ?: return
            val saved = AdminModelsApi.saveModelsConfig(ModelsLogic.modelsConfigBody(current, defaults, order))
            setLoaded { it?.copy(config = saved) }
            refreshAppModels(config = defaults != null)
        }

        val pickable = picker.filter { !it.arena }
        val names = picker.associate { it.id to it.name } + loaded?.rows.orEmpty().associate { it.id to it.name }

        div {
            className = cx("ui-page", "$P-page")
            asDynamic()["data-testid"] = "$P-models-page"
            div {
                className = cx("ui-page-head", "$P-head")
                div {
                    className = cx("$P-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +t("$P.models.title", "Models")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "$P.models.sub",
                            "Every model your connections offer. Turn models on or off, rename them, choose who can use them and the order of the model picker.",
                        )
                    }
                }
            }
            when {
                loadError != null -> {
                    LoadError {
                        what = t("$P.models.what", "models")
                        error = loadError
                    }
                    if (!isDenied(loadError)) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Refresh
                            onClick = { setReload(reload + 1) }
                            +t("$P.retry", "Try again")
                        }
                    }
                }

                loaded == null -> {
                    Skeleton { lines = 8 }
                }

                else -> {
                    DefaultsSection {
                        defaults = loaded.defaults
                        models = picker.filter { !it.isHidden }
                        this.names = names
                        disabled = busy
                        onChange = { list ->
                            act(t("$P.defaults.saved", "Default models saved")) { saveConfig(defaults = list) }
                        }
                    }

                    val all = ModelsLogic.applyOrder(loaded.rows, loaded.order, { it.id }, { it.name })
                    val shown = ModelsLogic.filter(all, query, filter)
                    val changedCount = all.count { it.changed }
                    section {
                        className = cx("$P-section")
                        ariaLabelledBy = id("$P-models-list-title")
                        SectionHead {
                            title = t("$P.models.list", "Connection models")
                            titleId = "$P-models-list-title"
                            sub = t("$P.models.list-sub", "Listed in the model picker's order. Changes apply to everyone.")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                icon = IconName.Sort
                                testId = "$P-order-open"
                                disabled = picker.isEmpty()
                                onClick = { setOrdering(true) }
                                +t("$P.order.open", "Order")
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Refresh
                                testId = "$P-reset-all"
                                disabled = changedCount == 0 || busy
                                onClick = { setResetAll(true) }
                                +t("$P.models.reset-all", "Reset all")
                            }
                        }
                        if (all.isEmpty()) {
                            EmptyState {
                                icon = IconName.Bot
                                title = t("$P.models.empty", "No models yet")
                                body =
                                    t(
                                        "$P.models.empty-body",
                                        "None of your connections offers a model right now. Add or check one in Admin › Connections.",
                                    )
                            }
                        } else {
                            div {
                                className = cx("$P-toolbar")
                                div {
                                    className = cx("$P-search")
                                    TextField {
                                        label = t("$P.models.search", "Search models")
                                        hideLabel = true
                                        type = "search"
                                        value = query
                                        inputId = "$P-models-search"
                                        placeholder = t("$P.models.search-placeholder", "Search by name, id or tag…")
                                        autoComplete = "off"
                                        onChange = { setQuery(it) }
                                    }
                                }
                                div {
                                    className = cx("$P-filter")
                                    SelectField {
                                        label = t("$P.models.filter", "Show")
                                        hideLabel = true
                                        value = filter.name
                                        options = ModelFilter.entries.map { SelectOption(it.name, it.label) }
                                        onChange = { v -> setFilter(ModelFilter.valueOf(v)) }
                                    }
                                }
                            }
                            p {
                                className = cx("$P-count")
                                asDynamic()["aria-live"] = "polite"
                                +(
                                    if (shown.size == all.size) {
                                        plural(all.size, "model", "models") + " · " +
                                            t("$P.models.off-count", "{n} off", "n" to all.count { !it.isActive })
                                    } else {
                                        t("$P.models.shown", "{n} of {total}", "n" to shown.size, "total" to all.size)
                                    }
                                )
                            }
                            if (shown.isEmpty()) {
                                p {
                                    className = cx("$P-hint", "$P-card")
                                    +t("$P.models.no-match", "No model matches. Try another search or filter.")
                                }
                            } else {
                                ul {
                                    className = cx("$P-list")
                                    ariaLabel = t("$P.models.list", "Connection models")
                                    for (m in shown) {
                                        ModelRow {
                                            key = react.Key(m.id)
                                            model = m
                                            isDefault = m.id in loaded.defaults
                                            disabled = busy
                                            onToggle = { on -> toggle(m, on) }
                                            onEdit = { setEditing(m) }
                                            onReset = { setResetting(m) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ArenaSection { models = pickable }
                }
            }
        }

        editing?.let { m ->
            ModelDialog {
                key = react.Key(m.id)
                model = m
                onClose = { setEditing(null) }
                onSave = { draft ->
                    val body = ModelsLogic.settingsBody(m, draft)
                    if (m.record == null) AdminModelsApi.create(body) else AdminModelsApi.update(body)
                    afterChange()
                    setEditing(null)
                    toast(t("$P.models.saved", "{name} saved", "name" to (draft.name.ifBlank { m.providerName })), ToastKind.Ok)
                }
            }
        }
        if (ordering) {
            OrderDialog {
                models = picker
                onClose = { setOrdering(false) }
                onSave = { ids ->
                    saveConfig(order = if (ids.isEmpty()) emptyList() else ModelsLogic.mergeOrder(ids, loaded?.order.orEmpty()))
                    setOrdering(false)
                    toast(t("$P.order.saved", "Model order saved"), ToastKind.Ok)
                }
            }
        }
        ConfirmDialog {
            open = resetting != null
            title = t("$P.models.reset-title", "Reset this model?")
            message =
                t(
                    "$P.models.reset-msg",
                    "{name} goes back to how its connection offers it: its own name, turned on, shown in the picker, and usable by admins only.",
                    "name" to (resetting?.name ?: ""),
                )
            confirmLabel = t("$P.models.reset", "Reset")
            danger = true
            this.busy = busy
            onCancel = { setResetting(null) }
            onConfirm = {
                val m = resetting!!
                act(t("$P.models.reset-done", "{name} reset", "name" to m.providerName)) {
                    AdminModelsApi.delete(m.id)
                    afterChange()
                    setResetting(null)
                }
            }
        }
        ConfirmDialog {
            open = resetAll
            title = t("$P.models.reset-all-title", "Reset every connection model?")
            message =
                t(
                    "$P.models.reset-all-msg",
                    "Names, descriptions, on/off, visibility and access of all {n} changed models go back to their defaults. Workspace models, the order and the default models stay as they are.",
                    "n" to (loaded?.rows?.count { it.changed } ?: 0),
                )
            confirmLabel = t("$P.models.reset-all", "Reset all")
            danger = true
            this.busy = busy
            onCancel = { setResetAll(false) }
            onConfirm = {
                act(t("$P.models.reset-all-done", "Connection models reset")) {
                    for (m in loaded?.rows.orEmpty().filter { it.changed }) AdminModelsApi.delete(m.id)
                    afterChange()
                    setResetAll(false)
                }
            }
        }
    }

private external interface ModelRowProps : Props {
    var model: AdminModel
    var isDefault: Boolean
    var disabled: Boolean
    var onToggle: (Boolean) -> Unit
    var onEdit: () -> Unit
    var onReset: () -> Unit
}

private val ModelRow =
    FC<ModelRowProps>("AdminModelsRow") { props ->
        val m = props.model
        li {
            className = cx("$P-row", "$P-row--off".takeIf { !m.isActive })
            asDynamic()["data-testid"] = "$P-model-row"
            asDynamic()["data-model-id"] = m.id
            div {
                className = cx("$P-row-main")
                div {
                    className = cx("$P-row-title")
                    span {
                        className = cx("$P-row-name")
                        +m.name
                    }
                    if (!m.isActive) {
                        Tag {
                            tone = TagTone.Warn
                            +t("$P.off", "Off")
                        }
                    }
                    if (m.hidden) {
                        Tag {
                            tone = TagTone.Muted
                            +t("$P.models.hidden", "Hidden")
                        }
                    }
                    if (props.isDefault) {
                        Tag { +t("$P.models.default", "Default") }
                    }
                    if (m.source == ModelSource.Missing) {
                        Tag {
                            tone = TagTone.Danger
                            +t("$P.models.missing", "Unavailable")
                        }
                    }
                }
                div {
                    className = cx("$P-row-meta")
                    span {
                        +listOfNotNull(
                            m.id.takeIf { it != m.name },
                            m.sourceLabel(),
                            m.accessSummary,
                            m.tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        ).joinToString(" · ")
                    }
                }
                m.description?.let {
                    p {
                        className = cx("$P-row-desc")
                        +it
                    }
                }
            }
            div {
                className = cx("$P-row-actions")
                Toggle {
                    label = t("$P.models.toggle", "Turn {name} on", "name" to m.name)
                    hideLabel = true
                    checked = m.isActive
                    disabled = props.disabled
                    onChange = props.onToggle
                }
                IconButton {
                    icon = IconName.Pencil
                    label = t("$P.models.edit", "Settings of {name}", "name" to m.name)
                    testId = "$P-model-edit"
                    onClick = props.onEdit
                }
                IconButton {
                    icon = IconName.Refresh
                    label = t("$P.models.reset-one", "Reset {name}", "name" to m.name)
                    testId = "$P-model-reset"
                    disabled = !m.changed || props.disabled
                    onClick = props.onReset
                }
            }
        }
    }

private external interface DefaultsSectionProps : Props {
    var defaults: List<String>
    var models: List<Model>
    var names: Map<String, String>
    var disabled: Boolean
    var onChange: (List<String>) -> Unit
}

/** Default models for new chats (`DEFAULT_MODELS`), as removable chips plus a picker to add one. */
private val DefaultsSection =
    FC<DefaultsSectionProps>("AdminModelsDefaults") { props ->
        val addable = props.models.filter { it.id !in props.defaults }
        section {
            className = cx("$P-section")
            ariaLabelledBy = id("$P-defaults-title")
            asDynamic()["data-testid"] = "$P-defaults"
            SectionHead {
                title = t("$P.defaults.title", "Default models for new chats")
                titleId = "$P-defaults-title"
                sub = t("$P.defaults.sub", "New chats start with these selected, unless people chose their own defaults in their settings.")
            }
            div {
                className = cx("$P-card", "$P-defaults")
                if (props.defaults.isEmpty()) {
                    p {
                        className = cx("$P-hint")
                        +t("$P.defaults.none", "None: new chats start with the first model of the picker.")
                    }
                } else {
                    ul {
                        className = cx("$P-chips")
                        asDynamic()["data-testid"] = "$P-defaults-list"
                        for (id in props.defaults) {
                            li {
                                key = react.Key(id)
                                asDynamic()["data-model-id"] = id
                                Chip {
                                    label = props.names[id] ?: id
                                    onRemove = if (props.disabled) null else ({ props.onChange(props.defaults - id) })
                                }
                            }
                        }
                    }
                }
                div {
                    className = cx("$P-defaults-add")
                    SelectField {
                        label = t("$P.defaults.add", "Add a default model")
                        value = ""
                        disabled = props.disabled || addable.isEmpty()
                        options =
                            listOf(SelectOption("", t("$P.defaults.choose", "Choose a model…"))) +
                            addable.map { SelectOption(it.id, it.name) }
                        onChange = { v -> if (v.isNotEmpty()) props.onChange(props.defaults + v) }
                    }
                }
            }
        }
    }

package atrium.features.adminconnectionsmodels

import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Model
import atrium.core.server.ModelOrder
import atrium.core.server.ModelsSettings
import atrium.core.server.ModelsSettingsUpdate
import atrium.core.server.Server
import atrium.core.state.AppScope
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
import kotlinx.serialization.json.JsonPrimitive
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
import react.useState

/** What the models page shows: every base model, the arena models and the models settings. */
private data class Loaded(
    val models: List<Model>,
    val arenas: List<Model>,
    val settings: ModelsSettings,
)

/**
 * Admin → Models: every base model of the admin connections in the picker's order (on/off, settings and access of
 * each, reset one or all), the picker order, the default models for new chats, who can use models by default, and
 * arena models. The page follows `models.changed`, and so does the app's model list.
 */
val ModelsPage =
    FC<Props>("AdminModelsPage") {
        val changed = useModelsChanged()
        val (loaded, setLoaded) = useState<Loaded?>(null)
        val (loadError, setLoadError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (query, setQuery) = useState("")
        val (filter, setFilter) = useState(ModelFilter.All)
        val (editing, setEditing) = useState<Model?>(null)
        val (resetting, setResetting) = useState<Model?>(null)
        val (resetAll, setResetAll) = useState(false)
        val (ordering, setOrdering) = useState(false)
        val (busy, setBusy) = useState(false)

        useEffect(reload, changed) {
            try {
                val next =
                    coroutineScope {
                        val m = async { AdminApi.baseModels() }
                        val a = async { AdminApi.arenaModels() }
                        val s = async { Server.models.getModelsSettings() }
                        Loaded(m.await(), a.await(), s.await())
                    }
                setLoaded(next)
                setLoadError(null)
            } catch (e: ApiProblem) {
                setLoadError(e)
            }
        }

        fun act(
            done: String?,
            block: suspend () -> Unit,
        ) {
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                    done?.let { toast(it, ToastKind.Ok) }
                } catch (e: Throwable) {
                    toast(problemText(e), ToastKind.Error)
                }
                setReload { it + 1 }
                setBusy(false)
            }
        }

        suspend fun saveSettings(patch: ModelsSettingsUpdate) {
            val s = Server.models.updateModelsSettings(patch, ifMatch = loaded?.settings?.version)
            setLoaded { it?.copy(settings = s) }
        }

        fun toggle(
            m: Model,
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
            AdminApi.patchModel(m.id, JsonObject(mapOf("enabled" to JsonPrimitive(on))), m.version.takeIf { m.overridden })
        }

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
                loadError != null && loaded == null -> {
                    LoadError {
                        what = t("$P.models.what", "models")
                        error = loadError
                    }
                    if (!isDenied(loadError)) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Refresh
                            onClick = { setReload { it + 1 } }
                            +t("$P.retry", "Try again")
                        }
                    }
                }

                loaded == null -> {
                    Skeleton { lines = 8 }
                }

                else -> {
                    val s = loaded.settings
                    val locked = s.lockedFields.toSet()
                    val usable = loaded.models.filter { it.enabled && it.available }
                    val names = (loaded.models + loaded.arenas).associate { it.id to it.name }
                    DefaultsSection {
                        defaults = s.defaultModelIds
                        models = usable + loaded.arenas.filter { it.enabled && it.arena?.builtIn != true }
                        this.names = names
                        defaultAccess = s.defaultAccess
                        lockedFields = locked
                        disabled = busy
                        onChange = { list ->
                            act(
                                t("$P.defaults.saved", "Default models saved"),
                            ) { saveSettings(ModelsSettingsUpdate(defaultModelIds = list)) }
                        }
                        onAccess = { v ->
                            act(
                                t("$P.defaults.access-saved", "Default access saved"),
                            ) { saveSettings(ModelsSettingsUpdate(defaultAccess = v)) }
                        }
                    }

                    val all = loaded.models
                    val shown = ModelsLogic.filter(all, query, filter)
                    val changedCount = all.count { it.overridden }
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
                                disabled = all.isEmpty()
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
                                        inputId = "$P-models-filter"
                                        options = ModelFilter.entries.map { SelectOption(it.name, it.label) }
                                        onChange = { v -> setFilter(ModelFilter.valueOf(v)) }
                                    }
                                }
                            }
                            p {
                                className = cx("$P-count")
                                asDynamic()["aria-live"] = "polite"
                                asDynamic()["data-testid"] = "$P-models-count"
                                +(
                                    if (shown.size == all.size) {
                                        plural(all.size, "model", "models") + " · " +
                                            t("$P.models.off-count", "{n} off", "n" to all.count { !it.enabled })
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
                                            accessText = ModelsLogic.accessSummary(m, s.defaultAccess)
                                            isDefault = m.id in s.defaultModelIds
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

                    ArenaSection {
                        arenas = loaded.arenas
                        candidates = loaded.models.filter { it.available }
                        enabled = s.arenaEnabled
                        enabledLocked = "arenaEnabled" in locked
                        this.busy = busy
                        onToggle = { v ->
                            act(if (v) t("$P.arena.on", "Arena turned on") else t("$P.arena.off", "Arena turned off")) {
                                saveSettings(ModelsSettingsUpdate(arenaEnabled = v))
                            }
                        }
                        onChanged = { setReload { it + 1 } }
                    }
                }
            }
        }

        editing?.let { m ->
            ModelDialog {
                key = react.Key(m.id)
                model = m
                defaultAccess = loaded?.settings?.defaultAccess ?: "admins"
                onClose = { setEditing(null) }
                onSave = { draft ->
                    val patch = draft.patch(m)
                    if (patch.isNotEmpty()) AdminApi.patchModel(m.id, patch, m.version.takeIf { m.overridden })
                    setEditing(null)
                    setReload { it + 1 }
                    toast(t("$P.models.saved", "{name} saved", "name" to draft.name.trim()), ToastKind.Ok)
                }
            }
        }
        if (ordering) {
            OrderDialog {
                models = loaded?.models.orEmpty().filter { !it.hidden && it.available }
                onClose = { setOrdering(false) }
                onSave = { ids ->
                    val order = if (ids.isEmpty()) emptyList() else ModelsLogic.mergeOrder(ids, loaded?.settings?.order.orEmpty())
                    Server.models.setModelOrder(ModelOrder(order))
                    setOrdering(false)
                    setReload { it + 1 }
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
                    "{name} goes back to how its connection offers it: its own name, turned on, shown in the picker, with the default access.",
                    "name" to (resetting?.name ?: ""),
                )
            confirmLabel = t("$P.models.reset", "Reset")
            danger = true
            this.busy = busy
            onCancel = { setResetting(null) }
            onConfirm = {
                val m = resetting
                if (m != null) {
                    act(t("$P.models.reset-done", "{name} reset", "name" to m.name)) {
                        Server.models.resetModel(m.id)
                        setResetting(null)
                    }
                }
            }
        }
        ConfirmDialog {
            open = resetAll
            title = t("$P.models.reset-all-title", "Reset every connection model?")
            message =
                t(
                    "$P.models.reset-all-msg",
                    "Names, descriptions, on/off, visibility, access and parameters of all {n} changed models go back to their defaults. Workspace models, arena models, the order and the default models stay as they are.",
                    "n" to (loaded?.models?.count { it.overridden } ?: 0),
                )
            confirmLabel = t("$P.models.reset-all", "Reset all")
            danger = true
            this.busy = busy
            onCancel = { setResetAll(false) }
            onConfirm = {
                act(t("$P.models.reset-all-done", "Connection models reset")) {
                    Server.models.resetAllModels(confirm = true)
                    setResetAll(false)
                }
            }
        }
    }

private external interface ModelRowProps : Props {
    var model: Model
    var accessText: String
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
            className = cx("$P-row", "$P-row--off".takeIf { !m.enabled })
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
                    if (!m.enabled) {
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
                    if (m.overridden) {
                        Tag {
                            tone = TagTone.Muted
                            +t("$P.models.changed", "Changed")
                        }
                    }
                    if (!m.available) {
                        Tag {
                            tone = TagTone.Danger
                            +t("$P.models.missing", "Unavailable")
                        }
                    }
                }
                div {
                    className = cx("$P-row-meta")
                    span {
                        asDynamic()["data-testid"] = "$P-model-meta"
                        +listOfNotNull(
                            m.id.takeIf { it != m.name },
                            ModelsLogic.sourceLabel(m),
                            m.otherConnections.takeIf { it.isNotEmpty() }?.let { o ->
                                t("$P.models.also", "also offered by {list}", "list" to o.joinToString(", ") { it.name })
                            },
                            props.accessText,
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
                    checked = m.enabled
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
                    disabled = !m.overridden || props.disabled
                    onClick = props.onReset
                }
            }
        }
    }

private external interface DefaultsSectionProps : Props {
    var defaults: List<String>
    var models: List<Model>
    var names: Map<String, String>
    var defaultAccess: String
    var lockedFields: Set<String>
    var disabled: Boolean
    var onChange: (List<String>) -> Unit
    var onAccess: (String) -> Unit
}

/** Default models for new chats (`defaultModelIds`, at most 20) and who may use models without their own access. */
private val DefaultsSection =
    FC<DefaultsSectionProps>("AdminModelsDefaults") { props ->
        val addable = props.models.filter { it.id !in props.defaults }
        val defaultsLocked = "defaultModelIds" in props.lockedFields
        section {
            className = cx("$P-section")
            ariaLabelledBy = id("$P-defaults-title")
            asDynamic()["data-testid"] = "$P-defaults"
            SectionHead {
                title = t("$P.defaults.title", "Defaults")
                titleId = "$P-defaults-title"
                sub =
                    t(
                        "$P.defaults.sub",
                        "New chats start with these models selected, unless people chose their own defaults in their settings.",
                    )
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
                        for (mid in props.defaults) {
                            li {
                                key = react.Key(mid)
                                asDynamic()["data-model-id"] = mid
                                Chip {
                                    label = props.names[mid] ?: mid
                                    onRemove = if (props.disabled || defaultsLocked) null else ({ props.onChange(props.defaults - mid) })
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
                        inputId = "$P-defaults-add"
                        disabled = props.disabled || defaultsLocked || addable.isEmpty() || props.defaults.size >= 20
                        hint = if (defaultsLocked) lockedNote() else null
                        options =
                            listOf(SelectOption("", t("$P.defaults.choose", "Choose a model…"))) +
                            addable.map { SelectOption(it.id, it.name) }
                        onChange = { v -> if (v.isNotEmpty()) props.onChange(props.defaults + v) }
                    }
                    SelectField {
                        label = t("$P.defaults.access", "Who can use a model without its own access")
                        value = props.defaultAccess
                        inputId = "$P-default-access"
                        disabled = props.disabled || "defaultAccess" in props.lockedFields
                        hint = if ("defaultAccess" in props.lockedFields) lockedNote() else null
                        options =
                            listOf(
                                SelectOption("admins", t("$P.defaults.access-admins", "Admins only")),
                                SelectOption("everyone", t("$P.defaults.access-everyone", "Everyone signed in")),
                            )
                        onChange = { v -> if (v != props.defaultAccess) props.onAccess(v) }
                    }
                }
            }
        }
    }

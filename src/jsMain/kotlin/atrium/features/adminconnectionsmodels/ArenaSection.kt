package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.api.Model
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffectOnce
import react.useState
import web.html.InputType

internal external interface ArenaSectionProps : Props {
    /** Models that an arena model can pick from (the picker's list, arena models left out). */
    var models: List<Model>
}

/**
 * Arena models: each answers with a randomly chosen model, so people can compare replies without knowing which
 * model wrote them. With an empty list the server offers its built-in arena model.
 */
internal val ArenaSection =
    FC<ArenaSectionProps>("AdminModelsArena") { props ->
        val (config, setConfig) = useState<ArenaConfig?>(null)
        val (error, setError) = useState<ApiError?>(null)
        val (editing, setEditing) = useState<ArenaModel?>(null)
        val (adding, setAdding) = useState(false)
        val (removing, setRemoving) = useState<ArenaModel?>(null)
        val (busy, setBusy) = useState(false)

        useEffectOnce {
            try {
                setConfig(AdminModelsApi.arena())
            } catch (e: ApiError) {
                setError(e)
            }
        }
        val list = config?.models.orEmpty().map { ArenaModel.of(it) }
        val names = props.models.associate { it.id to it.name }

        suspend fun store(body: kotlinx.serialization.json.JsonObject) {
            setConfig(AdminModelsApi.saveArena(body))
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

        section {
            className = cx("$P-section")
            ariaLabelledBy = id("$P-arena-title")
            asDynamic()["data-testid"] = "$P-arena"
            SectionHead {
                title = t("$P.arena.title", "Arena")
                titleId = "$P-arena-title"
                sub =
                    t(
                        "$P.arena.sub",
                        "An arena model answers with a model picked at random, so people can compare replies without knowing which model wrote them.",
                    )
                config?.let { c ->
                    div {
                        asDynamic()["data-testid"] = "$P-arena-enabled"
                        Toggle {
                            label = if (c.enabled) t("$P.on", "On") else t("$P.off", "Off")
                            checked = c.enabled
                            disabled = busy
                            onChange = { v ->
                                act(
                                    if (v) t("$P.arena.on", "Arena turned on") else t("$P.arena.off", "Arena turned off"),
                                ) { store(ArenaLogic.enabledBody(v)) }
                            }
                        }
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Plus
                        testId = "$P-arena-add"
                        onClick = { setAdding(true) }
                        +t("$P.add", "Add")
                    }
                }
            }
            when {
                error != null -> {
                    LoadError {
                        what = t("$P.arena.what", "the arena settings")
                        this.error = error
                    }
                }

                config == null -> {
                    Skeleton { lines = 2 }
                }

                else -> {
                    if (!config.enabled) {
                        Notice {
                            kind = NoticeKind.Plain
                            +t("$P.arena.off-note", "Turned off: no arena model is offered.")
                        }
                    }
                    if (list.isEmpty()) {
                        p {
                            className = cx("$P-hint", "$P-card")
                            asDynamic()["data-testid"] = "$P-arena-builtin"
                            +t(
                                "$P.arena.builtin",
                                "No arena models of your own. The built-in one picks from every model, for admins only. Add one to choose the models and who can use it.",
                            )
                        }
                    } else {
                        ul {
                            className = cx("$P-list")
                            ariaLabel = t("$P.arena.list", "Arena models")
                            for (a in list) {
                                li {
                                    key = react.Key(a.id)
                                    className = cx("$P-row", "$P-row--off".takeIf { !config.enabled })
                                    asDynamic()["data-testid"] = "$P-arena-row"
                                    asDynamic()["data-arena-id"] = a.id
                                    div {
                                        className = cx("$P-row-main")
                                        div {
                                            className = cx("$P-row-title")
                                            span {
                                                className = cx("$P-row-name")
                                                +a.name
                                            }
                                            Tag {
                                                tone = TagTone.Muted
                                                +(
                                                    if (a.everyone) {
                                                        t(
                                                            "$P.access.short-everyone",
                                                            "Everyone",
                                                        )
                                                    } else {
                                                        t("$P.access.short-admins", "Admins only")
                                                    }
                                                )
                                            }
                                        }
                                        div {
                                            className = cx("$P-row-meta")
                                            span {
                                                +listOfNotNull(
                                                    a.id,
                                                    if (a.modelIds.isEmpty()) {
                                                        t("$P.arena.all", "picks from every model")
                                                    } else {
                                                        t(
                                                            "$P.arena.some",
                                                            "picks from {list}",
                                                            "list" to a.modelIds.joinToString(", ") { names[it] ?: it },
                                                        )
                                                    },
                                                    a.description.takeIf { it.isNotBlank() },
                                                ).joinToString(" · ")
                                            }
                                        }
                                    }
                                    div {
                                        className = cx("$P-row-actions")
                                        IconButton {
                                            icon = IconName.Pencil
                                            label = t("$P.arena.edit", "Edit {name}", "name" to a.name)
                                            testId = "$P-arena-edit"
                                            onClick = { setEditing(a) }
                                        }
                                        IconButton {
                                            icon = IconName.Trash
                                            label = t("$P.arena.remove", "Remove {name}", "name" to a.name)
                                            testId = "$P-arena-remove"
                                            disabled = busy
                                            onClick = { setRemoving(a) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (adding || editing != null) {
            ArenaDialog {
                key = react.Key(editing?.id ?: "new")
                initial = editing
                others = list.filter { it.id != editing?.id }
                models = props.models
                onClose = {
                    setAdding(false)
                    setEditing(null)
                }
                onSave = { a ->
                    val next = if (editing == null) list + a else list.map { if (it.id == editing.id) a else it }
                    store(ArenaLogic.body(next))
                    setAdding(false)
                    setEditing(null)
                    toast(
                        if (editing ==
                            null
                        ) {
                            t("$P.arena.added", "Arena model added")
                        } else {
                            t("$P.arena.saved", "Arena model saved")
                        },
                        ToastKind.Ok,
                    )
                }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("$P.arena.remove-title", "Remove this arena model?")
            message =
                t(
                    "$P.arena.remove-msg",
                    "{name} disappears from the model picker. Past chats keep their replies.",
                    "name" to (removing?.name ?: ""),
                )
            confirmLabel = t("$P.conn.remove", "Remove")
            danger = true
            this.busy = busy
            onCancel = { setRemoving(null) }
            onConfirm = {
                val target = removing!!
                act(t("$P.arena.removed", "Arena model removed")) {
                    store(ArenaLogic.body(list.filter { it.id != target.id }))
                    setRemoving(null)
                }
            }
        }
    }

private external interface ArenaDialogProps : Props {
    var initial: ArenaModel?
    var others: List<ArenaModel>
    var models: List<Model>
    var onSave: suspend (ArenaModel) -> Unit
    var onClose: () -> Unit
}

private val ArenaDialog =
    FC<ArenaDialogProps>("AdminModelsArenaDialog") { props ->
        val (draft, setDraft) = useState { props.initial ?: ArenaModel("", "", "", emptyList(), everyone = true) }
        val (idEdited, setIdEdited) = useState(props.initial != null)
        val (touched, setTouched) = useState(false)
        val (saving, setSaving) = useState(false)
        val (saveError, setSaveError) = useState<String?>(null)
        val taken = props.models.map { it.id }.toSet() - (props.initial?.id ?: "")
        val errors = if (touched) ArenaLogic.errors(draft, props.others, taken) else emptyMap()

        fun save() {
            setTouched(true)
            if (ArenaLogic.errors(draft, props.others, taken).isNotEmpty()) return
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                try {
                    props.onSave(draft)
                } catch (e: Throwable) {
                    setSaveError(ConnectionsLogic.errorText(e))
                    setSaving(false)
                }
            }
        }

        useFocusOnOpen("$P-arena-name")
        Modal {
            open = true
            title =
                if (props.initial == null) t("$P.arena.add-title", "Add an arena model") else t("$P.arena.edit-title", "Edit arena model")
            wide = true
            testId = "$P-arena-dialog"
            onClose = { if (!saving) props.onClose() }
            footer =
                div.create {
                    className = cx("$P-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        onClick = props.onClose
                        +t("$P.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "$P-arena-save"
                        onClick = { save() }
                        +(if (props.initial == null) t("$P.arena.add-btn", "Add arena model") else t("$P.save", "Save"))
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    className = cx("$P-grid")
                    TextField {
                        label = t("$P.arena.name", "Name")
                        value = draft.name
                        inputId = "$P-arena-name"
                        autoFocus = true
                        autoComplete = "off"
                        error = errors["name"]
                        onChange = { v -> setDraft { d -> d.copy(name = v, id = if (idEdited) d.id else ArenaLogic.slug(v)) } }
                    }
                    TextField {
                        label = t("$P.arena.id", "Id")
                        value = draft.id
                        inputId = "$P-arena-id"
                        autoComplete = "off"
                        disabled = props.initial != null
                        hint = t("$P.arena.id-hint", "Chats refer to the model by this id.")
                        error = errors["id"]
                        onChange = { v ->
                            setIdEdited(true)
                            setDraft { it.copy(id = v.trim()) }
                        }
                    }
                }
                TextField {
                    label = t("$P.arena.desc", "Description (optional)")
                    value = draft.description
                    inputId = "$P-arena-desc"
                    autoComplete = "off"
                    onChange = { v -> setDraft { it.copy(description = v) } }
                }
                fieldset {
                    className = cx("$P-access")
                    legend {
                        className = cx("ui-field-label")
                        +t("$P.arena.pick", "Picks from")
                    }
                    p {
                        className = cx("$P-hint")
                        +t("$P.arena.pick-hint", "Leave all unticked to pick from every model.")
                    }
                    ul {
                        className = cx("$P-checks")
                        asDynamic()["data-testid"] = "$P-arena-models"
                        for (m in props.models) {
                            val boxId = "$P-arena-m-${m.id}"
                            li {
                                key = react.Key(m.id)
                                input {
                                    type = "checkbox".unsafeCast<InputType>()
                                    id = id(boxId)
                                    checked = m.id in draft.modelIds
                                    asDynamic()["data-model-id"] = m.id
                                    onChange = { e ->
                                        val on = e.target.checked
                                        setDraft { d -> d.copy(modelIds = if (on) d.modelIds + m.id else d.modelIds - m.id) }
                                    }
                                }
                                label {
                                    htmlFor = id(boxId)
                                    className = cx("truncate")
                                    +m.name
                                }
                            }
                        }
                    }
                }
                div {
                    className = cx("$P-field-switch")
                    asDynamic()["data-testid"] = "$P-arena-everyone"
                    Toggle {
                        label = t("$P.access.everyone", "Everyone signed in")
                        checked = draft.everyone
                        onChange = { v -> setDraft { it.copy(everyone = v) } }
                    }
                    p {
                        className = cx("$P-hint")
                        +(
                            if (draft.everyone) {
                                t(
                                    "$P.arena.everyone-on",
                                    "Every user can pick it.",
                                )
                            } else {
                                t("$P.arena.everyone-off", "Only admins can pick it.")
                            }
                        )
                    }
                }
                saveError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
        }
    }

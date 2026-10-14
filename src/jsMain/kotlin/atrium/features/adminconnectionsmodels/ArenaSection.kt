package atrium.features.adminconnectionsmodels

import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.Model
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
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
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useState

internal external interface ArenaSectionProps : Props {
    /** Arena models, the built-in one included while no other is stored (admin view). */
    var arenas: List<Model>

    /** Models an arena can pick from (base models of admin connections). */
    var candidates: List<Model>

    /** The `arena` feature (models settings `arenaEnabled`). */
    var enabled: Boolean
    var enabledLocked: Boolean
    var busy: Boolean
    var onToggle: (Boolean) -> Unit

    /** Something changed: reload the lists. */
    var onChanged: () -> Unit
}

/**
 * Arena models (rules 40–45): each answers with a model picked at random from its candidates, so people compare
 * replies without knowing which model wrote them. While none is stored the server offers a built-in one (admins only,
 * every model) that can't be changed.
 */
internal val ArenaSection =
    FC<ArenaSectionProps>("AdminModelsArena") { props ->
        val (editing, setEditing) = useState<Model?>(null)
        val (adding, setAdding) = useState(false)
        val (removing, setRemoving) = useState<Model?>(null)
        val (removeBusy, setRemoveBusy) = useState(false)
        val names = props.candidates.associate { it.id to it.name }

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
                        "An arena model answers with a model picked at random, so people can compare replies without knowing which model wrote them. Rating a reply reveals the model.",
                    )
                div {
                    asDynamic()["data-testid"] = "$P-arena-enabled"
                    Toggle {
                        label = t("$P.arena.feature", "Arena")
                        checked = props.enabled
                        disabled = props.busy || props.enabledLocked
                        onChange = props.onToggle
                    }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "$P-arena-add"
                    disabled = !props.enabled
                    onClick = { setAdding(true) }
                    +t("$P.add", "Add")
                }
            }
            if (!props.enabled) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("$P.arena.off-note", "Turned off: arena models can't be used, and only admins see them here.")
                }
            }
            if (props.arenas.isEmpty()) {
                p {
                    className = cx("$P-hint", "$P-card")
                    +t("$P.arena.none", "No arena models.")
                }
            } else {
                ul {
                    className = cx("$P-list")
                    ariaLabel = t("$P.arena.list", "Arena models")
                    for (a in props.arenas) {
                        val builtIn = a.arena?.builtIn == true
                        val cands = a.arena?.candidateModelIds.orEmpty()
                        li {
                            key = react.Key(a.id)
                            className = cx("$P-row", "$P-row--off".takeIf { !props.enabled || !a.enabled })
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
                                    if (builtIn) {
                                        Tag {
                                            tone = TagTone.Muted
                                            +t("$P.arena.builtin-tag", "Built in")
                                        }
                                    }
                                    Tag {
                                        tone = TagTone.Muted
                                        +(
                                            if (a.access?.everyone == EveryoneAccess.Read) {
                                                t("$P.access.short-everyone", "Everyone")
                                            } else {
                                                t("$P.access.short-admins", "Admins only")
                                            }
                                        )
                                    }
                                    if (!a.enabled) {
                                        Tag {
                                            tone = TagTone.Warn
                                            +t("$P.off", "Off")
                                        }
                                    }
                                }
                                div {
                                    className = cx("$P-row-meta")
                                    span {
                                        +listOf(
                                            a.id,
                                            if (cands.isEmpty()) {
                                                t("$P.arena.all", "picks from every model")
                                            } else {
                                                t(
                                                    "$P.arena.picks",
                                                    "picks from {list}",
                                                    "list" to cands.joinToString(", ") { names[it] ?: it },
                                                )
                                            },
                                        ).joinToString(" · ")
                                    }
                                }
                                if (builtIn) {
                                    p {
                                        className = cx("$P-row-desc")
                                        asDynamic()["data-testid"] = "$P-arena-builtin"
                                        +t(
                                            "$P.arena.builtin",
                                            "Offered while you have no arena model of your own: picks from every model, for admins only. Add one to choose the models and who can use it.",
                                        )
                                    }
                                }
                            }
                            if (!builtIn) {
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
                                        onClick = { setRemoving(a) }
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
                model = editing
                candidates = props.candidates
                takenIds = (props.candidates.map { it.id } + props.arenas.map { it.id }).toSet()
                onClose = {
                    setAdding(false)
                    setEditing(null)
                }
                onSaved = {
                    setAdding(false)
                    setEditing(null)
                    props.onChanged()
                }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("$P.arena.remove-title", "Remove this arena model?")
            message =
                t(
                    "$P.arena.remove-msg",
                    "{name} disappears from the model picker. Chats that used it keep their replies.",
                    "name" to (removing?.name ?: ""),
                )
            confirmLabel = t("$P.remove", "Remove")
            danger = true
            busy = removeBusy
            onCancel = { setRemoving(null) }
            onConfirm = {
                val a = removing
                if (a != null) {
                    setRemoveBusy(true)
                    AppScope.launch {
                        try {
                            Server.models.deleteModel(a.id)
                            toast(t("$P.arena.removed", "{name} removed", "name" to a.name), ToastKind.Ok)
                            props.onChanged()
                        } catch (e: ApiProblem) {
                            toast(problemText(e), ToastKind.Error)
                        }
                        setRemoveBusy(false)
                        setRemoving(null)
                    }
                }
            }
        }
    }

private external interface ArenaDialogProps : Props {
    /** The arena model to edit, or null for a new one. */
    var model: Model?
    var candidates: List<Model>
    var takenIds: Set<String>
    var onClose: () -> Unit
    var onSaved: () -> Unit
}

private val ArenaDialog =
    FC<ArenaDialogProps>("AdminModelsArenaDialog") { props ->
        val existing = props.model
        val isNew = existing == null
        val (draft, setDraft) = useState { existing?.let { ArenaDraft.of(it) } ?: ArenaDraft.empty() }
        val (idTouched, setIdTouched) = useState(!isNew)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (saving, setSaving) = useState(false)
        val (saveError, setSaveError) = useState<String?>(null)
        val names = props.candidates.associate { it.id to it.name }
        val addable = props.candidates.filter { it.id !in draft.candidates }

        fun save() {
            val local = ArenaLogic.errors(draft, props.takenIds, isNew)
            setErrors(local)
            if (local.isNotEmpty()) return
            setSaving(true)
            setSaveError(null)
            AppScope.launch {
                try {
                    if (existing == null) {
                        Server.models.createModel(draft.toCreate())
                        toast(t("$P.arena.added", "{name} added", "name" to draft.name.trim()), ToastKind.Ok)
                    } else {
                        val patch = draft.patch(existing)
                        if (patch.isNotEmpty()) AdminApi.patchModel(existing.id, patch, existing.version)
                        toast(t("$P.arena.saved", "{name} saved", "name" to draft.name.trim()), ToastKind.Ok)
                    }
                    props.onSaved()
                } catch (e: ApiProblem) {
                    setErrors(
                        e.errors.associate {
                            (if (it.field.startsWith("arena")) "candidates" else it.field.substringBefore('.')) to it.message
                        },
                    )
                    setSaveError(
                        if (e.code ==
                            "models.id_taken"
                        ) {
                            t("$P.arena.id-taken", "Another model already uses this id.")
                        } else {
                            problemText(e)
                        },
                    )
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            wide = true
            title = if (isNew) t("$P.arena.new", "New arena model") else t("$P.arena.edit-title", "Edit {name}", "name" to existing.name)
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
                        +(if (isNew) t("$P.add", "Add") else t("$P.save", "Save"))
                    }
                }
            form {
                className = cx("$P-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                saveError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("$P.arena.name", "Name")
                    value = draft.name
                    inputId = "$P-arena-name"
                    autoComplete = "off"
                    error = errors["name"]
                    onChange = { v ->
                        setDraft(if (isNew && !idTouched) draft.copy(name = v, id = ArenaLogic.slug(v)) else draft.copy(name = v))
                    }
                }
                TextField {
                    label = t("$P.arena.id", "Id")
                    value = draft.id
                    inputId = "$P-arena-id"
                    autoComplete = "off"
                    disabled = !isNew
                    hint = if (isNew) t("$P.arena.id-hint", "Can't change later. No spaces or slashes.") else null
                    error = errors["id"]
                    onChange = { v ->
                        setIdTouched(true)
                        setDraft(draft.copy(id = v))
                    }
                }
                TextArea {
                    label = t("$P.arena.description", "Description")
                    value = draft.description
                    inputId = "$P-arena-description"
                    rows = 2
                    onChange = { v -> setDraft(draft.copy(description = v)) }
                }
            }
            div {
                className = cx("$P-field")
                asDynamic()["data-testid"] = "$P-arena-candidates"
                span {
                    className = cx("ui-field-label")
                    +t("$P.arena.candidates", "Picks from")
                }
                if (draft.candidates.isEmpty()) {
                    p {
                        className = cx("$P-hint")
                        +t("$P.arena.candidates-none", "Every model the person can use (none added).")
                    }
                } else {
                    ul {
                        className = cx("$P-chips")
                        for (cid in draft.candidates) {
                            li {
                                key = react.Key(cid)
                                asDynamic()["data-model-id"] = cid
                                Chip {
                                    label = names[cid] ?: cid
                                    onRemove = { setDraft(draft.copy(candidates = draft.candidates - cid)) }
                                }
                            }
                        }
                    }
                }
                errors["candidates"]?.let {
                    p {
                        className = cx("$P-error")
                        +it
                    }
                }
                SelectField {
                    label = t("$P.arena.add-candidate", "Add a model")
                    value = ""
                    inputId = "$P-arena-add-candidate"
                    disabled = addable.isEmpty()
                    options =
                        listOf(SelectOption("", t("$P.defaults.choose", "Choose a model…"))) +
                        addable.map { SelectOption(it.id, it.name) }
                    onChange = { v -> if (v.isNotEmpty()) setDraft(draft.copy(candidates = draft.candidates + v)) }
                }
                p {
                    className = cx("$P-hint")
                    +plural(draft.candidates.size, "model", "models")
                }
            }
            AccessEditor {
                value = draft.access
                defaultAccess = null
                idPrefix = "$P-arena"
                onChange = { a -> setDraft(draft.copy(access = a)) }
            }
            div {
                className = cx("$P-field-switch")
                Toggle {
                    label = t("$P.model.enabled", "Turned on")
                    checked = draft.enabled
                    onChange = { v -> setDraft(draft.copy(enabled = v)) }
                }
            }
            div {
                className = cx("$P-field-switch")
                Toggle {
                    label = t("$P.model.hidden", "Hidden from the model picker")
                    checked = draft.hidden
                    onChange = { v -> setDraft(draft.copy(hidden = v)) }
                }
            }
        }
    }

package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import atrium.core.ui.role
import kotlinx.serialization.json.JsonPrimitive
import react.ChildrenBuilder
import react.FC
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useId

external interface SectionProps : PropsWithChildren {
    var title: String
    var description: String?
    var testId: String?
}

/** One titled group of settings (a card). */
val Section =
    FC<SectionProps>("AdminSettingsSection") { props ->
        val headingId = "h" + useId()
        div {
            className = cx("admin-settings-section")
            role = role("group")
            asDynamic()["aria-labelledby"] = headingId
            props.testId?.let { asDynamic()["data-testid"] = it }
            div {
                className = cx("admin-settings-section-head")
                h2 {
                    id = id(headingId)
                    className = cx("admin-settings-section-title")
                    +props.title
                }
                props.description?.let {
                    p {
                        className = cx("admin-settings-section-desc")
                        +it
                    }
                }
            }
            +props.children
        }
    }

external interface RowProps : PropsWithChildren {
    var label: String
    var description: String?
}

/** A setting with its label and explanation on the left and its control on the right. */
val SettingRow =
    FC<RowProps>("AdminSettingsRow") { props ->
        div {
            className = cx("admin-settings-row")
            div {
                className = cx("admin-settings-row-text")
                div {
                    className = cx("admin-settings-row-label")
                    +props.label
                }
                props.description?.let {
                    div {
                        className = cx("admin-settings-row-desc")
                        +it
                    }
                }
            }
            div {
                className = cx("admin-settings-row-control")
                +props.children
            }
        }
    }

/** Fields side by side on wide screens, stacked on phones. */
val FieldGrid =
    FC<PropsWithChildren>("AdminSettingsGrid") { props ->
        div {
            className = cx("admin-settings-grid")
            +props.children
        }
    }

/** A muted line of text inside a section. */
fun ChildrenBuilder.note(text: String) {
    p {
        className = cx("admin-settings-text")
        +text
    }
}

// ---- fields bound to a form ---------------------------------------------------------------------------------------

fun ChildrenBuilder.textInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
    type: String? = null,
    placeholder: String? = null,
    error: String? = null,
) {
    TextField {
        this.label = label
        value = form.text(p)
        inputId = form.fieldId(p)
        this.hint = form.lockedHint(p) ?: hint
        this.type = type
        this.placeholder = placeholder
        disabled = form.locked(p)
        autoComplete = if (type == "password") "new-password" else "off"
        this.error = error ?: form.error(p)
        onChange = { form.setText(p, it) }
    }
}

/** A secret (API key, password): hidden while typing. */
fun ChildrenBuilder.secretInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
) = textInput(form, p, label, hint, type = "password")

fun ChildrenBuilder.numberInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
    placeholder: String? = null,
) {
    TextField {
        this.label = label
        value = form.text(p)
        inputId = form.fieldId(p)
        this.hint = form.lockedHint(p) ?: hint
        this.placeholder = placeholder
        disabled = form.locked(p)
        autoComplete = "off"
        asDynamic().inputMode = "decimal"
        error = form.error(p)
        onChange = { form.setText(p, it) }
    }
}

fun ChildrenBuilder.textAreaInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
    rows: Int = 4,
) {
    TextArea {
        this.label = label
        value = form.text(p)
        inputId = form.fieldId(p)
        this.hint = form.lockedHint(p) ?: hint
        this.rows = rows
        disabled = form.locked(p)
        error = form.error(p)
        onChange = { form.setText(p, it) }
    }
}

fun ChildrenBuilder.selectInput(
    form: ConfigForm,
    p: Path,
    label: String,
    options: List<SelectOption>,
    hint: String? = null,
) {
    val value = form.text(p)
    // A value the server has that we don't list stays selectable (and visible) instead of silently changing.
    val all = if (options.any { it.value == value }) options else options + SelectOption(value, value.ifEmpty { "(none)" })
    SelectField {
        this.label = label
        this.value = value
        this.options = all
        this.hint = form.lockedHint(p) ?: hint
        disabled = form.locked(p)
        inputId = form.fieldId(p)
        error = form.error(p)
        onChange = { form.setText(p, it) }
    }
}

/** A list of strings edited as one comma-separated line (declare its parser in the form's list rules). */
fun ChildrenBuilder.listInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
    placeholder: String? = null,
) {
    val current = form.draft?.at(p)
    TextField {
        this.label = label
        value = if (current is JsonPrimitive && current.isString) current.content else form.draft?.listText(p).orEmpty()
        inputId = form.fieldId(p)
        this.hint = form.lockedHint(p) ?: hint
        this.placeholder = placeholder
        disabled = form.locked(p)
        autoComplete = "off"
        error = form.error(p)
        onChange = { form.setText(p, it) }
    }
}

/** The hint of a field the server environment pins (rule S3), or null. */
fun ConfigForm.lockedHint(p: Path): String? =
    if (locked(p)) t("admin-settings.locked", "Set by the server's environment; change it there.") else null

/** An on/off setting row. */
fun ChildrenBuilder.toggleRow(
    form: ConfigForm,
    p: Path,
    label: String,
    description: String? = null,
) {
    SettingRow {
        this.label = label
        this.description = listOfNotNull(description, form.lockedHint(p)).joinToString(" ").ifEmpty { null }
        Toggle {
            this.label = label
            hideLabel = true
            checked = form.flag(p)
            disabled = form.locked(p)
            onChange = { form.setFlag(p, it) }
        }
    }
}

// ---- the form frame -----------------------------------------------------------------------------------------------

external interface FormFrameProps : PropsWithChildren {
    var form: ConfigForm
    var onSave: () -> Unit
    var saveLabel: String?
    var testId: String?
}

/**
 * Loading, error and "admins only" states around a form, then its fields and a save bar (Discard / Save) that
 * stays in view while there are unsaved changes.
 */
val FormFrame =
    FC<FormFrameProps>("AdminSettingsForm") { props ->
        val f = props.form
        val loadError = f.state.loadError
        if (loadError != null) {
            LoadProblem {
                error = loadError
                onRetry = f.reload
            }
            return@FC
        }
        if (!f.loaded) {
            div {
                className = cx("admin-settings-section")
                asDynamic()["aria-busy"] = "true"
                Skeleton { lines = 5 }
            }
            return@FC
        }
        form {
            className = cx("admin-settings-form")
            noValidate = true
            props.testId?.let { asDynamic()["data-testid"] = it }
            onSubmit = { e ->
                e.preventDefault()
                if (!f.state.saving) props.onSave()
            }
            +props.children
            if (f.state.stale) {
                div {
                    className = cx("admin-settings-error")
                    asDynamic()["data-testid"] = "as-${f.id}-stale"
                    Notice {
                        kind = NoticeKind.Warn
                        +t(
                            "admin-settings.stale",
                            "Someone else changed these settings since you opened them. Reload to see their changes.",
                        )
                        +" "
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Refresh
                            testId = "as-${f.id}-reload"
                            onClick = { f.reload() }
                            +t("admin-settings.reload", "Reload")
                        }
                    }
                }
            }
            f.state.savedNote?.let {
                Notice {
                    kind = NoticeKind.Warn
                    +it
                }
            }
            f.state.formError?.let {
                div {
                    className = cx("admin-settings-error")
                    asDynamic()["data-testid"] = "as-${f.id}-error"
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            div {
                className = cx("admin-settings-savebar", "admin-settings-savebar--dirty".takeIf { f.dirty })
                span {
                    className = cx("admin-settings-savebar-text")
                    role = role("status")
                    +if (f.dirty) t("admin-settings.unsaved", "Unsaved changes") else t("admin-settings.clean", "All changes saved")
                }
                Button {
                    variant = ButtonVariant.Ghost
                    disabled = !f.dirty || f.state.saving
                    testId = "as-${f.id}-discard"
                    onClick = { f.discard() }
                    +t("admin-settings.discard", "Discard")
                }
                Button {
                    variant = ButtonVariant.Primary
                    submit = true
                    loading = f.state.saving
                    disabled = !f.dirty
                    testId = "as-${f.id}-save"
                    +(props.saveLabel ?: t("admin-settings.save", "Save"))
                }
            }
        }
    }

external interface LoadProblemProps : react.Props {
    var error: ApiProblem
    var onRetry: () -> Unit
}

/** A section that couldn't load: "admins only" for a refused request, the server's message otherwise. */
val LoadProblem =
    FC<LoadProblemProps>("AdminSettingsLoadProblem") { props ->
        val e = props.error
        div {
            className = cx("admin-settings-section")
            asDynamic()["data-testid"] = "as-load-error"
            EmptyState {
                icon = if (e.denied()) IconName.Lock else IconName.Alert
                title =
                    if (e.denied()) {
                        t("admin-settings.denied", "Admins only")
                    } else {
                        t("admin-settings.load-failed", "These settings didn't load")
                    }
                body =
                    if (e.denied()) {
                        t("admin-settings.denied-body", "Your account can't change server settings.")
                    } else {
                        e.text
                    }
                if (!e.denied()) {
                    Button {
                        variant = ButtonVariant.Secondary
                        icon = IconName.Refresh
                        onClick = props.onRetry
                        +t("admin-settings.retry", "Try again")
                    }
                }
            }
        }
    }

/** The request was refused (signed out, not an admin, or the feature is off). */
fun ApiProblem.denied(): Boolean = status == 401 || status == 403

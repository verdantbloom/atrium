package atrium.features.workspacemodels

import atrium.core.i18n.t
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

/** Something that can be attached to a model (a knowledge base, a tool server, a skill). */
data class AttachOption(
    val id: String,
    val name: String,
    val sub: String? = null,
)

/** How an attached id shows: its name, or why it can't be shown (rule 26: deleted items keep their ids). */
data class AttachedView(
    val id: String,
    val name: String,
    val sub: String?,
    val missing: Boolean,
)

/**
 * The attached ids as rows: known ones by name; unknown ones are "Not available any more" for people who can edit
 * the model (it was deleted or they lost access) and "Not shared with you" for readers (they may lack access only).
 */
fun attachedViews(
    ids: List<String>,
    options: List<AttachOption>,
    reader: Boolean,
): List<AttachedView> =
    ids.map { id ->
        val o = options.firstOrNull { it.id == id }
        if (o != null) {
            AttachedView(id, o.name, o.sub, false)
        } else {
            AttachedView(id, if (reader) "Not shared with you" else "Not available any more", id, true)
        }
    }

external interface AttachmentPickerProps : Props {
    /** The label of the "add" select (`Attach a knowledge base`). */
    var addLabel: String
    var icon: IconName
    var ids: List<String>

    /** What the user can attach; null while loading. */
    var options: List<AttachOption>?
    var loadError: String?
    var disabled: Boolean
    var reader: Boolean
    var testId: String
    var error: String?
    var noneText: String
    var noChoicesText: String
    var onChange: (List<String>) -> Unit
}

/** The attached items of one kind, each removable, and a select to attach more. */
val AttachmentPicker =
    FC<AttachmentPickerProps>("WorkspaceModelsAttachments") { props ->
        val ids = props.ids
        val choices = props.options
        div {
            className = cx("workspace-models-attach")
            asDynamic()["data-testid"] = props.testId
            if (ids.isEmpty()) {
                p {
                    className = cx("workspace-models-muted")
                    +props.noneText
                }
            } else if (choices == null && props.loadError == null) {
                Skeleton { lines = 1 }
            } else {
                ul {
                    className = cx("workspace-models-attach-list")
                    for (v in attachedViews(ids, choices.orEmpty(), props.reader)) {
                        li {
                            key = react.Key(v.id)
                            className = cx("workspace-models-attach-row", "workspace-models-attach-row--missing".takeIf { v.missing })
                            asDynamic()["data-testid"] = "${props.testId}-item"
                            asDynamic()["data-id"] = v.id
                            Icon { name = if (v.missing) IconName.Alert else props.icon }
                            div {
                                className = cx("workspace-models-attach-who")
                                span {
                                    className = cx("truncate", "workspace-models-attach-name")
                                    +v.name
                                }
                                v.sub?.let {
                                    span {
                                        className = cx("workspace-models-access-sub", "truncate")
                                        +it
                                    }
                                }
                            }
                            if (!props.disabled) {
                                IconButton {
                                    icon = IconName.Close
                                    label = t("workspace-models.attach-remove", "Remove {name}", "name" to if (v.missing) v.id else v.name)
                                    size = ButtonSize.Sm
                                    testId = "${props.testId}-remove"
                                    onClick = { props.onChange(ids - v.id) }
                                }
                            }
                        }
                    }
                }
            }
            props.error?.let {
                span {
                    className = cx("ui-field-error")
                    role = atrium.core.ui.role("alert")
                    +it
                }
            }
            if (!props.disabled) {
                when {
                    props.loadError != null -> {
                        Notice {
                            kind = NoticeKind.Error
                            +props.loadError!!
                        }
                    }

                    choices == null -> {}

                    else -> {
                        val free = choices.filter { it.id !in ids }
                        if (choices.isEmpty()) {
                            p {
                                className = cx("workspace-models-muted")
                                +props.noChoicesText
                            }
                        } else if (free.isNotEmpty()) {
                            SelectField {
                                label = props.addLabel
                                inputId = "${props.testId}-add"
                                value = ""
                                options =
                                    listOf(SelectOption("", t("workspace-models.choose", "Choose…"))) +
                                    free.map { SelectOption(it.id, it.name) }
                                onChange = { v -> if (v.isNotEmpty()) props.onChange(ids + v) }
                            }
                        }
                    }
                }
            }
        }
    }

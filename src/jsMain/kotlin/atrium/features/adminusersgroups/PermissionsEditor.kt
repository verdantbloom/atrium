package atrium.features.adminusersgroups

import atrium.core.i18n.t
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span

external interface PermissionsEditorProps : Props {
    /** The tree being edited. */
    var value: JsonObject

    /** The complete default tree: which sections and switches exist. */
    var template: JsonObject

    /** For a group: the defaults, to mark switches everyone already has. Null when editing the defaults. */
    var everyone: JsonObject?
    var onChange: (JsonObject) -> Unit
    var testId: String?
}

/** Sections of on/off switches over a permission tree, with "all on / all off" per section. */
val PermissionsEditor =
    FC<PermissionsEditorProps>("AdminPermissionsEditor") { props ->
        val sections = PermissionTree.sections(props.template)
        div {
            className = cx("admin-users-groups-perms")
            props.testId?.let { asDynamic()["data-testid"] = it }
            for (s in sections) {
                val on = s.items.count { PermissionTree.value(props.value, s.key, it.key) }
                fieldset {
                    key = react.Key(s.key)
                    className = cx("admin-users-groups-perm-section", "ui-card")
                    asDynamic()["data-section"] = s.key
                    legend {
                        className = cx("sr-only")
                        +s.title
                    }
                    div {
                        className = cx("admin-users-groups-perm-head")
                        div {
                            className = cx("admin-users-groups-perm-title")
                            ariaHidden = true
                            +s.title
                        }
                        span {
                            className = cx("admin-users-groups-perm-count")
                            +t("admin-users-groups.perm-count", "{on} of {n} on", "on" to on, "n" to s.items.size)
                        }
                        span { className = cx("spacer") }
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            disabled = on == s.items.size
                            ariaLabel = t("admin-users-groups.all-on-label", "All on: {section}", "section" to s.title)
                            onClick = { props.onChange(PermissionTree.setAll(props.value, props.template, s.key, true)) }
                            +t("admin-users-groups.all-on", "All on")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            disabled = on == 0
                            ariaLabel = t("admin-users-groups.all-off-label", "All off: {section}", "section" to s.title)
                            onClick = { props.onChange(PermissionTree.setAll(props.value, props.template, s.key, false)) }
                            +t("admin-users-groups.all-off", "All off")
                        }
                    }
                    if (s.description.isNotEmpty()) {
                        p {
                            className = cx("admin-users-groups-perm-desc")
                            +s.description
                        }
                    }
                    div {
                        className = cx("admin-users-groups-perm-grid")
                        for (item in s.items) {
                            val checked = PermissionTree.value(props.value, s.key, item.key)
                            val forEveryone = props.everyone?.let { PermissionTree.value(it, s.key, item.key) } == true
                            div {
                                key = react.Key(item.key)
                                className = cx("admin-users-groups-perm-item")
                                asDynamic()["data-perm"] = "${s.key}.${item.key}"
                                Toggle {
                                    label = item.label
                                    this.checked = checked
                                    onChange = { v -> props.onChange(PermissionTree.set(props.value, s.key, item.key, v)) }
                                }
                                if (forEveryone) {
                                    span {
                                        className = cx("admin-users-groups-perm-note")
                                        +t("admin-users-groups.on-for-everyone", "Everyone has this")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

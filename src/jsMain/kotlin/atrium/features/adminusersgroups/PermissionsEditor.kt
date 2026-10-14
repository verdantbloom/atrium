package atrium.features.adminusersgroups

import atrium.core.i18n.t
import atrium.core.server.PermissionCatalog
import atrium.core.server.PermissionSet
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span

external interface PermissionsEditorProps : Props {
    /** The set being edited. */
    var value: PermissionSet

    /** Which sections and switches exist (`GET /permissions/catalog`). */
    var catalog: PermissionCatalog

    /** For a group: the default permissions, to mark switches everyone already has. Null when editing the defaults. */
    var everyone: PermissionSet?
    var onChange: (PermissionSet) -> Unit

    /** Read-only (while saving). */
    var disabled: Boolean?
    var testId: String?
}

/** One switch per catalog key, by section, with "N of M on" and "All on" / "All off" per section. */
val PermissionsEditor =
    FC<PermissionsEditorProps>("AdminPermissionsEditor") { props ->
        val sections = Perms.sections(props.catalog)
        val off = props.disabled == true
        div {
            className = cx("admin-users-groups-perms")
            props.testId?.let { asDynamic()["data-testid"] = it }
            for (s in sections) {
                val keys = s.keys
                val on = Perms.countOn(props.value, keys)
                fieldset {
                    key = react.Key(s.id)
                    className = cx("admin-users-groups-perm-section", "ui-card")
                    asDynamic()["data-section"] = s.id
                    legend {
                        className = cx("sr-only")
                        +s.label
                    }
                    div {
                        className = cx("admin-users-groups-perm-head")
                        div {
                            className = cx("admin-users-groups-perm-title")
                            ariaHidden = true
                            +s.label
                        }
                        span {
                            className = cx("admin-users-groups-perm-count")
                            asDynamic()["data-testid"] = "aug-perm-count"
                            +t("admin-users-groups.perm-count", "{on} of {n} on", "on" to on, "n" to keys.size)
                        }
                        span { className = cx("spacer") }
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            disabled = off || on == keys.size
                            testId = "aug-all-on"
                            ariaLabel = t("admin-users-groups.all-on-label", "All on: {section}", "section" to s.label)
                            onClick = { props.onChange(Perms.withAll(props.value, keys, true)) }
                            +t("admin-users-groups.all-on", "All on")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            size = ButtonSize.Sm
                            disabled = off || on == 0
                            testId = "aug-all-off"
                            ariaLabel = t("admin-users-groups.all-off-label", "All off: {section}", "section" to s.label)
                            onClick = { props.onChange(Perms.withAll(props.value, keys, false)) }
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
                            val checked = Perms.on(props.value, item.key)
                            val forEveryone = props.everyone?.let { Perms.on(it, item.key) } == true
                            val needs = Perms.requiresText(item, props.catalog)
                            div {
                                key = react.Key(item.key)
                                className = cx("admin-users-groups-perm-item")
                                asDynamic()["data-perm"] = item.key
                                Toggle {
                                    label = item.label
                                    this.checked = checked
                                    disabled = off
                                    onChange = { v -> props.onChange(Perms.with(props.value, item.key, v)) }
                                }
                                span {
                                    className = cx("admin-users-groups-perm-help")
                                    +item.description
                                    needs?.let { +" $it." }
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

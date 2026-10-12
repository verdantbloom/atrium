package atrium.features.settingsaccount

import atrium.core.ui.cx
import react.FC
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.useId

external interface SectionProps : PropsWithChildren {
    var title: String
    var description: String?
    var testId: String?
    var danger: Boolean?
}

/** One titled group of settings (a card). */
val Section =
    FC<SectionProps>("SettingsSection") { props ->
        val headingId = "s" + useId()
        div {
            className = cx("settings-account-section", "settings-account-section--danger".takeIf { props.danger == true })
            role = atrium.core.ui.role("group")
            asDynamic()["aria-labelledby"] = headingId
            props.testId?.let { asDynamic()["data-testid"] = it }
            div {
                className = cx("settings-account-section-head")
                h2 {
                    id = atrium.core.ui.id(headingId)
                    className = cx("settings-account-section-title")
                    +props.title
                }
                props.description?.let {
                    p {
                        className = cx("settings-account-section-desc")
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

/** A setting with its label and explanation on the left and its control on the right (stacked on narrow screens). */
val SettingRow =
    FC<RowProps>("SettingRow") { props ->
        div {
            className = cx("settings-account-row")
            div {
                className = cx("settings-account-row-text")
                div {
                    className = cx("settings-account-row-label")
                    +props.label
                }
                props.description?.let {
                    div {
                        className = cx("settings-account-row-desc")
                        +it
                    }
                }
            }
            div {
                className = cx("settings-account-row-control")
                +props.children
            }
        }
    }

/** Buttons under a form, right-aligned. */
val Actions =
    FC<PropsWithChildren>("SettingsActions") { props ->
        div {
            className = cx("settings-account-actions")
            +props.children
        }
    }

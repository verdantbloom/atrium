package atrium.features.memoriesvoice

import atrium.core.ui.cx
import react.FC
import react.PropsWithChildren
import react.ReactNode
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.useId

external interface CardProps : PropsWithChildren {
    var title: String
    var description: String?
    var testId: String?

    /** Controls on the right of the title (e.g. "Add"). */
    var actions: ReactNode?
}

/** A titled group of settings. */
val Card =
    FC<CardProps>("MemoriesVoiceCard") { props ->
        val headingId = "mv" + useId()
        div {
            className = cx("memories-voice-card")
            role = atrium.core.ui.role("group")
            asDynamic()["aria-labelledby"] = headingId
            props.testId?.let { asDynamic()["data-testid"] = it }
            div {
                className = cx("memories-voice-card-head")
                div {
                    className = cx("memories-voice-card-text")
                    h2 {
                        id = atrium.core.ui.id(headingId)
                        className = cx("memories-voice-card-title")
                        +props.title
                    }
                    props.description?.let {
                        p {
                            className = cx("memories-voice-card-desc")
                            +it
                        }
                    }
                }
                props.actions?.let {
                    div {
                        className = cx("memories-voice-card-actions")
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

/** A setting: label and explanation on the left, its control on the right (stacked on narrow screens). */
val SettingLine =
    FC<RowProps>("MemoriesVoiceRow") { props ->
        div {
            className = cx("memories-voice-row")
            div {
                className = cx("memories-voice-row-text")
                div {
                    className = cx("memories-voice-row-label")
                    +props.label
                }
                props.description?.let {
                    div {
                        className = cx("memories-voice-row-desc")
                        +it
                    }
                }
            }
            div {
                className = cx("memories-voice-row-control")
                +props.children
            }
        }
    }

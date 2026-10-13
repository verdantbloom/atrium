package atrium.features.adminconnectionsmodels

import atrium.core.api.ApiError
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffectOnce
import web.dom.ElementId
import web.dom.document

/** Prefix of every class and test id of this feature. */
internal const val P = "admin-connections-models"

/**
 * Reload what the rest of the app shows from these settings: the model list behind every model picker (re-reading
 * the connections) and `/api/config` (default models for new chats).
 */
internal suspend fun refreshAppModels(config: Boolean = false) {
    runCatching { Models.load(refresh = true) }
    if (config) runCatching { Config.load() }
}

/**
 * Focus the input [inputId] once a dialog has opened. The kit's `Modal` focuses its first control (the close button)
 * when it opens, and React's `autoFocus` leaves no attribute for it to find, so the dialog's main field asks again.
 */
internal fun useFocusOnOpen(inputId: String) {
    useEffectOnce {
        delay(60)
        document.getElementById(ElementId(inputId))?.asDynamic()?.focus()
    }
}

/** The server answers non-admins with 401/403 on every endpoint here. */
internal fun isDenied(e: ApiError) = e.status == 401 || e.status == 403

internal external interface SectionHeadProps : PropsWithChildren {
    var title: String
    var titleId: String
    var sub: String?
}

/** A section title (with its id for `aria-labelledby`), a line of explanation, and actions on the right. */
internal val SectionHead =
    FC<SectionHeadProps>("AdminConnectionsModelsSectionHead") { props ->
        div {
            className = cx("$P-section-head")
            div {
                className = cx("$P-section-text")
                h2 {
                    id = id(props.titleId)
                    className = cx("$P-section-title")
                    +props.title
                }
                props.sub?.let {
                    p {
                        className = cx("$P-hint")
                        +it
                    }
                }
            }
            div {
                className = cx("$P-section-actions")
                +props.children
            }
        }
    }

internal external interface SwitchRowProps : Props {
    var label: String
    var description: String?
    var checked: Boolean
    var disabled: Boolean?
    var testId: String
    var onChange: (Boolean) -> Unit
}

/** A setting with an on/off switch and a line of explanation. */
internal val SwitchRow =
    FC<SwitchRowProps>("AdminConnectionsModelsSwitchRow") { props ->
        div {
            className = cx("$P-switch-row")
            asDynamic()["data-testid"] = props.testId
            Toggle {
                label = props.label
                checked = props.checked
                disabled = props.disabled
                onChange = props.onChange
            }
            props.description?.let {
                span {
                    className = cx("$P-hint", "$P-switch-hint")
                    +it
                }
            }
        }
    }

internal external interface LoadErrorProps : Props {
    var what: String
    var error: ApiError
}

/** "Couldn't load …", or the admins-only message for a permission error. */
internal val LoadError =
    FC<LoadErrorProps>("AdminConnectionsModelsLoadError") { props ->
        Notice {
            kind = if (isDenied(props.error)) NoticeKind.Warn else NoticeKind.Error
            +(
                if (isDenied(props.error)) {
                    "Only admins can change ${props.what}. Ask an admin if something needs to change."
                } else {
                    "Couldn't load ${props.what}: ${props.error.detail}"
                }
            )
        }
    }

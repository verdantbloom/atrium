package atrium.features.adminconnectionsmodels

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.id
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

/** Prefix of every class and test id of this feature. */
internal const val P = "admin-connections-models"

/** What the server shows instead of a stored secret (an API key); sending it back keeps the stored value. */
internal const val MASK = "********"

/** Fields of the models settings the environment pins, without the section name the server may put in front. */
internal fun lockedOf(settings: atrium.core.server.ModelsSettings): Set<String> =
    settings.lockedFields.mapTo(LinkedHashSet()) { it.removePrefix("models.") }

/** The server refuses non-admins on every endpoint of these pages (403), or the item is gone (404). */
internal fun isDenied(e: ApiProblem) = e.status == 401 || e.status == 403

/**
 * A failure in our words: the problem's own text (with the field problems), or the message of anything else. A
 * `412 version_mismatch` means someone else saved first.
 */
internal fun problemText(e: Throwable): String {
    if (e !is ApiProblem) return e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
    return when {
        e.code == ApiProblem.VERSION_MISMATCH -> {
            "Someone else changed this while you were editing. Close it and open it again to see their changes."
        }

        e.code == ApiProblem.PERMISSION_DENIED || e.status == 403 -> {
            "Only admins can change this."
        }

        e.code == ApiProblem.NOT_FOUND -> {
            "It isn't there any more. Someone may have removed it."
        }

        e.errors.isNotEmpty() && e.code == ApiProblem.VALIDATION_FAILED -> {
            e.errors.joinToString(" ") { "${it.field}: ${it.message}" }
        }

        else -> {
            e.text
        }
    }
}

/**
 * A counter that grows on every `models.changed` event and after a realtime reconnect (events are not replayed),
 * so pages can put it in their load effect's dependencies and show what the server has now.
 */
internal fun useModelsChanged(): Int {
    val (n, setN) = useState(0)
    useEffect(Unit) {
        val off = Realtime.on(RealtimeEvents.ModelsChanged) { _, _ -> setN { it + 1 } }
        val off2 = Realtime.onReconnect { setN { it + 1 } }
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            off()
            off2()
        }
    }
    return n
}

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
    var error: ApiProblem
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
                    "Couldn't load ${props.what}: ${props.error.text}"
                }
            )
        }
    }

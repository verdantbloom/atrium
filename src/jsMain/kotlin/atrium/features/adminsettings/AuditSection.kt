package atrium.features.adminsettings

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.AuditLogEntry
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import kotlin.js.Date

/** A detail value in one short line. */
fun auditValue(v: JsonElement): String =
    when (v) {
        is JsonNull -> "–"
        is JsonPrimitive -> v.content
        is JsonArray -> v.joinToString(", ") { auditValue(it) }
        is JsonObject -> v.entries.joinToString(", ") { (k, x) -> "$k: ${auditValue(x)}" }
    }

/** An entry's details as `key: value` lines (they never hold secrets or message content). */
fun auditDetails(details: JsonObject): List<String> = details.entries.map { (k, v) -> "$k: ${auditValue(v)}" }

/** A `<input type="date">` value as the start (or the end, [endOfDay]) of that day in local time, as RFC 3339. */
fun dayToIso(
    day: String,
    endOfDay: Boolean,
): String? {
    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(day)) return null
    val d = Date(day + if (endOfDay) "T23:59:59.999" else "T00:00:00")
    return if (d.getTime().isNaN()) null else d.toISOString()
}

/** Admin › Settings › Audit log: who changed what, newest first, filtered by action, target and day. */
val AuditSection =
    FC<Props>("AdminSettingsAudit") {
        val (action, setAction) = useState("")
        val (target, setTarget) = useState("")
        val (from, setFrom) = useState("")
        val (to, setTo) = useState("")
        val (items, setItems) = useState<List<AuditLogEntry>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (open, setOpen) = useState<Set<String>>(emptySet())
        val (reload, setReload) = useState(0)

        suspend fun page(c: String?) =
            Server.platform.listAuditLog(
                cursor = c,
                limit = 50,
                action = action.trim().ifEmpty { null },
                targetType = target.trim().ifEmpty { null },
                from = dayToIso(from, false),
                to = dayToIso(to, true),
            )

        useEffect(action, target, from, to, reload) {
            delay(250)
            try {
                val p = page(null)
                setItems(p.items)
                setCursor(p.nextCursor)
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
                setItems(emptyList())
            }
        }

        Section {
            title = t("admin-settings.audit.title", "Audit log")
            description =
                t(
                    "admin-settings.audit.desc",
                    "Admin actions, sign-in failures and settings changes. Values and secrets are never recorded.",
                )
            testId = "as-audit"
            div {
                className = cx("admin-settings-filters")
                TextField {
                    label = t("admin-settings.audit.action", "Action")
                    value = action
                    inputId = "as-audit-action"
                    placeholder = "settings."
                    hint = t("admin-settings.audit.action-hint", "The start of an action name, e.g. user. or settings.changed")
                    autoComplete = "off"
                    onChange = { setAction(it) }
                }
                TextField {
                    label = t("admin-settings.audit.target", "Target type")
                    value = target
                    inputId = "as-audit-target"
                    placeholder = "user"
                    autoComplete = "off"
                    onChange = { setTarget(it) }
                }
                TextField {
                    label = t("admin-settings.audit.from", "From")
                    value = from
                    type = "date"
                    inputId = "as-audit-from"
                    onChange = { setFrom(it) }
                }
                TextField {
                    label = t("admin-settings.audit.to", "To")
                    value = to
                    type = "date"
                    inputId = "as-audit-to"
                    onChange = { setTo(it) }
                }
                IconButton {
                    icon = IconName.Refresh
                    label = t("admin-settings.audit.refresh", "Refresh the audit log")
                    onClick = { setReload { it + 1 } }
                }
            }
            problemNotice(problem, "as-audit-error")
            when {
                items == null -> {
                    Skeleton { lines = 6 }
                }

                items.isEmpty() && problem == null -> {
                    EmptyState {
                        icon = IconName.List
                        title = t("admin-settings.audit.none", "Nothing recorded")
                        body = t("admin-settings.audit.none-body", "No entries match these filters.")
                    }
                }

                else -> {
                    ul {
                        className = cx("admin-settings-audit")
                        asDynamic()["data-testid"] = "as-audit-list"
                        for (e in items) {
                            val expanded = e.id in open
                            li {
                                key = react.Key(e.id)
                                className = cx("admin-settings-audit-row")
                                asDynamic()["data-testid"] = "as-audit-entry"
                                asDynamic()["data-action"] = e.action
                                div {
                                    className = cx("admin-settings-audit-head")
                                    span {
                                        className = cx("admin-settings-audit-time")
                                        +Format.dateTime(Format.epochSeconds(e.createdAt))
                                    }
                                    span {
                                        className = cx("admin-settings-audit-action")
                                        +e.action
                                    }
                                    span {
                                        className = cx("admin-settings-text")
                                        +listOfNotNull(
                                            e.actor?.name ?: "System",
                                            listOfNotNull(e.targetType, e.targetId).joinToString(" ").ifEmpty { null },
                                        ).joinToString(" · ")
                                    }
                                    Button {
                                        variant = ButtonVariant.Ghost
                                        size = ButtonSize.Sm
                                        ariaLabel = (if (expanded) "Hide details of " else "Show details of ") + e.action
                                        onClick = { setOpen(if (expanded) open - e.id else open + e.id) }
                                        +(
                                            if (expanded) {
                                                t(
                                                    "admin-settings.audit.less",
                                                    "Less",
                                                )
                                            } else {
                                                t("admin-settings.audit.more-details", "Details")
                                            }
                                        )
                                    }
                                }
                                if (expanded) {
                                    ul {
                                        className = cx("admin-settings-audit-details")
                                        for (line in auditDetails(e.details) +
                                            listOfNotNull(e.actorIp?.let { "from: $it" }, e.requestId?.let { "request: $it" })) {
                                            li {
                                                key = react.Key(line)
                                                +line
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (cursor != null) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = loadingMore
                            testId = "as-audit-more"
                            onClick = {
                                setLoadingMore(true)
                                AppScope.launch {
                                    try {
                                        val p = page(cursor)
                                        setItems { (it.orEmpty() + p.items).distinctBy { x -> x.id } }
                                        setCursor(p.nextCursor)
                                    } catch (e: ApiProblem) {
                                        toast(e.text, ToastKind.Error)
                                    }
                                    setLoadingMore(false)
                                }
                            }
                            +t("admin-settings.more", "Show more")
                        }
                    }
                }
            }
        }
    }

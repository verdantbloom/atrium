package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.api.jsonObject
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** What the webhook dialog edits. */
data class WebhookDraft(
    val id: String? = null,
    val name: String = "",
    val url: String = "",
    val events: String = "*",
    val enabled: Boolean = true,
)

fun EventWebhook.toDraft(): WebhookDraft =
    WebhookDraft(
        id,
        name.orEmpty(),
        url,
        events
            .orEmpty()
            .ifEmpty {
                listOf("*")
            }.joinToString(", "),
        enabled,
    )

/** Field errors of the webhook dialog (`url`, `events`). */
fun checkWebhook(d: WebhookDraft): FieldErrors =
    buildMap {
        checkUrl(d.url, optional = false)?.let { put("url", it) }
        if (parseList(d.events).isEmpty()) put("events", "List at least one event, or * for all of them.")
    }

/** The request body for a webhook draft. */
fun webhookBody(d: WebhookDraft) =
    jsonObject(
        "name" to d.name.trim().ifEmpty { null },
        "url" to d.url.trim(),
        "enabled" to d.enabled,
        "events" to parseList(d.events),
    )

/** "All events" or the patterns, for a list row. */
fun eventsSummary(events: List<String>?): String {
    val e = events.orEmpty()
    return if (e.isEmpty() || e == listOf("*")) "All events" else e.joinToString(", ")
}

/** Event webhooks: the server posts its events (sign-ups, config changes, ...) to these URLs. */
val WebhooksPanel =
    FC<Props>("AdminSettingsWebhooks") {
        val (items, setItems) = useState<List<EventWebhook>?>(null)
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (reload, setReload) = useState(0)
        val (editing, setEditing) = useState<WebhookDraft?>(null)
        val (deleting, setDeleting) = useState<EventWebhook?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(reload) {
            try {
                setItems(AdminSettingsApi.webhooks())
                setLoadError(null)
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }

        fun toggle(w: EventWebhook) {
            AppScope.launch {
                try {
                    val saved = AdminSettingsApi.updateWebhook(w.id, jsonObject("enabled" to !w.enabled))
                    setItems { list -> list?.map { if (it.id == saved.id) saved else it } }
                    toast(if (saved.enabled) "Webhook turned on" else "Webhook turned off", ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
            }
        }

        Section {
            title = t("admin-settings.webhooks", "Webhooks")
            description =
                t(
                    "admin-settings.webhooks-desc",
                    "The server posts events (new sign-ups, settings changes and more) to these URLs as JSON.",
                )
            testId = "as-webhooks"
            when {
                loadError != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +loadError.detail
                    }
                }

                items == null -> {
                    Skeleton { lines = 2 }
                }

                items.isEmpty() -> {
                    note(t("admin-settings.webhooks-empty", "No webhooks yet."))
                }

                else -> {
                    ul {
                        className = cx("admin-settings-list")
                        for (w in items) {
                            li {
                                key = react.Key(w.id)
                                className = cx("admin-settings-list-row")
                                asDynamic()["data-testid"] = "as-webhook-row"
                                div {
                                    className = cx("admin-settings-list-main")
                                    div {
                                        className = cx("admin-settings-list-title")
                                        +(w.name?.takeIf { it.isNotBlank() } ?: "Webhook")
                                        if (!w.enabled) {
                                            Tag {
                                                tone = TagTone.Muted
                                                +"Off"
                                            }
                                        }
                                    }
                                    span {
                                        className = cx("admin-settings-list-sub")
                                        +w.url.ifEmpty { "(no URL)" }
                                    }
                                    span {
                                        className = cx("admin-settings-list-sub")
                                        +eventsSummary(w.events)
                                    }
                                }
                                div {
                                    className = cx("admin-settings-list-actions")
                                    Toggle {
                                        label = "Send to ${w.name?.takeIf { it.isNotBlank() } ?: w.url}"
                                        hideLabel = true
                                        checked = w.enabled
                                        onChange = { toggle(w) }
                                    }
                                    IconButton {
                                        icon = IconName.Pencil
                                        label = "Edit webhook ${w.name ?: w.url}"
                                        onClick = { setEditing(w.toDraft()) }
                                    }
                                    IconButton {
                                        icon = IconName.Trash
                                        label = "Delete webhook ${w.name ?: w.url}"
                                        onClick = { setDeleting(w) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            div {
                className = cx("admin-settings-actions")
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "as-webhook-add"
                    disabled = items == null
                    onClick = { setEditing(WebhookDraft()) }
                    +t("admin-settings.webhooks-add", "Add webhook")
                }
            }
        }

        WebhookDialog {
            draft = editing
            onClose = { setEditing(null) }
            onSaved = { saved ->
                setEditing(null)
                setItems { list ->
                    val l = list.orEmpty()
                    if (l.any { it.id == saved.id }) l.map { if (it.id == saved.id) saved else it } else l + saved
                }
            }
        }
        ConfirmDialog {
            open = deleting != null
            title = t("admin-settings.webhooks-delete", "Delete this webhook?")
            message = "Events will stop going to ${deleting?.url.orEmpty().ifEmpty { "it" }}."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val w = deleting
                if (w != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            AdminSettingsApi.deleteWebhook(w.id)
                            setItems { list -> list?.filter { it.id != w.id } }
                            toast("Webhook deleted", ToastKind.Ok)
                        } catch (e: ApiError) {
                            toast(e.detail, ToastKind.Error)
                            setReload { it + 1 }
                        }
                        setBusy(false)
                        setDeleting(null)
                    }
                }
            }
        }
    }

private external interface WebhookDialogProps : Props {
    var draft: WebhookDraft?
    var onClose: () -> Unit
    var onSaved: (EventWebhook) -> Unit
}

private val WebhookDialog =
    FC<WebhookDialogProps>("AdminSettingsWebhookDialog") { props ->
        val initial = props.draft
        Modal {
            open = initial != null
            title = if (initial?.id == null) "Add webhook" else "Edit webhook"
            onClose = props.onClose
            testId = "as-webhook-dialog"
            if (initial != null) {
                WebhookForm {
                    // A fresh form per opened webhook.
                    key = react.Key(initial.id ?: "new")
                    draft = initial
                    onClose = props.onClose
                    onSaved = props.onSaved
                }
            }
        }
    }

private val WebhookForm =
    FC<WebhookDialogProps>("AdminSettingsWebhookForm") { props ->
        val (d, setD) = useState(props.draft ?: WebhookDraft())
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun submit() {
            val errs = checkWebhook(d)
            setErrors(errs)
            if (errs.isNotEmpty()) return
            setSaving(true)
            setServerError(null)
            AppScope.launch {
                try {
                    val id = d.id
                    val saved =
                        if (id ==
                            null
                        ) {
                            AdminSettingsApi.createWebhook(webhookBody(d))
                        } else {
                            AdminSettingsApi.updateWebhook(id, webhookBody(d))
                        }
                    toast(if (id == null) "Webhook added" else "Webhook saved", ToastKind.Ok)
                    props.onSaved(saved)
                } catch (e: ApiError) {
                    setServerError(e.detail)
                    setSaving(false)
                }
            }
        }

        form {
            className = cx("admin-settings-dialog-form")
            noValidate = true
            onSubmit = { e ->
                e.preventDefault()
                if (!saving) submit()
            }
            TextField {
                label = "Name"
                value = d.name
                inputId = "as-webhook-name"
                placeholder = "Ops alerts"
                onChange = { v -> setD { it.copy(name = v) } }
            }
            TextField {
                label = "URL"
                value = d.url
                inputId = "as-webhook-url"
                type = "url"
                placeholder = "https://hooks.example.com/atrium"
                required = true
                error = errors["url"]
                onChange = { v ->
                    setD { it.copy(url = v) }
                    setErrors { it - "url" }
                }
            }
            TextField {
                label = "Events"
                value = d.events
                inputId = "as-webhook-events"
                hint = "Comma-separated, like user.* or config.updated. * sends everything."
                error = errors["events"]
                onChange = { v ->
                    setD { it.copy(events = v) }
                    setErrors { it - "events" }
                }
            }
            div {
                className = cx("admin-settings-dialog-toggle")
                Toggle {
                    label = "On"
                    checked = d.enabled
                    onChange = { v -> setD { it.copy(enabled = v) } }
                }
            }
            serverError?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            div {
                className = cx("admin-settings-dialog-foot")
                Button {
                    variant = ButtonVariant.Ghost
                    onClick = props.onClose
                    +"Cancel"
                }
                Button {
                    variant = ButtonVariant.Primary
                    submit = true
                    loading = saving
                    testId = "as-webhook-save"
                    +(if (d.id == null) "Add webhook" else "Save")
                }
            }
        }
    }

package atrium.features.adminsettings

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.Webhook
import atrium.core.server.WebhookCreate
import atrium.core.server.WebhookDelivery
import atrium.core.server.WebhookDeliveryDetail
import atrium.core.server.WebhookDeliveryStatus
import atrium.core.server.WebhookEventType
import atrium.core.server.WebhookUpdate
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.pre
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.InputType
import web.html.checkbox

/** A webhook as edited. */
data class WebhookDraft(
    val name: String = "",
    val url: String = "",
    val events: List<String> = listOf("*"),
    val enabled: Boolean = true,
)

fun Webhook.toDraft(): WebhookDraft = WebhookDraft(name.orEmpty(), url, events, enabled)

/** Rule W2 on the client: at least one pattern, an http(s) URL. Pattern names are checked by the server. */
fun checkWebhook(d: WebhookDraft): FieldErrors =
    buildMap {
        checkUrl(d.url, optional = false)?.let { put("url", it) }
        if (d.events.isEmpty()) put("events", "Choose at least one event.")
        if (d.name.trim().length > 100) put("name", "At most 100 characters.")
    }

fun WebhookDraft.toCreate(): WebhookCreate =
    WebhookCreate(
        name =
            name.trim().ifEmpty {
                null
            },
        url = url.trim(),
        events = events,
        enabled = enabled,
    )

/** The changed fields of [d] against [w] (an emptied name is cleared). */
fun WebhookDraft.toUpdate(w: Webhook): Pair<WebhookUpdate, Set<String>> {
    val n = name.trim()
    val clear = if (n.isEmpty() && w.name != null) setOf("name") else emptySet()
    return WebhookUpdate(
        name = n.takeIf { it.isNotEmpty() && it != w.name },
        url = url.trim().takeIf { it != w.url },
        events = events.takeIf { it != w.events },
        enabled = enabled.takeIf { it != w.enabled },
    ) to clear
}

/** Toggle a pattern: `*` stands alone; a family pattern (`user.*`) replaces its exact types. */
fun toggleEvent(
    current: List<String>,
    pattern: String,
    on: Boolean,
): List<String> {
    if (!on) return current - pattern
    if (pattern == "*") return listOf("*")
    val rest = current - "*"
    if (pattern.endsWith(".*")) {
        val family = pattern.removeSuffix(".*")
        return rest.filterNot { it.startsWith("$family.") } + pattern
    }
    return rest + pattern
}

fun deliveryTone(s: WebhookDeliveryStatus): TagTone =
    when (s) {
        WebhookDeliveryStatus.Succeeded -> TagTone.Ok
        WebhookDeliveryStatus.Failed -> TagTone.Danger
        WebhookDeliveryStatus.Retrying -> TagTone.Warn
        else -> TagTone.Muted
    }

fun webhookProblemText(e: ApiProblem): String =
    when (e.code) {
        "webhooks.limit_reached" -> "There are already 50 webhooks. Remove one first."
        "webhooks.delivery_pending" -> "This delivery is still being retried; wait until it has finished."
        ApiProblem.RATE_LIMITED -> "Too many tests in a row. Try again in a minute."
        ApiProblem.VERSION_MISMATCH -> "Someone else changed this webhook. The latest version is shown now."
        else -> e.errors.firstOrNull()?.let { "${it.field}: ${it.message}" } ?: e.text
    }

/** Admin › Settings › Webhooks: event webhooks (admin-settings.md W1–W7) and their deliveries. */
val WebhooksSection =
    FC<Props>("AdminSettingsWebhooks") {
        val (hooks, setHooks) = useState<List<Webhook>?>(null)
        val (types, setTypes) = useState<List<WebhookEventType>>(emptyList())
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (editing, setEditing) = useState<Webhook?>(null)
        val (adding, setAdding) = useState(false)
        val (secret, setSecret) = useState<Webhook?>(null)
        val (removing, setRemoving) = useState<Webhook?>(null)
        val (rotating, setRotating) = useState<Webhook?>(null)
        val (openId, setOpenId) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(reload) {
            try {
                setHooks(Server.adminSettings.listWebhooks().items)
                if (types.isEmpty()) setTypes(Server.adminSettings.listWebhookEventTypes().items)
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }
        useEffect(Unit) {
            val off = Realtime.on(RealtimeEvents.WebhookChanged) { _, _ -> setReload { it + 1 } }
            try {
                awaitCancellation()
            } finally {
                off()
            }
        }

        fun act(
            done: String?,
            block: suspend () -> Unit,
        ) {
            setBusy(true)
            AppScope.launch {
                try {
                    block()
                    done?.let { toast(it, ToastKind.Ok) }
                } catch (e: ApiProblem) {
                    toast(webhookProblemText(e), ToastKind.Error)
                }
                setBusy(false)
                setReload { it + 1 }
            }
        }

        Section {
            title = t("admin-settings.webhooks.title", "Event webhooks")
            description =
                t(
                    "admin-settings.webhooks.desc",
                    "Tell other systems about sign-ups, account changes and settings changes. Each request is signed (Standard Webhooks).",
                )
            testId = "as-webhooks"
            div {
                className = cx("admin-settings-actions")
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "as-webhook-add"
                    disabled = (hooks?.size ?: 0) >= 50
                    onClick = { setAdding(true) }
                    +t("admin-settings.webhooks.add", "Add webhook")
                }
            }
            problemNotice(problem, "as-webhooks-error")
            when {
                hooks == null && problem == null -> {
                    Skeleton { lines = 3 }
                }

                hooks.isNullOrEmpty() -> {
                    EmptyState {
                        icon = IconName.Link
                        title = t("admin-settings.webhooks.none", "No webhooks yet")
                        body = t("admin-settings.webhooks.none-body", "Add one to send events to another system.")
                    }
                }

                else -> {
                    ul {
                        className = cx("admin-settings-list")
                        for (w in hooks) {
                            li {
                                key = react.Key(w.id)
                                className = cx("admin-settings-list-row", "admin-settings-list-row--off".takeIf { !w.enabled })
                                asDynamic()["data-testid"] = "as-webhook"
                                asDynamic()["data-url"] = w.url
                                div {
                                    className = cx("admin-settings-list-main")
                                    div {
                                        className = cx("admin-settings-list-title")
                                        span { +(w.name ?: "Webhook") }
                                        when {
                                            w.disabledReason == "failures" -> {
                                                Tag {
                                                    tone = TagTone.Danger
                                                    +"Off after failures"
                                                }
                                            }

                                            w.disabledReason == "gone" -> {
                                                Tag {
                                                    tone = TagTone.Danger
                                                    +"Off: the receiver is gone"
                                                }
                                            }

                                            !w.enabled -> {
                                                Tag {
                                                    tone = TagTone.Muted
                                                    +"Off"
                                                }
                                            }
                                        }
                                        w.lastDeliveryStatus?.let {
                                            Tag {
                                                tone = if (it == "succeeded") TagTone.Ok else TagTone.Danger
                                                +"Last: $it"
                                            }
                                        }
                                    }
                                    div {
                                        className = cx("admin-settings-text", "admin-settings-break")
                                        +"${w.url} · ${w.events.joinToString(", ")}"
                                    }
                                }
                                div {
                                    className = cx("admin-settings-list-actions")
                                    Toggle {
                                        label = t("admin-settings.webhooks.on", "{name} on", "name" to (w.name ?: w.url))
                                        hideLabel = true
                                        checked = w.enabled
                                        disabled = busy
                                        onChange =
                                            { on ->
                                                act(
                                                    null,
                                                ) {
                                                    Server.adminSettings.updateWebhook(
                                                        w.id,
                                                        WebhookUpdate(enabled = on),
                                                        ifMatch = w.version,
                                                    )
                                                }
                                            }
                                    }
                                    IconButton {
                                        icon = IconName.Upload
                                        label = t("admin-settings.webhooks.test", "Send a test to {name}", "name" to (w.name ?: w.url))
                                        testId = "as-webhook-test"
                                        disabled = busy
                                        onClick = {
                                            setBusy(true)
                                            AppScope.launch {
                                                try {
                                                    val r = Server.adminSettings.testWebhook(w.id)
                                                    if (r.delivered) {
                                                        toast("Test delivered (${r.statusCode}, ${r.durationMs} ms)", ToastKind.Ok)
                                                    } else {
                                                        toast("Test failed: " + (r.error ?: "status ${r.statusCode}"), ToastKind.Error)
                                                    }
                                                } catch (e: ApiProblem) {
                                                    toast(webhookProblemText(e), ToastKind.Error)
                                                }
                                                setBusy(false)
                                                setOpenId(w.id)
                                                setReload { it + 1 }
                                            }
                                        }
                                    }
                                    IconButton {
                                        icon = IconName.List
                                        label = t("admin-settings.webhooks.deliveries", "Deliveries of {name}", "name" to (w.name ?: w.url))
                                        testId = "as-webhook-deliveries"
                                        onClick = { setOpenId(if (openId == w.id) null else w.id) }
                                    }
                                    IconButton {
                                        icon = IconName.Pencil
                                        label = t("admin-settings.webhooks.edit", "Edit {name}", "name" to (w.name ?: w.url))
                                        testId = "as-webhook-edit"
                                        onClick = { setEditing(w) }
                                    }
                                    IconButton {
                                        icon = IconName.Lock
                                        label =
                                            t(
                                                "admin-settings.webhooks.rotate",
                                                "New signing secret for {name}",
                                                "name" to (w.name ?: w.url),
                                            )
                                        testId = "as-webhook-rotate"
                                        onClick = { setRotating(w) }
                                    }
                                    IconButton {
                                        icon = IconName.Trash
                                        label = t("admin-settings.webhooks.remove", "Remove {name}", "name" to (w.name ?: w.url))
                                        testId = "as-webhook-remove"
                                        onClick = { setRemoving(w) }
                                    }
                                }
                                if (openId == w.id) {
                                    DeliveriesPanel {
                                        key = react.Key("d-${w.id}-$reload")
                                        webhook = w
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (adding || editing != null) {
            WebhookDialog {
                key = react.Key(editing?.id ?: "new")
                webhook = editing
                eventTypes = types
                onClose = {
                    setAdding(false)
                    setEditing(null)
                }
                onSaved = { w, created ->
                    setAdding(false)
                    setEditing(null)
                    if (created) setSecret(w)
                    toast(if (created) "Webhook added" else "Webhook saved", ToastKind.Ok)
                    setReload { it + 1 }
                }
            }
        }
        secret?.let { w ->
            SecretDialog {
                webhook = w
                onClose = { setSecret(null) }
            }
        }
        ConfirmDialog {
            open = rotating != null
            title = t("admin-settings.webhooks.rotate-title", "Make a new signing secret?")
            message =
                t(
                    "admin-settings.webhooks.rotate-body",
                    "For the next 24 hours deliveries are signed with the old and the new secret, so you can update the receiver.",
                )
            confirmLabel = t("admin-settings.webhooks.rotate-confirm", "Make a new secret")
            onCancel = { setRotating(null) }
            onConfirm = {
                val w = rotating
                setRotating(null)
                if (w != null) act(null) { setSecret(Server.adminSettings.rotateWebhookSecret(w.id)) }
            }
        }
        ConfirmDialog {
            open = removing != null
            title = t("admin-settings.webhooks.remove-title", "Remove this webhook?")
            message =
                t(
                    "admin-settings.webhooks.remove-body",
                    "No more events are sent to {url}, and its delivery history goes too.",
                    "url" to (removing?.url ?: ""),
                )
            confirmLabel = t("admin-settings.remove", "Remove")
            danger = true
            onCancel = { setRemoving(null) }
            onConfirm = {
                val w = removing
                setRemoving(null)
                if (w != null) act("Webhook removed") { Server.adminSettings.deleteWebhook(w.id) }
            }
        }
    }

private external interface SecretDialogProps : Props {
    var webhook: Webhook
    var onClose: () -> Unit
}

/** The signing secret, shown once after create and rotate (rule W1). */
private val SecretDialog =
    FC<SecretDialogProps>("AdminSettingsWebhookSecret") { props ->
        val s = props.webhook.secret.orEmpty()
        Modal {
            open = true
            title = t("admin-settings.webhooks.secret-title", "Copy the signing secret now")
            onClose = props.onClose
            testId = "as-webhook-secret"
            footer =
                div.create {
                    className = cx("admin-settings-dialog-foot")
                    Button {
                        variant = ButtonVariant.Primary
                        testId = "as-webhook-secret-done"
                        onClick = props.onClose
                        +t("admin-settings.done", "Done")
                    }
                }
            Notice {
                kind = NoticeKind.Warn
                +t("admin-settings.webhooks.secret-once", "It isn't shown again. The receiver checks each request's signature with it.")
            }
            div {
                className = cx("admin-settings-secret-row")
                code {
                    className = cx("admin-settings-code")
                    asDynamic()["data-testid"] = "as-webhook-secret-value"
                    +s
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Copy
                    onClick = { AppScope.launch { if (Clipboard.copy(s)) toast("Copied", ToastKind.Ok) } }
                    +t("admin-settings.copy", "Copy")
                }
            }
        }
    }

private external interface WebhookDialogProps : Props {
    var webhook: Webhook?
    var eventTypes: List<WebhookEventType>
    var onClose: () -> Unit
    var onSaved: (Webhook, Boolean) -> Unit
}

private val WebhookDialog =
    FC<WebhookDialogProps>("AdminSettingsWebhookDialog") { props ->
        val existing = props.webhook
        val (draft, setDraft) = useState { existing?.toDraft() ?: WebhookDraft() }
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (saving, setSaving) = useState(false)
        val (formError, setFormError) = useState<String?>(null)
        val families = props.eventTypes.map { it.family }.distinct()

        fun save() {
            val local = checkWebhook(draft)
            setErrors(local)
            if (local.isNotEmpty()) return
            setSaving(true)
            setFormError(null)
            AppScope.launch {
                try {
                    if (existing == null) {
                        props.onSaved(Server.adminSettings.createWebhook(draft.toCreate()), true)
                    } else {
                        val (u, clear) = draft.toUpdate(existing)
                        props.onSaved(Server.adminSettings.updateWebhook(existing.id, u, clear, ifMatch = existing.version), false)
                    }
                } catch (e: ApiProblem) {
                    setErrors(e.errors.associate { it.field.substringBefore('[').substringBefore('.') to it.message })
                    setFormError(webhookProblemText(e))
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            wide = true
            title =
                if (existing ==
                    null
                ) {
                    t("admin-settings.webhooks.add", "Add webhook")
                } else {
                    t("admin-settings.webhooks.edit-title", "Edit webhook")
                }
            onClose = { if (!saving) props.onClose() }
            testId = "as-webhook-dialog"
            footer =
                div.create {
                    className = cx("admin-settings-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        disabled = saving
                        onClick = props.onClose
                        +t("admin-settings.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "as-webhook-save"
                        onClick = { save() }
                        +(if (existing == null) t("admin-settings.add", "Add") else t("admin-settings.save", "Save"))
                    }
                }
            form {
                className = cx("admin-settings-dialog-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                formError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("admin-settings.webhooks.name", "Name")
                    value = draft.name
                    inputId = "as-webhook-name"
                    hint = "Optional."
                    autoComplete = "off"
                    error = errors["name"]
                    onChange = { v -> setDraft(draft.copy(name = v)) }
                }
                TextField {
                    label = t("admin-settings.webhooks.url", "URL")
                    value = draft.url
                    inputId = "as-webhook-url"
                    type = "url"
                    placeholder = "https://directory.example.com/hooks/atrium"
                    autoComplete = "off"
                    error = errors["url"]
                    onChange = { v -> setDraft(draft.copy(url = v)) }
                }
                div {
                    className = cx("admin-settings-field-switch")
                    Toggle {
                        label = t("admin-settings.webhooks.enabled", "Turned on")
                        checked = draft.enabled
                        onChange = { v -> setDraft(draft.copy(enabled = v)) }
                    }
                }
            }
            div {
                className = cx("admin-settings-events")
                asDynamic()["data-testid"] = "as-webhook-events"
                span {
                    className = cx("ui-field-label")
                    +t("admin-settings.webhooks.events", "Events")
                }
                errors["events"]?.let { fieldProblem(it) }
                ul {
                    className = cx("admin-settings-event-list")
                    val options =
                        listOf(Triple("*", "Every event", "Everything in the list below, also events added later.")) +
                            families.flatMap { fam ->
                                listOf(Triple("$fam.*", "Every $fam event", "")) +
                                    props.eventTypes.filter { it.family == fam }.map { Triple(it.type, it.type, it.description) }
                            }
                    for ((pattern, label, desc) in options) {
                        val covered =
                            pattern != "*" &&
                                ("*" in draft.events || (!pattern.endsWith(".*") && "${pattern.substringBefore('.')}.*" in draft.events))
                        li {
                            key = react.Key(pattern)
                            className = cx("admin-settings-event", "admin-settings-event--family".takeIf { pattern.endsWith("*") })
                            label {
                                input {
                                    type = InputType.checkbox
                                    checked = pattern in draft.events || covered
                                    disabled = covered
                                    asDynamic()["data-pattern"] = pattern
                                    onChange = { e -> setDraft(draft.copy(events = toggleEvent(draft.events, pattern, e.target.checked))) }
                                }
                                span {
                                    className = cx("admin-settings-event-name")
                                    +label
                                }
                                if (desc.isNotBlank()) {
                                    span {
                                        className = cx("admin-settings-text")
                                        +" $desc"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface DeliveriesProps : Props {
    var webhook: Webhook
}

private val PrettyJson = Json { prettyPrint = true }

/** The deliveries of one webhook, newest first, with a status filter, details and redelivery (W6). */
private val DeliveriesPanel =
    FC<DeliveriesProps>("AdminSettingsWebhookDeliveries") { props ->
        val w = props.webhook
        val (status, setStatus) = useState("")
        val (items, setItems) = useState<List<WebhookDelivery>?>(null)
        val (cursor, setCursor) = useState<String?>(null)
        val (detail, setDetail) = useState<WebhookDeliveryDetail?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val filter = status.takeIf { it.isNotEmpty() }?.let { listOf(WebhookDeliveryStatus(it)) }

        useEffect(status, reload) {
            try {
                val page = Server.adminSettings.listWebhookDeliveries(w.id, limit = 20, status = filter)
                setItems(page.items)
                setCursor(page.nextCursor)
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }

        fun more() {
            val c = cursor ?: return
            AppScope.launch {
                try {
                    val page = Server.adminSettings.listWebhookDeliveries(w.id, cursor = c, limit = 20, status = filter)
                    setItems { (it.orEmpty() + page.items).distinctBy { d -> d.id } }
                    setCursor(page.nextCursor)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
            }
        }

        div {
            className = cx("admin-settings-deliveries")
            asDynamic()["data-testid"] = "as-deliveries"
            div {
                className = cx("admin-settings-try-row")
                SelectField {
                    label = t("admin-settings.webhooks.status", "Show")
                    value = status
                    inputId = "as-deliveries-status-${w.id}"
                    options =
                        listOf(SelectOption("", "Every delivery")) +
                        WebhookDeliveryStatus.entries.map { SelectOption(it.value, it.value.replaceFirstChar { c -> c.uppercase() }) }
                    onChange = { setStatus(it) }
                }
                IconButton {
                    icon = IconName.Refresh
                    label = t("admin-settings.webhooks.refresh", "Refresh deliveries")
                    onClick = { setReload { it + 1 } }
                }
            }
            problemNotice(problem, "as-deliveries-error")
            when {
                items == null && problem == null -> {
                    Skeleton { lines = 2 }
                }

                items.isNullOrEmpty() -> {
                    note(t("admin-settings.webhooks.no-deliveries", "No deliveries yet."))
                }

                else -> {
                    ul {
                        className = cx("admin-settings-delivery-list")
                        for (d in items) {
                            li {
                                key = react.Key(d.id)
                                className = cx("admin-settings-delivery")
                                asDynamic()["data-testid"] = "as-delivery"
                                asDynamic()["data-status"] = d.status.value
                                asDynamic()["data-event"] = d.eventType
                                span {
                                    className = cx("admin-settings-delivery-type")
                                    +d.eventType
                                }
                                Tag {
                                    tone = deliveryTone(d.status)
                                    +d.status.value
                                }
                                span {
                                    className = cx("admin-settings-text")
                                    +listOfNotNull(
                                        Format.dateTime(Format.epochSeconds(d.createdAt)),
                                        "${d.attempts} attempt" + if (d.attempts == 1) "" else "s",
                                        d.lastStatusCode?.let { "HTTP $it" },
                                        d.lastDurationMs?.let { "$it ms" },
                                        d.nextAttemptAt?.let { "next try " + Format.dateTime(Format.epochSeconds(it)) },
                                        d.redeliveryOf?.let { "redelivery" },
                                    ).joinToString(" · ")
                                }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    testId = "as-delivery-open"
                                    onClick = {
                                        AppScope.launch {
                                            try {
                                                setDetail(Server.adminSettings.getWebhookDelivery(w.id, d.id))
                                            } catch (e: ApiProblem) {
                                                toast(e.text, ToastKind.Error)
                                            }
                                        }
                                    }
                                    +t("admin-settings.webhooks.details", "Details")
                                }
                            }
                        }
                    }
                    if (cursor != null) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            onClick = { more() }
                            +t("admin-settings.more", "Show more")
                        }
                    }
                }
            }
        }
        detail?.let { d ->
            Modal {
                open = true
                wide = true
                title = "${d.eventType} · ${d.status.value}"
                onClose = { setDetail(null) }
                testId = "as-delivery-detail"
                footer =
                    div.create {
                        className = cx("admin-settings-dialog-foot")
                        Button {
                            variant = ButtonVariant.Secondary
                            testId = "as-delivery-redeliver"
                            disabled = d.status == WebhookDeliveryStatus.Pending || d.status == WebhookDeliveryStatus.Retrying
                            onClick = {
                                AppScope.launch {
                                    try {
                                        Server.adminSettings.redeliverWebhookDelivery(w.id, d.id)
                                        toast(t("admin-settings.webhooks.redelivered", "Sent again"), ToastKind.Ok)
                                        setDetail(null)
                                        setReload { it + 1 }
                                    } catch (e: ApiProblem) {
                                        toast(webhookProblemText(e), ToastKind.Error)
                                    }
                                }
                            }
                            +t("admin-settings.webhooks.redeliver", "Send again")
                        }
                        Button {
                            variant = ButtonVariant.Primary
                            onClick = { setDetail(null) }
                            +t("admin-settings.close", "Close")
                        }
                    }
                note(
                    listOfNotNull(
                        "Event ${d.eventId}",
                        "${d.attempts} attempt" + if (d.attempts == 1) "" else "s",
                        d.lastStatusCode?.let { "HTTP $it" },
                        d.lastError,
                    ).joinToString(" · "),
                )
                span {
                    className = cx("ui-field-label")
                    +t("admin-settings.webhooks.payload", "What was sent")
                }
                pre {
                    className = cx("admin-settings-pre")
                    tabIndex = 0
                    ariaLabel = t("admin-settings.webhooks.payload", "What was sent")
                    asDynamic()["data-testid"] = "as-delivery-payload"
                    +PrettyJson.encodeToString(
                        JsonElement.serializer(),
                        atrium.core.server.ServerJsonOut.encodeToJsonElement(
                            atrium.core.server.WebhookEventEnvelope
                                .serializer(),
                            d.payload,
                        ),
                    )
                }
                span {
                    className = cx("ui-field-label")
                    +t("admin-settings.webhooks.response", "The receiver's answer (first 2 KB)")
                }
                pre {
                    className = cx("admin-settings-pre")
                    tabIndex = 0
                    ariaLabel = t("admin-settings.webhooks.response", "The receiver's answer (first 2 KB)")
                    asDynamic()["data-testid"] = "as-delivery-response"
                    +(d.responseExcerpt ?: "(empty)")
                }
            }
        }
    }

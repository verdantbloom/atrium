package atrium.features.notifications

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.server.ApiProblem
import atrium.core.server.NotificationKind
import atrium.core.server.Server
import atrium.core.server.UserWebhook
import atrium.core.server.UserWebhookPut
import atrium.core.server.UserWebhookTestResult
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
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
import atrium.core.ui.toastError
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.details
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.summary
import react.useEffect
import react.useState

/** What the webhook section knows: not loaded, none set (`404`), or the stored webhook. */
private sealed interface HookState {
    data object Loading : HookState

    data object None : HookState

    data class Set(
        val hook: UserWebhook,
    ) : HookState

    data class Failed(
        val problem: ApiProblem,
    ) : HookState
}

/** One line of the test result (`POST /me/webhook/test`, rule 12). */
fun testResultText(r: UserWebhookTestResult): String =
    if (r.delivered) {
        "Delivered: the receiver answered ${r.statusCode ?: "2xx"} in ${r.durationMs} ms."
    } else {
        val why = listOfNotNull(r.statusCode?.let { "status $it" }, r.error).joinToString(", ").ifEmpty { "no answer" }
        "Not delivered ($why) after ${r.durationMs} ms."
    }

/**
 * The personal webhook (rule 9–12): its address and switch, the signing secret (shown once, after creating or
 * rotating), a test delivery, the last attempt, and how to verify signatures.
 */
val WebhookSection =
    FC<Props>("WebhookSection") {
        val (state, setState) = useState<HookState>(HookState.Loading)
        val (attempt, setAttempt) = useState(0)
        val (url, setUrl) = useState("")
        val (enabled, setEnabled) = useState(true)
        val (urlError, setUrlError) = useState<String?>(null)
        val (secret, setSecret) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (testing, setTesting) = useState(false)
        val (testResult, setTestResult) = useState<UserWebhookTestResult?>(null)
        val (confirm, setConfirm) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        fun show(hook: UserWebhook) {
            setState(HookState.Set(hook))
            setUrl(hook.url)
            setEnabled(hook.enabled)
        }

        useEffect(attempt) {
            try {
                show(Server.notifications.getMyWebhook())
            } catch (e: ApiProblem) {
                if (e.isNotFound) setState(HookState.None) else setState(HookState.Failed(e))
            }
        }
        // The server turns the webhook off after failures and says so with a notification: show the new state.
        useEffect(Unit) {
            val off =
                Inbox.onCreated { n ->
                    if (n.kind == NotificationKind.WebhookDisabled) setAttempt { it + 1 }
                }
            try {
                awaitCancellation()
            } finally {
                off()
            }
        }

        fun save() {
            val problem = webhookUrlProblem(url)
            setUrlError(problem)
            if (problem != null) return
            setSaving(true)
            AppScope.launch {
                try {
                    val hook = Server.notifications.setMyWebhook(UserWebhookPut(url = url.trim(), enabled = enabled))
                    show(hook)
                    // Only the PUT that created it carries the secret (rule 11).
                    hook.secret?.let { setSecret(it) }
                    toast(t("notifications.webhook.saved", "Webhook saved."), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    val f = e.fieldError("url")
                    if (f != null) setUrlError(webhookFieldText(f.code, f.message)) else toastError(e)
                } finally {
                    setSaving(false)
                }
            }
        }

        fun test() {
            setTesting(true)
            setTestResult(null)
            AppScope.launch {
                try {
                    setTestResult(Server.notifications.testMyWebhook())
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.RATE_LIMITED) {
                        toast(t("notifications.webhook.test-limit", "At most six tests a minute. Try again shortly."), ToastKind.Error)
                    } else {
                        toastError(e)
                    }
                } finally {
                    setTesting(false)
                    setAttempt { it + 1 }
                }
            }
        }

        section {
            className = cx("notifications-section")
            asDynamic()["data-testid"] = "webhook-section"
            h2 {
                className = cx("notifications-section-title")
                +t("notifications.webhook.title", "Personal webhook")
            }
            p {
                className = cx("notifications-section-desc")
                +t(
                    "notifications.webhook.desc",
                    "Atrium can forward your notifications to an address of yours, such as a chat bot or a push service. Each delivery is signed so your receiver can check it came from here.",
                )
            }
            val st = state
            if (st is HookState.Loading) {
                Skeleton { lines = 3 }
                return@section
            }
            if (st is HookState.Failed) {
                LoadFailed {
                    message = st.problem.text
                    onRetry = { setAttempt(attempt + 1) }
                }
                return@section
            }
            val hook = (st as? HookState.Set)?.hook
            if (secret != null) {
                div {
                    className = cx("notifications-secret")
                    asDynamic()["data-testid"] = "webhook-secret"
                    Notice {
                        kind = NoticeKind.Warn
                        p {
                            +t(
                                "notifications.webhook.secret-once",
                                "Your signing secret. Copy it now: Atrium shows it only this once.",
                            )
                        }
                        div {
                            className = cx("notifications-secret-row")
                            code {
                                className = cx("notifications-secret-value")
                                asDynamic()["data-testid"] = "webhook-secret-value"
                                +secret
                            }
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                icon = IconName.Copy
                                testId = "webhook-secret-copy"
                                onClick = {
                                    AppScope.launch {
                                        val ok = Clipboard.copy(secret)
                                        toast(
                                            if (ok) {
                                                t(
                                                    "notifications.webhook.copied",
                                                    "Secret copied.",
                                                )
                                            } else {
                                                t("notifications.webhook.copy-failed", "Couldn't copy.")
                                            },
                                            if (ok) ToastKind.Ok else ToastKind.Error,
                                        )
                                    }
                                }
                                +t("notifications.webhook.copy", "Copy")
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                testId = "webhook-secret-done"
                                onClick = { setSecret(null) }
                                +t("notifications.webhook.secret-done", "I've saved it")
                            }
                        }
                    }
                }
            }
            if (hook != null) {
                div {
                    className = cx("notifications-hook-status")
                    asDynamic()["data-testid"] = "webhook-status"
                    when {
                        hook.enabled -> {
                            Tag {
                                tone = TagTone.Ok
                                +t("notifications.webhook.on", "Sending")
                            }
                        }

                        hook.disabledReason != null -> {
                            Tag {
                                tone = TagTone.Danger
                                +t("notifications.webhook.off-server", "Turned off")
                            }
                        }

                        else -> {
                            Tag {
                                tone = TagTone.Muted
                                +t("notifications.webhook.off", "Paused")
                            }
                        }
                    }
                    disabledText(hook)?.let { why ->
                        span {
                            className = cx("notifications-hook-why")
                            asDynamic()["data-testid"] = "webhook-disabled-reason"
                            +why
                        }
                    }
                }
            }
            form {
                className = cx("notifications-hook-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    save()
                }
                div {
                    asDynamic()["data-testid"] = "webhook-url"
                    TextField {
                        label = t("notifications.webhook.url", "Receiver address")
                        value = url
                        type = "url"
                        placeholder = "https://hooks.example.com/atrium"
                        hint = t("notifications.webhook.url-hint", "An http:// or https:// address on the public internet.")
                        error = urlError
                        inputId = "notifications-webhook-url"
                        onChange = {
                            setUrl(it)
                            setUrlError(null)
                        }
                    }
                }
                div {
                    className = cx("notifications-hook-toggle")
                    asDynamic()["data-testid"] = "webhook-enabled"
                    Toggle {
                        label = t("notifications.webhook.enabled", "Send notifications to this address")
                        checked = enabled
                        onChange = { setEnabled(it) }
                    }
                }
                div {
                    className = cx("notifications-hook-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        testId = "webhook-save"
                        +if (hook == null) t("notifications.webhook.create", "Set webhook") else t("notifications.webhook.save", "Save")
                    }
                    if (hook != null) {
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Spark
                            loading = testing
                            testId = "webhook-test"
                            onClick = { test() }
                            +t("notifications.webhook.test", "Send test")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            icon = IconName.Refresh
                            testId = "webhook-rotate"
                            onClick = { setConfirm("rotate") }
                            +t("notifications.webhook.rotate", "New secret")
                        }
                        Button {
                            variant = ButtonVariant.Ghost
                            icon = IconName.Trash
                            testId = "webhook-remove"
                            onClick = { setConfirm("remove") }
                            +t("notifications.webhook.remove", "Remove")
                        }
                    }
                }
            }
            testResult?.let { r ->
                div {
                    asDynamic()["data-testid"] = "webhook-test-result"
                    Notice {
                        kind = if (r.delivered) NoticeKind.Info else NoticeKind.Error
                        +testResultText(r)
                    }
                }
            }
            if (hook != null) {
                dl {
                    className = cx("notifications-hook-facts")
                    dt { +t("notifications.webhook.last-attempt", "Last delivery") }
                    dd {
                        +(
                            hook.lastAttemptAt?.let { at ->
                                listOfNotNull(
                                    Format.dateTime(Format.epochSeconds(at)),
                                    hook.lastStatusCode?.let { "HTTP $it" },
                                    hook.lastError,
                                ).joinToString(" · ")
                            } ?: t("notifications.webhook.never", "None yet")
                        )
                    }
                    dt { +t("notifications.webhook.last-success", "Last success") }
                    dd {
                        +(
                            hook.lastSuccessAt?.let { Format.dateTime(Format.epochSeconds(it)) }
                                ?: t("notifications.webhook.never", "None yet")
                        )
                    }
                    dt { +t("notifications.webhook.failures", "Failed in a row") }
                    dd { +hook.consecutiveFailures.toString() }
                }
            }
            details {
                className = cx("notifications-hook-help")
                summary { +t("notifications.webhook.verify", "Verifying deliveries") }
                p {
                    +t(
                        "notifications.webhook.verify-1",
                        "Each delivery is a POST with a JSON body and the headers webhook-id, webhook-timestamp and webhook-signature.",
                    )
                }
                p {
                    +t(
                        "notifications.webhook.verify-2",
                        "The signature is v1, followed by the base64 HMAC-SHA256 of id.timestamp.body, keyed with the secret after its whsec_ prefix (base64-decoded). After a new secret, deliveries carry two signatures for 24 hours: accept either.",
                    )
                }
                p {
                    +t(
                        "notifications.webhook.verify-3",
                        "The event type is notification.<kind> (notification.test for a test); the body holds the notification and an absolute url to open it.",
                    )
                }
            }
        }
        ConfirmDialog {
            open = confirm != null
            title =
                if (confirm == "rotate") {
                    t("notifications.webhook.rotate-title", "Make a new secret?")
                } else {
                    t("notifications.webhook.remove-title", "Remove the webhook?")
                }
            message =
                if (confirm == "rotate") {
                    t(
                        "notifications.webhook.rotate-body",
                        "Deliveries carry signatures with both the new and the old secret for 24 hours, so you can switch your receiver over.",
                    )
                } else {
                    t("notifications.webhook.remove-body", "Atrium stops forwarding notifications and drops deliveries still waiting.")
                }
            confirmLabel =
                if (confirm == "rotate") t("notifications.webhook.rotate", "New secret") else t("notifications.webhook.remove", "Remove")
            danger = confirm == "remove"
            this.busy = busy
            onCancel = { setConfirm(null) }
            onConfirm = {
                val what = confirm
                setBusy(true)
                AppScope.launch {
                    try {
                        if (what == "rotate") {
                            val hook = Server.notifications.rotateMyWebhookSecret()
                            show(hook)
                            hook.secret?.let { setSecret(it) }
                        } else {
                            Server.notifications.deleteMyWebhook()
                            setState(HookState.None)
                            setUrl("")
                            setEnabled(true)
                            setSecret(null)
                            setTestResult(null)
                        }
                        setConfirm(null)
                    } catch (e: ApiProblem) {
                        toastError(e)
                    } finally {
                        setBusy(false)
                    }
                }
            }
        }
    }

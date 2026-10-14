package atrium.features.notifications

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.NotificationKind
import atrium.core.server.NotificationPreferences
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.LoadFailed
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.caption
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.useEffect
import react.useState

/** The personal webhook is offered: the instance feature `user_webhooks` and the permission `features.webhooks`. */
fun webhooksOffered(): Boolean = Auth.feature("user_webhooks") && Auth.can("features.webhooks")

/**
 * Settings › Notifications: per kind, whether it shows in the app and whether it goes to the personal webhook
 * (`/me/notification-preferences`, rule 6); then the webhook itself (rule 9–12).
 */
val PreferencesTab =
    FC<Props>("NotificationsPreferencesTab") {
        useStore(Auth)
        val (prefs, setPrefs) = useState<NotificationPreferences?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (attempt, setAttempt) = useState(0)
        useEffect(attempt) {
            try {
                setError(null)
                setPrefs(Server.notifications.getNotificationPreferences())
            } catch (e: ApiProblem) {
                setError(e)
            }
        }
        val webhooks = webhooksOffered()
        val kinds = KINDS.filter { k -> (k.feature == null || Auth.feature(k.feature)) && (!k.adminOnly || Auth.isAdmin) }

        fun change(
            kind: NotificationKind,
            inApp: Boolean? = null,
            webhook: Boolean? = null,
        ) {
            val before = prefs ?: return
            val patch = preferencePatch(kind, inApp, webhook) ?: return
            setPrefs(before.with(kind, inApp, webhook))
            AppScope.launch {
                try {
                    setPrefs(Server.notifications.updateNotificationPreferences(patch))
                } catch (e: ApiProblem) {
                    setPrefs(before)
                    toastError(e)
                }
            }
        }

        div {
            className = cx("notifications-settings")
            section {
                className = cx("notifications-section")
                asDynamic()["data-testid"] = "notification-preferences"
                h2 {
                    className = cx("notifications-section-title")
                    +t("notifications.prefs.title", "What you hear about")
                }
                p {
                    className = cx("notifications-section-desc")
                    +if (webhooks) {
                        t(
                            "notifications.prefs.desc-webhook",
                            "Choose per kind whether it shows under the bell and whether it is sent to your webhook. Turning one off stops new ones; existing notifications stay.",
                        )
                    } else {
                        t(
                            "notifications.prefs.desc",
                            "Choose which kinds show under the bell. Turning one off stops new ones; existing notifications stay.",
                        )
                    }
                }
                when {
                    error != null && prefs == null -> {
                        LoadFailed {
                            message = error.text
                            onRetry = { setAttempt(attempt + 1) }
                        }
                    }

                    prefs == null -> {
                        Skeleton { lines = 6 }
                    }

                    else -> {
                        div {
                            className = cx("notifications-prefs-wrap")
                            table {
                                className = cx("notifications-prefs")
                                caption {
                                    className = cx("sr-only")
                                    +t("notifications.prefs.caption", "Notification preferences per kind")
                                }
                                thead {
                                    tr {
                                        th {
                                            scope = "col"
                                            +t("notifications.prefs.kind", "Kind")
                                        }
                                        th {
                                            scope = "col"
                                            +t("notifications.prefs.in-app", "In app")
                                        }
                                        if (webhooks) {
                                            th {
                                                scope = "col"
                                                +t("notifications.prefs.webhook", "Webhook")
                                            }
                                        }
                                    }
                                }
                                tbody {
                                    for (k in kinds) {
                                        val c = prefs.of(k.kind) ?: continue
                                        tr {
                                            key = react.Key(k.kind.value)
                                            asDynamic()["data-testid"] = "pref-${k.kind.value}"
                                            th {
                                                scope = "row"
                                                span {
                                                    className = cx("notifications-prefs-label")
                                                    +k.label
                                                }
                                                span {
                                                    className = cx("notifications-prefs-desc")
                                                    +k.description
                                                }
                                            }
                                            td {
                                                span {
                                                    asDynamic()["data-testid"] = "pref-${k.kind.value}-inapp"
                                                    Toggle {
                                                        label = t("notifications.prefs.in-app-for", "In app: {kind}", "kind" to k.label)
                                                        hideLabel = true
                                                        checked = c.inApp
                                                        onChange = { on -> change(k.kind, inApp = on) }
                                                    }
                                                }
                                            }
                                            if (webhooks) {
                                                td {
                                                    span {
                                                        asDynamic()["data-testid"] = "pref-${k.kind.value}-webhook"
                                                        Toggle {
                                                            label =
                                                                t("notifications.prefs.webhook-for", "Webhook: {kind}", "kind" to k.label)
                                                            hideLabel = true
                                                            checked = c.webhook && !k.noWebhook
                                                            disabled = k.noWebhook
                                                            onChange = { on -> change(k.kind, webhook = on) }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            when {
                webhooks -> {
                    WebhookSection {}
                }

                Auth.feature("user_webhooks") -> {
                    div {
                        asDynamic()["data-testid"] = "webhook-not-allowed"
                        Notice {
                            kind = NoticeKind.Plain
                            +t(
                                "notifications.webhook.denied",
                                "Personal webhooks are on for this Atrium, but your account may not use one. Ask your administrator.",
                            )
                        }
                    }
                }

                else -> {}
            }
        }
    }

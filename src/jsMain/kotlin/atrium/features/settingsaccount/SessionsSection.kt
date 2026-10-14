package atrium.features.settingsaccount

import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.Session
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Bumped when something on this page changed the sessions (a password change ends the others). */
object SessionsReload : Store<Int>(0) {
    fun bump() = update { it + 1 }
}

/**
 * Settings › Account › Sessions (features/auth.md rule 8, AUTH-15/16): every signed-in browser and script of the user
 * with its device, address, sign-in method and last use; end one, or every other one. Follows `session.revoked`.
 */
val SessionsSection =
    FC<Props>("SessionsSection") {
        val reloadSignal = useStore(SessionsReload)
        val (list, setList) = useState<List<Session>?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        val (confirmOthers, setConfirmOthers) = useState(false)
        val (busy, setBusy) = useState<String?>(null)

        useEffect(tick, reloadSignal) {
            try {
                setList(Sessions.sorted(Server.auth.listMySessions().items))
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }
        useEffect(Unit) {
            val off = Realtime.on(RealtimeEvents.SessionRevoked) { data, _ -> if (data.userId == Auth.me?.id) setTick { it + 1 } }
            val off2 = Realtime.onReconnect { setTick { it + 1 } }
            try {
                awaitCancellation()
            } finally {
                off()
                off2()
            }
        }

        fun revoke(s: Session) {
            setBusy(s.id)
            AppScope.launch {
                try {
                    Server.auth.revokeMySession(s.id)
                    setList { l -> l?.filterNot { it.id == s.id } }
                    toast(t("settings-account.sessions.ended", "Signed out {device}", "device" to s.deviceLabel), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.isNotFound) setTick { it + 1 } else toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(null)
                }
            }
        }

        fun revokeOthers() {
            setBusy("others")
            AppScope.launch {
                try {
                    val n = Server.auth.revokeMyOtherSessions().revoked
                    setList { l -> l?.filter { it.current } }
                    toast(
                        t("settings-account.sessions.others-ended", "Signed out {n}", "n" to plural(n, "other session", "other sessions")),
                        ToastKind.Ok,
                    )
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(null)
                    setConfirmOthers(false)
                }
            }
        }

        val others = list.orEmpty().count { !it.current }
        Section {
            title = t("settings-account.sessions.title", "Sessions")
            description = t("settings-account.sessions.desc", "Where you're signed in. End any session you don't recognise.")
            testId = "settings-sessions"
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("settings-account.sessions.failed", "Couldn't load your sessions: {error}", "error" to error)
                    }
                    Actions {
                        Button {
                            onClick = { setTick { it + 1 } }
                            +t("settings-account.retry", "Try again")
                        }
                    }
                }

                list == null -> {
                    Skeleton { lines = 3 }
                }

                else -> {
                    ul {
                        className = cx("settings-account-list")
                        asDynamic()["data-testid"] = "sessions-list"
                        for (s in list) {
                            li {
                                key = react.Key(s.id)
                                className = cx("settings-account-item")
                                asDynamic()["data-testid"] = "session"
                                asDynamic()["data-session-id"] = s.id
                                asDynamic()["data-current"] = s.current.toString()
                                div {
                                    className = cx("settings-account-item-body")
                                    div {
                                        className = cx("settings-account-item-title")
                                        span { +s.deviceLabel }
                                        if (s.current) {
                                            Tag {
                                                tone = TagTone.Accent
                                                +t("settings-account.sessions.this", "This device")
                                            }
                                        }
                                        if (s.tokenDelivery.value == "body") {
                                            Tag { +t("settings-account.sessions.script", "Script") }
                                        }
                                    }
                                    div {
                                        className = cx("settings-account-item-meta")
                                        span { +Sessions.methodLabel(s) }
                                        s.ipAddress?.let { span { +it } }
                                        span {
                                            title = Format.dateTime(Format.epochSeconds(s.lastSeenAt))
                                            +t(
                                                "settings-account.sessions.seen",
                                                "Last active {age}",
                                                "age" to Format.age(Format.epochSeconds(s.lastSeenAt)),
                                            )
                                        }
                                        span {
                                            +t(
                                                "settings-account.sessions.since",
                                                "Signed in {date}",
                                                "date" to Format.shortDate(Format.epochSeconds(s.createdAt)),
                                            )
                                        }
                                    }
                                }
                                if (!s.current) {
                                    Button {
                                        size = ButtonSize.Sm
                                        variant = ButtonVariant.Ghost
                                        icon = IconName.SignOut
                                        loading = busy == s.id
                                        disabled = busy != null && busy != s.id
                                        ariaLabel = t("settings-account.sessions.end-label", "Sign out {device}", "device" to s.deviceLabel)
                                        testId = "session-revoke"
                                        onClick = { revoke(s) }
                                        +t("settings-account.sessions.end", "Sign out")
                                    }
                                }
                            }
                        }
                    }
                    Actions {
                        Button {
                            variant = ButtonVariant.Danger
                            size = ButtonSize.Sm
                            icon = IconName.SignOut
                            disabled = others == 0 || busy != null
                            testId = "sessions-revoke-others"
                            onClick = { setConfirmOthers(true) }
                            +t("settings-account.sessions.others", "Sign out other sessions")
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirmOthers
            title = t("settings-account.sessions.others-title", "Sign out everywhere else?")
            message =
                t(
                    "settings-account.sessions.others-body",
                    "{n} end at once. This browser stays signed in. API keys keep working.",
                    "n" to plural(others, "other session", "other sessions"),
                )
            confirmLabel = t("settings-account.sessions.others-confirm", "Sign out others")
            danger = true
            this.busy = busy == "others"
            onConfirm = { revokeOthers() }
            onCancel = { setConfirmOthers(false) }
        }
    }

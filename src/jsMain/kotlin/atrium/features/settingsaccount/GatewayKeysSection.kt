package atrium.features.settingsaccount

import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.server.ApiProblem
import atrium.core.server.GatewayKey
import atrium.core.server.GatewayKeyCreate
import atrium.core.server.GatewayKeyCreated
import atrium.core.server.GatewayKeyList
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** Pure rules of the verdantbloom keys section (tested in GatewayKeysTest). */
object GatewayKeys {
    /** A label the gateway accepts: 1-40 characters, no control characters. */
    fun validLabel(s: String): Boolean = s.trim().length in 1..40 && s.none { it.isISOControl() }

    /** Which notice the section shows, or null for the list. */
    fun state(l: GatewayKeyList?): String? =
        when {
            l == null -> "loading"
            !l.enabled -> "off"
            !l.linked -> "unlinked"
            else -> null
        }
}

/**
 * Settings › Account › verdantbloom API keys (verdantbloom contracts/keys.md §10): the user's own gateway keys, the
 * same ones the verdantbloom.bar account page shows. Shown only when the server has the gateway configured; users who
 * have not signed in with verdantbloom are told how to link. The secret is shown once, right after creating it.
 */
val GatewayKeysSection =
    FC<Props>("GatewayKeysSection") {
        val (data, setData) = useState<GatewayKeyList?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        val (newLabel, setNewLabel) = useState("")
        val (secret, setSecret) = useState<GatewayKeyCreated?>(null)
        val (remove, setRemove) = useState<GatewayKey?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(tick) {
            try {
                setData(Server.auth.listMyGatewayKeys())
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        val d = data
        if (d != null && !d.enabled) return@FC

        fun create() {
            setBusy(true)
            AppScope.launch {
                try {
                    setSecret(Server.auth.createMyGatewayKey(GatewayKeyCreate(label = newLabel.trim())))
                    setNewLabel("")
                    setTick { it + 1 }
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(false)
                }
            }
        }

        fun revoke(k: GatewayKey) {
            setBusy(true)
            AppScope.launch {
                try {
                    Server.auth.deleteMyGatewayKey(k.id)
                    toast(t("settings-account.vbkey.revoked", "Key revoked"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (!e.isNotFound) toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(false)
                    setRemove(null)
                    setTick { it + 1 }
                }
            }
        }

        Section {
            title = t("settings-account.vbkey.title", "verdantbloom API keys")
            description =
                t(
                    "settings-account.vbkey.desc",
                    "Keys for the verdantbloom model API (api.verdantbloom.bar), billed to your verdantbloom account. The same keys as on verdantbloom.bar.",
                )
            testId = "settings-gateway-keys"
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("settings-account.vbkey.failed", "Couldn't load your keys: {error}", "error" to error)
                    }
                }

                GatewayKeys.state(d) == "loading" -> {
                    Skeleton { lines = 2 }
                }

                GatewayKeys.state(d) == "unlinked" -> {
                    Notice {
                        kind = NoticeKind.Plain
                        +t(
                            "settings-account.vbkey.unlinked",
                            "Sign out and sign in again with verdantbloom to get API keys for your verdantbloom account.",
                        )
                    }
                }

                d != null -> {
                    secret?.let { s ->
                        Notice {
                            kind = NoticeKind.Info
                            div {
                                asDynamic()["data-testid"] = "gateway-key-secret"
                                p { +t("settings-account.vbkey.once", "Copy this key now. It won't be shown again.") }
                                code { +s.secret }
                            }
                            Actions {
                                Button {
                                    size = ButtonSize.Sm
                                    onClick = {
                                        AppScope.launch {
                                            if (Clipboard.copy(s.secret)) toast(t("settings-account.key.copied", "Copied to the clipboard"), ToastKind.Ok)
                                        }
                                    }
                                    +t("settings-account.vbkey.copy", "Copy")
                                }
                                Button {
                                    size = ButtonSize.Sm
                                    onClick = { setSecret(null) }
                                    +t("settings-account.vbkey.done", "Done")
                                }
                            }
                        }
                    }
                    if (d.items.isEmpty()) {
                        p {
                            className = cx("settings-account-text")
                            +t("settings-account.vbkey.none", "You have no verdantbloom API keys.")
                        }
                    } else {
                        ul {
                            className = cx("settings-account-list")
                            asDynamic()["data-testid"] = "gateway-keys"
                            for (k in d.items) {
                                li {
                                    key = react.Key(k.id)
                                    className = cx("settings-account-item")
                                    asDynamic()["data-testid"] = "gateway-key"
                                    div {
                                        className = cx("settings-account-item-body")
                                        div {
                                            className = cx("settings-account-item-title")
                                            span { +k.label }
                                            code {
                                                className = cx("settings-account-hint")
                                                +"${k.prefix}…"
                                            }
                                        }
                                        div {
                                            className = cx("settings-account-item-meta")
                                            span { +t("settings-account.vbkey.created", "Created {date}", "date" to k.createdAt.take(10)) }
                                            span {
                                                +(k.lastUsedAt?.let { t("settings-account.vbkey.used", "Last used {date}", "date" to it.take(10)) }
                                                    ?: t("settings-account.key.unused", "Never used"))
                                            }
                                        }
                                    }
                                    div {
                                        className = cx("settings-account-item-actions")
                                        IconButton {
                                            icon = IconName.Trash
                                            label = t("settings-account.vbkey.revoke-label", "Revoke {name}", "name" to k.label)
                                            size = ButtonSize.Sm
                                            disabled = busy
                                            testId = "gateway-key-revoke"
                                            onClick = { setRemove(k) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    div {
                        className = cx("settings-account-item")
                        TextField {
                            label = t("settings-account.vbkey.label", "Name for a new key")
                            value = newLabel
                            onChange = { setNewLabel(it) }
                            placeholder = t("settings-account.vbkey.label-hint", "e.g. laptop")
                            inputId = "gateway-key-label"
                        }
                    }
                    Actions {
                        Button {
                            variant = ButtonVariant.Primary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            disabled = busy || !GatewayKeys.validLabel(newLabel)
                            testId = "gateway-key-create"
                            onClick = { create() }
                            +t("settings-account.vbkey.create", "Create key")
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = remove != null
            title = t("settings-account.vbkey.revoke-title", "Revoke this key?")
            message = t("settings-account.vbkey.revoke-body", "Apps that use it stop working at once, here and on verdantbloom.bar.")
            confirmLabel = t("settings-account.vbkey.revoke", "Revoke")
            danger = true
            this.busy = busy
            onConfirm = { remove?.let { revoke(it) } }
            onCancel = { setRemove(null) }
        }
    }

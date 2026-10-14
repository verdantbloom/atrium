package atrium.features.settingsaccount

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.server.ApiKey
import atrium.core.server.ApiKeyCreate
import atrium.core.server.ApiKeyCreated
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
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
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/**
 * The secret just created or replaced, until the user closes it. Kept outside the section so it survives the dialog
 * turning into the `/settings` page (a narrower window), because the server can never show it again.
 */
object ShownSecret : Store<ApiKeyCreated?>(null)

/**
 * Settings › Account › API keys (features/auth.md rule 25, AUTH-28–33): the user's keys (name, `atk_…3f9a`, paths,
 * expiry, last use), create one with a name, an expiry and allowed paths, see and copy its secret once, replace it
 * (rotate: same key, new secret) or delete it. Listing and deleting work without the permission, so people can clean up.
 */
val ApiKeysSection =
    FC<Props>("ApiKeysSection") {
        val me = useStore(Auth).me ?: return@FC
        val featureOn = Auth.feature("api_keys")
        val canCreate = me.canCreateApiKeys
        val (keys, setKeys) = useState<List<ApiKey>?>(null)
        val (error, setError) = useState<String?>(null)
        val (tick, setTick) = useState(0)
        val (creating, setCreating) = useState(false)
        val secret = useStore(ShownSecret)
        val setSecret: (ApiKeyCreated?) -> Unit = { ShownSecret.set(it) }
        val (rotate, setRotate) = useState<ApiKey?>(null)
        val (remove, setRemove) = useState<ApiKey?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(tick) {
            try {
                setKeys(Server.auth.listMyApiKeys().items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        fun doRotate(k: ApiKey) {
            setBusy(true)
            AppScope.launch {
                try {
                    val fresh = Server.auth.rotateMyApiKey(k.id)
                    setSecret(fresh)
                    setTick { it + 1 }
                } catch (e: ApiProblem) {
                    toast(keyProblem(e), ToastKind.Error)
                } finally {
                    setBusy(false)
                    setRotate(null)
                }
            }
        }

        fun doDelete(k: ApiKey) {
            setBusy(true)
            AppScope.launch {
                try {
                    Server.auth.deleteMyApiKey(k.id)
                    setKeys { l -> l?.filterNot { it.id == k.id } }
                    toast(t("settings-account.key.deleted", "API key deleted"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.isNotFound) setTick { it + 1 } else toast(e.text, ToastKind.Error)
                } finally {
                    setBusy(false)
                    setRemove(null)
                }
            }
        }

        val list = keys
        Section {
            title = t("settings-account.key.title", "API keys")
            description = t("settings-account.key.desc", "Use Atrium's API from scripts and other apps. Treat a key like a password.")
            testId = "settings-api-keys"
            when {
                !featureOn -> {
                    Notice {
                        kind = NoticeKind.Plain
                        +t(
                            "settings-account.key.off",
                            "API keys are turned off on this server. Existing keys don't work while they are off.",
                        )
                    }
                }

                !canCreate -> {
                    Notice {
                        kind = NoticeKind.Plain
                        +t("settings-account.key.denied", "Your account isn't allowed to use API keys. Ask an administrator.")
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("settings-account.key.failed", "Couldn't load your keys: {error}", "error" to error)
                    }
                    Actions {
                        Button {
                            onClick = { setTick { it + 1 } }
                            +t("settings-account.retry", "Try again")
                        }
                    }
                }

                list == null -> {
                    Skeleton { lines = 2 }
                }

                else -> {
                    if (list.isEmpty()) {
                        p {
                            className = cx("settings-account-text")
                            +t("settings-account.key.none", "You have no API keys.")
                        }
                    } else {
                        ul {
                            className = cx("settings-account-list")
                            asDynamic()["data-testid"] = "api-keys"
                            for (k in list) {
                                li {
                                    key = react.Key(k.id)
                                    className = cx("settings-account-item")
                                    asDynamic()["data-testid"] = "api-key"
                                    asDynamic()["data-key-id"] = k.id
                                    div {
                                        className = cx("settings-account-item-body")
                                        div {
                                            className = cx("settings-account-item-title")
                                            span { +k.name.ifBlank { t("settings-account.key.unnamed", "Unnamed key") } }
                                            code {
                                                className = cx("settings-account-hint")
                                                asDynamic()["data-testid"] = "api-key-hint"
                                                +k.hint
                                            }
                                            if (ApiKeys.expired(k)) {
                                                Tag {
                                                    tone = TagTone.Danger
                                                    +t("settings-account.key.expired", "Expired")
                                                }
                                            }
                                        }
                                        div {
                                            className = cx("settings-account-item-meta")
                                            span {
                                                +t(
                                                    "settings-account.key.created-on",
                                                    "Created {date}",
                                                    "date" to Format.shortDate(Format.epochSeconds(k.createdAt)),
                                                )
                                            }
                                            span {
                                                +(
                                                    k.lastUsedAt?.let {
                                                        t(
                                                            "settings-account.key.used",
                                                            "Last used {age}",
                                                            "age" to Format.age(Format.epochSeconds(it)),
                                                        )
                                                    } ?: t("settings-account.key.unused", "Never used")
                                                )
                                            }
                                            span {
                                                +(
                                                    k.expiresAt?.let {
                                                        t(
                                                            "settings-account.key.expires",
                                                            "Expires {date}",
                                                            "date" to Format.shortDate(Format.epochSeconds(it)),
                                                        )
                                                    } ?: t("settings-account.key.no-expiry", "No expiry")
                                                )
                                            }
                                            k.allowedPaths?.takeIf { it.isNotEmpty() }?.let { paths ->
                                                span {
                                                    className = cx("settings-account-wrap")
                                                    +t("settings-account.key.only", "Only {paths}", "paths" to paths.joinToString(", "))
                                                }
                                            }
                                        }
                                    }
                                    div {
                                        className = cx("settings-account-item-actions")
                                        if (canCreate) {
                                            IconButton {
                                                icon = IconName.Refresh
                                                label =
                                                    t(
                                                        "settings-account.key.replace-label",
                                                        "Replace the secret of {name}",
                                                        "name" to k.name,
                                                    )
                                                size = ButtonSize.Sm
                                                disabled = busy
                                                testId = "api-key-rotate"
                                                onClick = { setRotate(k) }
                                            }
                                        }
                                        IconButton {
                                            icon = IconName.Trash
                                            label = t("settings-account.key.delete-label", "Delete {name}", "name" to k.name)
                                            size = ButtonSize.Sm
                                            disabled = busy
                                            testId = "api-key-delete"
                                            onClick = { setRemove(k) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (canCreate) {
                        Actions {
                            Button {
                                variant = ButtonVariant.Primary
                                size = ButtonSize.Sm
                                icon = IconName.Plus
                                disabled = list.size >= ApiKeys.MAX_KEYS
                                testId = "api-key-create"
                                onClick = { setCreating(true) }
                                +t("settings-account.key.create", "Create API key")
                            }
                        }
                    }
                }
            }
        }
        if (creating) {
            CreateKeyDialog {
                onClose = { setCreating(false) }
                onCreated = { created ->
                    setCreating(false)
                    setSecret(created)
                    setTick { it + 1 }
                }
            }
        }
        secret?.let { s ->
            SecretDialog {
                created = s
                onClose = { setSecret(null) }
            }
        }
        ConfirmDialog {
            open = rotate != null
            title = t("settings-account.key.replace-title", "Replace this key's secret?")
            message =
                t("settings-account.key.replace-body", "The current secret stops working at once. Update the scripts and apps that use it.")
            confirmLabel = t("settings-account.key.replace", "Replace")
            this.busy = busy
            onConfirm = { rotate?.let { doRotate(it) } }
            onCancel = { setRotate(null) }
        }
        ConfirmDialog {
            open = remove != null
            title = t("settings-account.key.delete-title", "Delete this API key?")
            message = t("settings-account.key.delete-body", "Scripts and apps that use it stop working.")
            confirmLabel = t("settings-account.key.delete", "Delete")
            danger = true
            this.busy = busy
            onConfirm = { remove?.let { doDelete(it) } }
            onCancel = { setRemove(null) }
        }
    }

private fun keyProblem(e: ApiProblem): String =
    when (e.code) {
        "auth.api_key_limit" -> {
            t("settings-account.key.limit", "You have 20 keys, the most allowed. Delete one first.")
        }

        ApiProblem.FEATURE_DISABLED -> {
            t("settings-account.key.off-short", "API keys are turned off on this server.")
        }

        ApiProblem.PERMISSION_DENIED -> {
            t(
                "settings-account.key.denied",
                "Your account isn't allowed to use API keys. Ask an administrator.",
            )
        }

        else -> {
            e.text
        }
    }

private external interface CreateKeyProps : Props {
    var onClose: () -> Unit
    var onCreated: (ApiKeyCreated) -> Unit
}

private val CreateKeyDialog =
    FC<CreateKeyProps>("CreateKeyDialog") { props ->
        val (name, setName) = useState("")
        val (expiry, setExpiry) = useState("")
        val (paths, setPaths) = useState("")
        val (pathsError, setPathsError) = useState<String?>(null)
        val (error, setError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        fun create() {
            val (parsed, problem) = ApiKeys.parsePaths(paths)
            setPathsError(problem)
            if (problem != null) return
            setBusy(true)
            setError(null)
            AppScope.launch {
                try {
                    val created =
                        Server.auth.createMyApiKey(
                            ApiKeyCreate(
                                name = name.trim().ifEmpty { null },
                                expiresAt = ApiKeys.expiresAt(expiry.toIntOrNull()),
                                allowedPaths = parsed,
                            ),
                        )
                    props.onCreated(created)
                } catch (e: ApiProblem) {
                    val field = e.fieldError("allowedPaths") ?: e.errors.firstOrNull { it.field.startsWith("allowedPaths") }
                    if (field != null) setPathsError(field.message) else setError(keyProblem(e))
                    setBusy(false)
                }
            }
        }

        Modal {
            open = true
            title = t("settings-account.key.new", "New API key")
            onClose = props.onClose
            testId = "api-key-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("settings-account.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = busy
                        testId = "api-key-dialog-create"
                        onClick = { create() }
                        +t("settings-account.key.create-short", "Create key")
                    }
                }
            div {
                className = cx("settings-account-form")
                error?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("settings-account.key.name", "Name")
                    value = name
                    onChange = { setName(it) }
                    placeholder = t("settings-account.key.name-hint", "e.g. Backup script")
                    inputId = "api-key-name"
                    autoFocus = true
                }
                div {
                    asDynamic()["data-testid"] = "api-key-expiry"
                    SelectField {
                        label = t("settings-account.key.expiry", "Expires")
                        value = expiry
                        options =
                            ApiKeys.EXPIRY_DAYS.map { d ->
                                if (d == null) {
                                    SelectOption("", t("settings-account.key.never", "Never"))
                                } else {
                                    SelectOption(d.toString(), t("settings-account.key.in-days", "In {n} days", "n" to d))
                                }
                            }
                        onChange = { setExpiry(it) }
                    }
                }
                TextArea {
                    label = t("settings-account.key.paths", "Allowed paths (optional)")
                    value = paths
                    rows = 3
                    inputId = "api-key-paths"
                    placeholder = "/api/v1/chats"
                    hint = t("settings-account.key.paths-hint", "One per line. Empty: every path a key may use.")
                    this.error = pathsError
                    onChange = {
                        setPaths(it)
                        setPathsError(null)
                    }
                }
            }
        }
    }

private external interface SecretProps : Props {
    var created: ApiKeyCreated
    var onClose: () -> Unit
}

/** The new secret, shown this one time only (the server keeps a hash). */
private val SecretDialog =
    FC<SecretProps>("SecretDialog") { props ->
        val k = props.created

        fun copy() {
            AppScope.launch {
                if (Clipboard.copy(k.secret)) {
                    toast(t("settings-account.key.copied", "Copied to the clipboard"), ToastKind.Ok)
                } else {
                    toast(t("settings-account.key.copy-failed", "Couldn't copy. Select the key and copy it yourself."), ToastKind.Error)
                }
            }
        }
        Modal {
            open = true
            title = t("settings-account.key.secret-title", "Copy your new key")
            onClose = props.onClose
            locked = true
            testId = "api-key-secret"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Primary
                        testId = "api-key-secret-done"
                        onClick = props.onClose
                        +t("settings-account.key.saved-it", "I've saved it")
                    }
                }
            div {
                className = cx("settings-account-form")
                p {
                    className = cx("settings-account-text")
                    +t(
                        "settings-account.key.once",
                        "This is the only time Atrium shows “{name}”. Store it somewhere safe; if you lose it, replace it.",
                        "name" to k.name.ifBlank { t("settings-account.key.unnamed", "Unnamed key") },
                    )
                }
                div {
                    className = cx("settings-account-key")
                    code {
                        className = cx("settings-account-key-value")
                        asDynamic()["data-testid"] = "api-key-secret-value"
                        +k.secret
                    }
                    Button {
                        size = ButtonSize.Sm
                        icon = IconName.Copy
                        testId = "api-key-copy"
                        onClick = { copy() }
                        +t("settings-account.key.copy", "Copy")
                    }
                }
            }
        }
    }

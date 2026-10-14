package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.js.Clipboard
import atrium.core.server.ApiProblem
import atrium.core.server.ScimSettings
import atrium.core.server.ScimToken
import atrium.core.server.ScimTokenCreate
import atrium.core.server.ScimTokenCreated
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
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
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** What the SCIM screens say for the server's refusals. */
fun scimProblemText(e: ApiProblem): String =
    when (e.code) {
        "scim.token_limit" -> {
            t("admin-users-groups.scim-limit", "There are already 10 tokens. Delete one you no longer use first.")
        }

        ApiProblem.VERSION_MISMATCH -> {
            t(
                "admin-users-groups.scim-conflict",
                "Someone else changed the SCIM settings. The latest ones are shown now.",
            )
        }

        "settings.locked" -> {
            t("admin-users-groups.scim-locked", "Some of these settings are set by the server's environment.")
        }

        else -> {
            e.text
        }
    }

/**
 * `/admin/provisioning`: SCIM 2.0 provisioning (scim.md). The endpoint address to give the identity provider, the
 * `scim` settings section (on/off, what deprovisioning does, the role of new accounts, adopting admins) and the tokens
 * the provider authenticates with (the secret is shown once).
 */
val ScimTab =
    FC<Props>("AdminScimTab") {
        val (settings, setSettings) = useState<ScimSettings?>(null)
        val (tokens, setTokens) = useState<List<ScimToken>?>(null)
        val (error, setError) = useState<ApiProblem?>(null)
        val (reload, setReload) = useState(0)
        val (creating, setCreating) = useState(false)
        val (created, setCreated) = useState<ScimTokenCreated?>(null)
        val (deleting, setDeleting) = useState<ScimToken?>(null)
        val (deleteBusy, setDeleteBusy) = useState(false)
        val tick = useLiveTick(listOf(AdminEvents.SETTINGS_CHANGED)) { e -> e.data["section"]?.toString()?.trim('"') == "scim" }

        useEffect(reload, tick) {
            try {
                setSettings(Server.scim.getScimSettings())
                setTokens(Server.scim.listScimTokens().items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e)
            }
        }

        val base = Scim.baseUrl(Auth.instance?.publicUrl, kotlinx.browser.window.location.origin)

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-scim"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("admin-users-groups-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("admin-users-groups.scim-title", "Provisioning")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "admin-users-groups.scim-sub",
                            "Let your identity provider create, update and remove accounts and groups here through SCIM 2.0.",
                        )
                    }
                }
            }
            when {
                error != null && settings == null -> {
                    LoadFailed {
                        message = t("admin-users-groups.scim-failed", "Couldn't load the SCIM settings: {error}", "error" to error.text)
                        onRetry = { setReload { it + 1 } }
                    }
                }

                settings == null || tokens == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    div {
                        className = cx("admin-users-groups-scim-card", "ui-card")
                        h2 {
                            className = cx("admin-users-groups-card-title")
                            +t("admin-users-groups.scim-endpoint", "Endpoint")
                        }
                        p {
                            className = cx("admin-users-groups-muted")
                            +t(
                                "admin-users-groups.scim-endpoint-sub",
                                "Give your identity provider this address and a token from below (Bearer token authentication).",
                            )
                        }
                        div {
                            className = cx("admin-users-groups-secret-row")
                            code {
                                className = cx("admin-users-groups-code")
                                asDynamic()["data-testid"] = "aug-scim-url"
                                +base
                            }
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                icon = IconName.Copy
                                onClick = {
                                    AppScope.launch {
                                        if (Clipboard.copy(base)) toast(t("admin-users-groups.copied", "Copied"), ToastKind.Ok)
                                    }
                                }
                                +t("admin-users-groups.copy", "Copy")
                            }
                        }
                    }
                    ScimSettingsForm {
                        key = react.Key("s-${settings.version}")
                        value = settings
                        onSaved = { setSettings(it) }
                        onStale = { setReload { it + 1 } }
                    }
                    div {
                        className = cx("admin-users-groups-scim-card", "ui-card")
                        asDynamic()["data-testid"] = "aug-scim-tokens"
                        div {
                            className = cx("admin-users-groups-card-head")
                            h2 {
                                className = cx("admin-users-groups-card-title")
                                +t("admin-users-groups.scim-tokens", "Tokens")
                            }
                            span { className = cx("spacer") }
                            Button {
                                variant = ButtonVariant.Primary
                                size = ButtonSize.Sm
                                icon = IconName.Plus
                                testId = "aug-scim-new-token"
                                disabled = tokens.size >= 10
                                onClick = { setCreating(true) }
                                +t("admin-users-groups.scim-new-token", "New token")
                            }
                        }
                        if (tokens.isEmpty()) {
                            EmptyState {
                                icon = IconName.Lock
                                title = t("admin-users-groups.scim-no-tokens", "No tokens yet")
                                body = t("admin-users-groups.scim-no-tokens-body", "Create one for your identity provider. At most 10.")
                            }
                        } else {
                            ul {
                                className = cx("admin-users-groups-token-list")
                                for (tk in tokens) {
                                    li {
                                        key = react.Key(tk.id)
                                        className = cx("admin-users-groups-token-row")
                                        asDynamic()["data-testid"] = "aug-scim-token"
                                        span {
                                            className = cx("admin-users-groups-who")
                                            span {
                                                className = cx("admin-users-groups-name")
                                                +tk.name
                                            }
                                            span {
                                                className = cx("admin-users-groups-email")
                                                +listOfNotNull(
                                                    "…${tk.hint}",
                                                    t(
                                                        "admin-users-groups.created-on",
                                                        "created {when}",
                                                        "when" to Format.dateTime(Format.epochSeconds(tk.createdAt)),
                                                    ),
                                                    tk.lastUsedAt?.let {
                                                        t(
                                                            "admin-users-groups.last-used",
                                                            "last used {when}",
                                                            "when" to Format.dateTime(Format.epochSeconds(it)),
                                                        )
                                                    } ?: t("admin-users-groups.never-used", "never used"),
                                                ).joinToString(" · ")
                                            }
                                        }
                                        when {
                                            Scim.expired(tk.expiresAt) -> {
                                                Tag {
                                                    tone = TagTone.Danger
                                                    +t("admin-users-groups.expired", "Expired")
                                                }
                                            }

                                            tk.expiresAt != null -> {
                                                Tag {
                                                    tone = TagTone.Muted
                                                    +t(
                                                        "admin-users-groups.expires",
                                                        "Expires {when}",
                                                        "when" to Format.dateTime(Format.epochSeconds(tk.expiresAt)),
                                                    )
                                                }
                                            }
                                        }
                                        Button {
                                            variant = ButtonVariant.Ghost
                                            size = ButtonSize.Sm
                                            icon = IconName.Trash
                                            ariaLabel = t("admin-users-groups.scim-delete-label", "Delete token {name}", "name" to tk.name)
                                            onClick = { setDeleting(tk) }
                                            +t("admin-users-groups.delete", "Delete")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (creating) {
            NewScimTokenDialog {
                onClose = { setCreating(false) }
                onCreated = { c ->
                    setCreating(false)
                    setCreated(c)
                    setReload { it + 1 }
                }
            }
        }
        created?.let { c ->
            Modal {
                open = true
                title = t("admin-users-groups.scim-secret-title", "Copy the token now")
                onClose = { setCreated(null) }
                testId = "aug-scim-secret"
                footer =
                    div.create {
                        className = cx("admin-users-groups-dialog-foot")
                        Button {
                            variant = ButtonVariant.Primary
                            testId = "aug-scim-secret-done"
                            onClick = { setCreated(null) }
                            +t("admin-users-groups.done", "Done")
                        }
                    }
                Notice {
                    kind = NoticeKind.Warn
                    +t(
                        "admin-users-groups.scim-secret-once",
                        "This is the only time the token is shown. Store it in your identity provider.",
                    )
                }
                div {
                    className = cx("admin-users-groups-secret-row")
                    code {
                        className = cx("admin-users-groups-code")
                        asDynamic()["data-testid"] = "aug-scim-secret-value"
                        +c.secret
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Copy
                        onClick = {
                            AppScope.launch {
                                if (Clipboard.copy(c.secret)) toast(t("admin-users-groups.copied", "Copied"), ToastKind.Ok)
                            }
                        }
                        +t("admin-users-groups.copy", "Copy")
                    }
                }
            }
        }
        ConfirmDialog {
            open = deleting != null
            title = t("admin-users-groups.scim-delete-title", "Delete {name}?", "name" to (deleting?.name ?: ""))
            message = t("admin-users-groups.scim-delete-body", "Your identity provider can't use this token any more.")
            confirmLabel = t("admin-users-groups.delete", "Delete")
            danger = true
            busy = deleteBusy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val tk = deleting
                if (tk != null) {
                    setDeleteBusy(true)
                    AppScope.launch {
                        try {
                            Server.scim.deleteScimToken(tk.id)
                            toast(t("admin-users-groups.scim-deleted", "Token deleted"), ToastKind.Ok)
                            setReload { it + 1 }
                        } catch (e: ApiProblem) {
                            toast(scimProblemText(e), ToastKind.Error)
                        }
                        setDeleteBusy(false)
                        setDeleting(null)
                    }
                }
            }
        }
    }

private external interface ScimSettingsFormProps : Props {
    var value: ScimSettings
    var onSaved: (ScimSettings) -> Unit
    var onStale: () -> Unit
}

private val ScimSettingsForm =
    FC<ScimSettingsFormProps>("AdminScimSettings") { props ->
        val saved = Scim.Form.of(props.value)
        val locked = props.value.lockedFields.mapTo(LinkedHashSet()) { it.removePrefix("scim.") }
        val (draft, setDraft) = useState(saved)
        val (saving, setSaving) = useState(false)
        val dirty = draft != saved
        val lockedHint = t("admin-users-groups.env-locked", "Set by the server's environment.")

        fun save() {
            val patch = Scim.patch(saved, draft) ?: return
            setSaving(true)
            AppScope.launch {
                try {
                    props.onSaved(Server.scim.updateScimSettings(patch, ifMatch = props.value.version))
                    toast(t("admin-users-groups.scim-saved", "SCIM settings saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(scimProblemText(e), ToastKind.Error)
                    if (e.code == ApiProblem.VERSION_MISMATCH) props.onStale()
                }
                setSaving(false)
            }
        }

        form {
            className = cx("admin-users-groups-scim-card", "ui-card")
            asDynamic()["data-testid"] = "aug-scim-settings"
            noValidate = true
            onSubmit = { e ->
                e.preventDefault()
                if (dirty) save()
            }
            h2 {
                className = cx("admin-users-groups-card-title")
                +t("admin-users-groups.scim-settings", "Settings")
            }
            div {
                className = cx("admin-users-groups-scim-row")
                Toggle {
                    label = t("admin-users-groups.scim-enabled", "SCIM provisioning")
                    checked = draft.enabled
                    disabled = "enabled" in locked
                    onChange = { setDraft(draft.copy(enabled = it)) }
                }
                span {
                    className = cx("admin-users-groups-muted")
                    +if ("enabled" in
                        locked
                    ) {
                        lockedHint
                    } else {
                        t("admin-users-groups.scim-enabled-hint", "While off, every SCIM request is refused.")
                    }
                }
            }
            SelectField {
                label = t("admin-users-groups.scim-delete-mode", "When the provider removes someone")
                value = draft.deleteMode
                options =
                    listOf(
                        SelectOption("deactivate", t("admin-users-groups.scim-deactivate", "Deactivate the account (keeps their content)")),
                        SelectOption("delete", t("admin-users-groups.scim-delete", "Delete the account and everything they own")),
                    )
                disabled = "deleteMode" in locked
                hint = if ("deleteMode" in locked) lockedHint else null
                inputId = "aug-scim-delete-mode"
                onChange = { setDraft(draft.copy(deleteMode = it)) }
            }
            SelectField {
                label = t("admin-users-groups.scim-default-role", "Role of new accounts")
                value = draft.defaultRole
                options =
                    listOf(
                        SelectOption("user", t("admin-users-groups.role-user-short", "User")),
                        SelectOption("pending", t("admin-users-groups.role-pending-short", "Pending (an admin approves them)")),
                    )
                disabled = "defaultRole" in locked
                hint = if ("defaultRole" in locked) lockedHint else null
                inputId = "aug-scim-default-role"
                onChange = { setDraft(draft.copy(defaultRole = it)) }
            }
            div {
                className = cx("admin-users-groups-scim-row")
                Toggle {
                    label = t("admin-users-groups.scim-adopt-admins", "Link existing admin accounts")
                    checked = draft.adoptAdmins
                    disabled = "adoptAdmins" in locked
                    onChange = { setDraft(draft.copy(adoptAdmins = it)) }
                }
                span {
                    className = cx("admin-users-groups-muted")
                    +t(
                        "admin-users-groups.scim-adopt-hint",
                        "Even then the provider never changes an admin's email, deactivates or deletes an admin.",
                    )
                }
            }
            SaveBar {
                this.dirty = dirty
                this.saving = saving
                onSave = { save() }
                onDiscard = { setDraft(saved) }
                extra = null
            }
        }
    }

private external interface NewScimTokenProps : Props {
    var onClose: () -> Unit
    var onCreated: (ScimTokenCreated) -> Unit
}

private val NewScimTokenDialog =
    FC<NewScimTokenProps>("AdminNewScimToken") { props ->
        val (name, setName) = useState("")
        val (days, setDays) = useState("0")
        val (nameError, setError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun submit() {
            if (saving) return
            if (name.isBlank()) {
                setError(t("admin-users-groups.scim-name-needed", "Name the token, e.g. after the identity provider."))
                return
            }
            setSaving(true)
            AppScope.launch {
                try {
                    props.onCreated(Server.scim.createScimToken(ScimTokenCreate(name.trim(), Scim.expiresAt(days.toInt()))))
                } catch (e: ApiProblem) {
                    setError(e.fieldError("name")?.message ?: scimProblemText(e))
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = t("admin-users-groups.scim-new-token", "New token")
            onClose = props.onClose
            testId = "aug-scim-token-dialog"
            footer =
                div.create {
                    className = cx("admin-users-groups-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("admin-users-groups.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "aug-scim-token-create"
                        onClick = { submit() }
                        +t("admin-users-groups.create-token", "Create token")
                    }
                }
            form {
                className = cx("admin-users-groups-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                TextField {
                    label = t("admin-users-groups.scim-token-name", "Name")
                    value = name
                    onChange = {
                        setName(it)
                        setError(null)
                    }
                    error = nameError
                    autoFocus = true
                    autoComplete = "off"
                    inputId = "aug-scim-token-name"
                }
                SelectField {
                    label = t("admin-users-groups.scim-token-expiry", "Expires")
                    value = days
                    options = Scim.expiryDays.map { (d, l) -> SelectOption(d.toString(), l) }
                    inputId = "aug-scim-token-expiry"
                    onChange = { setDays(it) }
                }
            }
        }
    }

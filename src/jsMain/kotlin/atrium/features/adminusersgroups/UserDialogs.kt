package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.Server
import atrium.core.server.User
import atrium.core.server.UserIdentity
import atrium.core.server.UserRole
import atrium.core.server.UserSource
import atrium.core.state.AppScope
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType
import web.html.submit

/** The role choices of the add and edit forms. */
private val roleOptions: List<SelectOption>
    get() =
        listOf(
            SelectOption(UserRole.User.value, t("admin-users-groups.role-user", "User")),
            SelectOption(UserRole.Admin.value, t("admin-users-groups.role-admin", "Admin: manages the server")),
            SelectOption(UserRole.Pending.value, t("admin-users-groups.role-pending", "Pending: can't sign in yet")),
        )

private fun localeOptions(current: String?): List<SelectOption> = Locales.options(current).map { (v, l) -> SelectOption(v, l) }

/** A hidden submit button: Enter in a field submits the form. */
private val EnterSubmits =
    FC<Props>("AdminEnterSubmits") {
        button {
            type = ButtonType.submit
            className = cx("sr-only")
            tabIndex = -1
            ariaHidden = true
        }
    }

external interface AddUserDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onAdded: (User) -> Unit
}

/** "Add user": name, email, password, role and language (`POST /users`). */
val AddUserDialog =
    FC<AddUserDialogProps>("AdminAddUserDialog") { props ->
        // The body holds the form state: it mounts fresh every time the dialog opens.
        if (props.open) {
            AddUserBody {
                onClose = props.onClose
                onAdded = props.onAdded
            }
        }
    }

private external interface AddUserBodyProps : Props {
    var onClose: () -> Unit
    var onAdded: (User) -> Unit
}

private val AddUserBody =
    FC<AddUserBodyProps>("AdminAddUserBody") { props ->
        val (name, setName) = useState("")
        val (email, setEmail) = useState("")
        val (password, setPassword) = useState("")
        val (role, setRole) = useState(UserRole.User)
        val (locale, setLocale) = useState("")
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun submit() {
            if (saving) return
            val found = UserForms.addErrors(name, email, password)
            setErrors(found)
            if (found.isNotEmpty()) return
            setSaving(true)
            setServerError(null)
            AppScope.launch {
                try {
                    props.onAdded(Server.usersGroups.createUser(UserForms.create(name, email, password, role, locale)))
                } catch (e: ApiProblem) {
                    val f = UserProblems.field(e)
                    if (f != null) setErrors(mapOf(f)) else setServerError(UserProblems.text(e))
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = t("admin-users-groups.add-title", "Add user")
            onClose = props.onClose
            testId = "aug-add-dialog"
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
                        testId = "aug-add-submit"
                        onClick = { submit() }
                        +t("admin-users-groups.add-submit", "Add user")
                    }
                }
            form {
                className = cx("admin-users-groups-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                serverError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("admin-users-groups.name", "Name")
                    value = name
                    onChange = { setName(it) }
                    error = errors["name"]
                    autoFocus = true
                    autoComplete = "off"
                    inputId = "aug-add-name"
                }
                TextField {
                    label = t("admin-users-groups.email", "Email")
                    type = "email"
                    value = email
                    onChange = { setEmail(it) }
                    error = errors["email"]
                    autoComplete = "off"
                    inputId = "aug-add-email"
                }
                TextField {
                    label = t("admin-users-groups.password", "Password")
                    type = "password"
                    value = password
                    onChange = { setPassword(it) }
                    error = errors["password"]
                    hint = t("admin-users-groups.password-hint", "Share it with them; they can change it in their settings.")
                    autoComplete = "new-password"
                    inputId = "aug-add-password"
                }
                SelectField {
                    label = t("admin-users-groups.role", "Role")
                    value = role.value
                    options = roleOptions
                    inputId = "aug-add-role"
                    onChange = { setRole(UserRole(it)) }
                }
                SelectField {
                    label = t("admin-users-groups.locale", "Language")
                    value = locale
                    options = localeOptions(null)
                    inputId = "aug-add-locale"
                    onChange = { setLocale(it) }
                }
                EnterSubmits {}
            }
        }
    }

external interface EditUserDialogProps : Props {
    /** The user to edit; null = closed. */
    var user: User?

    /** Editing your own account (role, active state and password can't change here). */
    var self: Boolean
    var onClose: () -> Unit
    var onSaved: (User) -> Unit
}

/** "Edit user": name, email, role, a new password and language (`PATCH /users/{id}`, changed fields only). */
val EditUserDialog =
    FC<EditUserDialogProps>("AdminEditUserDialog") { props ->
        val u = props.user ?: return@FC
        EditUserBody {
            key = react.Key(u.id)
            user = u
            self = props.self
            onClose = props.onClose
            onSaved = props.onSaved
        }
    }

private external interface EditUserBodyProps : Props {
    var user: User
    var self: Boolean
    var onClose: () -> Unit
    var onSaved: (User) -> Unit
}

private val EditUserBody =
    FC<EditUserBodyProps>("AdminEditUserBody") { props ->
        val u = props.user
        val (name, setName) = useState(u.name)
        val (email, setEmail) = useState(u.email)
        val (role, setRole) = useState(u.role)
        val (password, setPassword) = useState("")
        val (locale, setLocale) = useState(u.locale ?: "")
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        // The identity provider owns name and email while the account is linked to SCIM: known for sure only from the
        // server's answer (the link is not part of `User`; `source: scim` stays after an unlink).
        val (managed, setManaged) = useState(false)

        fun submit() {
            if (saving) return
            val found = UserForms.editErrors(name, email, password)
            setErrors(found)
            if (found.isNotEmpty()) return
            val changes = UserForms.changes(u, name, email, role, password, locale)
            if (changes.isEmpty) {
                props.onClose()
                return
            }
            setSaving(true)
            setServerError(null)
            AppScope.launch {
                try {
                    props.onSaved(Server.usersGroups.updateUser(u.id, changes.update, clear = changes.clear))
                } catch (e: ApiProblem) {
                    if (e.code == UserProblems.MANAGED_EXTERNALLY) {
                        setManaged(true)
                        setName(u.name)
                        setEmail(u.email)
                    }
                    val f = UserProblems.field(e)
                    if (f != null) setErrors(mapOf(f)) else setServerError(UserProblems.text(e))
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            wide = true
            title = t("admin-users-groups.edit-title", "Edit user")
            onClose = props.onClose
            testId = "aug-edit-dialog"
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
                        testId = "aug-edit-submit"
                        onClick = { submit() }
                        +t("admin-users-groups.save", "Save")
                    }
                }
            div {
                className = cx("admin-users-groups-dialog-who")
                Avatar {
                    this.name = u.name
                    imageUrl = u.avatarUrl
                    size = AvatarSize.Lg
                }
                div {
                    className = cx("admin-users-groups-who")
                    span {
                        className = cx("admin-users-groups-name")
                        +u.name
                    }
                    span {
                        className = cx("admin-users-groups-email")
                        +listOfNotNull(
                            t("admin-users-groups.joined", "Joined {date}", "date" to Format.shortDate(Format.epochSeconds(u.createdAt))),
                            Format.epochSeconds(u.lastActiveAt).takeIf { it > 0 }?.let {
                                t("admin-users-groups.last-active", "last active {when}", "when" to Format.dateTime(it))
                            },
                            t("admin-users-groups.source", "source: {source}", "source" to sourceLabel(u.source)),
                        ).joinToString(" · ")
                    }
                }
            }
            form {
                className = cx("admin-users-groups-form")
                noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                serverError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                if (u.source == UserSource.Scim && !managed) {
                    Notice {
                        kind = NoticeKind.Info
                        +t(
                            "admin-users-groups.scim-note",
                            "Provisioned by SCIM. While the account is linked, your identity provider manages its name, email and active state; role, password and language stay yours to change.",
                        )
                    }
                }
                val lockHint = if (managed) t("admin-users-groups.managed-hint", "Managed by your identity provider (SCIM).") else null
                TextField {
                    label = t("admin-users-groups.name", "Name")
                    value = name
                    onChange = { setName(it) }
                    error = errors["name"]
                    disabled = managed
                    hint = lockHint
                    autoComplete = "off"
                    inputId = "aug-edit-name"
                }
                TextField {
                    label = t("admin-users-groups.email", "Email")
                    type = "email"
                    value = email
                    onChange = { setEmail(it) }
                    error = errors["email"]
                    disabled = managed
                    hint = lockHint
                    autoComplete = "off"
                    inputId = "aug-edit-email"
                }
                SelectField {
                    label = t("admin-users-groups.role", "Role")
                    value = role.value
                    options = roleOptions
                    disabled = props.self
                    error = errors["role"]
                    hint = if (props.self) t("admin-users-groups.own-role", "You can't change your own role.") else null
                    inputId = "aug-edit-role"
                    onChange = { setRole(UserRole(it)) }
                }
                TextField {
                    label = t("admin-users-groups.new-password", "New password")
                    type = "password"
                    value = password
                    onChange = { setPassword(it) }
                    error = errors["password"]
                    disabled = props.self
                    hint =
                        when {
                            props.self -> {
                                t("admin-users-groups.own-password", "Change your own password in your account settings.")
                            }

                            u.hasPassword -> {
                                t(
                                    "admin-users-groups.new-password-hint",
                                    "Leave empty to keep the current password. A new one signs them out everywhere.",
                                )
                            }

                            else -> {
                                t(
                                    "admin-users-groups.no-password-hint",
                                    "They have no password yet: setting one lets them sign in with email and password.",
                                )
                            }
                        }
                    autoComplete = "new-password"
                    inputId = "aug-edit-password"
                }
                SelectField {
                    label = t("admin-users-groups.locale", "Language")
                    value = locale
                    options = localeOptions(u.locale)
                    inputId = "aug-edit-locale"
                    onChange = { setLocale(it) }
                }
                EnterSubmits {}
            }
            Identities {
                user = u
            }
        }
    }

private external interface IdentitiesProps : Props {
    var user: User
}

/** The LDAP, single sign-on and trusted-header identities linked to the account, each with "Unlink". */
private val Identities =
    FC<IdentitiesProps>("AdminUserIdentities") { props ->
        val u = props.user
        val (items, setItems) = useState<List<UserIdentity>?>(null)
        val (error, setError) = useState<String?>(null)
        val (version, setVersion) = useState(0)
        val (unlinking, setUnlinking) = useState<UserIdentity?>(null)
        val (busy, setBusy) = useState(false)
        useEffect(u.id, version) {
            try {
                setItems(Server.usersGroups.listUserIdentities(u.id).items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }
        div {
            className = cx("admin-users-groups-identities")
            asDynamic()["data-testid"] = "aug-identities"
            h3 {
                className = cx("admin-users-groups-subhead")
                +t("admin-users-groups.identities", "Sign-in identities")
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("admin-users-groups.identities-failed", "Couldn't load the identities: {error}", "error" to error)
                    }
                }

                items == null -> {
                    Skeleton { lines = 2 }
                }

                items.isEmpty() -> {
                    p {
                        className = cx("admin-users-groups-muted")
                        +t(
                            "admin-users-groups.no-identities",
                            "No LDAP, single sign-on or trusted-header identity is linked. A local password is not an identity.",
                        )
                    }
                }

                else -> {
                    ul {
                        className = cx("admin-users-groups-identity-list")
                        for (i in items) {
                            li {
                                key = react.Key(i.id)
                                className = cx("admin-users-groups-identity")
                                asDynamic()["data-testid"] = "aug-identity"
                                asDynamic()["data-provider"] = i.provider
                                span {
                                    className = cx("admin-users-groups-who")
                                    span {
                                        className = cx("admin-users-groups-name")
                                        +"${providerLabel(i.provider)} · ${i.subject}"
                                    }
                                    span {
                                        className = cx("admin-users-groups-email")
                                        +listOfNotNull(
                                            i.email,
                                            t(
                                                "admin-users-groups.linked",
                                                "linked {date}",
                                                "date" to Format.shortDate(Format.epochSeconds(i.createdAt)),
                                            ),
                                            t(
                                                "admin-users-groups.used",
                                                "last used {when}",
                                                "when" to Format.dateTime(Format.epochSeconds(i.lastUsedAt)),
                                            ),
                                        ).joinToString(" · ")
                                    }
                                }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    testId = "aug-identity-unlink"
                                    ariaLabel =
                                        t(
                                            "admin-users-groups.unlink-name",
                                            "Unlink {provider} identity {subject}",
                                            "provider" to providerLabel(i.provider),
                                            "subject" to i.subject,
                                        )
                                    onClick = { setUnlinking(i) }
                                    +t("admin-users-groups.unlink", "Unlink")
                                }
                            }
                        }
                    }
                }
            }
        }
        val target = unlinking
        ConfirmDialog {
            open = target != null
            title = t("admin-users-groups.unlink-title", "Unlink this identity?")
            message =
                t(
                    "admin-users-groups.unlink-body",
                    "{name}'s next sign-in with {provider} won't find this account through it any more. Their current sessions stay.",
                    "name" to u.name,
                    "provider" to (target?.let { providerLabel(it.provider) } ?: ""),
                )
            confirmLabel = t("admin-users-groups.unlink", "Unlink")
            danger = true
            this.busy = busy
            onCancel = { setUnlinking(null) }
            onConfirm = {
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.usersGroups.deleteUserIdentity(u.id, target.id)
                            toast(t("admin-users-groups.unlinked", "Identity unlinked"), ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toast(e.text, ToastKind.Error)
                        }
                        setUnlinking(null)
                        setBusy(false)
                        setVersion { it + 1 }
                    }
                }
            }
        }
    }

fun providerLabel(provider: String): String =
    when (provider) {
        "ldap" -> "LDAP"
        "trusted_header" -> "Trusted header"
        "google" -> "Google"
        "microsoft" -> "Microsoft"
        "github" -> "GitHub"
        "oidc" -> "OpenID Connect"
        else -> provider
    }

external interface DeleteUserDialogProps : Props {
    /** Who to delete; null = closed. */
    var user: User?
    var onClose: () -> Unit
    var onDeleted: (User) -> Unit
}

/**
 * "Delete user": what goes and what can be handed over, with an optional successor (`DELETE /users/{id}?transferTo=`):
 * their custom models, prompts, knowledge bases, tool servers, skills, channels and calendars move to that person.
 */
val DeleteUserDialog =
    FC<DeleteUserDialogProps>("AdminDeleteUserDialog") { props ->
        val u = props.user ?: return@FC
        DeleteUserBody {
            key = react.Key(u.id)
            user = u
            onClose = props.onClose
            onDeleted = props.onDeleted
        }
    }

private external interface DeleteUserBodyProps : Props {
    var user: User
    var onClose: () -> Unit
    var onDeleted: (User) -> Unit
}

private val DeleteUserBody =
    FC<DeleteUserBodyProps>("AdminDeleteUserBody") { props ->
        val u = props.user
        val (to, setTo) = useState<List<DirectoryEntry>>(emptyList())
        val (fieldError, setFieldError) = useState<String?>(null)
        val (serverError, setServerError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        fun submit() {
            if (busy) return
            setBusy(true)
            setServerError(null)
            setFieldError(null)
            AppScope.launch {
                try {
                    Server.usersGroups.deleteUser(u.id, transferTo = to.firstOrNull()?.id)
                    props.onDeleted(u)
                } catch (e: ApiProblem) {
                    val f = e.fieldError("transferTo")
                    if (f != null) setFieldError(f.message) else setServerError(UserProblems.text(e))
                    setBusy(false)
                }
            }
        }

        Modal {
            open = true
            title = t("admin-users-groups.delete-title", "Delete {name}?", "name" to u.name)
            onClose = props.onClose
            testId = "aug-delete-dialog"
            footer =
                div.create {
                    className = cx("admin-users-groups-dialog-foot")
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("admin-users-groups.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Danger
                        loading = busy
                        testId = "aug-delete-submit"
                        onClick = { submit() }
                        +if (to.isEmpty()) {
                            t("admin-users-groups.delete-all", "Delete")
                        } else {
                            t("admin-users-groups.delete-transfer", "Delete and hand over")
                        }
                    }
                }
            serverError?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            p {
                className = cx("admin-users-groups-dialog-text")
                +t(
                    "admin-users-groups.delete-body",
                    "Their account, chats, projects, notes, memories and files are deleted for good. This can't be undone.",
                )
            }
            p {
                className = cx("admin-users-groups-dialog-text")
                +t(
                    "admin-users-groups.delete-shared",
                    "Their custom models, prompts, knowledge bases, tool servers, skills, channels and calendars are deleted too, unless you hand them to someone:",
                )
            }
            PeoplePicker {
                label = t("admin-users-groups.transfer-to", "Hand over to (optional)")
                hint = t("admin-users-groups.transfer-hint", "An active account. What they get keeps its sharing.")
                error = fieldError
                selected = to
                onChange = {
                    setTo(it)
                    setFieldError(null)
                }
                multiple = false
                exclude = setOf(u.id)
                inputId = "aug-transfer-search"
                testId = "aug-transfer"
            }
        }
    }

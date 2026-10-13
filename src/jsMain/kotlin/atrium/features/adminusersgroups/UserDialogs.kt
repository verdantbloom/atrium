package atrium.features.adminusersgroups

import atrium.core.api.ApiError
import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.Avatar
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.span
import react.useState

/** The role choices of the add and edit forms. */
private val roleOptions: List<SelectOption>
    get() =
        listOf(
            SelectOption(Roles.USER, t("admin-users-groups.role-user", "User")),
            SelectOption(Roles.ADMIN, t("admin-users-groups.role-admin", "Admin: manages the server")),
            SelectOption(Roles.PENDING, t("admin-users-groups.role-pending", "Pending: can't sign in yet")),
        )

external interface AddUserDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onAdded: (AddedUser) -> Unit
}

/** "Add user": name, email, password and role (`POST /api/v1/auths/add`). */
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
    var onAdded: (AddedUser) -> Unit
}

private val AddUserBody =
    FC<AddUserBodyProps>("AdminAddUserBody") { props ->
        val (name, setName) = useState("")
        val (email, setEmail) = useState("")
        val (password, setPassword) = useState("")
        val (role, setRole) = useState(Roles.USER)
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
                    val added = AdminApi.addUser(AddUserForm(name.trim(), email.trim(), password, role))
                    props.onAdded(added)
                } catch (e: ApiError) {
                    setServerError(e.detail)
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
                    value = role
                    options = roleOptions
                    onChange = { setRole(it) }
                }
                // Enter in a field submits.
                react.dom.html.ReactHTML.button {
                    type = "submit".unsafeCast<web.html.ButtonType>()
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                }
            }
        }
    }

external interface EditUserDialogProps : Props {
    /** The user to edit; null = closed. */
    var user: AdminUser?

    /** Editing your own account (the role can't change). */
    var self: Boolean
    var onClose: () -> Unit
    var onSaved: (AdminUser) -> Unit
}

/** "Edit user": name, email, role and a new password (`POST /api/v1/users/{id}/update`, changed fields only). */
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
    var user: AdminUser
    var self: Boolean
    var onClose: () -> Unit
    var onSaved: (AdminUser) -> Unit
}

private val EditUserBody =
    FC<EditUserBodyProps>("AdminEditUserBody") { props ->
        val u = props.user
        val (name, setName) = useState(u.name)
        val (email, setEmail) = useState(u.email)
        val (role, setRole) = useState(u.role)
        val (password, setPassword) = useState("")
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun submit() {
            if (saving) return
            val found = UserForms.editErrors(name, email, password)
            setErrors(found)
            if (found.isNotEmpty()) return
            val body = UserForms.changes(u, name, email, role, password)
            if (body.isEmpty()) {
                props.onClose()
                return
            }
            setSaving(true)
            setServerError(null)
            AppScope.launch {
                try {
                    props.onSaved(AdminApi.updateUser(u.id, body))
                } catch (e: ApiError) {
                    setServerError(e.detail)
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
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
                    imageUrl = avatarImage(u.profileImageUrl)
                    size = atrium.core.ui.AvatarSize.Lg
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
                            u.createdAt?.let { t("admin-users-groups.joined", "Joined {date}", "date" to Format.shortDate(it)) },
                            u.lastActiveAt?.takeIf { it > 0 }?.let {
                                t("admin-users-groups.last-active", "last active {when}", "when" to Format.dateTime(it))
                            },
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
                TextField {
                    label = t("admin-users-groups.name", "Name")
                    value = name
                    onChange = { setName(it) }
                    error = errors["name"]
                    autoComplete = "off"
                    inputId = "aug-edit-name"
                }
                TextField {
                    label = t("admin-users-groups.email", "Email")
                    type = "email"
                    value = email
                    onChange = { setEmail(it) }
                    error = errors["email"]
                    autoComplete = "off"
                    inputId = "aug-edit-email"
                }
                SelectField {
                    label = t("admin-users-groups.role", "Role")
                    value = role
                    options = roleOptions
                    disabled = props.self
                    hint = if (props.self) t("admin-users-groups.own-role", "You can't change your own role.") else null
                    onChange = { setRole(it) }
                }
                TextField {
                    label = t("admin-users-groups.new-password", "New password")
                    type = "password"
                    value = password
                    onChange = { setPassword(it) }
                    error = errors["password"]
                    hint = t("admin-users-groups.new-password-hint", "Leave empty to keep the current password.")
                    autoComplete = "new-password"
                    inputId = "aug-edit-password"
                }
                react.dom.html.ReactHTML.button {
                    type = "submit".unsafeCast<web.html.ButtonType>()
                    className = cx("sr-only")
                    tabIndex = -1
                    ariaHidden = true
                }
            }
        }
    }

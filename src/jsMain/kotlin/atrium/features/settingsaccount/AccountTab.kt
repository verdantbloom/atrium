package atrium.features.settingsaccount

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.MeUpdate
import atrium.core.server.Server
import atrium.core.server.UserRole
import atrium.core.server.UserSource
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** Settings › Account: profile (picture, name, language), password, sessions and API keys. */
val AccountTab =
    FC<Props>("AccountTab") {
        val me = useStore(Auth).me ?: return@FC
        div {
            className = cx("settings-account-stack")
            ProfileSection()
            if (me.canChangePassword) PasswordSection()
            SessionsSection()
            ApiKeysSection()
            GatewayKeysSection()
        }
    }

/** Interface languages offered (Atrium's texts are English for now; `locale` also sets date formats). */
private val LOCALES = listOf("en" to "English", "en-GB" to "English (United Kingdom)", "en-US" to "English (United States)")

private val ProfileSection =
    FC<Props>("ProfileSection") {
        val me = useStore(Auth).me ?: return@FC
        val (name, setName) = useState(me.name)
        val (nameError, setNameError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (imageBusy, setImageBusy) = useState(false)
        val (imageError, setImageError) = useState<String?>(null)
        val fileInput = useRef<HTMLInputElement>(null)
        // A rename elsewhere (another tab, an admin) shows up unless the user is typing.
        val (base, setBase) = useState(me.name)
        useEffect(me.name) {
            if (name == base) setName(me.name)
            setBase(me.name)
        }
        val managed = me.source == UserSource.Scim

        fun saveName() {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                setNameError(t("settings-account.profile.name-empty", "Enter a name."))
                return
            }
            setNameError(null)
            setSaving(true)
            AppScope.launch {
                try {
                    val saved = Server.auth.updateMe(MeUpdate(name = trimmed))
                    Auth.updateMe(saved)
                    setName(saved.name)
                    toast(t("settings-account.profile.saved", "Profile saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.code == "users.managed_externally") {
                        setNameError(t("settings-account.profile.managed", "Your organisation manages your name."))
                    } else {
                        setNameError(e.fieldError("name")?.message ?: e.text)
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        fun saveLocale(locale: String) {
            AppScope.launch {
                try {
                    val saved =
                        if (locale.isEmpty()) {
                            Server.auth.updateMe(MeUpdate(), clear = setOf("locale"))
                        } else {
                            Server.auth.updateMe(MeUpdate(locale = locale))
                        }
                    Auth.updateMe(saved)
                    toast(t("settings-account.saved", "Saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
                }
            }
        }

        fun pickedFile(file: dynamic) {
            if (file == null) return
            setImageError(null)
            setImageBusy(true)
            AppScope.launch {
                try {
                    val blob = profileImageBlob(file)
                    val saved = Server.auth.uploadMyAvatar(blob, fileName = "avatar.webp")
                    Auth.updateMe(saved)
                    toast(t("settings-account.profile.picture-saved", "Picture updated"), ToastKind.Ok)
                } catch (e: ImageProblem) {
                    setImageError(e.message)
                } catch (e: ApiProblem) {
                    setImageError(
                        when (e.status) {
                            413 -> t("settings-account.profile.picture-big", "That image is too large. Choose one under 5 MB.")
                            415 -> t("settings-account.profile.picture-type", "Choose a PNG, JPEG, WebP or GIF image.")
                            else -> e.text
                        },
                    )
                } finally {
                    setImageBusy(false)
                }
            }
        }

        fun removeImage() {
            setImageError(null)
            setImageBusy(true)
            AppScope.launch {
                try {
                    Server.auth.deleteMyAvatar()
                    Auth.refreshMe()
                    toast(t("settings-account.profile.picture-removed", "Picture removed"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    setImageError(e.text)
                } finally {
                    setImageBusy(false)
                }
            }
        }

        Section {
            title = t("settings-account.profile.title", "Profile")
            description = t("settings-account.profile.desc", "How you appear in chats, channels and shared pages.")
            testId = "settings-profile"
            div {
                className = cx("settings-account-picture")
                Avatar {
                    this.name = me.name
                    imageUrl = me.avatarUrl
                    size = AvatarSize.Lg
                }
                div {
                    className = cx("settings-account-picture-actions")
                    input {
                        ref = fileInput
                        id = atrium.core.ui.id("settings-account-picture-input")
                        type = "file".unsafeCast<InputType>()
                        accept = "image/png,image/jpeg,image/gif,image/webp"
                        className = cx("sr-only")
                        tabIndex = -1
                        ariaHidden = true
                        asDynamic()["data-testid"] = "settings-picture-input"
                        onChange = { e ->
                            val f =
                                e.target
                                    .asDynamic()
                                    .files
                                    ?.item(0)
                            pickedFile(f)
                            e.target.value = ""
                        }
                    }
                    Button {
                        size = ButtonSize.Sm
                        icon = IconName.Upload
                        loading = imageBusy
                        testId = "settings-picture-upload"
                        onClick = { fileInput.current?.click() }
                        +if (me.avatarUrl == null) {
                            t("settings-account.profile.upload", "Upload picture")
                        } else {
                            t("settings-account.profile.replace", "Change picture")
                        }
                    }
                    if (me.avatarUrl != null) {
                        Button {
                            size = ButtonSize.Sm
                            variant = ButtonVariant.Ghost
                            icon = IconName.Trash
                            disabled = imageBusy
                            testId = "settings-picture-remove"
                            onClick = { removeImage() }
                            +t("settings-account.profile.remove", "Remove")
                        }
                    }
                }
            }
            imageError?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            form {
                className = cx("settings-account-form")
                asDynamic().noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    saveName()
                }
                TextField {
                    label = t("settings-account.profile.name", "Name")
                    value = name
                    onChange = {
                        setName(it)
                        setNameError(null)
                    }
                    error = nameError
                    disabled = managed
                    hint = if (managed) t("settings-account.profile.managed", "Your organisation manages your name.") else null
                    autoComplete = "name"
                    inputId = "settings-name"
                }
                Actions {
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        disabled = managed || name.trim() == me.name
                        testId = "settings-profile-save"
                        +t("settings-account.profile.save", "Save name")
                    }
                }
            }
            div {
                asDynamic()["data-testid"] = "settings-locale"
                SelectField {
                    label = t("settings-account.profile.language", "Language")
                    value = me.locale.orEmpty()
                    hint =
                        t(
                            "settings-account.profile.language-hint",
                            "Used for dates and, as they arrive, translations. Follows you to every device.",
                        )
                    options =
                        buildList {
                            add(SelectOption("", t("settings-account.profile.language-browser", "Browser language")))
                            LOCALES.forEach { (code, label) -> add(SelectOption(code, label)) }
                            me.locale?.takeIf { l -> LOCALES.none { it.first == l } }?.let { add(SelectOption(it, it)) }
                        }
                    onChange = { saveLocale(it) }
                }
            }
            dl {
                className = cx("settings-account-facts")
                div {
                    dt { +t("settings-account.profile.email", "Email") }
                    dd {
                        asDynamic()["data-testid"] = "settings-email"
                        +me.email
                    }
                }
                div {
                    dt { +t("settings-account.profile.role", "Role") }
                    dd {
                        asDynamic()["data-testid"] = "settings-role"
                        Tag {
                            tone = if (me.role == UserRole.Admin) TagTone.Accent else TagTone.Muted
                            +roleLabel(me.role)
                        }
                    }
                }
                div {
                    dt { +t("settings-account.profile.source", "Account from") }
                    dd { +sourceLabel(me.source) }
                }
                if (me.groups.isNotEmpty()) {
                    div {
                        dt { +t("settings-account.profile.groups", "Groups") }
                        dd {
                            className = cx("settings-account-tags")
                            for (g in me.groups) {
                                Tag {
                                    key = react.Key(g.id)
                                    +g.name
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private fun roleLabel(role: UserRole): String =
    when (role) {
        UserRole.Admin -> t("settings-account.role.admin", "Administrator")
        UserRole.Pending -> t("settings-account.role.pending", "Waiting for approval")
        else -> t("settings-account.role.user", "User")
    }

private fun sourceLabel(source: UserSource): String =
    when (source) {
        UserSource.Local -> t("settings-account.source.local", "Atrium")
        UserSource.Ldap -> t("settings-account.source.ldap", "Your organisation's directory")
        UserSource.Oauth -> t("settings-account.source.oauth", "Single sign-on")
        UserSource.TrustedHeader -> t("settings-account.source.proxy", "Your organisation's proxy")
        UserSource.Scim -> t("settings-account.source.scim", "Your organisation's identity provider")
        else -> source.value
    }

private val PasswordSection =
    FC<Props>("PasswordSection") {
        val me = useStore(Auth).me
        val (current, setCurrent) = useState("")
        val (next, setNext) = useState("")
        val (confirm, setConfirm) = useState("")
        val (errors, setErrors) = useState(PasswordErrors())
        val (serverError, setServerError) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        fun submit() {
            val found = PasswordRules.check(current, next, confirm)
            setErrors(found)
            setServerError(null)
            if (!found.isEmpty) return
            setBusy(true)
            AppScope.launch {
                try {
                    Server.auth.changeMyPassword(atrium.core.server.AuthPasswordChange(currentPassword = current, newPassword = next))
                    setCurrent("")
                    setNext("")
                    setConfirm("")
                    toast(t("settings-account.password.changed", "Password changed. Your other devices were signed out."), ToastKind.Ok)
                    SessionsReload.bump()
                } catch (e: ApiProblem) {
                    val mapped = PasswordRules.fromProblem(e)
                    setErrors(mapped)
                    if (mapped.isEmpty) {
                        setServerError(
                            when {
                                e.code == "auth.no_password" -> {
                                    t(
                                        "settings-account.password.none",
                                        "Your account signs in without an Atrium password.",
                                    )
                                }

                                e.code == ApiProblem.RATE_LIMITED -> {
                                    t(
                                        "settings-account.password.limited",
                                        "Too many attempts. Wait a few minutes.",
                                    )
                                }

                                else -> {
                                    e.text
                                }
                            },
                        )
                    }
                } finally {
                    setBusy(false)
                }
            }
        }

        Section {
            title = t("settings-account.password.title", "Password")
            description = t("settings-account.password.desc", "Changing it signs you out on your other devices.")
            testId = "settings-password"
            form {
                className = cx("settings-account-form")
                asDynamic().noValidate = true
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                // A hidden username field lets password managers file the new password under the right account.
                input {
                    type = "text".unsafeCast<InputType>()
                    autoComplete = "username".unsafeCast<web.autofill.AutoFillBase>()
                    value = me?.email ?: ""
                    readOnly = true
                    asDynamic().hidden = true
                    ariaHidden = true
                    tabIndex = -1
                }
                serverError?.let {
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
                TextField {
                    label = t("settings-account.password.current", "Current password")
                    type = "password"
                    value = current
                    onChange = { setCurrent(it) }
                    error = errors.current
                    autoComplete = "current-password"
                    inputId = "settings-password-current"
                }
                TextField {
                    label = t("settings-account.password.new", "New password")
                    type = "password"
                    value = next
                    onChange = { setNext(it) }
                    error = errors.next
                    autoComplete = "new-password"
                    inputId = "settings-password-new"
                }
                TextField {
                    label = t("settings-account.password.confirm", "Repeat new password")
                    type = "password"
                    value = confirm
                    onChange = { setConfirm(it) }
                    error = errors.confirm
                    autoComplete = "new-password"
                    inputId = "settings-password-confirm"
                }
                Actions {
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = busy
                        testId = "settings-password-save"
                        +t("settings-account.password.save", "Change password")
                    }
                }
            }
        }
    }

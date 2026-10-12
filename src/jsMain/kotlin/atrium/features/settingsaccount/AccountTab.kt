package atrium.features.settingsaccount

import atrium.core.api.ApiError
import atrium.core.api.AuthApi
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.code
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType

/** Settings › Account: profile (name, picture, email), password and API key. */
val AccountTab =
    FC<Props>("AccountTab") {
        val config = useStore(Config)
        div {
            className = cx("settings-account-stack")
            ProfileSection()
            if (config?.features?.enablePasswordChangeForm != false) PasswordSection()
            ApiKeySection()
        }
    }

private val ProfileSection =
    FC<Props>("ProfileSection") {
        val session = useStore(Session)
        val user = session.user ?: return@FC
        // The stored picture (`/user.png` = none); loaded from the server so we never send back a derived URL.
        val (image, setImage) = useState<String?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        val (attempt, setAttempt) = useState(0)
        val (name, setName) = useState(user.name)
        val (nameError, setNameError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (imageBusy, setImageBusy) = useState(false)
        val (imageError, setImageError) = useState<String?>(null)
        val fileInput = useRef<HTMLInputElement>(null)

        useEffect(attempt) {
            try {
                val me = AuthApi.session()
                setImage(me.profileImageUrl ?: DEFAULT_PROFILE_IMAGE)
                setName(me.name)
                setLoadError(null)
                Session.updateUser { it.copy(name = me.name, profileImageUrl = me.profileImageUrl) }
            } catch (e: ApiError) {
                setLoadError(e.detail)
            }
        }

        fun save(
            nextName: String,
            nextImage: String,
            done: (Boolean) -> Unit,
        ) {
            AppScope.launch {
                val ok =
                    try {
                        val saved = AccountApi.updateProfile(nextName, nextImage)
                        setImage(saved.profileImageUrl)
                        setName(saved.name)
                        Session.updateUser { it.copy(name = saved.name, profileImageUrl = saved.profileImageUrl) }
                        true
                    } catch (e: ApiError) {
                        setImageError(null)
                        toast(e.detail, ToastKind.Error)
                        false
                    }
                done(ok)
            }
        }

        fun saveName() {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                setNameError(t("settings-account.profile.name-empty", "Enter a name."))
                return
            }
            setNameError(null)
            setSaving(true)
            save(trimmed, image ?: DEFAULT_PROFILE_IMAGE) { ok ->
                setSaving(false)
                if (ok) toast(t("settings-account.profile.saved", "Profile saved"), ToastKind.Ok)
            }
        }

        fun pickedFile(file: dynamic) {
            if (file == null) return
            setImageError(null)
            setImageBusy(true)
            AppScope.launch {
                val url =
                    try {
                        profileImageDataUrl(file)
                    } catch (e: ImageProblem) {
                        setImageError(e.message)
                        setImageBusy(false)
                        return@launch
                    }
                save(user.name, url) { ok ->
                    setImageBusy(false)
                    if (ok) toast(t("settings-account.profile.picture-saved", "Picture updated"), ToastKind.Ok)
                }
            }
        }

        fun removeImage() {
            setImageError(null)
            setImageBusy(true)
            save(user.name, DEFAULT_PROFILE_IMAGE) { ok ->
                setImageBusy(false)
                if (ok) toast(t("settings-account.profile.picture-removed", "Picture removed"), ToastKind.Ok)
            }
        }

        Section {
            title = t("settings-account.profile.title", "Profile")
            description = t("settings-account.profile.desc", "How you appear in chats and shared pages.")
            testId = "settings-profile"
            if (loadError != null) {
                Notice {
                    kind = NoticeKind.Error
                    +t("settings-account.profile.load-error", "Couldn't load your profile: {error}", "error" to loadError)
                }
                Actions {
                    Button {
                        onClick = { setAttempt(attempt + 1) }
                        +t("settings-account.retry", "Try again")
                    }
                }
                return@Section
            }
            if (image == null) {
                Skeleton { lines = 3 }
                return@Section
            }
            val custom = avatarImage(image)
            div {
                className = cx("settings-account-picture")
                Avatar {
                    this.name = user.name
                    imageUrl = custom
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
                        onChange = { e ->
                            val f =
                                e.target
                                    .asDynamic()
                                    .files
                                    ?.item(0)
                            e.target.value = ""
                            pickedFile(f)
                        }
                    }
                    Button {
                        size = ButtonSize.Sm
                        icon = IconName.Upload
                        loading = imageBusy
                        testId = "settings-picture-upload"
                        onClick = { fileInput.current?.click() }
                        +(
                            if (custom ==
                                null
                            ) {
                                t("settings-account.profile.upload", "Upload picture")
                            } else {
                                t("settings-account.profile.replace", "Change picture")
                            }
                        )
                    }
                    if (custom != null) {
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
                    autoComplete = "name"
                    inputId = "settings-name"
                }
                dl {
                    className = cx("settings-account-facts")
                    div {
                        dt { +t("settings-account.profile.email", "Email") }
                        dd {
                            asDynamic()["data-testid"] = "settings-email"
                            +user.email
                        }
                    }
                    div {
                        dt { +t("settings-account.profile.role", "Role") }
                        dd {
                            Tag { +user.role }
                        }
                    }
                }
                Actions {
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = saving
                        disabled = name.trim() == user.name
                        testId = "settings-profile-save"
                        +t("settings-account.profile.save", "Save name")
                    }
                }
            }
        }
    }

private val PasswordSection =
    FC<Props>("PasswordSection") {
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
                    AccountApi.updatePassword(current, next)
                    setCurrent("")
                    setNext("")
                    setConfirm("")
                    toast(t("settings-account.password.changed", "Password changed"), ToastKind.Ok)
                } catch (e: ApiError) {
                    setServerError(e.detail)
                }
                setBusy(false)
            }
        }

        Section {
            title = t("settings-account.password.title", "Password")
            description = t("settings-account.password.desc", "Change the password you sign in with.")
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
                    value = useStore(Session).user?.email ?: ""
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

/** What the API key section shows. */
private sealed interface KeyState {
    data object Loading : KeyState

    data object None : KeyState

    data class Present(
        val key: String,
    ) : KeyState

    data class Failed(
        val message: String,
    ) : KeyState
}

private val ApiKeySection =
    FC<Props>("ApiKeySection") {
        val config = useStore(Config)
        val user = useStore(Session).user ?: return@FC
        val enabled = config?.features?.enableApiKeys == true
        val allowed = enabled && user.can("features", "api_keys")
        val (state, setState) = useState<KeyState>(KeyState.Loading)
        val (attempt, setAttempt) = useState(0)
        val (revealed, setRevealed) = useState(false)
        val (busy, setBusy) = useState(false)
        val (confirmDelete, setConfirmDelete) = useState(false)
        val (confirmReplace, setConfirmReplace) = useState(false)

        useEffect(allowed, attempt) {
            if (!allowed) return@useEffect
            setState(KeyState.Loading)
            setState(
                try {
                    AccountApi
                        .apiKey()
                        .apiKey
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { KeyState.Present(it) } ?: KeyState.None
                } catch (e: ApiError) {
                    if (e.status == 404) KeyState.None else KeyState.Failed(e.detail)
                },
            )
        }

        fun create() {
            setConfirmReplace(false)
            setBusy(true)
            AppScope.launch {
                try {
                    val key = AccountApi.createApiKey().apiKey.orEmpty()
                    setState(KeyState.Present(key))
                    setRevealed(true)
                    toast(t("settings-account.key.created", "API key created"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setBusy(false)
            }
        }

        fun delete() {
            setBusy(true)
            AppScope.launch {
                try {
                    AccountApi.deleteApiKey()
                    setState(KeyState.None)
                    setRevealed(false)
                    toast(t("settings-account.key.deleted", "API key deleted"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setConfirmDelete(false)
                setBusy(false)
            }
        }

        fun copy(key: String) {
            AppScope.launch {
                try {
                    browser.navigator.clipboard
                        .writeText(key)
                        .unsafeCast<kotlin.js.Promise<Unit>>()
                        .await()
                    toast(t("settings-account.key.copied", "Copied to the clipboard"), ToastKind.Ok)
                } catch (_: Throwable) {
                    toast(t("settings-account.key.copy-failed", "Couldn't copy. Select the key and copy it yourself."), ToastKind.Error)
                    setRevealed(true)
                }
            }
        }

        Section {
            title = t("settings-account.key.title", "API key")
            description = t("settings-account.key.desc", "Use Atrium's API from scripts and other apps. Treat the key like a password.")
            testId = "settings-api-key"
            when {
                !enabled -> {
                    Notice {
                        kind = NoticeKind.Plain
                        +t("settings-account.key.off", "API keys are turned off on this server.")
                    }
                }

                !allowed -> {
                    Notice {
                        kind = NoticeKind.Plain
                        +t("settings-account.key.denied", "Your account isn't allowed to create API keys. Ask an administrator.")
                    }
                }

                else -> {
                    when (state) {
                        KeyState.Loading -> {
                            Skeleton { lines = 1 }
                        }

                        is KeyState.Failed -> {
                            Notice {
                                kind = NoticeKind.Error
                                +state.message
                            }
                            Actions {
                                Button {
                                    onClick = { setAttempt(attempt + 1) }
                                    +t("settings-account.retry", "Try again")
                                }
                            }
                        }

                        KeyState.None -> {
                            plainText(t("settings-account.key.none", "You don't have an API key yet."))
                            Actions {
                                Button {
                                    variant = ButtonVariant.Primary
                                    icon = IconName.Plus
                                    loading = busy
                                    testId = "settings-key-create"
                                    onClick = { create() }
                                    +t("settings-account.key.create", "Create API key")
                                }
                            }
                        }

                        is KeyState.Present -> {
                            div {
                                className = cx("settings-account-key")
                                label {
                                    className = cx("sr-only")
                                    htmlFor = atrium.core.ui.id("settings-key-value")
                                    +t("settings-account.key.value", "Your API key")
                                }
                                code {
                                    id = atrium.core.ui.id("settings-key-value")
                                    className = cx("settings-account-key-value")
                                    asDynamic()["data-testid"] = "settings-key-value"
                                    +(if (revealed) state.key else ApiKeys.mask(state.key))
                                }
                            }
                            Actions {
                                Button {
                                    size = ButtonSize.Sm
                                    variant = ButtonVariant.Ghost
                                    icon = if (revealed) IconName.EyeOff else IconName.Eye
                                    testId = "settings-key-reveal"
                                    onClick = { setRevealed(!revealed) }
                                    +(if (revealed) t("settings-account.key.hide", "Hide") else t("settings-account.key.show", "Show"))
                                }
                                Button {
                                    size = ButtonSize.Sm
                                    icon = IconName.Copy
                                    testId = "settings-key-copy"
                                    onClick = { copy(state.key) }
                                    +t("settings-account.key.copy", "Copy")
                                }
                                Button {
                                    size = ButtonSize.Sm
                                    icon = IconName.Refresh
                                    disabled = busy
                                    testId = "settings-key-replace"
                                    onClick = { setConfirmReplace(true) }
                                    +t("settings-account.key.replace", "Replace")
                                }
                                Button {
                                    size = ButtonSize.Sm
                                    variant = ButtonVariant.Danger
                                    icon = IconName.Trash
                                    disabled = busy
                                    testId = "settings-key-delete"
                                    onClick = { setConfirmDelete(true) }
                                    +t("settings-account.key.delete", "Delete")
                                }
                            }
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirmDelete
            title = t("settings-account.key.delete-title", "Delete your API key?")
            message = t("settings-account.key.delete-body", "Scripts and apps that use it will stop working.")
            confirmLabel = t("settings-account.key.delete", "Delete")
            danger = true
            this.busy = busy
            onConfirm = { delete() }
            onCancel = { setConfirmDelete(false) }
        }
        ConfirmDialog {
            open = confirmReplace
            title = t("settings-account.key.replace-title", "Replace your API key?")
            message =
                t("settings-account.key.replace-body", "The current key stops working at once. Update the scripts and apps that use it.")
            confirmLabel = t("settings-account.key.replace", "Replace")
            this.busy = busy
            onConfirm = { create() }
            onCancel = { setConfirmReplace(false) }
        }
    }

private fun react.ChildrenBuilder.plainText(text: String) {
    react.dom.html.ReactHTML.p {
        className = cx("settings-account-text")
        +text
    }
}

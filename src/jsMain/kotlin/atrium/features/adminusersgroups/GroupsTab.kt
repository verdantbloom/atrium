package atrium.features.adminusersgroups

import atrium.core.api.ApiError
import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** `?group=default` opens the default permissions instead of a group. */
const val DEFAULTS_ID = "default"

fun groupsPath(groupId: String? = null): String = if (groupId == null) "/admin/groups" else "/admin/groups?group=$groupId"

/** `/admin/groups`: the list, `?group=<id>` one group, `?group=default` the permissions everyone has. */
val GroupsTab =
    FC<Props>("AdminGroupsTab") {
        val location = useStore(Nav)
        when (val selected = location.query("group")?.takeIf { it.isNotBlank() }) {
            null -> {
                GroupsList {}
            }

            DEFAULTS_ID -> {
                DefaultPermissionsView {}
            }

            else -> {
                GroupDetail {
                    key = react.Key(selected)
                    groupId = selected
                }
            }
        }
    }

private val GroupsList =
    FC<Props>("AdminGroupsList") {
        val (groups, setGroups) = useState<List<Group>?>(null)
        val (error, setError) = useState<String?>(null)
        val (defaults, setDefaults) = useState<JsonObject?>(null)
        val (creating, setCreating) = useState(false)
        val (version, setVersion) = useState(0)

        useEffect(version) {
            try {
                setGroups(AdminApi.groups())
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
                setGroups(emptyList())
            }
            try {
                setDefaults(AdminApi.defaultPermissions())
            } catch (_: ApiError) {
                setDefaults(null)
            }
        }
        useEffect(Unit) {
            listenDocument("visibilitychange") {
                if (atrium.core.js.browser.document.visibilityState == "visible") setVersion { it + 1 }
            }
        }

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-groups"
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("admin-users-groups-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("admin-users-groups.groups-title", "Groups")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "admin-users-groups.groups-sub",
                            "Groups give their members extra permissions, and let people share with a whole team at once.",
                        )
                    }
                }
                span { className = cx("spacer") }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "aug-new-group"
                    onClick = { setCreating(true) }
                    +t("admin-users-groups.new-group", "New group")
                }
            }
            button {
                type = "button".unsafeCast<web.html.ButtonType>()
                className = cx("admin-users-groups-defaults", "ui-card")
                asDynamic()["data-testid"] = "aug-defaults-open"
                onClick = { Nav.go(groupsPath(DEFAULTS_ID)) }
                Icon { name = IconName.Shield }
                span {
                    className = cx("admin-users-groups-defaults-text")
                    span {
                        className = cx("admin-users-groups-name")
                        +t("admin-users-groups.defaults-title", "Default permissions")
                    }
                    span {
                        className = cx("admin-users-groups-email")
                        +if (defaults != null) {
                            t(
                                "admin-users-groups.defaults-sub-n",
                                "What everyone can do before groups add more · {on} of {n} on",
                                "on" to PermissionTree.countOn(defaults, defaults),
                                "n" to PermissionTree.sections(defaults).sumOf { it.items.size },
                            )
                        } else {
                            t("admin-users-groups.defaults-sub", "What everyone can do before groups add more")
                        }
                    }
                }
                Icon { name = IconName.Right }
            }
            div {
                className = cx("ui-section-label")
                +t("admin-users-groups.groups-label", "Groups")
                groups?.takeIf { it.isNotEmpty() }?.let {
                    span {
                        className = cx("count")
                        +"${it.size}"
                    }
                }
            }
            when {
                error != null -> {
                    LoadFailed {
                        message = t("admin-users-groups.groups-failed", "Couldn't load groups: {error}", "error" to error)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                groups == null -> {
                    Skeleton { lines = 4 }
                }

                groups.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Users
                        title = t("admin-users-groups.no-groups-title", "No groups yet")
                        body =
                            t(
                                "admin-users-groups.no-groups-body",
                                "Make a group to give a team extra permissions, or to share models and knowledge with them.",
                            )
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Plus
                            onClick = { setCreating(true) }
                            +t("admin-users-groups.new-group", "New group")
                        }
                    }
                }

                else -> {
                    ul {
                        className = cx("admin-users-groups-group-list")
                        asDynamic()["data-testid"] = "aug-group-list"
                        for (g in groups) {
                            li {
                                key = react.Key(g.id)
                                button {
                                    type = "button".unsafeCast<web.html.ButtonType>()
                                    className = cx("admin-users-groups-group-row")
                                    asDynamic()["data-testid"] = "aug-group-row"
                                    asDynamic()["data-group-id"] = g.id
                                    onClick = { Nav.go(groupsPath(g.id)) }
                                    span {
                                        className = cx("admin-users-groups-group-icon")
                                        Icon { name = IconName.Users }
                                    }
                                    span {
                                        className = cx("admin-users-groups-who")
                                        span {
                                            className = cx("admin-users-groups-name")
                                            +g.name
                                        }
                                        if (g.description.isNotBlank()) {
                                            span {
                                                className = cx("admin-users-groups-email")
                                                +g.description
                                            }
                                        }
                                    }
                                    span {
                                        className = cx("admin-users-groups-group-meta")
                                        span {
                                            asDynamic()["data-testid"] = "aug-group-count"
                                            +plural(g.memberCount, "member", "members")
                                        }
                                        g.permissions?.let { p ->
                                            val n = PermissionTree.countOn(p, defaults ?: p)
                                            if (n > 0) span { +plural(n, "permission", "permissions") }
                                        }
                                        g.updatedAt?.let {
                                            span {
                                                title = Format.dateTime(it)
                                                +t("admin-users-groups.updated", "updated {age}", "age" to Format.age(it))
                                            }
                                        }
                                    }
                                    Icon { name = IconName.Right }
                                }
                            }
                        }
                    }
                }
            }
        }

        NewGroupDialog {
            open = creating
            onClose = { setCreating(false) }
            onCreated = { g ->
                setCreating(false)
                toast(t("admin-users-groups.group-created", "Created {name}", "name" to g.name), ToastKind.Ok)
                Nav.go(groupsPath(g.id) + "&tab=members")
            }
        }
    }

private external interface NewGroupDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onCreated: (Group) -> Unit
}

private val NewGroupDialog =
    FC<NewGroupDialogProps>("AdminNewGroupDialog") { props ->
        if (props.open) {
            NewGroupBody {
                onClose = props.onClose
                onCreated = props.onCreated
            }
        }
    }

private val NewGroupBody =
    FC<NewGroupDialogProps>("AdminNewGroupBody") { props ->
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (nameError, setNameError) = useState<String?>(null)
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        fun submit() {
            if (saving) return
            if (name.isBlank()) {
                setNameError(t("admin-users-groups.group-name-needed", "Give the group a name."))
                return
            }
            setNameError(null)
            setSaving(true)
            AppScope.launch {
                try {
                    props.onCreated(AdminApi.createGroup(name.trim(), description.trim()))
                } catch (e: ApiError) {
                    setServerError(e.detail)
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            title = t("admin-users-groups.new-group", "New group")
            onClose = props.onClose
            testId = "aug-new-group-dialog"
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
                        testId = "aug-new-group-submit"
                        onClick = { submit() }
                        +t("admin-users-groups.create", "Create group")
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
                    label = t("admin-users-groups.group-name", "Name")
                    value = name
                    onChange = { setName(it) }
                    error = nameError
                    autoFocus = true
                    autoComplete = "off"
                    inputId = "aug-group-name"
                }
                TextArea {
                    label = t("admin-users-groups.group-description", "Description")
                    value = description
                    onChange = { setDescription(it) }
                    rows = 3
                    placeholder = t("admin-users-groups.group-description-placeholder", "Who is in it, what it's for")
                    inputId = "aug-group-description"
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

external interface BackLinkProps : Props {
    var label: String
}

/** "← All groups" above a group or the defaults. */
val BackToGroups =
    FC<BackLinkProps>("AdminBackToGroups") { props ->
        div {
            className = cx("admin-users-groups-back")
            Button {
                variant = ButtonVariant.Ghost
                size = ButtonSize.Sm
                icon = IconName.ArrowLeft
                testId = "aug-back"
                onClick = { Nav.go(groupsPath()) }
                +props.label
            }
        }
    }

/** `?group=default`: the permission tree every non-admin starts from. */
private val DefaultPermissionsView =
    FC<Props>("AdminDefaultPermissions") {
        val (saved, setSaved) = useState<JsonObject?>(null)
        val (draft, setDraft) = useState<JsonObject?>(null)
        val (error, setError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)

        useEffect(Unit) {
            try {
                val tree = AdminApi.defaultPermissions()
                setSaved(tree)
                setDraft(tree)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun save() {
            val tree = draft ?: return
            setSaving(true)
            AppScope.launch {
                try {
                    AdminApi.saveDefaultPermissions(tree)
                    setSaved(tree)
                    toast(t("admin-users-groups.defaults-saved", "Default permissions saved"), ToastKind.Ok)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
                setSaving(false)
            }
        }

        fun restoreBuiltin() {
            AppScope.launch {
                try {
                    setDraft(AdminApi.builtinPermissions())
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                }
            }
        }

        div {
            className = cx("ui-page", "admin-users-groups-page")
            asDynamic()["data-testid"] = "aug-defaults"
            BackToGroups { label = t("admin-users-groups.all-groups", "All groups") }
            div {
                className = cx("ui-page-head")
                div {
                    className = cx("admin-users-groups-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +t("admin-users-groups.defaults-title", "Default permissions")
                    }
                    p {
                        className = cx("ui-page-sub")
                        +t(
                            "admin-users-groups.defaults-page-sub",
                            "What everyone who isn't an admin can do. Groups can only add to this, never take away.",
                        )
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +t("admin-users-groups.defaults-failed", "Couldn't load the permissions: {error}", "error" to error)
                    }
                }

                draft == null || saved == null -> {
                    Skeleton { lines = 8 }
                }

                else -> {
                    Notice {
                        kind = NoticeKind.Info
                        +t("admin-users-groups.admins-all", "Admins can always do everything; these switches don't apply to them.")
                    }
                    PermissionsEditor {
                        value = draft
                        template = saved
                        everyone = null
                        onChange = { setDraft(it) }
                        testId = "aug-defaults-editor"
                    }
                    SaveBar {
                        dirty = !PermissionTree.sameSwitches(draft, saved, saved)
                        this.saving = saving
                        onSave = { save() }
                        onDiscard = { setDraft(saved) }
                        extra =
                            Button.create {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Refresh
                                testId = "aug-defaults-builtin"
                                onClick = { restoreBuiltin() }
                                +t("admin-users-groups.builtin", "Use built-in defaults")
                            }
                    }
                }
            }
        }
    }

external interface SaveBarProps : Props {
    var dirty: Boolean
    var saving: Boolean
    var onSave: () -> Unit
    var onDiscard: () -> Unit

    /** More buttons on the left. */
    var extra: react.ReactNode?
}

/** A bar under an editor: unsaved-changes note, Discard and Save. Sticks to the bottom while scrolling. */
val SaveBar =
    FC<SaveBarProps>("AdminSaveBar") { props ->
        div {
            className = cx("admin-users-groups-savebar", "admin-users-groups-savebar--dirty".takeIf { props.dirty })
            props.extra?.let { +it }
            span {
                className = cx("admin-users-groups-savebar-note")
                asDynamic()["aria-live"] = "polite"
                +if (props.dirty) t("admin-users-groups.unsaved", "Unsaved changes") else ""
            }
            span { className = cx("spacer") }
            Button {
                variant = ButtonVariant.Ghost
                size = ButtonSize.Sm
                disabled = !props.dirty || props.saving
                testId = "aug-discard"
                onClick = props.onDiscard
                +t("admin-users-groups.discard", "Discard")
            }
            Button {
                variant = ButtonVariant.Primary
                size = ButtonSize.Sm
                disabled = !props.dirty
                loading = props.saving
                testId = "aug-save"
                onClick = props.onSave
                +t("admin-users-groups.save", "Save")
            }
        }
    }

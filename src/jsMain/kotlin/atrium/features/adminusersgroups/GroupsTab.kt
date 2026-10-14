package atrium.features.adminusersgroups

import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.realtime.RealtimeEvent
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.Group
import atrium.core.server.GroupCreate
import atrium.core.server.Paging
import atrium.core.server.PermissionCatalog
import atrium.core.server.PermissionDefaults
import atrium.core.server.PermissionDefaultsReplace
import atrium.core.server.PermissionDefaultsUpdate
import atrium.core.server.PermissionSet
import atrium.core.server.Server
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
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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
import web.html.ButtonType

/** `?group=default` opens the default permissions instead of a group. */
const val DEFAULTS_ID = "default"

fun groupsPath(groupId: String? = null): String = if (groupId == null) "/admin/groups" else "/admin/groups?group=$groupId"

/** The catalog and the default permissions, which every permissions screen needs. */
data class PermissionContext(
    val catalog: PermissionCatalog,
    val defaults: PermissionDefaults,
) {
    val keys: List<String> get() = Perms.allKeys(catalog)
}

suspend fun loadPermissionContext(): PermissionContext =
    PermissionContext(Server.usersGroups.getPermissionCatalog(), Server.usersGroups.getDefaultPermissions())

/** `settings.changed` for the default permissions (a stored settings section named `permissions`). */
fun isDefaultsChange(e: RealtimeEvent): Boolean = (e.data["section"] as? JsonPrimitive)?.contentOrNull == "permissions"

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
        val (ctx, setCtx) = useState<PermissionContext?>(null)
        val (creating, setCreating) = useState(false)
        val (version, setVersion) = useState(0)
        val tick = useLiveTick(AdminEvents.groups + AdminEvents.SETTINGS_CHANGED)

        useEffect(version, tick) {
            try {
                setGroups(Paging.all { c -> Server.usersGroups.listGroups(cursor = c, limit = 200, sort = "name") })
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
            try {
                setCtx(loadPermissionContext())
            } catch (_: ApiProblem) {
                setCtx(null)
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
                type = "button".unsafeCast<ButtonType>()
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
                        asDynamic()["data-testid"] = "aug-defaults-count"
                        +if (ctx != null) {
                            t(
                                "admin-users-groups.defaults-sub-n",
                                "What everyone can do before groups add more · {on} of {n} on",
                                "on" to Perms.countOn(ctx.defaults.permissions, ctx.keys),
                                "n" to ctx.keys.size,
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
                error != null && groups == null -> {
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
                                    type = "button".unsafeCast<ButtonType>()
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
                                        if (managedExternally(g.source)) {
                                            Tag {
                                                tone = TagTone.Muted
                                                +groupSourceLabel(g.source)
                                            }
                                        }
                                        span {
                                            asDynamic()["data-testid"] = "aug-group-count"
                                            +plural(g.memberCount, "member", "members")
                                        }
                                        val n = g.permissions.count { it.value }
                                        if (n > 0) span { +plural(n, "permission", "permissions") }
                                        val at = Format.epochSeconds(g.updatedAt)
                                        span {
                                            title = Format.dateTime(at)
                                            +t("admin-users-groups.updated", "updated {age}", "age" to Format.age(at))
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
            context = ctx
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
    var context: PermissionContext?
    var onClose: () -> Unit
    var onCreated: (Group) -> Unit
}

private val NewGroupDialog =
    FC<NewGroupDialogProps>("AdminNewGroupDialog") { props ->
        if (props.open) {
            NewGroupBody {
                context = props.context
                onClose = props.onClose
                onCreated = props.onCreated
            }
        }
    }

/** "New group": name, description, first members and permissions in one go (`POST /groups`). */
private val NewGroupBody =
    FC<NewGroupDialogProps>("AdminNewGroupBody") { props ->
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (members, setMembers) = useState<List<DirectoryEntry>>(emptyList())
        val (perms, setPerms) = useState<PermissionSet>(emptyMap())
        val (showPerms, setShowPerms) = useState(false)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (serverError, setServerError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val ctx = props.context

        fun submit() {
            if (saving) return
            if (name.isBlank()) {
                setErrors(mapOf("name" to t("admin-users-groups.group-name-needed", "Give the group a name.")))
                return
            }
            setErrors(emptyMap())
            setSaving(true)
            setServerError(null)
            AppScope.launch {
                try {
                    val granted = perms.filterValues { it }
                    val body =
                        GroupCreate(
                            name = name.trim(),
                            description = description.trim(),
                            permissions = granted.ifEmpty { null },
                            memberIds = members.map { it.id }.ifEmpty { null },
                        )
                    props.onCreated(Server.usersGroups.createGroup(body))
                } catch (e: ApiProblem) {
                    when {
                        e.code == GroupProblems.NAME_TAKEN -> {
                            setErrors(mapOf("name" to t("admin-users-groups.name-taken", "Another group already has this name.")))
                        }

                        e.errors.isNotEmpty() -> {
                            setErrors(e.errors.associate { it.field.substringBefore('[').substringBefore('.') to it.message })
                            setServerError(e.text)
                        }

                        else -> {
                            setServerError(e.text)
                        }
                    }
                    setSaving(false)
                }
            }
        }

        Modal {
            open = true
            wide = true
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
                    error = errors["name"]
                    autoFocus = true
                    autoComplete = "off"
                    inputId = "aug-group-name"
                }
                TextArea {
                    label = t("admin-users-groups.group-description", "Description")
                    value = description
                    onChange = { setDescription(it) }
                    error = errors["description"]
                    rows = 2
                    placeholder = t("admin-users-groups.group-description-placeholder", "Who is in it, what it's for")
                    inputId = "aug-group-description"
                }
            }
            PeoplePicker {
                label = t("admin-users-groups.group-members", "Members")
                hint = t("admin-users-groups.group-members-hint", "Optional. You can add and remove people later.")
                error = errors["memberIds"]
                selected = members
                onChange = { setMembers(it) }
                multiple = true
                inputId = "aug-group-members-search"
                testId = "aug-group-members-picker"
            }
            if (ctx != null) {
                val on = Perms.countOn(perms, ctx.keys)
                div {
                    className = cx("admin-users-groups-disclosure")
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = if (showPerms) IconName.Down else IconName.Right
                        testId = "aug-new-group-perms-toggle"
                        onClick = { setShowPerms(!showPerms) }
                        +t("admin-users-groups.group-perms-n", "Permissions ({n} on)", "n" to on)
                    }
                    span {
                        className = cx("admin-users-groups-muted")
                        +t("admin-users-groups.group-perms-hint", "What members get on top of the default permissions.")
                    }
                }
                if (showPerms) {
                    PermissionsEditor {
                        value = perms
                        catalog = ctx.catalog
                        everyone = ctx.defaults.permissions
                        onChange = { setPerms(it) }
                        testId = "aug-new-group-perms"
                    }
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

/**
 * `?group=default`: the permission set every non-admin starts from (`GET/PATCH/PUT /permissions/defaults` with
 * `If-Match`). "Use built-in defaults" loads the factory values (`?builtIn=true`) into the editor; saving them
 * replaces the stored set (`PUT`), any other save changes only the switched keys (`PATCH`).
 */
private val DefaultPermissionsView =
    FC<Props>("AdminDefaultPermissions") {
        val (ctx, setCtx) = useState<PermissionContext?>(null)
        val (draft, setDraft) = useState<PermissionSet?>(null)
        val (replace, setReplace) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (stale, setStale) = useState(false)
        val (version, setVersion) = useState(0)
        val tick = useLiveTick(listOf(AdminEvents.SETTINGS_CHANGED), ::isDefaultsChange)
        val saved = ctx?.defaults?.permissions
        val dirty = ctx != null && draft != null && (replace || !Perms.same(draft, saved, ctx.keys))

        useEffect(version) {
            try {
                val c = loadPermissionContext()
                setCtx(c)
                setDraft(c.defaults.permissions)
                setReplace(false)
                setStale(false)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }
        // Changed elsewhere: reload at once when nothing is being edited, else offer it.
        useEffect(tick) {
            if (tick == 0) return@useEffect
            if (dirty) setStale(true) else setVersion { it + 1 }
        }

        fun save() {
            val c = ctx ?: return
            val d = draft ?: return
            setSaving(true)
            AppScope.launch {
                try {
                    val next =
                        if (replace) {
                            Server.usersGroups.replaceDefaultPermissions(PermissionDefaultsReplace(d), ifMatch = c.defaults.version)
                        } else {
                            Server.usersGroups.updateDefaultPermissions(
                                PermissionDefaultsUpdate(Perms.patch(saved, d, c.keys)),
                                ifMatch = c.defaults.version,
                            )
                        }
                    setCtx(c.copy(defaults = next))
                    setDraft(next.permissions)
                    setReplace(false)
                    setStale(false)
                    toast(t("admin-users-groups.defaults-saved", "Default permissions saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VERSION_MISMATCH) {
                        toast(
                            t(
                                "admin-users-groups.defaults-conflict",
                                "Someone else changed the default permissions. The latest ones are shown now.",
                            ),
                            ToastKind.Error,
                        )
                        setVersion { it + 1 }
                    } else {
                        toast(e.text, ToastKind.Error)
                    }
                }
                setSaving(false)
            }
        }

        fun builtIn() {
            AppScope.launch {
                try {
                    setDraft(Server.usersGroups.getDefaultPermissions(builtIn = true).permissions)
                    setReplace(true)
                } catch (e: ApiProblem) {
                    toast(e.text, ToastKind.Error)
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
                error != null && ctx == null -> {
                    LoadFailed {
                        message = t("admin-users-groups.defaults-failed", "Couldn't load the permissions: {error}", "error" to error)
                        onRetry = { setVersion { it + 1 } }
                    }
                }

                ctx == null || draft == null -> {
                    Skeleton { lines = 8 }
                }

                else -> {
                    Notice {
                        kind = NoticeKind.Info
                        +t("admin-users-groups.admins-all", "Admins can always do everything; these switches don't apply to them.")
                    }
                    if (stale) {
                        Notice {
                            kind = NoticeKind.Warn
                            +t("admin-users-groups.defaults-stale", "Someone else changed the default permissions. ")
                            button {
                                type = "button".unsafeCast<ButtonType>()
                                className = cx("admin-users-groups-linkbtn")
                                onClick = { setVersion { it + 1 } }
                                +t("admin-users-groups.load-latest", "Load the latest (drops your changes)")
                            }
                        }
                    }
                    p {
                        className = cx("admin-users-groups-muted")
                        asDynamic()["data-testid"] = "aug-defaults-total"
                        +listOfNotNull(
                            t("admin-users-groups.n-of-m", "{on} of {n} on", "on" to Perms.countOn(draft, ctx.keys), "n" to ctx.keys.size),
                            ctx.defaults.updatedAt?.let { at ->
                                val who = ctx.defaults.updatedBy?.name
                                val whenText = Format.dateTime(Format.epochSeconds(at))
                                if (who != null) {
                                    t("admin-users-groups.changed-by", "last changed {when} by {who}", "when" to whenText, "who" to who)
                                } else {
                                    t("admin-users-groups.changed", "last changed {when}", "when" to whenText)
                                }
                            },
                        ).joinToString(" · ")
                    }
                    PermissionsEditor {
                        value = draft
                        catalog = ctx.catalog
                        everyone = null
                        disabled = saving
                        onChange = { setDraft(it) }
                        testId = "aug-defaults-editor"
                    }
                    SaveBar {
                        this.dirty = dirty
                        this.saving = saving
                        note =
                            if (replace) {
                                t("admin-users-groups.builtin-loaded", "Built-in defaults loaded: save to use them")
                            } else {
                                null
                            }
                        onSave = { save() }
                        onDiscard = {
                            setDraft(saved)
                            setReplace(false)
                        }
                        extra =
                            Button.create {
                                variant = ButtonVariant.Ghost
                                size = ButtonSize.Sm
                                icon = IconName.Refresh
                                testId = "aug-defaults-builtin"
                                onClick = { builtIn() }
                                +t("admin-users-groups.builtin", "Reset to built-in defaults")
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

    /** Replaces "Unsaved changes". */
    var note: String?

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
                +if (props.dirty) props.note ?: t("admin-users-groups.unsaved", "Unsaved changes") else ""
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

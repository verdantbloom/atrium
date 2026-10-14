package atrium.features.channels

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.Channel
import atrium.core.server.ChannelMessage
import atrium.core.server.ChannelUpdate
import atrium.core.server.EveryoneAccess
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import atrium.core.ui.toastError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h3
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

/** A person or group with access, in the members editor. */
data class Member(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val name: String,
    val sub: String,
    val level: AccessLevel,
)

/** The members editor's model: what everyone signed in may do, and the grants. */
data class Members(
    val everyone: EveryoneAccess = EveryoneAccess.None,
    val grants: List<Member> = emptyList(),
) {
    fun access(): AccessControl =
        AccessControl(
            everyone,
            grants.map {
                AccessGrant(principalType = it.type, principalId = it.id, level = it.level)
            },
        )

    fun with(m: Member): Members {
        val i = grants.indexOfFirst { it.type == m.type && it.id == m.id }
        return copy(grants = if (i >= 0) grants.toMutableList().also { it[i] = m } else grants + m)
    }

    fun without(
        type: String,
        id: String,
    ): Members = copy(grants = grants.filterNot { it.type == type && it.id == id })

    companion object {
        fun of(access: AccessControl?): Members {
            if (access == null) return Members()
            return Members(
                access.everyone,
                access.grants.map { g ->
                    val name =
                        (g.principal?.get("name") as? JsonPrimitive)?.contentOrNull
                            ?: if (g.principalType == "group") "Unknown group" else "Unknown person"
                    val sub =
                        if (g.principalType == "group") {
                            "Group"
                        } else {
                            (g.principal?.get("email") as? JsonPrimitive)?.contentOrNull ?: ""
                        }
                    Member(g.principalType, g.principalId, name, sub, g.level)
                },
            )
        }
    }
}

external interface ChannelSettingsProps : Props {
    var open: Boolean

    /** `settings` (About) or `members`. */
    var tab: String
    var room: ChannelRoom
    var channel: Channel
    var onClose: () -> Unit
}

/**
 * Channel settings: About (name and description for writers, rule 3; archive and delete for the owner, rules 4 and
 * 18) and Members (the owner shares the channel with everyone, people and groups as members or moderators; others
 * see the owner and their own role).
 */
val ChannelSettingsDialog =
    FC<ChannelSettingsProps>("ChannelsSettings") { props ->
        val (tab, setTab) = useState(props.tab)
        useEffect(props.open, props.tab) { if (props.open) setTab(if (props.tab == "members") "members" else "about") }
        val c = props.channel
        Modal {
            open = props.open
            title = t("channels.settings-title", "#{name}", "name" to c.name)
            onClose = props.onClose
            wide = true
            testId = "channels-settings"
            Tabs {
                items = listOf(TabItem("about", t("channels.about", "About")), TabItem("members", t("channels.members", "Members")))
                selected = tab
                onSelect = { setTab(it) }
                ariaLabel = t("channels.settings", "Channel settings")
                idPrefix = "channels-settings"
            }
            div {
                id = atrium.core.ui.id("channels-settings-panel-$tab")
                role = role("tabpanel")
                asDynamic()["aria-labelledby"] = "channels-settings-tab-$tab"
                className = cx("channels-settings-panel")
                if (tab == "members") {
                    MembersPanel {
                        room = props.room
                        channel = c
                    }
                } else {
                    AboutPanel {
                        room = props.room
                        channel = c
                        onClose = props.onClose
                    }
                }
            }
        }
    }

private external interface PanelProps : Props {
    var room: ChannelRoom
    var channel: Channel
    var onClose: () -> Unit
}

private val AboutPanel =
    FC<PanelProps>("ChannelsAbout") { props ->
        val c = props.channel
        val writer = ChannelsLogic.canWrite(c.myAccess)
        val owner = ChannelsLogic.isOwner(c.myAccess)
        val (name, setName) = useState(c.name)
        val (description, setDescription) = useState(c.description)
        val (nameError, setNameError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (confirm, setConfirm) = useState<String?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(c.id, c.version) {
            setName(c.name)
            setDescription(c.description)
        }

        val dirty = ChannelsLogic.normalizeName(name) != c.name || description != c.description

        fun save() {
            val problem = ChannelsLogic.nameProblem(name)
            if (problem != null) {
                setNameError(problem)
                return
            }
            setSaving(true)
            AppScope.launch {
                try {
                    val updated =
                        Server.channels.updateChannel(
                            c.id,
                            ChannelUpdate(
                                name = name.trim().takeIf { ChannelsLogic.normalizeName(it) != c.name },
                                description = description.takeIf { it != c.description },
                            ),
                            ifMatch = c.version,
                        )
                    props.room.setChannel(updated)
                    toast(t("channels.saved", "Saved"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    when {
                        e.code == "channels.name_taken" -> {
                            setNameError(ChannelsLogic.problemText(e))
                        }

                        e.code == ApiProblem.VERSION_MISMATCH -> {
                            props.room.refreshChannel()
                            toast(t("channels.stale", "Someone changed the channel meanwhile. Check it and save again."), ToastKind.Info)
                        }

                        e.code == ApiProblem.VALIDATION_FAILED && e.fieldError("name") != null -> {
                            setNameError(e.fieldError("name")?.message)
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        fun archive(archived: Boolean) {
            setBusy(true)
            AppScope.launch {
                try {
                    val updated = Server.channels.updateChannel(c.id, ChannelUpdate(archived = archived), ifMatch = c.version)
                    props.room.setChannel(updated)
                    toast(
                        if (archived) t("channels.archived-done", "Channel archived") else t("channels.unarchived", "Channel reopened"),
                        ToastKind.Ok,
                    )
                    props.onClose()
                } catch (e: ApiProblem) {
                    if (e.code == ApiProblem.VERSION_MISMATCH) props.room.refreshChannel()
                    toastError(e)
                } finally {
                    setBusy(false)
                    setConfirm(null)
                }
            }
        }

        fun delete() {
            setBusy(true)
            AppScope.launch {
                try {
                    Server.channels.deleteChannel(c.id)
                    ChannelDirectory.remove(c.id)
                    props.onClose()
                    toast(t("channels.deleted-done", "#{name} was deleted", "name" to c.name), ToastKind.Ok)
                    Nav.go("/channels")
                } catch (e: ApiProblem) {
                    toastError(e)
                } finally {
                    setBusy(false)
                    setConfirm(null)
                }
            }
        }

        div {
            className = cx("channels-form")
            if (writer && !c.archived) {
                TextField {
                    label = t("channels.name", "Name")
                    value = name
                    onChange = {
                        setName(it)
                        setNameError(null)
                    }
                    inputId = "channels-settings-name"
                    error = nameError
                    hint =
                        ChannelsLogic
                            .normalizeName(name)
                            .takeIf {
                                it != name && nameError == null &&
                                    ChannelsLogic.nameProblem(name) == null
                            }?.let {
                                t("channels.name-preview", "It will be #{name}", "name" to it)
                            }
                }
                TextArea {
                    label = t("channels.description", "Description")
                    value = description
                    onChange = { setDescription(it) }
                    rows = 3
                    inputId = "channels-settings-description"
                    error = if (description.length > 1000) t("channels.description-long", "Use at most 1,000 characters.") else null
                }
                div {
                    className = cx("channels-form-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        disabled = !dirty || description.length > 1000
                        testId = "channels-settings-save"
                        onClick = ::save
                        +t("channels.save", "Save")
                    }
                }
            } else {
                div {
                    className = cx("channels-about")
                    p {
                        className = cx("channels-about-desc")
                        +c.description.ifBlank { t("channels.no-description", "No description.") }
                    }
                    if (!writer) {
                        p {
                            className = cx("channels-about-note")
                            +t("channels.writers-only", "Only moderators and the owner can rename the channel or change its description.")
                        }
                    }
                }
            }
            div {
                className = cx("channels-facts")
                span { +t("channels.owner-is", "Owner: {name}", "name" to c.owner.name) }
                span { +t("channels.created", "Created {date}", "date" to Format.shortDate(Format.epochSeconds(c.createdAt))) }
                span { +t("channels.your-role", "Your role: {role}", "role" to ChannelsLogic.roleLabel(c.myAccess)) }
            }
            if (owner) {
                h3 {
                    className = cx("ui-section-label", "channels-danger-label")
                    +t("channels.owner-actions", "Owner actions")
                }
                div {
                    className = cx("channels-danger")
                    div {
                        className = cx("channels-danger-row")
                        div {
                            span {
                                className = cx("channels-danger-title")
                                +if (c.archived) {
                                    t(
                                        "channels.unarchive",
                                        "Reopen the channel",
                                    )
                                } else {
                                    t("channels.archive", "Archive the channel")
                                }
                            }
                            span {
                                className = cx("channels-danger-sub")
                                +if (c.archived) {
                                    t("channels.unarchive-sub", "People can post again.")
                                } else {
                                    t("channels.archive-sub", "It becomes read-only and leaves the sidebar; running model replies stop.")
                                }
                            }
                        }
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Archive
                            testId = "channels-archive"
                            loading = busy && confirm == null
                            onClick = { if (c.archived) archive(false) else setConfirm("archive") }
                            +if (c.archived) t("channels.unarchive-btn", "Reopen") else t("channels.archive-btn", "Archive")
                        }
                    }
                    div {
                        className = cx("channels-danger-row")
                        div {
                            span {
                                className = cx("channels-danger-title")
                                +t("channels.delete-channel", "Delete the channel")
                            }
                            span {
                                className = cx("channels-danger-sub")
                                +t(
                                    "channels.delete-channel-sub",
                                    "Removes every message, reaction and pin for everyone. This can't be undone.",
                                )
                            }
                        }
                        Button {
                            variant = ButtonVariant.Danger
                            icon = IconName.Trash
                            testId = "channels-delete"
                            onClick = { setConfirm("delete") }
                            +t("channels.delete", "Delete")
                        }
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirm != null
            title =
                if (confirm == "delete") {
                    t("channels.delete-q", "Delete #{name}?", "name" to c.name)
                } else {
                    t("channels.archive-q", "Archive #{name}?", "name" to c.name)
                }
            message =
                if (confirm == "delete") {
                    t("channels.delete-q-body", "Every message, reply, reaction and pin is removed for everyone.")
                } else {
                    t("channels.archive-q-body", "Nobody can post, edit or react until you reopen it. Everyone can still read it.")
                }
            confirmLabel = if (confirm == "delete") t("channels.delete", "Delete") else t("channels.archive-btn", "Archive")
            danger = confirm == "delete"
            this.busy = busy
            onConfirm = { if (confirm == "delete") delete() else archive(true) }
            onCancel = { setConfirm(null) }
        }
    }

private val MembersPanel =
    FC<PanelProps>("ChannelsMembers") { props ->
        val c = props.channel
        val owner = ChannelsLogic.isOwner(c.myAccess)
        if (!owner || c.access == null) {
            div {
                className = cx("channels-members-ro")
                asDynamic()["data-testid"] = "channels-members-readonly"
                ul {
                    className = cx("channels-members")
                    li {
                        className = cx("channels-member")
                        Icon { name = IconName.User }
                        span {
                            className = cx("channels-member-name", "truncate")
                            +c.owner.name
                        }
                        span {
                            className = cx("channels-member-role")
                            +t("channels.owner", "Owner")
                        }
                    }
                    // Moderators see who else has access (`access` is null for members).
                    c.access?.let { a ->
                        if (a.everyone != EveryoneAccess.None) {
                            li {
                                className = cx("channels-member")
                                Icon { name = IconName.Globe }
                                span {
                                    className = cx("channels-member-name", "truncate")
                                    +t("channels.everyone", "Everyone signed in")
                                }
                                span {
                                    className = cx("channels-member-role")
                                    +ChannelsLogic.roleLabel(
                                        if (a.everyone ==
                                            EveryoneAccess.Write
                                        ) {
                                            atrium.core.server.MyAccess.Write
                                        } else {
                                            atrium.core.server.MyAccess.Read
                                        },
                                    )
                                }
                            }
                        }
                        for (m in Members.of(a).grants) {
                            li {
                                key = react.Key("${m.type}:${m.id}")
                                className = cx("channels-member")
                                asDynamic()["data-testid"] = "channels-member"
                                Icon { name = if (m.type == "group") IconName.Users else IconName.User }
                                span {
                                    className = cx("channels-member-name", "truncate")
                                    +m.name
                                }
                                span {
                                    className = cx("channels-member-role")
                                    +if (m.level ==
                                        AccessLevel.Write
                                    ) {
                                        t("channels.moderator", "Moderator")
                                    } else {
                                        t("channels.member", "Member")
                                    }
                                }
                            }
                        }
                    }
                }
                p {
                    className = cx("channels-about-note")
                    +t("channels.your-role", "Your role: {role}", "role" to ChannelsLogic.roleLabel(c.myAccess))
                }
                p {
                    className = cx("channels-about-note")
                    +if (c.access == null) {
                        t("channels.members-hidden", "Only the owner and moderators see who is in this channel; only the owner changes it.")
                    } else {
                        t("channels.members-owner-only", "Only the owner changes who is in this channel.")
                    }
                }
            }
            return@FC
        }
        MembersEditor {
            room = props.room
            channel = c
            onClose = {}
        }
    }

/** The owner's members editor (permissions.md §4: `everyone` plus user and group grants, `sharing.*` keys). */
private val MembersEditor =
    FC<PanelProps>("ChannelsMembersEditor") { props ->
        val c = props.channel
        val allowPublic = Auth.can("sharing.channels_public")
        val allowUsers = Auth.can("sharing.channels") && Auth.can("sharing.with_users")
        val allowGroups = Auth.can("sharing.channels") && Auth.can("sharing.with_groups")
        val (state, setState) = useState(Members.of(c.access))
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<Member>?>(null)
        val (searching, setSearching) = useState(false)
        val (saving, setSaving) = useState(false)
        val (errors, setErrors) = useState<Map<Int, String>>(emptyMap())

        useEffect(c.version) { setState(Members.of(c.access)) }

        useEffect(query) {
            val q = query.trim()
            if (q.length < 2) {
                setResults(null)
                return@useEffect
            }
            delay(250)
            setSearching(true)
            val found = mutableListOf<Member>()
            for (kind in listOfNotNull("user".takeIf { allowUsers }, "group".takeIf { allowGroups })) {
                try {
                    Server.usersGroups.searchDirectory(kind, q = q, limit = 8).items.forEach { d ->
                        if (d.id == c.owner.id) return@forEach
                        val sub = if (d.kind == "group") "Group" + (d.memberCount?.let { " · $it" } ?: "") else d.email.orEmpty()
                        found += Member(d.kind, d.id, d.name, sub, AccessLevel.Read)
                    }
                } catch (e: ApiProblem) {
                    if (e.status != 403) toastError(e)
                }
            }
            setResults(found.filterNot { f -> state.grants.any { it.type == f.type && it.id == f.id } })
            setSearching(false)
        }

        fun save() {
            setSaving(true)
            setErrors(emptyMap())
            AppScope.launch {
                try {
                    val updated = Server.channels.updateChannel(c.id, ChannelUpdate(access = state.access()), ifMatch = c.version)
                    props.room.setChannel(updated)
                    toast(t("channels.members-saved", "Members updated"), ToastKind.Ok)
                } catch (e: ApiProblem) {
                    when (e.code) {
                        ApiProblem.VALIDATION_FAILED -> {
                            val grant = Regex("^access\\.grants\\[(\\d+)]")
                            setErrors(
                                e.errors.associate { fe ->
                                    val i =
                                        if (fe.field ==
                                            "access.everyone"
                                        ) {
                                            -1
                                        } else {
                                            grant
                                                .find(fe.field)
                                                ?.groupValues
                                                ?.get(1)
                                                ?.toIntOrNull() ?: -1
                                        }
                                    i to fe.message
                                },
                            )
                        }

                        ApiProblem.VERSION_MISMATCH -> {
                            props.room.refreshChannel()
                            toast(t("channels.stale", "Someone changed the channel meanwhile. Check it and save again."), ToastKind.Info)
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        val dirty =
            state.access() !=
                (c.access ?: AccessControl(EveryoneAccess.None, emptyList())).let { a ->
                    a.copy(grants = a.grants.map { it.copy(principal = null) })
                }

        div {
            className = cx("channels-members-edit")
            asDynamic()["data-testid"] = "channels-members-editor"
            SelectField {
                label = t("channels.everyone", "Everyone signed in")
                value = state.everyone.value
                inputId = "channels-members-everyone"
                options =
                    listOfNotNull(
                        SelectOption(EveryoneAccess.None.value, t("channels.everyone-none", "Can't see the channel (private)")),
                        SelectOption(EveryoneAccess.Read.value, t("channels.everyone-read", "Can read and post")).takeIf {
                            allowPublic ||
                                state.everyone == EveryoneAccess.Read
                        },
                        SelectOption(EveryoneAccess.Write.value, t("channels.everyone-write", "Can read, post and moderate"))
                            .takeIf { allowPublic || state.everyone == EveryoneAccess.Write },
                    )
                disabled = !allowPublic && state.everyone == EveryoneAccess.None
                error = errors[-1]
                hint = if (allowPublic) null else t("channels.no-public", "Your account can't open channels to everyone.")
                onChange = { v -> setState(state.copy(everyone = EveryoneAccess(v))) }
            }
            h3 {
                className = cx("ui-section-label")
                +t("channels.people-groups", "People and groups")
            }
            if (allowUsers || allowGroups) {
                div {
                    className = cx("channels-members-add")
                    TextField {
                        label = t("channels.add-members", "Add people or groups")
                        value = query
                        onChange = { setQuery(it) }
                        type = "search"
                        placeholder = t("channels.add-members-ph", "Search by name or email (2+ letters)")
                        inputId = "channels-members-search"
                    }
                    if (searching) Spinner { small = true }
                    results?.let { list ->
                        if (list.isEmpty()) {
                            p {
                                className = cx("channels-about-note")
                                +t("channels.no-one", "No one matches \"{q}\"", "q" to query.trim())
                            }
                        } else {
                            ul {
                                className = cx("channels-members-results")
                                ariaLabel = t("channels.matches", "Matches")
                                for (r in list) {
                                    li {
                                        key = react.Key("${r.type}:${r.id}")
                                        button {
                                            type = "button".unsafeCast<ButtonType>()
                                            className = cx("channels-members-result")
                                            asDynamic()["data-testid"] = "channels-members-result"
                                            onClick = {
                                                setState(state.with(r))
                                                setQuery("")
                                                setResults(null)
                                            }
                                            Icon { name = if (r.type == "group") IconName.Users else IconName.User }
                                            span {
                                                className = cx("channels-member-name", "truncate")
                                                +r.name
                                            }
                                            span {
                                                className = cx("channels-member-sub", "truncate")
                                                +r.sub
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Notice {
                    kind = NoticeKind.Info
                    +t("channels.cant-add", "Your account can't add people or groups to channels.")
                }
            }
            ul {
                className = cx("channels-members")
                ariaLabel = t("channels.members", "Members")
                li {
                    className = cx("channels-member")
                    Icon { name = IconName.User }
                    span {
                        className = cx("channels-member-name", "truncate")
                        +c.owner.name
                    }
                    span {
                        className = cx("channels-member-role")
                        +t("channels.owner", "Owner")
                    }
                }
                state.grants.forEachIndexed { i, m ->
                    li {
                        key = react.Key("${m.type}:${m.id}")
                        className = cx("channels-member")
                        asDynamic()["data-testid"] = "channels-member"
                        Icon { name = if (m.type == "group") IconName.Users else IconName.User }
                        div {
                            className = cx("channels-member-who")
                            span {
                                className = cx("channels-member-name", "truncate")
                                +m.name
                            }
                            span {
                                className = cx("channels-member-sub", "truncate")
                                +m.sub
                            }
                            errors[i]?.let {
                                span {
                                    className = cx("channels-member-error")
                                    +it
                                }
                            }
                        }
                        div {
                            className = cx("channels-member-level")
                            SelectField {
                                label = t("channels.role-for", "Role of {name}", "name" to m.name)
                                hideLabel = true
                                value = m.level.value
                                inputId = "channels-member-level-$i"
                                options =
                                    listOf(
                                        SelectOption(AccessLevel.Read.value, t("channels.member", "Member")),
                                        SelectOption(AccessLevel.Write.value, t("channels.moderator", "Moderator")),
                                    )
                                onChange = { v -> setState(state.with(m.copy(level = AccessLevel(v)))) }
                            }
                        }
                        IconButton {
                            icon = IconName.Close
                            label = t("channels.remove-member", "Remove {name}", "name" to m.name)
                            size = ButtonSize.Sm
                            testId = "channels-member-remove"
                            onClick = { setState(state.without(m.type, m.id)) }
                        }
                    }
                }
            }
            p {
                className = cx("channels-about-note")
                +t(
                    "channels.roles-help",
                    "Members read, post and react. Moderators also pin, edit or delete any message and rename the channel.",
                )
            }
            div {
                className = cx("channels-form-actions")
                Button {
                    variant = ButtonVariant.Primary
                    loading = saving
                    disabled = !dirty
                    testId = "channels-members-save"
                    onClick = ::save
                    +t("channels.save", "Save")
                }
            }
        }
    }

external interface MessageSheetProps : Props {
    var open: Boolean
    var channel: Channel
    var onClose: () -> Unit
    var onOpen: (ChannelMessage) -> Unit
}

external interface PinsSheetProps : MessageSheetProps {
    var pins: List<ChannelMessage>?
}

/** Pinned messages, newest pin first (rule 14); opening one shows its thread. */
val PinsSheet =
    FC<PinsSheetProps>("ChannelsPins") { props ->
        Modal {
            open = props.open
            title = t("channels.pinned-list", "Pinned messages")
            onClose = props.onClose
            sheet = true
            testId = "channels-pins"
            val pins = props.pins
            when {
                pins == null -> {
                    Skeleton { lines = 3 }
                }

                pins.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Pin
                        title = t("channels.no-pins", "Nothing pinned yet")
                        body = t("channels.no-pins-body", "Moderators can pin important messages from a message's menu.")
                    }
                }

                else -> {
                    ul {
                        className = cx("channels-found")
                        for (m in pins) {
                            li {
                                key = react.Key(m.id)
                                FoundRow {
                                    message = m
                                    meta = m.pinnedBy?.let { t("channels.pinned-by", "Pinned by {name}", "name" to it.name) }
                                    onOpen = props.onOpen
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** Search this channel's messages and replies (rule 20); a result opens its thread. */
val SearchSheet =
    FC<MessageSheetProps>("ChannelsSearch") { props ->
        val (query, setQuery) = useState("")
        val (found, setFound) = useState<List<ChannelMessage>?>(null)
        val (searchError, setError) = useState<String?>(null)
        val q = query.trim().takeIf { it.length >= 2 }

        useEffect(props.open) {
            if (!props.open) {
                setQuery("")
                setFound(null)
            }
        }
        useEffect(q) {
            if (q == null) {
                setFound(null)
                return@useEffect
            }
            delay(250)
            try {
                setFound(Server.channels.listChannelMessages(props.channel.id, q = q, limit = 30).items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }

        Modal {
            open = props.open
            title = t("channels.search-title", "Search #{name}", "name" to props.channel.name)
            onClose = props.onClose
            sheet = true
            testId = "channels-search"
            TextField {
                label = t("channels.search-label", "Search messages")
                value = query
                onChange = { setQuery(it) }
                type = "search"
                autoFocus = true
                inputId = "channels-search-input"
                placeholder = t("channels.search-msg-ph", "Words in messages and replies")
                error = searchError
            }
            when {
                q == null -> {}

                found == null -> {
                    Spinner { small = true }
                }

                found.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Search
                        title = t("channels.search-none", "Nothing matches \"{q}\"", "q" to q)
                    }
                }

                else -> {
                    ul {
                        className = cx("channels-found")
                        asDynamic()["data-testid"] = "channels-search-results"
                        for (m in found) {
                            li {
                                key = react.Key(m.id)
                                FoundRow {
                                    message = m
                                    meta = if (m.parentId != null) t("channels.in-thread", "in a thread") else null
                                    onOpen = props.onOpen
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface FoundRowProps : Props {
    var message: ChannelMessage
    var meta: String?
    var onOpen: (ChannelMessage) -> Unit
}

private val FoundRow =
    FC<FoundRowProps>("ChannelsFoundRow") { props ->
        val m = props.message
        button {
            type = "button".unsafeCast<ButtonType>()
            className = cx("channels-found-row")
            asDynamic()["data-testid"] = "channels-found-row"
            onClick = { props.onOpen(m) }
            span {
                className = cx("channels-found-head")
                span {
                    className = cx("channels-msg-author", "truncate")
                    +m.author.name
                }
                span {
                    className = cx("channels-msg-time")
                    +Format.dateTime(ChannelsLogic.atSeconds(m))
                }
                props.meta?.let {
                    span {
                        className = cx("channels-found-meta")
                        +it
                    }
                }
            }
            span {
                className = cx("channels-found-text")
                +ChannelsLogic.displayText(m).take(280)
            }
        }
    }

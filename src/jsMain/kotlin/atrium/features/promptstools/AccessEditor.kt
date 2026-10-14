package atrium.features.promptstools

import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.EveryoneAccess
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.avatarImage
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

external interface AccessEditorProps : Props {
    var value: AccessValue
    var onChange: (AccessValue) -> Unit
    var rules: SharingRules

    /** Read-only sharing ("can use" only): tool servers (features/tools.md rule 5). */
    var useOnly: Boolean?

    /** Who has access when nothing is shared ("Only you"). */
    var privateText: String

    /** Problems from the last save, per principal key (`group:<id>`), `everyone` or `access`. */
    var errors: Map<String, String>?
}

private val CAN_USE = SelectOption("read", "Can use")
private val CAN_EDIT = SelectOption("write", "Can edit")

/**
 * Who can use (or edit) an item besides its owner: everyone, groups and people. Only the options the user's sharing
 * keys allow are offered; grants someone else made stay as they are until removed.
 */
val AccessEditor =
    FC<AccessEditorProps>("AccessEditor") { props ->
        val value = props.value
        val rules = props.rules
        val useOnly = props.useOnly == true
        val errors = props.errors.orEmpty()
        val (groups, setGroups) = useState<List<DirectoryEntry>?>(null)
        val (groupsError, setGroupsError) = useState<String?>(null)
        val (query, setQuery) = useState("")
        // The last search: the query it answered and the people found.
        val (found, setFound) = useState<Pair<String, List<DirectoryEntry>>?>(null)
        val (searchError, setSearchError) = useState<String?>(null)
        val myId = Auth.me?.id

        useEffect(rules.allowGroups) {
            if (!rules.allowGroups) return@useEffect
            try {
                setGroups(Server.usersGroups.searchDirectory("group", limit = 20).items)
            } catch (e: ApiProblem) {
                setGroups(emptyList())
                setGroupsError(problemText(e, "list groups"))
            }
        }

        useEffect(query) {
            val q = query.trim()
            if (q.length < 2) {
                setFound(null)
                setSearchError(null)
                return@useEffect
            }
            delay(250)
            try {
                setFound(q to Server.usersGroups.searchDirectory("user", q = q, limit = 8).items)
                setSearchError(null)
            } catch (e: ApiProblem) {
                setSearchError(problemText(e, "search people"))
            }
        }

        fieldset {
            className = cx("prompts-tools-access")
            asDynamic()["data-testid"] = "access-editor"
            legend {
                className = cx("prompts-tools-label")
                +"Access"
            }
            if (!rules.canShare) {
                p {
                    className = cx("prompts-tools-hint")
                    +"Sharing is turned off for your account: ${props.privateText.lowercase()} can use it."
                }
            }
            // Everyone: none, can use, can edit. Without the public key only "nobody" (or the stored level) is offered.
            val everyoneOptions =
                buildList {
                    add(SelectOption("none", "Only people listed below"))
                    if (rules.allowPublic || value.everyone == EveryoneAccess.Read) add(SelectOption("read", "Everyone can use it"))
                    if (!useOnly && (rules.allowPublic || value.everyone == EveryoneAccess.Write)) {
                        add(SelectOption("write", "Everyone can edit it"))
                    }
                }
            div {
                className = cx("prompts-tools-access-everyone")
                SelectField {
                    label = "Everyone signed in"
                    inputId = "access-everyone"
                    this.value = value.everyone.value
                    options = everyoneOptions
                    disabled = everyoneOptions.size < 2
                    hint =
                        if (!rules.allowPublic) "Sharing with everyone needs permission from an administrator." else null
                    error = errors["everyone"]
                    onChange = { v -> props.onChange(value.copy(everyone = EveryoneAccess(v))) }
                }
            }
            if (value.everyone == EveryoneAccess.None && value.principals.isEmpty() && rules.canShare) {
                p {
                    className = cx("prompts-tools-hint")
                    +"${props.privateText} can use it until you share it."
                }
            }
            errors["access"]?.let { msg ->
                p {
                    className = cx("prompts-tools-error")
                    +msg
                }
            }
            if (value.principals.isNotEmpty()) {
                ul {
                    className = cx("prompts-tools-access-list")
                    ariaLabel = "Shared with"
                    for (principal in value.principals) {
                        val name = principal.name
                        val error = errors[principal.key]
                        li {
                            key = react.Key(principal.key)
                            className = cx("prompts-tools-access-row", "prompts-tools-access-row--error".takeIf { error != null })
                            asDynamic()["data-testid"] = "access-row"
                            div {
                                className = cx("prompts-tools-access-who")
                                if (principal.isGroup) {
                                    span {
                                        className = cx("prompts-tools-access-icon")
                                        Icon { this.name = IconName.Users }
                                    }
                                } else {
                                    Avatar {
                                        this.name = name
                                        size = AvatarSize.Sm
                                    }
                                }
                                span {
                                    className = cx("prompts-tools-access-name", "truncate")
                                    +name
                                    if (principal.isGroup) {
                                        span {
                                            className = cx("prompts-tools-muted")
                                            +" · group"
                                        }
                                    }
                                }
                                if (useOnly) {
                                    span {
                                        className = cx("prompts-tools-muted", "prompts-tools-access-level")
                                        +"Can use"
                                    }
                                } else {
                                    div {
                                        className = cx("prompts-tools-access-perm")
                                        SelectField {
                                            label = "Access for $name"
                                            hideLabel = true
                                            inputId = "access-level-${principal.type}-${principal.id}"
                                            this.value = principal.level.value
                                            options = listOf(CAN_USE, CAN_EDIT)
                                            onChange = { v -> props.onChange(AccessLogic.setLevel(value, principal, AccessLevel(v))) }
                                        }
                                    }
                                }
                                IconButton {
                                    icon = IconName.Close
                                    label = "Stop sharing with $name"
                                    onClick = { props.onChange(AccessLogic.remove(value, principal)) }
                                }
                            }
                            if (error != null) {
                                p {
                                    className = cx("prompts-tools-error")
                                    +error
                                }
                            }
                        }
                    }
                }
            }
            if (rules.allowGroups || rules.allowUsers) {
                div {
                    className = cx("prompts-tools-access-add")
                    if (rules.allowGroups) {
                        val choices = groups.orEmpty().filter { g -> value.principals.none { it.isGroup && it.id == g.id } }
                        div {
                            className = cx("prompts-tools-access-group")
                            SelectField {
                                label = "Add a group"
                                inputId = "access-add-group"
                                this.value = ""
                                disabled = choices.isEmpty()
                                error = groupsError
                                options =
                                    listOf(
                                        SelectOption(
                                            "",
                                            when {
                                                groups == null -> "Loading groups…"
                                                choices.isEmpty() -> "No groups to add"
                                                else -> "Choose a group"
                                            },
                                        ),
                                    ) + choices.map { SelectOption(it.id, it.name) }
                                onChange = { id ->
                                    val g = choices.firstOrNull { it.id == id }
                                    if (g != null) props.onChange(AccessLogic.add(value, Principal(AccessLogic.GROUP, g.id, g.name)))
                                }
                            }
                        }
                    }
                    if (rules.allowUsers) {
                        div {
                            className = cx("prompts-tools-access-person")
                            TextField {
                                label = "Add a person"
                                type = "search"
                                inputId = "access-add-person"
                                this.value = query
                                placeholder = "Name or email (2 letters or more)"
                                autoComplete = "off"
                                onChange = { setQuery(it) }
                                error = searchError
                            }
                            val current = found?.takeIf { it.first == query.trim() }?.second
                            val shown =
                                current.orEmpty().filter { u -> u.id != myId && value.principals.none { !it.isGroup && it.id == u.id } }
                            if (shown.isNotEmpty()) {
                                ul {
                                    className = cx("prompts-tools-access-results")
                                    ariaLabel = "People found"
                                    for (u in shown) {
                                        li {
                                            key = react.Key(u.id)
                                            button {
                                                type = "button".unsafeCast<web.html.ButtonType>()
                                                className = cx("prompts-tools-access-result")
                                                ariaLabel = "Share with ${u.name}"
                                                onClick = {
                                                    props.onChange(AccessLogic.add(value, Principal(AccessLogic.USER, u.id, u.name)))
                                                    setQuery("")
                                                }
                                                Avatar {
                                                    name = u.name
                                                    imageUrl = avatarImage(u.avatarUrl)
                                                    size = AvatarSize.Sm
                                                }
                                                span {
                                                    className = cx("truncate")
                                                    +u.name
                                                }
                                                u.email?.let { email ->
                                                    span {
                                                        className = cx("prompts-tools-muted", "truncate")
                                                        +email
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (current != null && searchError == null) {
                                p {
                                    className = cx("prompts-tools-hint")
                                    +"No one matches \"${query.trim()}\"."
                                }
                            }
                        }
                    }
                }
            }
        }
    }

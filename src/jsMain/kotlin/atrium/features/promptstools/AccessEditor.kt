package atrium.features.promptstools

import atrium.core.api.ApiError
import atrium.core.ui.Avatar
import atrium.core.ui.AvatarSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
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

    /** Offer "Can edit" per group or person (not for tool servers, which only admins change). */
    var allowEdit: Boolean

    /** Who has access when nothing is shared ("Only you", "Only admins"). */
    var privateText: String
    var readOnly: Boolean?
}

/**
 * Who can use an item: everyone (public), or specific groups and people, each with "Can use" or "Can edit". Only
 * the options the user's permissions allow are offered; a public setting someone else made stays visible.
 */
val AccessEditor =
    FC<AccessEditorProps>("AccessEditor") { props ->
        val value = props.value
        val rules = props.rules
        val readOnly = props.readOnly == true || !rules.canShare
        val (groups, setGroups) = useState<List<ShareGroup>?>(null)
        val (names, setNames) = useState<Map<String, String>>(emptyMap())
        val (query, setQuery) = useState("")
        // The last search: the query it answered and the people found.
        val (found, setFound) = useState<Pair<String, List<OwnerInfo>>?>(null)
        val (searchError, setSearchError) = useState<String?>(null)

        useEffect(rules.allowGroups) {
            if (!rules.allowGroups && value.principals.none { it.isGroup }) return@useEffect
            try {
                setGroups(PeopleApi.groups())
            } catch (e: ApiError) {
                setGroups(emptyList())
            }
        }

        val missing = value.principals.filter { !it.isGroup && it.id !in names }.map { it.id }
        useEffect(missing.joinToString(",")) {
            if (missing.isEmpty()) return@useEffect
            val loaded = missing.associateWith { id -> runCatching { PeopleApi.info(id).name }.getOrNull() ?: "Unknown person" }
            setNames { it + loaded }
        }

        useEffect(query) {
            val q = query.trim()
            if (q.isEmpty()) {
                setFound(null)
                setSearchError(null)
                return@useEffect
            }
            delay(250)
            try {
                setFound(q to PeopleApi.search(q).take(8))
                setSearchError(null)
            } catch (e: ApiError) {
                setSearchError(e.detail)
            }
        }

        fun labelOf(p: Principal): String =
            if (p.isGroup) {
                groups?.firstOrNull { it.id == p.id }?.name ?: "Group"
            } else {
                names[p.id] ?: "…"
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
                    +"Sharing is turned off for your account, so ${props.privateText.lowercase()} can use it."
                }
            }
            if (rules.canShare || value.public) {
                Toggle {
                    label = "Everyone can use it"
                    checked = value.public
                    disabled = readOnly || (!rules.allowPublic && !value.public)
                    onChange = { on -> props.onChange(value.copy(public = on)) }
                }
                if (!rules.allowPublic && rules.canShare) {
                    p {
                        className = cx("prompts-tools-hint")
                        +"Sharing with everyone needs permission from an administrator."
                    }
                }
            }
            if (!value.public && value.principals.isEmpty() && rules.canShare) {
                p {
                    className = cx("prompts-tools-hint")
                    +"${props.privateText} can use it until you share it."
                }
            }
            if (value.principals.isNotEmpty()) {
                ul {
                    className = cx("prompts-tools-access-list")
                    ariaLabel = "Shared with"
                    for (principal in value.principals) {
                        val name = labelOf(principal)
                        li {
                            key = react.Key("${principal.type}:${principal.id}")
                            className = cx("prompts-tools-access-row")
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
                            if (props.allowEdit) {
                                div {
                                    className = cx("prompts-tools-access-perm")
                                    SelectField {
                                        label = "Permission for $name"
                                        hideLabel = true
                                        this.value = if (principal.canEdit) "write" else "read"
                                        disabled = readOnly
                                        options = listOf(SelectOption("read", "Can use"), SelectOption("write", "Can edit"))
                                        onChange = { v -> props.onChange(AccessLogic.setEdit(value, principal, v == "write")) }
                                    }
                                }
                            }
                            if (!readOnly) {
                                IconButton {
                                    icon = IconName.Close
                                    label = "Stop sharing with $name"
                                    onClick = { props.onChange(AccessLogic.remove(value, principal)) }
                                }
                            }
                        }
                    }
                }
            }
            if (!readOnly) {
                div {
                    className = cx("prompts-tools-access-add")
                    if (rules.allowGroups) {
                        val choices = groups.orEmpty().filter { g -> value.principals.none { it.isGroup && it.id == g.id } }
                        div {
                            className = cx("prompts-tools-access-group")
                            SelectField {
                                label = "Add a group"
                                this.value = ""
                                disabled = choices.isEmpty()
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
                                    if (id.isNotEmpty()) props.onChange(AccessLogic.add(value, Principal(AccessLogic.GROUP, id)))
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
                                this.value = query
                                placeholder = "Search by name or email"
                                autoComplete = "off"
                                onChange = { setQuery(it) }
                                error = searchError
                            }
                            val current = found?.takeIf { it.first == query.trim() }?.second
                            val shown = current.orEmpty().filter { u -> value.principals.none { !it.isGroup && it.id == u.id } }
                            if (query.isNotBlank() && shown.isNotEmpty()) {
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
                                                    setNames { it + (u.id to u.name) }
                                                    props.onChange(AccessLogic.add(value, Principal(AccessLogic.USER, u.id)))
                                                    setQuery("")
                                                }
                                                Avatar {
                                                    name = u.name
                                                    size = AvatarSize.Sm
                                                }
                                                span {
                                                    className = cx("truncate")
                                                    +u.name
                                                }
                                                span {
                                                    className = cx("prompts-tools-muted", "truncate")
                                                    +u.email
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (query.isNotBlank() && current != null && current.isEmpty() && searchError == null) {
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

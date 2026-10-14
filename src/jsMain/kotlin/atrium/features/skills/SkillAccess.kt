package atrium.features.skills

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.EveryoneAccess
import atrium.core.server.Server
import atrium.core.server.Skill
import atrium.core.server.SkillUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

external interface SkillAccessEditorProps : Props {
    var skill: Skill
    var onSaved: (Skill) -> Unit
}

private fun everyoneLabel(e: EveryoneAccess): String =
    when (e) {
        EveryoneAccess.Read -> "Everyone can use and read it"
        EveryoneAccess.Write -> "Everyone can edit it"
        else -> "Only people and groups below"
    }

private fun nameOf(
    g: AccessGrant,
    names: Map<String, String>,
): String =
    names[g.principalId]
        ?: (g.principal?.get("name") as? JsonPrimitive)?.content
        ?: g.principalId

/**
 * Who may use the skill (owner only, permissions.md §4): everyone's level and grants to people and groups, saved with
 * `PATCH access` and `If-Match`. Offers only what the caller may give (`sharing.skills`, `sharing.skills_public`,
 * `sharing.with_users`, `sharing.with_groups`); the server checks the same and answers 422 per grant otherwise.
 */
val SkillAccessEditor =
    FC<SkillAccessEditorProps>("SkillAccessEditor") { props ->
        val skill = props.skill
        val stored = skill.access ?: AccessControl(EveryoneAccess.None, emptyList())
        val (everyone, setEveryone) = useState(stored.everyone)
        val (grants, setGrants) = useState(stored.grants)
        val (names, setNames) = useState<Map<String, String>>(emptyMap())
        val (groups, setGroups) = useState<List<DirectoryEntry>>(emptyList())
        val (query, setQuery) = useState("")
        val (people, setPeople) = useState<List<DirectoryEntry>>(emptyList())
        val (busy, setBusy) = useState(false)
        val (failure, setFailure) = useState<String?>(null)
        val canShare = Auth.can(SkillsLogic.PERM_SHARE)
        val canGroups = canShare && Auth.can("sharing.with_groups")
        val canUsers = canShare && Auth.can("sharing.with_users")
        val canPublic = Auth.can(SkillsLogic.PERM_SHARE_PUBLIC)

        useEffect(skill.version) {
            setEveryone(stored.everyone)
            setGrants(stored.grants)
        }
        useEffect(canGroups) {
            if (!canGroups) return@useEffect
            try {
                setGroups(Server.usersGroups.searchDirectory("group", limit = 20).items)
            } catch (_: ApiProblem) {
                setGroups(emptyList())
            }
        }
        useEffect(query) {
            val q = query.trim()
            if (!canUsers || q.length < 2) {
                setPeople(emptyList())
                return@useEffect
            }
            delay(250)
            try {
                setPeople(
                    Server.usersGroups
                        .searchDirectory("user", q = q, limit = 8)
                        .items
                        .filter { it.id != skill.owner.id },
                )
            } catch (_: ApiProblem) {
                setPeople(emptyList())
            }
        }

        fun add(entry: DirectoryEntry) {
            if (grants.any { it.principalId == entry.id }) return
            setNames(names + (entry.id to entry.name))
            setGrants(grants + AccessGrant(entry.kind, entry.id, AccessLevel.Read))
        }

        val dirty =
            everyone != stored.everyone ||
                grants.map { Triple(it.principalType, it.principalId, it.level) } !=
                stored.grants.map { Triple(it.principalType, it.principalId, it.level) }

        fun save() {
            if (busy) return
            setBusy(true)
            setFailure(null)
            AppScope.launch {
                try {
                    val access = AccessControl(everyone, grants.map { AccessGrant(it.principalType, it.principalId, it.level) })
                    val saved = Server.skills.updateSkill(skill.id, SkillUpdate(access = access), ifMatch = skill.version)
                    toast("Sharing saved", ToastKind.Ok)
                    props.onSaved(saved)
                } catch (e: ApiProblem) {
                    setFailure(SkillsLogic.saveErrorText(e))
                } finally {
                    setBusy(false)
                }
            }
        }

        div {
            className = cx("ui-card", "skills-access")
            asDynamic()["data-testid"] = "skill-access"
            SelectField {
                label = "Everyone"
                value = everyone.value
                options = SkillsLogic.everyoneOptions(canPublic, stored.everyone).map { SelectOption(it.value, everyoneLabel(it)) }
                onChange = { setEveryone(EveryoneAccess(it)) }
                hint = if (canPublic) null else "Sharing with everyone needs an admin's permission."
                inputId = "skill-access-everyone"
            }
            if (grants.isEmpty()) {
                p {
                    className = cx("skills-hint")
                    +"Not shared with any person or group."
                }
            } else {
                ul {
                    className = cx("skills-access-list")
                    ariaLabel = "People and groups"
                    for (g in grants) {
                        val name = nameOf(g, names)
                        li {
                            key = react.Key(g.principalId)
                            className = cx("skills-access-row")
                            asDynamic()["data-testid"] = "skill-access-grant"
                            span {
                                className = cx("skills-access-name")
                                +name
                                span {
                                    className = cx("skills-hint")
                                    +(if (g.principalType == "group") " · group" else " · person")
                                }
                            }
                            div {
                                className = cx("skills-access-level")
                                SelectField {
                                    label = "Access for $name"
                                    hideLabel = true
                                    value = g.level.value
                                    options = listOf(SelectOption("read", "Can use"), SelectOption("write", "Can edit"))
                                    onChange =
                                        { v ->
                                            setGrants(
                                                grants.map {
                                                    if (it.principalId ==
                                                        g.principalId
                                                    ) {
                                                        it.copy(level = AccessLevel(v))
                                                    } else {
                                                        it
                                                    }
                                                },
                                            )
                                        }
                                }
                            }
                            IconButton {
                                icon = IconName.Close
                                label = "Remove $name"
                                size = ButtonSize.Sm
                                onClick = { setGrants(grants.filterNot { it.principalId == g.principalId }) }
                            }
                        }
                    }
                }
            }
            if (canGroups || canUsers) {
                div {
                    className = cx("skills-access-add")
                    if (canGroups) {
                        SelectField {
                            label = "Add a group"
                            value = ""
                            options =
                                listOf(SelectOption("", if (groups.isEmpty()) "No groups to add" else "Choose a group…")) +
                                groups.filter { gr -> grants.none { it.principalId == gr.id } }.map { SelectOption(it.id, it.name) }
                            onChange = { id -> groups.firstOrNull { it.id == id }?.let { add(it) } }
                            inputId = "skill-access-group"
                        }
                    }
                    if (canUsers) {
                        div {
                            className = cx("skills-access-person")
                            TextField {
                                label = "Add a person"
                                value = query
                                onChange = { setQuery(it) }
                                placeholder = "Name or email"
                                autoComplete = "off"
                                inputId = "skill-access-person"
                            }
                            if (people.isNotEmpty()) {
                                ul {
                                    className = cx("skills-access-results")
                                    ariaLabel = "People found"
                                    for (u in people) {
                                        li {
                                            key = react.Key(u.id)
                                            button {
                                                type = "button".unsafeCast<ButtonType>()
                                                className = cx("skills-access-result")
                                                onClick = {
                                                    add(u)
                                                    setQuery("")
                                                }
                                                +u.name
                                                u.email?.let {
                                                    span {
                                                        className = cx("skills-hint")
                                                        +" $it"
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            failure?.let {
                Notice {
                    kind = NoticeKind.Error
                    +it
                }
            }
            div {
                className = cx("skills-actions")
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    disabled = !dirty
                    loading = busy
                    testId = "skill-access-save"
                    onClick = { save() }
                    +"Save sharing"
                }
                if (dirty) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        onClick = {
                            setEveryone(stored.everyone)
                            setGrants(stored.grants)
                        }
                        +"Undo"
                    }
                }
            }
        }
    }

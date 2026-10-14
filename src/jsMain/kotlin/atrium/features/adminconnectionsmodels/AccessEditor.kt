package atrium.features.adminconnectionsmodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.Server
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.TextField
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

internal external interface AccessEditorProps : Props {
    var value: AccessDraft
    var onChange: (AccessDraft) -> Unit

    /** Base models may follow the models settings' default access (`admins` or `everyone`); null for arena models. */
    var defaultAccess: String?

    /** Test-id prefix (several editors may be on one page). */
    var idPrefix: String
}

/**
 * "Who can use it": the default access (base models), everyone signed in, or admins plus the people and groups
 * found in the directory (`GET /directory`). Base and arena models take read grants only.
 */
internal val AccessEditor =
    FC<AccessEditorProps>("AdminModelsAccess") { props ->
        val v = props.value
        val (query, setQuery) = useState("")
        val (hits, setHits) = useState<List<DirectoryEntry>>(emptyList())
        val (searching, setSearching) = useState(false)
        val (searchError, setSearchError) = useState<String?>(null)
        val q = query.trim()
        val pre = props.idPrefix

        useEffect(q) {
            // The directory needs at least 2 characters (shorter is a 400).
            if (q.length < 2) {
                setHits(emptyList())
                setSearching(false)
                return@useEffect
            }
            setSearching(true)
            delay(250)
            try {
                val found =
                    coroutineScope {
                        val groups = async { Server.usersGroups.searchDirectory("group", q = q, limit = 10).items }
                        val users = async { Server.usersGroups.searchDirectory("user", q = q, limit = 10).items }
                        groups.await() + users.await()
                    }
                setHits(found)
                setSearchError(null)
            } catch (e: ApiProblem) {
                setHits(emptyList())
                setSearchError(problemText(e))
            }
            setSearching(false)
        }

        val listed = v.grants.map { it.type to it.id }.toSet()
        val candidates = hits.filter { (it.kind to it.id) !in listed }.take(10)

        fieldset {
            className = cx("$P-access")
            asDynamic()["data-testid"] = "$pre-access"
            legend {
                className = cx("ui-field-label")
                +t("$P.access.title", "Who can use it")
            }
            props.defaultAccess?.let { def ->
                div {
                    className = cx("$P-field-switch")
                    asDynamic()["data-testid"] = "$pre-access-inherit"
                    Toggle {
                        label = t("$P.access.inherit", "Use the default access")
                        checked = v.inherit
                        onChange = { on -> props.onChange(v.copy(inherit = on)) }
                    }
                    p {
                        className = cx("$P-hint")
                        +(
                            if (def == "everyone") {
                                t("$P.access.default-everyone", "The default (Models › Defaults) lets everyone signed in use models.")
                            } else {
                                t("$P.access.default-admins", "The default (Models › Defaults) lets only admins use models.")
                            }
                        )
                    }
                }
            }
            if (props.defaultAccess == null || !v.inherit) {
                div {
                    className = cx("$P-field-switch")
                    asDynamic()["data-testid"] = "$pre-access-everyone"
                    Toggle {
                        label = t("$P.access.everyone", "Everyone signed in")
                        checked = v.everyone
                        onChange = { on -> props.onChange(v.copy(everyone = on)) }
                    }
                    p {
                        className = cx("$P-hint")
                        +(
                            if (v.everyone) {
                                t("$P.access.everyone-on", "Every user can pick this model.")
                            } else {
                                t("$P.access.everyone-off", "Only admins and the groups and people below can pick it.")
                            }
                        )
                    }
                }
                if (!v.everyone) {
                    if (v.grants.isEmpty()) {
                        p {
                            className = cx("$P-hint")
                            +t("$P.access.nobody", "Nobody added yet.")
                        }
                    } else {
                        ul {
                            className = cx("$P-access-list")
                            asDynamic()["data-testid"] = "$pre-access-list"
                            for (g in v.grants) {
                                li {
                                    key = react.Key("${g.type}:${g.id}")
                                    className = cx("$P-access-row")
                                    asDynamic()["data-principal"] = "${g.type}:${g.id}"
                                    Icon { name = if (g.type == "group") IconName.Users else IconName.User }
                                    span {
                                        className = cx("$P-access-name", "truncate")
                                        +g.name
                                    }
                                    span {
                                        className = cx("$P-hint", "truncate")
                                        +g.sub
                                    }
                                    IconButton {
                                        icon = IconName.Close
                                        label = t("$P.access.remove", "Remove {name}", "name" to g.name)
                                        size = ButtonSize.Sm
                                        onClick = { props.onChange(v.copy(grants = v.grants - g)) }
                                    }
                                }
                            }
                        }
                    }
                    TextField {
                        label = t("$P.access.add", "Add groups or people")
                        type = "search"
                        value = query
                        inputId = "$pre-access-search"
                        autoComplete = "off"
                        placeholder = t("$P.access.add-placeholder", "Search by name or email…")
                        hint = if (q.length == 1) t("$P.access.more", "Type at least 2 characters.") else null
                        onChange = { setQuery(it) }
                    }
                    if (q.length >= 2 && !searching) {
                        when {
                            searchError != null -> {
                                p {
                                    className = cx("$P-hint")
                                    +searchError
                                }
                            }

                            candidates.isEmpty() -> {
                                p {
                                    className = cx("$P-hint")
                                    +t("$P.access.no-match", "No group or person matches “{q}”.", "q" to q)
                                }
                            }

                            else -> {
                                ul {
                                    className = cx("$P-access-results")
                                    asDynamic()["data-testid"] = "$pre-access-results"
                                    for (e in candidates) {
                                        val sub =
                                            if (e.kind == "group") {
                                                e.memberCount?.let { if (it == 1) "1 member" else "$it members" } ?: "Group"
                                            } else {
                                                e.email ?: ""
                                            }
                                        li {
                                            key = react.Key("${e.kind}:${e.id}")
                                            className = cx("$P-access-row")
                                            Icon { name = if (e.kind == "group") IconName.Users else IconName.User }
                                            span {
                                                className = cx("$P-access-name", "truncate")
                                                +e.name
                                            }
                                            sub.takeIf { it.isNotBlank() }?.let {
                                                span {
                                                    className = cx("$P-hint", "truncate")
                                                    +it
                                                }
                                            }
                                            Button {
                                                variant = ButtonVariant.Secondary
                                                size = ButtonSize.Sm
                                                icon = IconName.Plus
                                                ariaLabel = t("$P.access.add-one", "Add {name}", "name" to e.name)
                                                testId = "$pre-access-add"
                                                onClick = {
                                                    props.onChange(v.copy(grants = v.grants + GrantRow(e.kind, e.id, e.name, sub)))
                                                    setQuery("")
                                                }
                                                +t("$P.add", "Add")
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

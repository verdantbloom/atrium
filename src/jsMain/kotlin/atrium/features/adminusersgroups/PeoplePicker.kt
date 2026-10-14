package atrium.features.adminusersgroups

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.DirectoryEntry
import atrium.core.server.Server
import atrium.core.ui.Avatar
import atrium.core.ui.Chip
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.delay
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

external interface PeoplePickerProps : Props {
    var label: String
    var hint: String?
    var error: String?

    /** Who is picked. */
    var selected: List<DirectoryEntry>
    var onChange: (List<DirectoryEntry>) -> Unit

    /** Pick one person (picking another replaces them) or several. */
    var multiple: Boolean

    /** Ids never offered (the person being deleted). */
    var exclude: Set<String>?
    var inputId: String
    var testId: String?
}

/**
 * Find active people by name or email (`GET /directory?kind=user`: the first 20 by name, or those whose name, a word
 * of it, or email starts with the search) and pick one or several. Picked people show as chips.
 */
val PeoplePicker =
    FC<PeoplePickerProps>("AdminPeoplePicker") { props ->
        val (text, setText) = useState("")
        val (results, setResults) = useState<List<DirectoryEntry>?>(null)
        val (error, setError) = useState<String?>(null)
        val q = UserPaging.query(text)
        useEffect(q) {
            if (q != null) delay(200)
            try {
                setResults(Server.usersGroups.searchDirectory("user", q = q, limit = 20).items)
                setError(null)
            } catch (e: ApiProblem) {
                setError(e.text)
            }
        }
        val picked = props.selected.map { it.id }.toSet()
        val excluded = props.exclude.orEmpty()
        val offered = results.orEmpty().filter { it.id !in excluded && it.id !in picked }

        div {
            className = cx("admin-users-groups-picker")
            props.testId?.let { asDynamic()["data-testid"] = it }
            TextField {
                label = props.label
                type = "search"
                value = text
                onChange = { setText(it) }
                placeholder = t("admin-users-groups.picker-placeholder", "Type a name or email…")
                hint = props.hint
                this.error = props.error ?: error
                autoComplete = "off"
                inputId = props.inputId
            }
            if (props.selected.isNotEmpty()) {
                div {
                    className = cx("admin-users-groups-picked")
                    asDynamic()["data-testid"] = "aug-picked"
                    for (p in props.selected) {
                        Chip {
                            key = react.Key(p.id)
                            label = p.name
                            small = true
                            onRemove = { props.onChange(props.selected.filter { it.id != p.id }) }
                        }
                    }
                }
            }
            if (results != null && offered.isEmpty()) {
                p {
                    className = cx("admin-users-groups-picker-none")
                    +if (q == null) {
                        t("admin-users-groups.picker-nobody", "Nobody else to pick.")
                    } else {
                        t("admin-users-groups.picker-no-match", "Nobody matches “{q}”.", "q" to text.trim())
                    }
                }
            } else if (offered.isNotEmpty()) {
                ul {
                    className = cx("admin-users-groups-picker-list")
                    ariaLabel = t("admin-users-groups.picker-results", "People found")
                    for (p in offered.take(8)) {
                        li {
                            key = react.Key(p.id)
                            button {
                                type = "button".unsafeCast<ButtonType>()
                                className = cx("admin-users-groups-picker-row")
                                asDynamic()["data-testid"] = "aug-pick"
                                asDynamic()["data-email"] = p.email ?: ""
                                ariaLabel =
                                    t("admin-users-groups.pick", "Pick {name}", "name" to (p.name + (p.email?.let { " ($it)" } ?: "")))
                                onClick = {
                                    props.onChange(if (props.multiple) props.selected + p else listOf(p))
                                    setText("")
                                }
                                Avatar {
                                    name = p.name
                                    imageUrl = p.avatarUrl
                                }
                                span {
                                    className = cx("admin-users-groups-who")
                                    span {
                                        className = cx("admin-users-groups-name")
                                        +p.name
                                    }
                                    p.email?.let {
                                        span {
                                            className = cx("admin-users-groups-email")
                                            +it
                                        }
                                    }
                                }
                                Icon { name = IconName.Plus }
                            }
                        }
                    }
                }
            }
        }
    }

package atrium.features.promptstools

import atrium.core.nav.Link
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.server.UserRole
import atrium.core.session.Auth
import atrium.core.ui.Chip
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.TextField
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useState

/** Who may do what on these pages (permissions.md §3; features/tools.md rule 3). */
object Rights {
    fun isAdmin(me: Me?): Boolean = me?.role == UserRole.Admin

    private fun can(
        me: Me?,
        key: String,
    ): Boolean = isAdmin(me) || me?.permissions?.get(key) == true

    private fun feature(
        me: Me?,
        name: String,
    ): Boolean = me?.features?.get(name) == true

    /** Create prompts (`workspace.prompts`). */
    fun createPrompts(me: Me?): Boolean = can(me, "workspace.prompts")

    /** Import prompts: creating them too (`workspace.prompts` and `workspace.prompts_import`). */
    fun importPrompts(me: Me?): Boolean = createPrompts(me) && can(me, "workspace.prompts_import")

    fun exportPrompts(me: Me?): Boolean = can(me, "workspace.prompts_export")

    /** Add tool servers: admins, or the feature `personal_tool_servers` with both keys. */
    fun createToolServers(me: Me?): Boolean =
        isAdmin(me) ||
            (
                feature(me, "personal_tool_servers") && can(me, "workspace.tools") &&
                    can(me, "features.personal_tool_servers")
            )

    fun importToolServers(me: Me?): Boolean = createToolServers(me) && can(me, "workspace.tools_import")

    fun exportToolServers(me: Me?): Boolean = can(me, "workspace.tools_export")

    /** The signed-in user (for code outside components). */
    val me: Me? get() = Auth.me
}

/** Server field problems as `field → message` (the first one per field), messages starting with a capital. */
fun ApiProblem.fieldMessages(): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (e in errors) if (e.field !in out) out[e.field] = e.message.replaceFirstChar { it.uppercase() }
    return out
}

/** A message for problems the page doesn't handle specially. */
fun problemText(
    e: ApiProblem,
    action: String,
): String =
    when {
        e.isNetwork -> e.text

        e.code == ApiProblem.PERMISSION_DENIED -> "You don't have permission to $action${e.permission?.let { " ($it)" } ?: ""}."

        e.code == ApiProblem.FEATURE_DISABLED -> "This is turned off on this server${e.feature?.let { " ($it)" } ?: ""}."

        e.code == ApiProblem.FORBIDDEN -> e.detail?.takeIf { it.isNotBlank() } ?: "You aren't allowed to $action."

        e.isNotFound -> "It's gone, or it isn't shared with you anymore."

        e.code == ApiProblem.PAYLOAD_TOO_LARGE -> "The file is too large${e.limitBytes?.let {
            " (the limit is ${it / (1024 * 1024)} MiB)"
        } ?: ""}."

        else -> e.text
    }

external interface BackLinkProps : Props {
    var to: String
    var label: String
}

/** "← Prompts" above an editor. */
val BackLink =
    FC<BackLinkProps>("BackLink") { props ->
        Link {
            to = props.to
            className = cx("prompts-tools-back")
            Icon { name = IconName.ArrowLeft }
            +props.label
        }
    }

external interface TagEditorProps : Props {
    var tags: List<String>
    var onChange: (List<String>) -> Unit
    var disabled: Boolean?
    var error: String?
}

/** Tags as removable chips plus an input: Enter or a comma adds what was typed. */
val TagEditor =
    FC<TagEditorProps>("TagEditor") { props ->
        val (input, setInput) = useState("")

        fun commit(text: String) {
            if (text.isBlank()) return
            props.onChange(TagLogic.add(props.tags, text))
            setInput("")
        }
        div {
            className = cx("prompts-tools-tags")
            onKeyDown = { e ->
                if (e.key == "Enter" && (e.target.asDynamic().tagName as? String) == "INPUT") {
                    e.preventDefault()
                    commit(input)
                }
            }
            onBlur = { e -> if ((e.target.asDynamic().tagName as? String) == "INPUT") commit(input) }
            if (props.disabled == true) {
                span {
                    className = cx("prompts-tools-label")
                    +"Tags"
                }
                if (props.tags.isEmpty()) {
                    span {
                        className = cx("prompts-tools-hint")
                        +"No tags"
                    }
                }
            } else {
                TextField {
                    label = "Tags"
                    value = input
                    inputId = "prompt-tags"
                    placeholder = "Add tags, separated by commas"
                    hint = "Press Enter to add."
                    error = props.error
                    autoComplete = "off"
                    onChange = { v -> if (v.endsWith(",")) commit(v) else setInput(v) }
                }
            }
            if (props.tags.isNotEmpty()) {
                ul {
                    className = cx("prompts-tools-chiplist")
                    ariaLabel = "Tags"
                    for (t in props.tags) {
                        li {
                            key = react.Key(t)
                            Chip {
                                label = t
                                small = true
                                icon = IconName.Tag
                                if (props.disabled != true) onRemove = { props.onChange(props.tags - t) }
                            }
                        }
                    }
                }
            }
        }
    }

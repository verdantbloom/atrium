package atrium.features.promptstools

import atrium.core.api.SessionUser
import atrium.core.nav.Link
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
import react.useEffect
import react.useState

/** Who may create items of a kind: admins, or `workspace.<kind>` / `workspace.<kind>_import`. */
fun canCreate(
    user: SessionUser,
    kind: String,
): Boolean = user.isAdmin || user.can("workspace", kind) || user.can("workspace", "${kind}_import")

/** "by Robin" for items someone else owns, else null. */
fun ownerNote(
    user: SessionUser,
    ownerId: String,
    owner: OwnerInfo?,
): String? = if (ownerId == user.id) null else "by ${owner?.name?.takeIf { it.isNotBlank() } ?: "someone else"}"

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
                    placeholder = "Add tags, separated by commas"
                    hint = "Press Enter to add."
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

/**
 * The owner's name for an item someone else owns. The by-id reads answer `user: null`, so it's looked up
 * (`GET /api/v1/users/{id}/info`); null for the user's own items.
 */
fun useOwnerName(
    user: SessionUser,
    ownerId: String?,
    known: OwnerInfo?,
): String? {
    val (name, setName) = useState<String?>(null)
    useEffect(ownerId) {
        if (ownerId == null || ownerId == user.id || known?.name?.isNotBlank() == true) return@useEffect
        setName(runCatching { PeopleApi.info(ownerId).name }.getOrNull())
    }
    return when {
        ownerId == null || ownerId == user.id -> null
        known?.name?.isNotBlank() == true -> known.name
        else -> name
    }
}

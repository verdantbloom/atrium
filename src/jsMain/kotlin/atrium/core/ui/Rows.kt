package atrium.core.ui

import atrium.core.format.Format
import atrium.core.nav.Link
import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.span
import react.useState
import web.html.ButtonType

external interface ListRowProps : PropsWithChildren {
    var label: String
    var icon: IconName?

    /** A second line under the label. */
    var sub: String?

    /** Right-aligned small text (age, count). */
    var meta: String?

    /** In-app link target; otherwise the row is a button calling [onClick]. */
    var href: String?
    var onClick: (() -> Unit)?
    var active: Boolean?
    var testId: String?
    var title: String?
    var extraClass: String?
}

/** A clickable row (sidebar entries, lists). Children are rendered at the end (actions, badges). */
val ListRow =
    FC<ListRowProps>("ListRow") { props ->
        val content: react.ChildrenBuilder.() -> Unit = {
            props.icon?.let { Icon { name = it } }
            span {
                className = cx("ui-list-row-text")
                +props.label
                props.sub?.let {
                    span {
                        className = cx("ui-list-row-sub")
                        +it
                    }
                }
            }
            props.meta?.let {
                span {
                    className = cx("ui-list-row-meta")
                    +it
                }
            }
            +props.children
        }
        val href = props.href
        if (href != null) {
            Link {
                to = href
                className = cx("ui-list-row", props.extraClass)
                current = props.active == true
                title = props.title
                onNavigate = props.onClick
                testId = props.testId
                content()
            }
        } else {
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("ui-list-row", props.extraClass)
                if (props.active == true) asDynamic()["data-active"] = "true"
                props.title?.let { title = it }
                props.testId?.let { asDynamic()["data-testid"] = it }
                onClick = { props.onClick?.invoke() }
                content()
            }
        }
    }

enum class AvatarSize(
    val css: String?,
) {
    Sm("ui-avatar--sm"),
    Md(null),
    Lg("ui-avatar--lg"),
}

external interface AvatarProps : Props {
    var name: String
    var imageUrl: String?
    var size: AvatarSize?
}

/**
 * The image URL to show for a stored `profile_image_url`, or null for the default picture (`/user.png`, empty), so the
 * avatar shows initials instead.
 */
fun avatarImage(stored: String?): String? = stored?.takeIf { it.isNotBlank() && !it.endsWith("/user.png") }

/** A round avatar: the image when it loads, else the initials. Decorative (the name is shown next to it). */
val Avatar =
    FC<AvatarProps>("Avatar") { props ->
        val (failed, setFailed) = useState(false)
        span {
            className = cx("ui-avatar", props.size?.css)
            ariaHidden = true
            val url = props.imageUrl
            if (url != null && !failed) {
                img {
                    src = url
                    alt = ""
                    onError = { setFailed(true) }
                }
            } else {
                +Format.initials(props.name)
            }
        }
    }

package atrium.features.workspacemodels

import atrium.core.server.Http
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState

external interface ModelAvatarProps : Props {
    /** The model's `iconUrl` (relative, with a version parameter), or a preview URL; null draws the default. */
    var src: String?
    var large: Boolean?
}

/** A model's square icon, or a bot glyph when it has none. Decorative (the name is next to it). */
val ModelAvatar =
    FC<ModelAvatarProps>("ModelAvatar") { props ->
        val (broken, setBroken) = useState(false)
        useEffect(props.src) { setBroken(false) }
        val url = props.src?.takeIf { !broken }
        span {
            className = cx("workspace-models-avatar", "workspace-models-avatar--lg".takeIf { props.large == true })
            ariaHidden = true
            asDynamic()["data-testid"] = "workspace-models-avatar"
            if (url != null) {
                img {
                    src = if (url.startsWith("/")) Http.baseUrl + url else url
                    alt = ""
                    onError = { setBroken(true) }
                }
            } else {
                Icon {
                    name = IconName.Bot
                    size = if (props.large == true) 28 else 18
                }
            }
        }
    }

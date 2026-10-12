package atrium.features.workspacemodels

import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStoreSelect
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.span
import react.useEffect

/**
 * Model pictures (`data:` URLs as stored), by `id@updated_at` (a new version after every save). `null` = the model
 * has no picture. The list endpoint leaves pictures out, so each row reads its record once.
 */
object ModelPictures : Store<Map<String, String?>>(emptyMap()) {
    private val pending = mutableSetOf<String>()

    fun key(
        id: String,
        version: Long?,
    ): String = "$id@${version ?: 0}"

    fun ensure(
        id: String,
        version: Long?,
    ) {
        val k = key(id, version)
        if (k in value || k in pending) return
        pending += k
        AppScope.launch {
            val url = runCatching { WorkspaceModelsApi.picture(id) }.getOrNull()
            pending -= k
            update { it + (k to url) }
        }
    }
}

external interface ModelAvatarProps : Props {
    var modelId: String
    var version: Long?

    /** Show this picture instead of the stored one (the editor's unsaved choice); "" = none. */
    var src: String?
    var large: Boolean?
}

/** A model's square picture, or a bot glyph when it has none. Decorative (the name is next to it). */
val ModelAvatar =
    FC<ModelAvatarProps>("ModelAvatar") { props ->
        val key = ModelPictures.key(props.modelId, props.version)
        val stored = useStoreSelect(ModelPictures) { it[key] }
        useEffect(key, props.src) {
            if (props.src == null) ModelPictures.ensure(props.modelId, props.version)
        }
        val url = props.src?.ifEmpty { null } ?: stored.takeIf { props.src == null }
        span {
            className = cx("workspace-models-avatar", "workspace-models-avatar--lg".takeIf { props.large == true })
            ariaHidden = true
            if (url != null) {
                img {
                    src = url
                    alt = ""
                }
            } else {
                Icon {
                    name = IconName.Bot
                    size = if (props.large == true) 28 else 18
                }
            }
        }
    }

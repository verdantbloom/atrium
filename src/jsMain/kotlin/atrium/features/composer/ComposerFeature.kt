package atrium.features.composer

import atrium.app.Feature
import atrium.app.RouteProps
import atrium.app.TopBarItem
import atrium.core.api.SessionUser
import atrium.core.seams.ComposerComponent
import atrium.core.state.AppScope
import kotlinx.coroutines.launch
import react.FC

/**
 * Feature `composer`: the message composer (input, attachments, `/` prompts, `#` knowledge, feature toggles,
 * extension slots), the chat's model picker and the temporary-chat switch. Implements the Composer seam.
 */
object ComposerFeature : Feature {
    override val id = "composer"

    override val composer: ComposerComponent = Composer

    override val modelPicker: FC<RouteProps> = ModelPicker

    override val topBarItems =
        listOf(TopBarItem("composer.temporary", TemporaryToggle, showOn = { it.path == "/" }, order = 10))

    override fun onSessionStart(user: SessionUser) {
        RecentModels.load()
        AppScope.launch { ComposerPrefs.load() }
        AppScope.launch { ToolCache.refresh() }
    }

    override fun onSessionEnd() {
        ComposerPrefs.reset()
        RecentModels.set(emptyList())
        PromptCache.clear()
        FileCache.clear()
        ToolCache.clear()
        UploadProgress.set(emptyMap())
    }
}

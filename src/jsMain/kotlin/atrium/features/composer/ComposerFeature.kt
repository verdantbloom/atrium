package atrium.features.composer

import atrium.app.Feature
import atrium.app.RouteProps
import atrium.core.api.SessionUser
import atrium.core.seams.ComposerComponent
import atrium.core.state.AppScope
import kotlinx.coroutines.launch
import react.FC

/**
 * Feature `composer`: the message composer (input, attachments, `/` prompts, `#` knowledge, feature toggles,
 * extension slots) and the chat's model picker. (The temporary-chat switch is chat-thread's.) Implements the Composer seam.
 */
object ComposerFeature : Feature {
    override val id = "composer"

    override val composer: ComposerComponent = Composer

    override val modelPicker: FC<RouteProps> = ModelPicker

    override fun onSessionStart(user: SessionUser) {
        RecentModels.load()
        ComposerPrefs.start()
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

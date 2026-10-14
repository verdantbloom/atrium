package atrium.features.composer

import atrium.app.Feature
import atrium.app.RouteProps
import atrium.core.conversation.ComposerView
import atrium.core.server.Me
import react.FC

/**
 * Feature `composer`: the message composer (input, attachments with upload progress, `/` prompts, `#` knowledge,
 * files and web pages, "Search the web" and "Run code" switches, tools, extension slots) and the chat's model picker.
 * (The temporary-chat switch is chat-thread's.) Implements the `ComposerView` seam and the top bar's model picker.
 */
object ComposerFeature : Feature {
    override val id = "composer"
    override val usesServerApi = true

    override val composerView: ComposerView = Composer

    override val modelPicker: FC<RouteProps> = ModelPicker

    override fun onSignedIn(me: Me) {
        RecentModels.load()
        FileReading.start()
    }

    override fun onSignedOut() {
        RecentModels.set(emptyList())
        PromptCache.clear()
        FileCache.clear()
        ToolCache.clear()
        FileReading.clear()
    }
}

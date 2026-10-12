package atrium.features.memoriesvoice

import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.core.ui.IconName
import atrium.features.comingSoon

/**
 * Feature `memories-voice`: Memories (personalisation settings) and voice input/output in the composer.
 *
 * STUB written by the foundation. The `memories-voice` task replaces this body (and adds files in this package).
 */
object MemoriesVoiceFeature : Feature {
    override val id = "memories-voice"

    override val settingsTabs =
        listOf(
            SettingsTab("personalization", "Personalisation", IconName.Memory, comingSoon("Memories"), order = 30),
        )
}

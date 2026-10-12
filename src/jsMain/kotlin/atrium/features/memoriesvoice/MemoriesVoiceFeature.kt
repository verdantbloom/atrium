package atrium.features.memoriesvoice

import atrium.app.Command
import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.app.ShellState
import atrium.core.api.SessionUser
import atrium.core.nav.Nav
import atrium.core.seams.ComposerExtension
import atrium.core.seams.ComposerSlot
import atrium.core.seams.MessageAction
import atrium.core.ui.IconName

/**
 * Feature `memories-voice`: memories (Settings › Personalisation: use them in chats, list, search, add, edit,
 * delete, clear all) and voice: dictation in the composer (record, level and time, server transcription, optional
 * auto-send), read-aloud on replies (server speech, play/pause/stop) and Settings › Voice (voice, speed, auto-send).
 */
object MemoriesVoiceFeature : Feature {
    override val id = "memories-voice"

    override val settingsTabs =
        listOf(
            SettingsTab("personalization", "Personalisation", IconName.Memory, MemoriesTab, order = 30),
            SettingsTab("voice", "Voice", IconName.Mic, VoiceTab, order = 32),
        )

    override val composerExtensions =
        listOf(
            ComposerExtension("memories-voice.dictate", ComposerSlot.Trailing, DictationButton, order = 50),
            ComposerExtension("memories-voice.memory", ComposerSlot.Trailing, MemoryFlag, order = 51),
        )

    override val messageActions = listOf(MessageAction("memories-voice.read-aloud", ReadAloudAction, order = 10))

    override val commands =
        listOf(
            Command("memories-voice.memories", "Manage memories", { ShellState.openSettings("personalization") }, IconName.Memory),
            Command(
                "memories-voice.voice",
                "Voice settings",
                { ShellState.openSettings("voice") },
                IconName.Mic,
                listOf("speech", "dictation"),
            ),
            Command("memories-voice.stop", "Stop reading aloud", { SpeechPlayer.stop() }, IconName.Stop, visible = {
                SpeechPlayer.value.messageId !=
                    null
            }),
        )

    private var unsubscribe: (() -> Unit)? = null

    override fun onSessionStart(user: SessionUser) {
        // Reading stops when you go to another page.
        var path = Nav.value.path
        unsubscribe =
            Nav.subscribe { loc ->
                if (loc.path != path) SpeechPlayer.stop()
                path = loc.path
            }
    }

    override fun onSessionEnd() {
        unsubscribe?.invoke()
        unsubscribe = null
        SpeechPlayer.stop()
    }
}

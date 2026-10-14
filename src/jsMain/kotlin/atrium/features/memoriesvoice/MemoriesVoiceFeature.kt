package atrium.features.memoriesvoice

import atrium.app.Command
import atrium.app.Feature
import atrium.app.SettingsTab
import atrium.app.ShellState
import atrium.app.TopBarItem
import atrium.core.conversation.DraftExtension
import atrium.core.conversation.ReplyAction
import atrium.core.nav.Nav
import atrium.core.seams.ComposerSlot
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `memories-voice`: memories (Settings › Personalisation, features/memories.md) and voice (features/audio.md):
 * read-aloud on replies (`POST /audio/speech`, streamed; or the browser's own voices), dictation in the composer
 * (`POST /audio/transcriptions`), Settings › Voice with every user choice, the reading shortcuts, auto-read and the
 * reading history on this device.
 */
object MemoriesVoiceFeature : Feature {
    override val id = "memories-voice"
    override val usesServerApi = true

    override val settingsTabs =
        listOf(
            SettingsTab("personalization", "Personalisation", IconName.Memory, MemoriesTab, order = 30, feature = "memories"),
            SettingsTab("voice", "Voice", IconName.Mic, VoiceTab, order = 32),
        )

    override val draftExtensions = listOf(DraftExtension("memories-voice.dictate", ComposerSlot.Trailing, DictationButton, order = 50))

    override val replyActions = listOf(ReplyAction("memories-voice.read-aloud", ReadAloudAction, order = 10))

    override val topBarItems = listOf(TopBarItem("memories-voice.now-reading", NowReading, order = 50))

    override val commands =
        listOf(
            Command(
                "memories-voice.memories",
                "Manage memories",
                { ShellState.openSettings("personalization") },
                IconName.Memory,
                feature = "memories",
                permission = "features.memories",
            ),
            Command("memories-voice.voice", "Voice settings", {
                ShellState.openSettings("voice")
            }, IconName.Mic, listOf("speech", "dictation", "read aloud")),
            Command(
                "memories-voice.read-selection",
                "Read the selected text aloud",
                { VoiceKeys.readSelection() },
                IconName.Volume,
                feature = "text_to_speech",
                permission = "chat.tts",
            ),
            Command(
                "memories-voice.stop",
                "Stop reading aloud",
                { SpeechPlayer.stop() },
                IconName.Stop,
                show = { SpeechPlayer.value.active },
            ),
        )

    private var unsubscribe: (() -> Unit)? = null

    override fun onSignedIn(me: Me) {
        AudioSetup.start()
        ReadingHistory.load()
        VoiceKeys.start()
        // Reading stops when you go to another page.
        var path = Nav.value.path
        unsubscribe =
            Nav.subscribe { loc ->
                if (loc.path != path) {
                    val k = SpeechPlayer.value.key
                    if (k != null && k != "selection") SpeechPlayer.stop()
                }
                path = loc.path
            }
    }

    override fun onSignedOut() {
        unsubscribe?.invoke()
        unsubscribe = null
        SpeechPlayer.stop()
        VoiceKeys.stop()
        AudioSetup.stop()
        ReadingHistory.forget()
    }
}

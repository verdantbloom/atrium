package atrium.features.memoriesvoice

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.AudioConfig
import atrium.core.server.AudioVoiceList
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class AudioState(
    /** `GET /audio/config` (null until loaded, or when it failed). */
    val config: AudioConfig? = null,
    /** `GET /audio/voices` (loaded on demand by [AudioSetup.voices]). */
    val voices: AudioVoiceList? = null,
    val voicesError: ApiProblem? = null,
)

/**
 * The server's dictation and reading-aloud setup for this user (features/audio.md rule 11), loaded after sign-in and
 * again when an admin changes it (`settings.changed` for `audio`, `instance.changed`) or the socket reconnects.
 */
object AudioSetup : Store<AudioState>(AudioState()) {
    private var job: Job? = null
    private var offs: List<() -> Unit> = emptyList()

    fun start() {
        stop()
        reload()
        offs =
            listOf(
                Realtime.on(RealtimeEvents.InstanceChanged) { _, _ -> reload() },
                Realtime.on(RealtimeEvents.SettingsChanged) { d, _ -> if (d.section == "audio") reload() },
                Realtime.onReconnect { reload() },
            )
    }

    fun stop() {
        offs.forEach { it() }
        offs = emptyList()
        job?.cancel()
        set(AudioState())
    }

    fun reload() {
        job?.cancel()
        job =
            AppScope.launch {
                val config =
                    try {
                        Server.audio.getAudioConfig()
                    } catch (_: ApiProblem) {
                        null
                    }
                val hadVoices = value.voices != null || value.voicesError != null
                set(AudioState(config = config))
                if (hadVoices) loadVoices()
            }
    }

    /** Load the voice list (the voice picker); kept until the setup changes. */
    fun voices() {
        if (value.voices != null) return
        AppScope.launch { loadVoices() }
    }

    private suspend fun loadVoices() {
        if (!Auth.feature("text_to_speech")) return
        try {
            val list = Server.audio.listAudioVoices()
            update { it.copy(voices = list, voicesError = null) }
        } catch (e: ApiProblem) {
            update { it.copy(voicesError = e) }
        }
    }
}

/** What the signed-in user may use (features/audio.md rule 1, memories.md rule 1). Admins hold every permission. */
object VoiceAccess {
    /** Dictation: the feature `speech_to_text`, the permission `chat.stt`, and the server says it is available. */
    fun canDictate(config: AudioConfig? = AudioSetup.value.config): Boolean =
        Auth.feature("speech_to_text") && Auth.can("chat.stt") && config?.stt?.available != false

    /** Reading aloud: the feature `text_to_speech` and the permission `chat.tts`. */
    fun canListen(config: AudioConfig? = AudioSetup.value.config): Boolean =
        Auth.feature("text_to_speech") && Auth.can("chat.tts") && config?.tts?.available != false

    /** The server speaks nothing and the browser's own voices read (rule 5, `mode: browser`). */
    fun browserMode(config: AudioConfig? = AudioSetup.value.config): Boolean = config?.tts?.mode == "browser"

    fun memoriesOn(): Boolean = Auth.feature("memories")

    fun canUseMemories(): Boolean = memoriesOn() && Auth.can("features.memories")

    /** May the user change their settings at all (`settings.interface`)? */
    fun canChangeSettings(): Boolean = Auth.can("settings.interface")

    val prefs: VoicePrefs get() = VoicePrefs.of(MySettings.value?.voice)

    val dictation: DictationPrefs get() = DictationPrefs.of(MySettings.value?.dictation)
}

package atrium.features.memoriesvoice

import atrium.core.api.AppConfig
import atrium.core.api.SessionUser
import atrium.core.api.obj
import atrium.core.api.str

/** What the signed-in user may use, from `/api/config` and their permissions (admins have every permission). */
object VoiceAccess {
    /** Dictation in the composer: the `chat.stt` permission. */
    fun canDictate(user: SessionUser?): Boolean = user != null && user.can("chat", "stt")

    /** Read-aloud on replies: the `chat.tts` permission. */
    fun canListen(user: SessionUser?): Boolean = user != null && user.can("chat", "tts")

    /** The server has memories on (`features.enable_memories`). */
    fun memoriesEnabled(config: AppConfig?): Boolean = config?.features?.enableMemories != false

    /** The user may keep memories (`features.memories`). */
    fun canUseMemories(user: SessionUser?): Boolean = user != null && user.can("features", "memories")

    /** The server's default voice (`config.audio.tts.voice`). */
    fun defaultVoice(config: AppConfig?): String? =
        config
            ?.audio
            ?.get("tts")
            .obj
            ?.get("voice")
            .str
            ?.takeIf { it.isNotBlank() }
}

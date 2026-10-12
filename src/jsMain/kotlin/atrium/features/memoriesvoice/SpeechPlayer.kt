package atrium.features.memoriesvoice

import atrium.core.api.ApiError
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.js.AbortController
import atrium.core.settings.UserSettings
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlin.js.Promise

/** What read-aloud is doing. */
data class PlayerState(
    /** The reply being read (null: nothing). */
    val messageId: String? = null,
    val status: Status = Status.Idle,
    /** Piece being played and how many there are. */
    val piece: Int = 0,
    val pieces: Int = 0,
) {
    enum class Status { Idle, Loading, Playing, Paused }

    fun of(id: String): Status = if (messageId == id) status else Status.Idle
}

/**
 * Read-aloud: one reply at a time, through the server's speech engine (`POST /api/v1/audio/speech`). The reply is
 * cleaned of markup and split as the server's `split_on` says; each piece is requested while the previous one plays,
 * so speech starts after the first sentence. Speed is the playback rate (works for every engine).
 */
object SpeechPlayer : Store<PlayerState>(PlayerState()) {
    private var audio: dynamic = null
    private var job: Job? = null
    private var abort: AbortController? = null
    private val urls = mutableListOf<String>()

    /** The voice prefs in effect. */
    private val prefs: VoicePrefs get() = VoicePrefs.fromUi(UserSettings.ui)

    /** The server's split setting (`config.audio.tts.split_on`). */
    private val splitMode: SplitMode get() =
        SplitMode.of(
            Config.value
                ?.audio
                ?.get("tts")
                .obj
                ?.get("split_on")
                .str,
        )

    /** Start reading [text] for [messageId] (stops anything already playing). */
    fun play(
        messageId: String,
        text: String,
        mode: SplitMode = splitMode,
        voice: String? = prefs.voice,
    ) {
        stop()
        val pieces = SpeechText.split(SpeechText.clean(text), mode)
        if (pieces.isEmpty()) {
            toast(t("memories-voice.read.empty", "There's nothing to read in this reply."), ToastKind.Info)
            return
        }
        set(PlayerState(messageId, PlayerState.Status.Loading, 0, pieces.size))
        val controller = AbortController()
        abort = controller
        job =
            AppScope.launch {
                try {
                    // Supervised: a failed prefetch surfaces at its await() instead of cancelling the piece playing.
                    supervisorScope {
                        var next: Deferred<String> = async { fetchPiece(pieces[0], voice, controller) }
                        for (i in pieces.indices) {
                            val url = next.await()
                            if (i + 1 < pieces.size) next = async { fetchPiece(pieces[i + 1], voice, controller) }
                            playUrl(url, i, pieces.size)
                        }
                    }
                    finish()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiError) {
                    finish()
                    toast(t("memories-voice.read.failed", "Couldn't read this aloud: {detail}", "detail" to e.detail), ToastKind.Error)
                } catch (e: Throwable) {
                    finish()
                    toast(t("memories-voice.read.unplayable", "Couldn't play the speech audio."), ToastKind.Error)
                }
            }
    }

    fun pause() {
        val a = audio ?: return
        if (value.status != PlayerState.Status.Playing) return
        a.pause()
        update { it.copy(status = PlayerState.Status.Paused) }
    }

    fun resume() {
        val a = audio ?: return
        if (value.status != PlayerState.Status.Paused) return
        update { it.copy(status = PlayerState.Status.Playing) }
        a.play()
    }

    fun stop() {
        job?.cancel()
        job = null
        abort?.abort()
        abort = null
        finish()
    }

    /** Apply a new speed to what is playing. */
    fun setSpeed(speed: Double) {
        audio?.playbackRate = speed
    }

    private fun finish() {
        val a = audio
        if (a != null) {
            a.onended = null
            a.onerror = null
            a.pause()
            a.removeAttribute("src")
        }
        audio = null
        urls.forEach { revoke(it) }
        urls.clear()
        set(PlayerState())
    }

    private suspend fun fetchPiece(
        text: String,
        voice: String?,
        controller: AbortController,
    ): String {
        val blob = AudioApi.speech(text, voice, controller.signal)
        val url = createObjectUrl(blob)
        urls += url
        return url
    }

    /** Play one piece to its end (pausing keeps waiting). */
    private suspend fun playUrl(
        url: String,
        index: Int,
        count: Int,
    ) {
        val a: dynamic = audio ?: js("new Audio()")
        audio = a
        a.src = url
        a.playbackRate = prefs.speed
        a.preservesPitch = true
        val ended = kotlinx.coroutines.CompletableDeferred<Unit>()
        a.onended = { _: dynamic -> ended.complete(Unit) }
        a.onerror = { _: dynamic -> ended.completeExceptionally(IllegalStateException("audio error")) }
        val paused = value.status == PlayerState.Status.Paused
        update { it.copy(status = if (paused) PlayerState.Status.Paused else PlayerState.Status.Playing, piece = index, pieces = count) }
        if (!paused) a.play().unsafeCast<Promise<Any?>>().await()
        ended.await()
    }

    private fun createObjectUrl(blob: dynamic): String = js("URL.createObjectURL(blob)").unsafeCast<String>()

    private fun revoke(url: String) {
        js("URL.revokeObjectURL(url)")
    }
}

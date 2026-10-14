package atrium.features.memoriesvoice

import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlin.js.Promise

/** When a cue plays. */
enum class Cue { Start, Stop }

/**
 * The short sounds played when reading starts and stops (rule 17 `soundCues`): synthesised with Web Audio, so no
 * sound files ship. Three sets: `soft` (two gentle sine notes), `bright` (a quick triangle arpeggio), `minimal` (one
 * short tick).
 */
object SoundCues {
    /** The notes of a cue: frequency (Hz), start offset and length (seconds), wave shape. */
    data class Note(
        val freq: Double,
        val at: Double,
        val length: Double,
        val wave: String,
    )

    fun notes(
        theme: CueTheme,
        cue: Cue,
    ): List<Note> {
        val up = cue == Cue.Start
        return when (theme) {
            CueTheme.Soft -> {
                val (a, b) = if (up) 523.25 to 783.99 else 783.99 to 523.25
                listOf(Note(a, 0.0, 0.16, "sine"), Note(b, 0.11, 0.2, "sine"))
            }

            CueTheme.Bright -> {
                val chord = listOf(659.25, 880.0, 1318.5).let { if (up) it else it.reversed() }
                chord.mapIndexed { i, f -> Note(f, i * 0.06, 0.12, "triangle") }
            }

            CueTheme.Minimal -> {
                listOf(Note(if (up) 1200.0 else 900.0, 0.0, 0.05, "square"))
            }
        }
    }

    /** Length of a cue in seconds. */
    fun duration(
        theme: CueTheme,
        cue: Cue,
    ): Double = notes(theme, cue).maxOf { it.at + it.length }

    /** Play [cue] at [volume] (0–1) on [sinkId] (the chosen output, where supported) and wait until it ends. */
    suspend fun play(
        theme: CueTheme,
        cue: Cue,
        volume: Double,
        sinkId: String? = null,
    ) {
        if (volume <= 0.0) return
        val ctx = AudioOut.newContext() ?: return
        try {
            AudioOut.useSink(ctx, sinkId)
            val now = ctx.currentTime as Double
            val peak = 0.25 * volume.coerceIn(0.0, 1.0)
            for (n in notes(theme, cue)) {
                val osc = ctx.createOscillator()
                val gain = ctx.createGain()
                osc.type = n.wave
                osc.frequency.value = n.freq
                val start = now + n.at
                gain.gain.setValueAtTime(0.0001, start)
                gain.gain.exponentialRampToValueAtTime(peak, start + 0.012)
                gain.gain.exponentialRampToValueAtTime(0.0001, start + n.length)
                osc.connect(gain)
                gain.connect(ctx.destination)
                osc.start(start)
                osc.stop(start + n.length + 0.02)
            }
            delay(((duration(theme, cue) + 0.05) * 1000).toLong())
        } catch (_: Throwable) {
            // No audio output: cues are a nicety.
        } finally {
            AudioOut.close(ctx)
        }
    }
}

/** Small helpers around the browser's audio output. */
object AudioOut {
    fun newContext(): dynamic =
        try {
            js("new (window.AudioContext || window.webkitAudioContext)()")
        } catch (_: Throwable) {
            null
        }

    /** The browser can send audio to a chosen output device (`setSinkId`, Chromium and Firefox). */
    val canChooseOutput: Boolean
        get() = js("typeof HTMLMediaElement !== 'undefined' && 'setSinkId' in HTMLMediaElement.prototype").unsafeCast<Boolean>()

    private val contextSink: Boolean
        get() = js("typeof AudioContext !== 'undefined' && 'setSinkId' in AudioContext.prototype").unsafeCast<Boolean>()

    /** Route [ctx] to [sinkId] when the browser allows it (an unknown device keeps the default). */
    suspend fun useSink(
        ctx: dynamic,
        sinkId: String?,
    ) {
        if (sinkId.isNullOrBlank() || !contextSink) return
        try {
            ctx.setSinkId(sinkId).unsafeCast<Promise<Any?>>().await()
        } catch (_: Throwable) {
            // The device is gone: the default output plays.
        }
    }

    /** Route an `<audio>` element to [sinkId] when the browser allows it. */
    suspend fun useSinkOn(
        audio: dynamic,
        sinkId: String?,
    ) {
        if (sinkId.isNullOrBlank() || !canChooseOutput) return
        try {
            audio.setSinkId(sinkId).unsafeCast<Promise<Any?>>().await()
        } catch (_: Throwable) {
        }
    }

    fun close(ctx: dynamic) {
        try {
            if (ctx != null && ctx.state != "closed") quietly(ctx.close())
        } catch (_: Throwable) {
        }
    }

    /** Resume or suspend [ctx] unless it is closed; a refusal (closed meanwhile) is ignored. */
    fun resumeContext(ctx: dynamic) {
        if (ctx != null && ctx.state == "suspended") quietly(ctx.resume())
    }

    fun suspendContext(ctx: dynamic) {
        if (ctx != null && ctx.state == "running") quietly(ctx.suspend())
    }

    /** Ignore the rejection of a media promise (the context or element went away; nothing to report). */
    fun quietly(promise: dynamic) {
        if (promise != null && promise.catch != null) promise.catch { _: dynamic -> }
    }
}

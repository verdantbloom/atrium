package atrium.features.memoriesvoice

import atrium.core.js.browser
import atrium.core.js.clearInterval
import atrium.core.js.setInterval
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.await
import kotlin.js.Promise
import kotlin.js.json

/** Why a recording could not start. */
class RecorderError(
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(reason.name, cause) {
    enum class Reason { Unsupported, Denied, NoDevice, Failed }
}

/** A finished recording, ready to upload. */
class Recording(
    /** A `Blob` with the bare content type ([uploadNameFor]). */
    val blob: dynamic,
    val filename: String,
    val size: Int,
)

/**
 * One dictation: the microphone through `MediaRecorder`, and an `AnalyserNode` for the level meter. Create one per
 * recording; [release] (also called by [stop] and [cancel]) gives the microphone back.
 */
class Recorder(
    /** Recording types the server accepts (`GET /audio/config` `stt.mediaTypes`). */
    private val accepted: List<String> = emptyList(),
) {
    private var stream: dynamic = null
    private var recorder: dynamic = null
    private var audioContext: dynamic = null
    private var analyser: dynamic = null
    private var samples: dynamic = null
    private var meter = 0
    private val chunks = mutableListOf<dynamic>()
    private var finished: CompletableDeferred<Unit>? = null

    /** The latest loudness, 0..1 (updated about 12 times a second while recording). */
    var level: Double = 0.0
        private set

    val recording: Boolean get() = recorder != null && recorder.state == "recording"

    suspend fun start() {
        val devices = browser.navigator.mediaDevices
        val ctor = browser.MediaRecorder
        if (devices == null || devices.getUserMedia == null || ctor == null) throw RecorderError(RecorderError.Reason.Unsupported)
        val media: dynamic =
            try {
                devices.getUserMedia(json("audio" to true)).unsafeCast<Promise<dynamic>>().await()
            } catch (e: Throwable) {
                throw RecorderError(reasonOf(e), e)
            }
        stream = media
        try {
            val type = pickRecordingType(accepted) { ctor.isTypeSupported(it) == true }
            val options = if (type != null) json("mimeType" to type) else json()
            val rec: dynamic = js("new ctor(media, options)")
            rec.ondataavailable = { e: dynamic -> if (e.data != null && e.data.size > 0) chunks.add(e.data) }
            val done = CompletableDeferred<Unit>()
            finished = done
            rec.onstop = { _: dynamic -> done.complete(Unit) }
            rec.start(250)
            recorder = rec
            startMeter(media)
        } catch (e: Throwable) {
            release()
            throw if (e is RecorderError) e else RecorderError(RecorderError.Reason.Failed, e)
        }
    }

    /** Stop and return what was recorded. */
    suspend fun stop(): Recording {
        val rec = recorder ?: throw RecorderError(RecorderError.Reason.Failed)
        if (rec.state != "inactive") rec.stop()
        finished?.await()
        val (type, name) = uploadNameFor(rec.mimeType as? String)
        val parts = chunks.toTypedArray()
        val blob: dynamic = js("new Blob(parts, { type: type })")
        release()
        return Recording(blob, name, (blob.size as Number).toInt())
    }

    /** Stop and throw the recording away. */
    fun cancel() {
        val rec = recorder
        if (rec != null && rec.state != "inactive") rec.stop()
        chunks.clear()
        release()
    }

    /** Give the microphone back and stop the meter. */
    fun release() {
        if (meter != 0) clearInterval(meter)
        meter = 0
        level = 0.0
        val tracks = stream?.getTracks()
        if (tracks != null) for (i in 0 until (tracks.length as Int)) tracks[i].stop()
        stream = null
        AudioOut.close(audioContext)
        audioContext = null
        analyser = null
        recorder = null
    }

    private fun startMeter(media: dynamic) {
        val ctor = browser.AudioContext ?: browser.webkitAudioContext ?: return
        try {
            val ctx: dynamic = js("new ctor()")
            val node = ctx.createAnalyser()
            node.fftSize = 512
            ctx.createMediaStreamSource(media).connect(node)
            val size = node.fftSize as Int
            samples = js("new Uint8Array(size)")
            audioContext = ctx
            analyser = node
            // A context created before a user gesture starts suspended.
            AudioOut.resumeContext(ctx)
            meter =
                setInterval({
                    val a = analyser ?: return@setInterval
                    a.getByteTimeDomainData(samples)
                    val n = samples.length as Int
                    level = levelOf(IntArray(n) { samples[it] as Int })
                }, 80)
        } catch (_: Throwable) {
            // No meter: recording still works.
        }
    }

    private fun reasonOf(e: Throwable): RecorderError.Reason =
        when (e.asDynamic().name as? String) {
            "NotAllowedError", "SecurityError", "PermissionDeniedError" -> RecorderError.Reason.Denied
            "NotFoundError", "DevicesNotFoundError", "OverconstrainedError" -> RecorderError.Reason.NoDevice
            else -> RecorderError.Reason.Failed
        }
}

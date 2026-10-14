package atrium.features.memoriesvoice

import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.server.ApiProblem
import atrium.core.server.AudioSpeechFormat
import atrium.core.server.AudioSpeechRequest
import atrium.core.server.AudioSplitOn
import atrium.core.server.AudioVoicePreviewRequest
import atrium.core.server.BinaryResponse
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.js.Promise
import kotlin.math.max

/** What reading aloud is doing. */
data class PlayerState(
    /** What is being read: a message id, `sample`, `selection`, `history:<id>`, `preview:<voice>` (null: nothing). */
    val key: String? = null,
    val status: Status = Status.Idle,
    /** Piece being played and how many there are. */
    val piece: Int = 0,
    val pieces: Int = 0,
    val engine: Engine = Engine.Server,
) {
    enum class Status { Idle, Loading, Playing, Paused }

    /** The server speaks (`POST /audio/speech`), or the browser's own voices do (`mode: browser`). */
    enum class Engine { Server, Browser }

    fun of(k: String): Status = if (key == k) status else Status.Idle

    val active: Boolean get() = key != null
}

/** Something to read aloud. */
data class ReadRequest(
    val key: String,
    /** The reply's Markdown (cleaned before it is spoken) or plain text. */
    val text: String,
    val choice: SpeechChoice,
    val chatId: String? = null,
    val messageId: String? = null,
    /** Keep it in the reading history. */
    val history: Boolean = true,
)

/**
 * Reading aloud, one text at a time (features/audio.md rules 4–11, 17):
 * - the text is cleaned of Markdown and cut into requests by the server's `splitOn` / `maxCharsPerPiece`;
 * - with streaming playback (default) each piece is requested as WAV and played through Web Audio while it arrives,
 *   the next request starting as soon as the previous one has arrived, so speech is continuous and starts after the
 *   server's first short chunk (`fastStart`);
 * - without it each piece is fetched whole and played by an `<audio>` element (the next one fetched meanwhile);
 * - with the `browser` engine the browser's own speech synthesis reads, with the user's voice, speed and volume.
 * Volume, the output device (`setSinkId`) and sound cues are applied here; speed and voice go to the server.
 */
object SpeechPlayer : Store<PlayerState>(PlayerState()) {
    private var job: Job? = null
    private var output: Output? = null

    /** Read [req] (stops anything already playing). */
    fun read(req: ReadRequest) {
        stop()
        val cfg = AudioSetup.value.config?.tts
        val clean = SpeechText.clean(req.text)
        val pieces =
            SpeechText.split(
                clean,
                cfg?.splitOn ?: AudioSplitOn.Sentences,
                maxPiece = minOf(cfg?.maxCharsPerPiece ?: 600, cfg?.maxTextLength ?: 4096),
                maxText = cfg?.maxTextLength ?: 4096,
            )
        if (pieces.isEmpty()) {
            toast(t("memories-voice.read.empty", "There's nothing to read in this text."), ToastKind.Info)
            return
        }
        if (req.history) ReadingHistory.add(clean, req.chatId, req.messageId)
        if (VoiceAccess.browserMode()) {
            start(req.key, pieces.size, PlayerState.Engine.Browser) { browserRead(pieces, req.choice) }
        } else {
            val prefs = VoiceAccess.prefs
            val streaming = prefs.streamingPlayback && (cfg == null || AudioSpeechFormat("wav") in cfg.formats)
            val requests =
                pieces.map { piece ->
                    suspend {
                        Server.audio.createSpeech(
                            AudioSpeechRequest(
                                text = piece,
                                voice = req.choice.voice.takeIf { req.choice.blend == null },
                                blend = req.choice.blend,
                                speed = req.choice.speed,
                                language = req.choice.language,
                                format = if (streaming) AudioSpeechFormat("wav") else null,
                                fastStart = prefs.fastStart,
                            ),
                        )
                    }
                }
            start(
                req.key,
                pieces.size,
                PlayerState.Engine.Server,
            ) { serverRead(requests, streaming, fallback = { browserRead(pieces, req.choice) }) }
        }
    }

    /** Hear [voice settings][body] say the server's sample sentence (`POST /audio/voices/preview`). */
    fun preview(
        key: String,
        body: AudioVoicePreviewRequest,
        browserText: String,
        choice: SpeechChoice,
    ) {
        stop()
        if (VoiceAccess.browserMode()) {
            start(key, 1, PlayerState.Engine.Browser) { browserRead(listOf(browserText), choice) }
            return
        }
        val streaming = VoiceAccess.prefs.streamingPlayback
        val fetch: suspend () -> BinaryResponse = {
            Server.audio.previewAudioVoice(body.copy(format = if (streaming) AudioSpeechFormat("wav") else body.format))
        }
        start(
            key,
            1,
            PlayerState.Engine.Server,
        ) { serverRead(listOf(fetch), streaming, fallback = { browserRead(listOf(browserText), choice) }) }
    }

    fun pause() {
        if (value.status != PlayerState.Status.Playing) return
        output?.pause()
        update { it.copy(status = PlayerState.Status.Paused) }
    }

    fun resume() {
        if (value.status != PlayerState.Status.Paused) return
        output?.resume()
        update { it.copy(status = PlayerState.Status.Playing) }
    }

    fun toggle() = if (value.status == PlayerState.Status.Paused) resume() else pause()

    fun stop() {
        val wasActive = value.active
        job?.cancel()
        job = null
        output?.close()
        output = null
        set(PlayerState())
        if (wasActive) cue(Cue.Stop)
    }

    /** Apply a volume change to what is playing. */
    fun setVolume(volume: Double) = output?.setVolume(volume)

    private fun start(
        key: String,
        pieces: Int,
        engine: PlayerState.Engine,
        block: suspend () -> Unit,
    ) {
        set(PlayerState(key, PlayerState.Status.Loading, 0, pieces, engine))
        job =
            AppScope.launch {
                try {
                    block()
                    done()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiProblem) {
                    done()
                    toast(speechProblem(e), ToastKind.Error)
                } catch (e: Throwable) {
                    done()
                    console.warn("Read aloud failed", e)
                    toast(t("memories-voice.read.unplayable", "Couldn't play the speech audio."), ToastKind.Error)
                }
            }
    }

    private fun done() {
        output?.close()
        output = null
        val wasActive = value.active
        set(PlayerState())
        if (wasActive) cue(Cue.Stop)
    }

    private fun playing(piece: Int) {
        if (value.status == PlayerState.Status.Loading) {
            update { it.copy(status = PlayerState.Status.Playing, piece = piece) }
        } else {
            update { it.copy(piece = piece) }
        }
    }

    private fun cue(which: Cue) {
        val p = VoiceAccess.prefs
        if (!p.cuesEnabled) return
        AppScope.launch { SoundCues.play(p.cuesTheme, which, p.cuesVolume, p.outputDeviceId) }
    }

    private suspend fun startCue() {
        val p = VoiceAccess.prefs
        if (p.cuesEnabled) SoundCues.play(p.cuesTheme, Cue.Start, p.cuesVolume, p.outputDeviceId)
    }

    // ------------------------------------------------------------------------------------------ server speech

    private suspend fun serverRead(
        requests: List<suspend () -> BinaryResponse>,
        streaming: Boolean,
        fallback: suspend () -> Unit,
    ) {
        val prefs = VoiceAccess.prefs
        val first =
            try {
                requests.first()()
            } catch (e: ApiProblem) {
                if (e.code != "audio.engine_is_browser") throw e
                // The admin switched to the browser's voices since the setup was loaded.
                AudioSetup.reload()
                update { it.copy(engine = PlayerState.Engine.Browser) }
                return fallback()
            }
        startCue()
        if (streaming) {
            val out = StreamOutput(prefs.volume)
            output = out
            out.open(prefs.outputDeviceId)
            for (i in requests.indices) {
                val response = if (i == 0) first else requests[i]()
                out.play(response) { playing(i) }
            }
            out.drain()
        } else {
            val out = ElementOutput(prefs.volume, prefs.outputDeviceId)
            output = out
            coroutineScope {
                var next = first.blob()
                for (i in requests.indices) {
                    val blob = next
                    // Fetch the next piece while this one plays.
                    val prefetch = if (i + 1 < requests.size) async { requests[i + 1]().blob() } else null
                    out.play(blob) { playing(i) }
                    if (prefetch != null) next = prefetch.await()
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------ browser speech

    private suspend fun browserRead(
        pieces: List<String>,
        choice: SpeechChoice,
    ) {
        val synth = browser.speechSynthesis
        if (synth ==
            null
        ) {
            throw ApiProblem(0, "memories-voice.no_browser_voices", t("memories-voice.read.no-synth", "This browser can't read aloud."))
        }
        val prefs = VoiceAccess.prefs
        val out = BrowserOutput(synth)
        output = out
        startCue()
        val voice = BrowserVoices.find(choice.voice)
        for ((i, piece) in pieces.withIndex()) {
            val u: dynamic = js("new SpeechSynthesisUtterance(piece)")
            u.rate = choice.speed
            u.volume = prefs.volume
            if (voice != null) u.voice = voice
            (choice.language ?: voice?.lang as? String)?.let { u.lang = it }
            val ended = CompletableDeferred<Unit>()
            u.onend = { _: dynamic -> ended.complete(Unit) }
            u.onerror = { e: dynamic ->
                if (e.error == "interrupted" ||
                    e.error == "canceled"
                ) {
                    ended.complete(Unit)
                } else {
                    ended.completeExceptionally(IllegalStateException("speech ${e.error}"))
                }
            }
            u.onstart = { _: dynamic -> playing(i) }
            out.volume = prefs.volume
            synth.speak(u)
            ended.await()
        }
    }

    /** A refused or failed speech request in words. */
    fun speechProblem(e: ApiProblem): String =
        when (e.code) {
            "audio.daily_limit" -> {
                t("memories-voice.read.daily", "You've reached today's reading-aloud limit. It resets at midnight (UTC).")
            }

            ApiProblem.RATE_LIMITED -> {
                t(
                    "memories-voice.read.rate",
                    "Too many requests. Try again in {s} seconds.",
                    "s" to (e.retryAfterSeconds ?: 30),
                )
            }

            "audio.voice_unavailable", "audio.voice_not_allowed", "audio.voice_unknown",
            "audio.blend_unsupported", "audio.blend_invalid",
            -> {
                t("memories-voice.read.voice", "Your voice can't be used right now. Choose another in Settings › Voice.")
            }

            "audio.engine_unavailable" -> {
                t("memories-voice.read.engine", "Reading aloud isn't available on this server right now.")
            }

            "audio.busy" -> {
                t("memories-voice.read.busy", "The voice engine is busy. Try again in a moment.")
            }

            "audio.text_too_long" -> {
                t("memories-voice.read.long", "This text is too long to read aloud.")
            }

            ApiProblem.FEATURE_DISABLED, ApiProblem.PERMISSION_DENIED -> {
                t("memories-voice.read.off", "Reading aloud is turned off for your account.")
            }

            else -> {
                t("memories-voice.read.failed", "Couldn't read this aloud: {detail}", "detail" to e.text)
            }
        }
}

/** Where speech plays: pause, resume, volume, and stop. */
private interface Output {
    fun pause()

    fun resume()

    fun setVolume(volume: Double)

    fun close()
}

/**
 * Streaming WAV through Web Audio: the 16-bit PCM of each response is turned into small buffers and queued on one
 * timeline as it arrives (rule 6: the server streams with open-ended RIFF sizes). Pausing suspends the timeline.
 */
private class StreamOutput(
    private val volume0: Double,
) : Output {
    private var ctx: dynamic = null
    private var gain: dynamic = null
    private var nextTime = 0.0
    private var closed = false

    suspend fun open(sinkId: String?) {
        val c = AudioOut.newContext() ?: throw IllegalStateException("no Web Audio")
        ctx = c
        AudioOut.useSink(c, sinkId)
        val g = c.createGain()
        g.gain.value = volume0
        g.connect(c.destination)
        gain = g
        AudioOut.resumeContext(c)
    }

    /** Read [response] to its end, queueing its samples; [onSound] when the first ones are queued. */
    suspend fun play(
        response: BinaryResponse,
        onSound: () -> Unit,
    ) {
        if (response.contentType != "audio/wav") {
            // Not a stream we can cut (mp3 or opus): decode the whole piece and queue it.
            val buffer =
                response
                    .blob()
                    .arrayBuffer()
                    .unsafeCast<Promise<dynamic>>()
                    .await()
            val decoded = ctx.decodeAudioData(buffer).unsafeCast<Promise<dynamic>>().await()
            schedule(decoded)
            onSound()
            return
        }
        val reader = response.body.getReader()
        var pending: dynamic = js("new Uint8Array(0)")
        var format: WavFormat? = null
        var sounded = false
        try {
            while (true) {
                val chunk: dynamic = reader.read().unsafeCast<Promise<dynamic>>().await()
                val done = chunk.done == true
                if (!done) pending = concat(pending, chunk.value)
                if (format == null) {
                    val head = IntArray(minOf(pending.length as Int, 1024)) { (pending[it] as Number).toInt() }
                    format = Wav.header(head)
                    if (format != null) pending = pending.subarray(format.dataOffset)
                }
                val f = format
                if (f != null) {
                    val frameBytes = 2 * f.channels
                    val enough = (pending.length as Int) >= f.sampleRate / 10 * frameBytes
                    if (enough || done) {
                        val usable = (pending.length as Int) / frameBytes * frameBytes
                        if (usable > 0) {
                            queuePcm(pending.subarray(0, usable), f)
                            pending = pending.subarray(usable)
                            if (!sounded) {
                                sounded = true
                                onSound()
                            }
                        }
                    }
                }
                if (done) break
            }
        } finally {
            withContext(NonCancellable) { response.close() }
        }
    }

    /** Wait until everything queued has played (time stands still while paused). */
    suspend fun drain() {
        while (!closed && (ctx.currentTime as Double) < nextTime - 0.02) delay(50)
    }

    private fun queuePcm(
        bytes: dynamic,
        f: WavFormat,
    ) {
        val frames = (bytes.length as Int) / (2 * f.channels)
        val buffer = ctx.createBuffer(f.channels, frames, f.sampleRate)
        val view: dynamic = js("new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)")
        for (ch in 0 until f.channels) {
            val data = buffer.getChannelData(ch)
            for (i in 0 until frames) data[i] = (view.getInt16((i * f.channels + ch) * 2, true) as Int) / 32768.0
        }
        schedule(buffer)
    }

    private fun schedule(buffer: dynamic) {
        if (closed) return
        val src = ctx.createBufferSource()
        src.buffer = buffer
        src.connect(gain)
        val at = max(nextTime, (ctx.currentTime as Double) + 0.05)
        src.start(at)
        nextTime = at + (buffer.duration as Double)
    }

    private fun concat(
        a: dynamic,
        b: dynamic,
    ): dynamic {
        val out: dynamic = js("new Uint8Array(a.length + b.length)")
        out.set(a, 0)
        out.set(b, a.length)
        return out
    }

    override fun pause() {
        if (!closed) AudioOut.suspendContext(ctx)
    }

    override fun resume() {
        if (!closed) AudioOut.resumeContext(ctx)
    }

    override fun setVolume(volume: Double) {
        gain?.gain?.value = volume
    }

    override fun close() {
        closed = true
        AudioOut.close(ctx)
    }
}

/** Whole pieces through an `<audio>` element (streaming playback off). */
private class ElementOutput(
    private val volume0: Double,
    private val sinkId: String?,
) : Output {
    private val audio: dynamic = js("new Audio()")
    private var url: String? = null
    private var closed = false

    init {
        audio.volume = volume0
    }

    suspend fun play(
        blob: dynamic,
        onSound: () -> Unit,
    ) {
        if (closed) return
        AudioOut.useSinkOn(audio, sinkId)
        url?.let { browser.URL.revokeObjectURL(it) }
        val u = browser.URL.createObjectURL(blob).unsafeCast<String>()
        url = u
        audio.src = u
        val ended = CompletableDeferred<Unit>()
        audio.onended = { _: dynamic -> ended.complete(Unit) }
        audio.onerror = { _: dynamic -> ended.completeExceptionally(IllegalStateException("audio error")) }
        audio.onplaying = { _: dynamic -> onSound() }
        audio.play().unsafeCast<Promise<Any?>>().await()
        ended.await()
    }

    override fun pause() {
        audio.pause()
    }

    override fun resume() {
        if (!closed) AudioOut.quietly(audio.play())
    }

    override fun setVolume(volume: Double) {
        audio.volume = volume
    }

    override fun close() {
        closed = true
        audio.onended = null
        audio.onerror = null
        audio.pause()
        audio.removeAttribute("src")
        url?.let { browser.URL.revokeObjectURL(it) }
        url = null
    }
}

/** The browser's speech synthesis. */
private class BrowserOutput(
    private val synth: dynamic,
) : Output {
    var volume = 1.0

    override fun pause() {
        synth.pause()
    }

    override fun resume() {
        synth.resume()
    }

    override fun setVolume(volume: Double) {
        // Applies from the next piece (an utterance's volume is fixed once it is spoken).
        this.volume = volume
    }

    override fun close() {
        synth.cancel()
    }
}

/** The browser's own voices (`speechSynthesis.getVoices()`), for the `browser` engine. */
object BrowserVoices : Store<List<BrowserVoice>>(emptyList()) {
    private var listening = false

    /** Load the list (it may arrive late: `voiceschanged`). */
    fun load() {
        val synth = browser.speechSynthesis ?: return
        refresh()
        if (!listening) {
            listening = true
            synth.addEventListener("voiceschanged", { _: dynamic -> refresh() })
        }
    }

    private fun refresh() {
        val synth = browser.speechSynthesis ?: return
        val list = synth.getVoices()
        val n = (list?.length as? Int) ?: 0
        set(
            (0 until n).map { i ->
                val v = list[i]
                BrowserVoice(v.voiceURI as String, v.name as String, (v.lang as? String).orEmpty(), v.localService == true)
            },
        )
    }

    /** The voice object for a stored id (its `voiceURI`, or its name). */
    fun find(id: String?): dynamic {
        if (id == null) return null
        val synth = browser.speechSynthesis ?: return null
        val list = synth.getVoices()
        val n = (list?.length as? Int) ?: 0
        for (i in 0 until n) {
            val v = list[i]
            if (v.voiceURI == id || v.name == id) return v
        }
        return null
    }
}

data class BrowserVoice(
    val id: String,
    val name: String,
    val lang: String,
    val local: Boolean,
)

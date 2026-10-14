package atrium.features.memoriesvoice

import atrium.core.conversation.DraftController
import atrium.core.conversation.DraftExtensionProps
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.js.clearInterval
import atrium.core.js.setInterval
import atrium.core.js.setTimeout
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLDivElement
import kotlin.js.Date

private enum class Phase { Idle, Starting, Recording, Transcribing }

/** Bars in the level meter (the newest level on the right). */
private const val METER_BARS = 5

/** A push-to-talk press shorter than this is a slip, not a recording. */
private const val MIN_HOLD_MS = 350.0

/**
 * Dictation in the composer (a draft extension in the Trailing slot, features/audio.md rule 3). Toggle mode: press
 * the microphone, speak, press "Done, transcribe" (Escape cancels). Push-to-talk: hold the microphone (pointer, Space
 * or Enter) while speaking and let go. The recording goes to `POST /audio/transcriptions` with the user's language,
 * model and prompt; the text is added to the draft and sent when "Send after dictation" is on. Stops by itself at the
 * server's recording limit. Hidden without `speech_to_text` / `chat.stt`.
 */
val DictationButton =
    FC<DraftExtensionProps>("MemoriesVoiceDictation") { props ->
        useStore(Auth)
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val (phase, setPhase) = useState(Phase.Idle)
        val (levels, setLevels) = useState { List(METER_BARS) { 0.0 } }
        val (elapsed, setElapsed) = useState(0.0)
        val recorder = useRef<Recorder>(null)
        val root = useRef<HTMLDivElement>(null)
        val startedAt = useRef(0.0)
        val controller = props.controller
        val prefs = DictationPrefs.of(settings?.dictation)
        val stt = setup.config?.stt
        val maxMs = (stt?.maxRecordingSeconds ?: 300) * 1000.0

        fun finish() {
            val rec = recorder.current ?: return
            recorder.current = null
            setPhase(Phase.Transcribing)
            AppScope.launch {
                try {
                    val recording = rec.stop()
                    if (recording.size == 0) {
                        toast(t("memories-voice.dictate.nothing", "Nothing was recorded. Try again."), ToastKind.Info)
                        return@launch
                    }
                    if (stt != null && recording.size > stt.maxFileBytes) {
                        toast(
                            t("memories-voice.dictate.big", "That recording is too long to transcribe. Try a shorter one."),
                            ToastKind.Error,
                        )
                        return@launch
                    }
                    val p = VoiceAccess.dictation
                    val text =
                        Server.audio
                            .createTranscription(
                                recording.blob,
                                fileName = recording.filename,
                                language = p.language,
                                model = p.model?.takeIf { m -> stt == null || m in stt.models },
                                prompt = p.prompt,
                            ).text
                            .trim()
                    if (text.isEmpty()) {
                        toast(t("memories-voice.dictate.silent", "Didn't catch any words. Try again."), ToastKind.Info)
                        return@launch
                    }
                    controller.append(text)
                    val form = root.current?.asDynamic()?.closest("form")
                    form?.querySelector("textarea")?.focus()
                    if (p.autoSend) {
                        val send = props.send
                        when {
                            send != null -> send()
                            form != null -> submitWhenReady(form, controller)
                        }
                    }
                } catch (e: ApiProblem) {
                    toast(transcriptionProblem(e), ToastKind.Error)
                } catch (e: RecorderError) {
                    toast(t("memories-voice.dictate.broken", "The recording failed. Try again."), ToastKind.Error)
                } finally {
                    setPhase(Phase.Idle)
                }
            }
        }

        fun cancel(quiet: Boolean = false) {
            recorder.current?.cancel()
            recorder.current = null
            setPhase(Phase.Idle)
            if (!quiet) toast(t("memories-voice.dictate.cancelled", "Dictation cancelled"), ToastKind.Info)
        }

        fun start() {
            if (recorder.current != null) return
            val rec = Recorder(stt?.mediaTypes.orEmpty())
            recorder.current = rec
            setPhase(Phase.Starting)
            AppScope.launch {
                try {
                    rec.start()
                    if (recorder.current !== rec) {
                        rec.release()
                        return@launch
                    }
                    startedAt.current = Date.now()
                    setElapsed(0.0)
                    setLevels(List(METER_BARS) { 0.0 })
                    setPhase(Phase.Recording)
                } catch (e: RecorderError) {
                    if (recorder.current === rec) recorder.current = null
                    setPhase(Phase.Idle)
                    toast(recorderMessage(e.reason), ToastKind.Error)
                }
            }
        }

        /** Push-to-talk released: transcribe, unless it was only a tap. */
        fun release() {
            val rec = recorder.current ?: return
            if (Date.now() - (startedAt.current ?: 0.0) < MIN_HOLD_MS || !rec.recording) {
                cancel(quiet = true)
                toast(t("memories-voice.dictate.hold", "Hold the microphone while you speak."), ToastKind.Info)
            } else {
                finish()
            }
        }

        // Meter and clock while recording; stops by itself at the limit.
        useEffect(phase) {
            if (phase != Phase.Recording) return@useEffect
            val timer =
                setInterval({
                    val rec = recorder.current
                    if (rec != null) {
                        val ms = Date.now() - (startedAt.current ?: 0.0)
                        setElapsed(ms)
                        setLevels { it.drop(1) + rec.level }
                        if (ms >= maxMs) finish()
                    }
                }, 100)
            val onKey: (dynamic) -> Unit = { e -> if (e.key == "Escape") cancel() }
            browser.document.addEventListener("keydown", onKey)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                clearInterval(timer)
                browser.document.removeEventListener("keydown", onKey)
            }
        }
        // Leaving the page (or the chat) drops a recording in progress.
        useEffect(Unit) {
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                recorder.current?.cancel()
                recorder.current = null
            }
        }

        if (!VoiceAccess.canDictate(setup.config)) return@FC

        div {
            this.ref = root
            className = cx("memories-voice-dictate", "memories-voice-dictate--live".takeIf { phase == Phase.Recording })
            asDynamic()["data-testid"] = "dictation"
            asDynamic()["data-phase"] = phase.name.lowercase()
            asDynamic()["data-mode"] = if (prefs.pushToTalk) "push_to_talk" else "toggle"
            when {
                phase == Phase.Transcribing -> {
                    span {
                        className = cx("memories-voice-busy")
                        asDynamic()["data-testid"] = "dictation-busy"
                        Spinner {
                            small = true
                            label = t("memories-voice.dictate.busy", "Transcribing…")
                        }
                    }
                }

                prefs.pushToTalk -> {
                    button {
                        type = "button".unsafeCast<ButtonType>()
                        className = cx("ui-icon-btn", "memories-voice-ptt", "memories-voice-ptt--live".takeIf { phase == Phase.Recording })
                        ariaLabel = t("memories-voice.dictate.hold-label", "Hold to dictate")
                        title = t("memories-voice.dictate.hold-label", "Hold to dictate")
                        asDynamic()["aria-pressed"] = (phase == Phase.Recording).toString()
                        asDynamic()["data-testid"] = "dictation-hold"
                        onPointerDown = { e ->
                            e.preventDefault()
                            e.currentTarget.asDynamic().setPointerCapture(e.pointerId)
                            start()
                        }
                        onPointerUp = { release() }
                        onPointerCancel = { cancel(quiet = true) }
                        onKeyDown = { e ->
                            if ((e.key == " " || e.key == "Enter") && !e.repeat) {
                                e.preventDefault()
                                start()
                            }
                        }
                        onKeyUp = { e ->
                            if (e.key == " " || e.key == "Enter") {
                                e.preventDefault()
                                release()
                            }
                        }
                        onBlur = { if (recorder.current != null) release() }
                        Icon { name = IconName.Mic }
                    }
                    if (phase == Phase.Recording) {
                        Meter {
                            this.levels = levels
                            this.elapsed = elapsed
                        }
                    }
                }

                phase == Phase.Recording -> {
                    IconButton {
                        icon = IconName.Close
                        label = t("memories-voice.dictate.cancel", "Cancel dictation")
                        size = ButtonSize.Sm
                        testId = "dictation-cancel"
                        onClick = { cancel() }
                    }
                    Meter {
                        this.levels = levels
                        this.elapsed = elapsed
                    }
                    IconButton {
                        icon = IconName.Check
                        label = t("memories-voice.dictate.done", "Done, transcribe")
                        testId = "dictation-done"
                        extraClass = "memories-voice-done"
                        onClick = { finish() }
                    }
                }

                else -> {
                    IconButton {
                        icon = IconName.Mic
                        label = t("memories-voice.dictate", "Dictate")
                        testId = "dictation-start"
                        disabled = phase == Phase.Starting
                        onClick = { start() }
                    }
                }
            }
            span {
                className = cx("sr-only")
                role = atrium.core.ui.role("status")
                +when (phase) {
                    Phase.Recording -> {
                        if (prefs.pushToTalk) {
                            t("memories-voice.dictate.live-ptt", "Recording. Let go to transcribe.")
                        } else {
                            t("memories-voice.dictate.live", "Recording. Press Escape to cancel.")
                        }
                    }

                    Phase.Transcribing -> {
                        t("memories-voice.dictate.busy", "Transcribing…")
                    }

                    else -> {
                        ""
                    }
                }
            }
        }
    }

private external interface MeterProps : react.Props {
    var levels: List<Double>
    var elapsed: Double
}

private val Meter =
    FC<MeterProps>("MemoriesVoiceMeter") { props ->
        div {
            className = cx("memories-voice-meter")
            asDynamic()["data-testid"] = "dictation-meter"
            ariaHidden = true
            for ((i, l) in props.levels.withIndex()) {
                span {
                    key = react.Key(i.toString())
                    className = cx("memories-voice-meter-bar")
                    val style = js("({})")
                    style.transform = "scaleY(${(0.15 + l * 0.85).coerceIn(0.15, 1.0)})"
                    asDynamic().style = style
                }
            }
        }
        span {
            className = cx("memories-voice-clock")
            role = atrium.core.ui.role("timer")
            asDynamic()["data-testid"] = "dictation-time"
            ariaLabel = t("memories-voice.dictate.time", "Recording time {time}", "time" to formatClock(props.elapsed))
            +formatClock(props.elapsed)
        }
    }

/** A refused or failed transcription in words (rules 1–3). */
fun transcriptionProblem(e: ApiProblem): String =
    when (e.code) {
        "audio.too_long" -> {
            t("memories-voice.dictate.too-long", "That recording is too long. Keep dictations shorter.")
        }

        "audio.unreadable" -> {
            t("memories-voice.dictate.unreadable", "The server couldn't read the recording. Try again.")
        }

        ApiProblem.UPSTREAM_ERROR, ApiProblem.UPSTREAM_TIMEOUT -> {
            t("memories-voice.dictate.upstream", "The transcription service didn't answer. Try again in a moment.")
        }

        ApiProblem.RATE_LIMITED -> {
            t(
                "memories-voice.dictate.rate",
                "Too many requests. Try again in {s} seconds.",
                "s" to (e.retryAfterSeconds ?: 30),
            )
        }

        ApiProblem.FEATURE_DISABLED, ApiProblem.PERMISSION_DENIED -> {
            t("memories-voice.dictate.off", "Dictation is turned off for your account.")
        }

        ApiProblem.VALIDATION_FAILED -> {
            if (e.errors.any { it.code == "audio.model_not_allowed" }) {
                t("memories-voice.dictate.model", "Your transcription model isn't offered any more. Choose another in Settings › Voice.")
            } else {
                e.text
            }
        }

        else -> {
            t("memories-voice.dictate.failed", "Couldn't transcribe: {detail}", "detail" to e.text)
        }
    }

private fun recorderMessage(reason: RecorderError.Reason): String =
    when (reason) {
        RecorderError.Reason.Denied -> {
            t("memories-voice.dictate.denied", "Microphone access is blocked. Allow it for this site in your browser to dictate.")
        }

        RecorderError.Reason.NoDevice -> {
            t("memories-voice.dictate.no-mic", "No microphone found.")
        }

        RecorderError.Reason.Unsupported -> {
            t("memories-voice.dictate.unsupported", "This browser can't record audio here (it needs a secure https connection).")
        }

        RecorderError.Reason.Failed -> {
            t("memories-voice.dictate.start-failed", "Couldn't start the microphone.")
        }
    }

/**
 * For composers that give extensions no `send`: submit the composer's form once it has picked up the new text (its
 * send button is enabled; it re-renders after the draft changes). Gives up after ~1.5 s (e.g. while a reply streams).
 */
private fun submitWhenReady(
    form: dynamic,
    controller: DraftController,
    tries: Int = 50,
) {
    val ready = form.querySelector("button[type=\"submit\"]:not([disabled])")
    when {
        controller.value.text.isBlank() -> {}

        ready != null -> {
            form.requestSubmit()
        }

        tries > 0 -> {
            setTimeout({ submitWhenReady(form, controller, tries - 1) }, 30)
        }
    }
}

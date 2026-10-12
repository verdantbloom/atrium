package atrium.features.memoriesvoice

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.js.clearInterval
import atrium.core.js.setInterval
import atrium.core.js.setTimeout
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerExtensionProps
import atrium.core.settings.UserSettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLDivElement
import kotlin.js.Date

private enum class Phase { Idle, Starting, Recording, Transcribing }

/** Longest dictation; the recording stops by itself after this. */
private const val MAX_RECORDING_MS = 5 * 60 * 1000.0

/** Bars in the level meter (the newest level on the right). */
private const val METER_BARS = 5

/**
 * The microphone in the composer (Trailing slot). Click to record; while recording it shows the level, the time,
 * Cancel and Done. Done sends the recording to the server's transcription and appends the text to the message
 * (and sends it when "Send after dictation" is on). Escape cancels. Hidden without the `chat.stt` permission.
 */
val DictationButton =
    FC<ComposerExtensionProps>("MemoriesVoiceDictation") { props ->
        val user = useStore(Session).user
        val (phase, setPhase) = useState(Phase.Idle)
        val (levels, setLevels) = useState { List(METER_BARS) { 0.0 } }
        val (elapsed, setElapsed) = useState(0.0)
        val recorder = useRef<Recorder>(null)
        val root = useRef<HTMLDivElement>(null)
        val startedAt = useRef(0.0)
        val controller = props.controller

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
                    val text = AudioApi.transcribe(recording.blob, recording.filename).text.trim()
                    if (text.isEmpty()) {
                        toast(t("memories-voice.dictate.silent", "Didn't catch any words. Try again."), ToastKind.Info)
                        return@launch
                    }
                    controller.append(text)
                    val form = root.current?.asDynamic()?.closest("form")
                    form?.querySelector("textarea")?.focus()
                    if (VoicePrefs.fromUi(UserSettings.ui).autoSend && form != null) submitWhenReady(form, controller)
                } catch (e: ApiError) {
                    toast(t("memories-voice.dictate.failed", "Couldn't transcribe: {detail}", "detail" to e.detail), ToastKind.Error)
                } catch (e: RecorderError) {
                    toast(t("memories-voice.dictate.broken", "The recording failed. Try again."), ToastKind.Error)
                } finally {
                    setPhase(Phase.Idle)
                }
            }
        }

        fun cancel() {
            recorder.current?.cancel()
            recorder.current = null
            setPhase(Phase.Idle)
            toast(t("memories-voice.dictate.cancelled", "Dictation cancelled"), ToastKind.Info)
        }

        fun start() {
            val rec = Recorder()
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
                    recorder.current = null
                    setPhase(Phase.Idle)
                    toast(recorderMessage(e.reason), ToastKind.Error)
                }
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
                        if (ms >= MAX_RECORDING_MS) finish()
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

        if (!VoiceAccess.canDictate(user)) return@FC

        div {
            this.ref = root
            className = cx("memories-voice-dictate", "memories-voice-dictate--live".takeIf { phase == Phase.Recording })
            asDynamic()["data-testid"] = "dictation"
            asDynamic()["data-phase"] = phase.name.lowercase()
            when (phase) {
                Phase.Idle, Phase.Starting -> {
                    IconButton {
                        icon = IconName.Mic
                        label = t("memories-voice.dictate", "Dictate")
                        testId = "dictation-start"
                        disabled = phase == Phase.Starting
                        onClick = { start() }
                    }
                }

                Phase.Recording -> {
                    IconButton {
                        icon = IconName.Close
                        label = t("memories-voice.dictate.cancel", "Cancel dictation")
                        size = ButtonSize.Sm
                        testId = "dictation-cancel"
                        onClick = { cancel() }
                    }
                    div {
                        className = cx("memories-voice-meter")
                        asDynamic()["data-testid"] = "dictation-meter"
                        ariaHidden = true
                        for ((i, l) in levels.withIndex()) {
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
                        ariaLabel = t("memories-voice.dictate.time", "Recording time {time}", "time" to formatClock(elapsed))
                        +formatClock(elapsed)
                    }
                    IconButton {
                        icon = IconName.Check
                        label = t("memories-voice.dictate.done", "Done, transcribe")
                        testId = "dictation-done"
                        extraClass = "memories-voice-done"
                        onClick = { finish() }
                    }
                }

                Phase.Transcribing -> {
                    span {
                        className = cx("memories-voice-busy")
                        asDynamic()["data-testid"] = "dictation-busy"
                        Spinner {
                            small = true
                            label = t("memories-voice.dictate.busy", "Transcribing…")
                        }
                    }
                }
            }
            span {
                className = cx("sr-only")
                role = atrium.core.ui.role("status")
                +when (phase) {
                    Phase.Recording -> t("memories-voice.dictate.live", "Recording. Press Escape to cancel.")
                    Phase.Transcribing -> t("memories-voice.dictate.busy", "Transcribing…")
                    else -> ""
                }
            }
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
 * Send the message once the composer has picked up the new text (its send button is enabled): the composer re-renders
 * after the controller changes. Gives up after ~1.5 s (for example while a reply is still streaming).
 */
private fun submitWhenReady(
    form: dynamic,
    controller: ComposerController,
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

/**
 * Keeps the completion's `features.memory` flag in line with "Use memories in chats" (renders nothing). The server
 * then adds the user's memories to the model's context.
 */
val MemoryFlag =
    FC<ComposerExtensionProps>("MemoriesVoiceMemoryFlag") { props ->
        val ui = useStore(UserSettings).ui
        val config = useStore(Config)
        val user = useStore(Session).user
        val on = VoicePrefs.memoryOn(ui) && VoiceAccess.memoriesEnabled(config) && VoiceAccess.canUseMemories(user)
        useEffect(on, props.controller) {
            if (("memory" in props.controller.value.options.features) != on) props.controller.setFeature("memory", on)
        }
    }

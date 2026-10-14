package atrium.features.memoriesvoice

import atrium.core.i18n.t
import atrium.core.js.browser
import atrium.core.server.AudioVoicePreviewRequest
import atrium.core.server.UserSettingsUpdate
import atrium.core.server.UserSettingsUpdateVoice
import atrium.core.session.Auth
import atrium.core.session.MySettings
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.output
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState
import web.html.InputType
import kotlin.js.Promise
import kotlin.math.roundToInt

/** The sample the browser's own voices read (the server speaks its own sample sentence per language). */
private const val BROWSER_SAMPLE = "Hello! This is how replies will sound when Atrium reads them to you."

/** Save a change of the `voice` settings; [clear] names `voice` fields to reset (`blend`, `voiceId`). */
fun saveVoice(
    change: UserSettingsUpdateVoice,
    clear: Set<String> = emptySet(),
    quiet: Boolean = false,
) = saveSetting(UserSettingsUpdate(voice = change), clear.map { "voice.$it" }.toSet(), quiet)

/**
 * Settings › Voice (features/audio.md rule 17): the voice (grouped by language, each with a preview), or a blend of up
 * to three voices; language; speed (presets and steps of 0.05); volume; output device; fast start; streaming playback;
 * sound cues; reading new replies aloud; model voices; the shortcuts; the reading history on this device; and the
 * dictation choices. With the `browser` engine the browser's own voices are listed instead.
 */
val VoiceTab =
    FC<Props>("VoiceTab") {
        val settings = useStore(MySettings)
        useStore(Auth)
        val setup = useStore(AudioSetup)
        val config = setup.config
        val canListen = VoiceAccess.canListen(config)
        val canDictate = VoiceAccess.canDictate(config)

        useEffect(Unit) {
            AudioSetup.reload()
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                // Leaving the tab ends a preview.
                val k = SpeechPlayer.value.key
                if (k != null && (k == "sample" || k.startsWith("preview:"))) SpeechPlayer.stop()
            }
        }

        div {
            className = cx("memories-voice-stack")
            asDynamic()["data-testid"] = "voice-settings"
            if (settings == null) {
                Skeleton { lines = 6 }
                return@div
            }
            if (!VoiceAccess.canChangeSettings()) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("memories-voice.voice.managed", "Your administrator manages your settings: you can listen, but not change how.")
                }
            }
            if (!canListen) {
                Card {
                    title = t("memories-voice.voice.read", "Reading aloud")
                    Notice {
                        kind = NoticeKind.Plain
                        +if (!Auth.feature("text_to_speech")) {
                            t("memories-voice.voice.tts-off", "Reading aloud is turned off on this server.")
                        } else {
                            t("memories-voice.voice.tts-denied", "Your administrator hasn't enabled reading aloud for your account.")
                        }
                    }
                }
            } else {
                ReadingCard {}
                if (config?.tts?.blendSupported == true && !VoiceAccess.browserMode(config)) BlendCard {}
                PlaybackCard {}
                ShortcutsCard {}
                HistoryCard {}
            }
            if (canDictate) {
                DictationCard {}
            } else {
                Card {
                    title = t("memories-voice.voice.dictation", "Dictation")
                    Notice {
                        kind = NoticeKind.Plain
                        +if (!Auth.feature("speech_to_text")) {
                            t("memories-voice.voice.stt-off", "Dictation is turned off on this server.")
                        } else {
                            t("memories-voice.voice.stt-denied", "Your administrator hasn't enabled dictation for your account.")
                        }
                    }
                }
            }
        }
    }

/** The voice, its language and speed, and a sample. */
private val ReadingCard =
    FC<Props>("MemoriesVoiceReading") {
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val player = useStore(SpeechPlayer)
        val prefs = VoicePrefs.of(settings?.voice)
        val browserMode = VoiceAccess.browserMode(setup.config)
        val editable = VoiceAccess.canChangeSettings()
        useEffect(browserMode) { if (browserMode) BrowserVoices.load() else AudioSetup.voices() }

        val (speed, setSpeed) = useState(prefs.speed)
        useEffect(prefs.speed) { setSpeed(prefs.speed) }
        // Save the slider's value once it rests.
        useEffect(speed) {
            if (Speeds.snap(speed) == prefs.speed) return@useEffect
            delay(400)
            saveVoice(UserSettingsUpdateVoice(speed = Speeds.snap(speed)), quiet = true)
        }

        val sampling = player.key == "sample"
        Card {
            title = t("memories-voice.voice.read", "Reading aloud")
            description =
                if (browserMode) {
                    t(
                        "memories-voice.voice.read-browser",
                        "Your browser's own voices read replies on this server. Use the speaker button under a reply.",
                    )
                } else {
                    t("memories-voice.voice.read-desc", "Replies are spoken by the server. Use the speaker button under a reply.")
                }
            testId = "voice-reading"
            actions =
                react.Fragment.create {
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = if (sampling) IconName.Stop else IconName.Volume
                        loading = sampling && player.status == PlayerState.Status.Loading
                        testId = "voice-sample"
                        onClick = {
                            if (sampling) {
                                SpeechPlayer.stop()
                            } else {
                                val choice =
                                    speechChoice(
                                        prefs.copy(speed = Speeds.snap(speed)),
                                        null,
                                        setup.config?.tts?.blendSupported ?: true,
                                    )
                                SpeechPlayer.preview(
                                    "sample",
                                    AudioVoicePreviewRequest(
                                        voice = choice.voice,
                                        blend = choice.blend,
                                        speed = choice.speed,
                                        language = choice.language,
                                    ),
                                    BROWSER_SAMPLE,
                                    choice,
                                )
                            }
                        }
                        +if (sampling) t("memories-voice.voice.sample-stop", "Stop") else t("memories-voice.voice.sample", "Play a sample")
                    }
                }
            if (browserMode) {
                BrowserVoicePicker {}
            } else {
                VoicePicker {}
            }
            fieldset {
                className = cx("memories-voice-fieldset")
                asDynamic()["data-testid"] = "voice-speed"
                legend {
                    className = cx("memories-voice-row-label")
                    +t("memories-voice.voice.speed", "Speed")
                }
                div {
                    className = cx("memories-voice-chips")
                    for (p in setup.config
                        ?.tts
                        ?.speedPresets
                        ?.takeIf { it.isNotEmpty() } ?: Speeds.PRESETS) {
                        Chip {
                            key = react.Key(p.toString())
                            label = Speeds.label(p)
                            pressed = Speeds.snap(speed) == Speeds.snap(p)
                            small = true
                            testId = "voice-speed-${Speeds.label(p).removeSuffix("×")}"
                            onClick = { if (editable) setSpeed(p) }
                        }
                    }
                }
                Range {
                    label = t("memories-voice.voice.speed-fine", "Fine speed")
                    inputId = "voice-speed-range"
                    min = Speeds.MIN
                    max = Speeds.MAX
                    step = setup.config?.tts?.speedStep ?: Speeds.STEP
                    value = speed
                    disabled = !editable
                    text = Speeds.label(Speeds.snap(speed))
                    onChange = { setSpeed(Speeds.snap(it)) }
                }
            }
        }
    }

/** The server's voices grouped by language, each with a preview button (rule 9). */
private val VoicePicker =
    FC<Props>("MemoriesVoicePicker") {
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val player = useStore(SpeechPlayer)
        val prefs = VoicePrefs.of(settings?.voice)
        val list = setup.voices
        val editable = VoiceAccess.canChangeSettings()
        val usingBlend = prefs.blend != null && setup.config?.tts?.blendSupported == true
        val defaultId = list?.defaultVoice ?: setup.config?.tts?.defaultVoice
        val defaultName = list?.items?.firstOrNull { it.id == defaultId }?.name ?: defaultId

        fun choose(id: String?) {
            if (id == null) {
                saveVoice(UserSettingsUpdateVoice(), clear = setOf("voiceId", "blend"))
            } else {
                saveVoice(UserSettingsUpdateVoice(voiceId = id), clear = setOf("blend"))
            }
        }

        fun preview(id: String) {
            val key = "preview:$id"
            if (player.key == key) {
                SpeechPlayer.stop()
                return
            }
            SpeechPlayer.preview(
                key,
                AudioVoicePreviewRequest(voice = id, speed = prefs.speed, language = prefs.language),
                BROWSER_SAMPLE,
                SpeechChoice(voice = id, speed = prefs.speed, language = prefs.language),
            )
        }

        when {
            setup.voicesError != null -> {
                Notice {
                    kind = NoticeKind.Error
                    +t("memories-voice.voice.voices-failed", "Couldn't load the voices: {detail}", "detail" to setup.voicesError.text)
                }
            }

            list == null -> {
                Skeleton { lines = 4 }
            }

            else -> {
                list.error?.let {
                    Notice {
                        kind = NoticeKind.Warn
                        +t("memories-voice.voice.engine-note", "The voice engine reports: {detail}", "detail" to it)
                    }
                }
                if (usingBlend) {
                    Notice {
                        kind = NoticeKind.Info
                        +t(
                            "memories-voice.voice.blend-active",
                            "Your own blend is your voice (see Voice blend). Pick a voice here to use it instead.",
                        )
                    }
                }
                val groups = groupVoices(list.items, list.languages, t("memories-voice.voice.other", "Other voices"))
                fieldset {
                    className = cx("memories-voice-fieldset")
                    legend {
                        className = cx("memories-voice-row-label")
                        +t("memories-voice.voice.voice", "Voice")
                    }
                    div {
                        className = cx("memories-voice-voices")
                        role = atrium.core.ui.role("radiogroup")
                        ariaLabel = t("memories-voice.voice.voice", "Voice")
                        asDynamic()["data-testid"] = "voice-picker"
                        VoiceOption {
                            id = ""
                            label =
                                defaultName?.let { t("memories-voice.voice.default-named", "Server default ({name})", "name" to it) }
                                    ?: t("memories-voice.voice.default", "Server default")
                            checked = !usingBlend && prefs.voiceId == null
                            disabled = !editable
                            onChoose = { choose(null) }
                        }
                        for (g in groups) {
                            div {
                                key = react.Key(g.code ?: "other")
                                className = cx("memories-voice-lang")
                                asDynamic()["data-testid"] = "voice-group"
                                asDynamic()["data-lang"] = g.code ?: ""
                                div {
                                    className = cx("memories-voice-lang-head")
                                    span { +g.name }
                                    if (!g.available) {
                                        span {
                                            className = cx("memories-voice-lang-note")
                                            +t("memories-voice.voice.unavailable", "not available on this server")
                                        }
                                    }
                                }
                                for (v in g.voices) {
                                    VoiceOption {
                                        key = react.Key(v.id)
                                        id = v.id
                                        label = v.name
                                        detail = v.gender?.let { genderLabel(it) }
                                        checked = !usingBlend && prefs.voiceId == v.id
                                        disabled = !editable || !v.available
                                        title = if (!v.available) unavailableLabel(v.unavailableReason) else null
                                        onChoose = { choose(v.id) }
                                        previewing = player.key == "preview:${v.id}"
                                        onPreview = if (v.available) ({ preview(v.id) }) else null
                                    }
                                }
                            }
                        }
                        prefs.voiceId?.takeIf { id -> list.items.none { it.id == id } }?.let { missing ->
                            VoiceOption {
                                id = missing
                                label = t("memories-voice.voice.missing", "{id} (not offered now)", "id" to missing)
                                checked = !usingBlend
                                disabled = true
                                onChoose = {}
                            }
                        }
                    }
                }
                div {
                    asDynamic()["data-testid"] = "voice-language"
                    SelectField {
                        label = t("memories-voice.voice.language", "Pronunciation")
                        value = prefs.language.orEmpty()
                        disabled = !editable
                        hint = t("memories-voice.voice.language-hint", "Read with the rules of this language. Usually the voice's own.")
                        options =
                            buildList {
                                add(SelectOption("", t("memories-voice.voice.language-voice", "The voice's language")))
                                list.languages.filter { it.available }.forEach { add(SelectOption(it.code, it.name)) }
                                prefs.language
                                    ?.takeIf { l ->
                                        list.languages.none { it.code == l && it.available }
                                    }?.let { add(SelectOption(it, it)) }
                            }
                        onChange = { v ->
                            if (v.isEmpty()) {
                                saveVoice(UserSettingsUpdateVoice(), clear = setOf("language"))
                            } else {
                                saveVoice(UserSettingsUpdateVoice(language = v))
                            }
                        }
                    }
                }
            }
        }
    }

/** The browser's own voices, grouped by language (the `browser` engine). */
private val BrowserVoicePicker =
    FC<Props>("MemoriesVoiceBrowserPicker") {
        val settings = useStore(MySettings)
        val voices = useStore(BrowserVoices)
        val player = useStore(SpeechPlayer)
        val prefs = VoicePrefs.of(settings?.voice)
        val editable = VoiceAccess.canChangeSettings()
        if (browser.speechSynthesis == null) {
            Notice {
                kind = NoticeKind.Warn
                +t("memories-voice.voice.no-synth", "This browser has no voices of its own, so it can't read aloud.")
            }
            return@FC
        }
        val groups = voices.groupBy { it.lang.ifBlank { "?" } }.entries.sortedBy { it.key }
        fieldset {
            className = cx("memories-voice-fieldset")
            legend {
                className = cx("memories-voice-row-label")
                +t("memories-voice.voice.voice", "Voice")
            }
            div {
                className = cx("memories-voice-voices")
                role = atrium.core.ui.role("radiogroup")
                ariaLabel = t("memories-voice.voice.voice", "Voice")
                asDynamic()["data-testid"] = "voice-picker"
                VoiceOption {
                    id = ""
                    label = t("memories-voice.voice.browser-default", "Browser default")
                    checked = prefs.voiceId == null
                    disabled = !editable
                    onChoose = { saveVoice(UserSettingsUpdateVoice(), clear = setOf("voiceId", "blend")) }
                }
                if (voices.isEmpty()) {
                    span {
                        className = cx("memories-voice-lang-note")
                        +t("memories-voice.voice.browser-loading", "Looking for the browser's voices…")
                    }
                }
                for ((lang, vs) in groups.map { it.key to it.value }) {
                    div {
                        key = react.Key(lang)
                        className = cx("memories-voice-lang")
                        asDynamic()["data-testid"] = "voice-group"
                        div {
                            className = cx("memories-voice-lang-head")
                            span { +lang }
                        }
                        for (v in vs) {
                            VoiceOption {
                                key = react.Key(v.id)
                                id = v.id
                                label = v.name
                                detail = if (v.local) null else t("memories-voice.voice.online", "online")
                                checked = prefs.voiceId == v.id
                                disabled = !editable
                                onChoose = { saveVoice(UserSettingsUpdateVoice(voiceId = v.id), clear = setOf("blend")) }
                                previewing = player.key == "preview:${v.id}"
                                onPreview = {
                                    SpeechPlayer.preview(
                                        "preview:${v.id}",
                                        AudioVoicePreviewRequest(voice = v.id),
                                        BROWSER_SAMPLE,
                                        SpeechChoice(voice = v.id, speed = prefs.speed, language = prefs.language),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private fun genderLabel(g: String): String =
    when (g) {
        "female" -> t("memories-voice.voice.female", "female")
        "male" -> t("memories-voice.voice.male", "male")
        else -> g
    }

private fun unavailableLabel(reason: String?): String =
    when (reason) {
        "phonemizer_missing" -> t("memories-voice.voice.no-espeak", "Needs espeak-ng on the server")
        "model_missing" -> t("memories-voice.voice.no-model", "The voice model isn't installed on the server")
        else -> t("memories-voice.voice.not-available", "Not available")
    }

private external interface VoiceOptionProps : Props {
    var id: String
    var label: String
    var detail: String?
    var checked: Boolean
    var disabled: Boolean?
    var title: String?
    var onChoose: () -> Unit
    var previewing: Boolean?
    var onPreview: (() -> Unit)?
}

/** One voice: a radio button with its name, and a preview button. */
private val VoiceOption =
    FC<VoiceOptionProps>("MemoriesVoiceOption") { props ->
        val inputId = "voice-opt-" + props.id.ifEmpty { "default" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
        div {
            className = cx("memories-voice-option", "memories-voice-option--on".takeIf { props.checked })
            asDynamic()["data-testid"] = "voice-option"
            asDynamic()["data-voice"] = props.id
            props.title?.let { title = it }
            input {
                id = atrium.core.ui.id(inputId)
                type = "radio".unsafeCast<InputType>()
                name = "memories-voice-voice"
                checked = props.checked
                disabled = props.disabled == true
                onChange = { props.onChoose() }
            }
            label {
                htmlFor = atrium.core.ui.id(inputId)
                className = cx("memories-voice-option-label")
                span { +props.label }
                props.detail?.let {
                    span {
                        className = cx("memories-voice-option-detail")
                        +it
                    }
                }
            }
            props.onPreview?.let { onPreview ->
                IconButton {
                    icon = if (props.previewing == true) IconName.Stop else IconName.Volume
                    label =
                        if (props.previewing == true) {
                            t("memories-voice.voice.preview-stop", "Stop preview")
                        } else {
                            t("memories-voice.voice.preview", "Preview {name}", "name" to props.label)
                        }
                    size = ButtonSize.Sm
                    testId = "voice-preview"
                    onClick = onPreview
                }
            }
        }
    }

external interface RangeProps : Props {
    var label: String
    var inputId: String
    var min: Double
    var max: Double
    var step: Double
    var value: Double
    var text: String
    var disabled: Boolean?
    var onChange: (Double) -> Unit
}

/** A labelled slider with its value shown next to it. */
val Range =
    FC<RangeProps>("MemoriesVoiceRange") { props ->
        div {
            className = cx("memories-voice-range")
            label {
                htmlFor = atrium.core.ui.id(props.inputId)
                className = cx("memories-voice-range-label")
                +props.label
            }
            input {
                id = atrium.core.ui.id(props.inputId)
                type = "range".unsafeCast<InputType>()
                className = cx("memories-voice-slider")
                min = props.min
                max = props.max
                step = props.step
                value = props.value.toString()
                disabled = props.disabled == true
                asDynamic()["aria-valuetext"] = props.text
                asDynamic()["data-testid"] = props.inputId
                onChange = { e ->
                    e.target.value
                        .toDoubleOrNull()
                        ?.let { props.onChange(it) }
                }
            }
            output {
                className = cx("memories-voice-range-value")
                htmlFor = atrium.core.ui.id(props.inputId)
                +props.text
            }
        }
    }

/** Percent text for a 0–1 volume. */
fun percent(v: Double): String = "${(v * 100).roundToInt()} %"

/** The audio outputs the browser lists (labels need a granted microphone; else numbered). */
suspend fun audioOutputs(): List<Pair<String, String>> {
    val devices = browser.navigator.mediaDevices ?: return emptyList()
    if (devices.enumerateDevices == null) return emptyList()
    val list: dynamic =
        try {
            devices.enumerateDevices().unsafeCast<Promise<dynamic>>().await()
        } catch (_: Throwable) {
            return emptyList()
        }
    val n = list.length as Int
    var count = 0
    return (0 until n).mapNotNull { i ->
        val d = list[i]
        if (d.kind != "audiooutput" || d.deviceId == "default" || (d.deviceId as String).isEmpty()) return@mapNotNull null
        count++
        d.deviceId as String to ((d.label as? String)?.takeIf { it.isNotBlank() } ?: "Output $count")
    }
}

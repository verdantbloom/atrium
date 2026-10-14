package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.AudioVoice
import atrium.core.server.Server
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.InputType
import web.html.checkbox

private fun stt(vararg k: String) = path("stt", *k)

private fun tts(vararg k: String) = path("tts", *k)

private fun kokoro(k: String) = path("tts", "kokoro", k)

val AUDIO_RULES =
    listOf(
        NumberRule(stt("maxDurationSeconds"), "Longest recording", min = 10.0, max = 3600.0),
        NumberRule(tts("speed"), "Speed", min = 0.5, max = 2.0, integer = false),
        NumberRule(tts("sampleRate"), "Sample rate"),
        NumberRule(tts("maxCharsPerRequest"), "Longest text", min = 100.0, max = 20000.0),
        NumberRule(tts("dailyCharsPerUser"), "Daily characters", min = 0.0, max = 100_000_000.0),
        NumberRule(tts("cacheDays"), "Keep cached speech", min = 1.0, max = 365.0),
        NumberRule(kokoro("workers"), "Workers", min = 0.0, max = 8.0),
        NumberRule(kokoro("onnxThreads"), "Threads", min = 0.0, max = 64.0),
        NumberRule(kokoro("styleIndex"), "Style row", min = 0.0, max = 509.0, empty = JsonNull),
    )

val AUDIO_LISTS: ListRules = mapOf(stt("models") to ::parseList, tts("openai", "voices") to ::parseList)

val AUDIO_SECRETS =
    listOf(
        SecretRule(stt("openai", "apiKey"), listOf(stt("openai", "baseUrl"))),
        SecretRule(tts("openai", "apiKey"), listOf(tts("openai", "baseUrl"))),
    )

val TTS_ENGINES =
    listOf(
        SelectOption("kokoro", "Built in (runs on this server)"),
        SelectOption("openai", "OpenAI-compatible speech service"),
        SelectOption("browser", "The browser's own voices"),
        SelectOption("none", "Off"),
    )

val STT_ENGINES =
    listOf(
        SelectOption("none", "Off"),
        SelectOption("openai", "OpenAI-compatible transcription service"),
    )

val AUDIO_LANGUAGES =
    listOf(
        SelectOption("", "From the voice"),
        SelectOption("en-US", "English (US)"),
        SelectOption("en-GB", "English (UK)"),
        SelectOption("es", "Spanish"),
        SelectOption("fr", "French"),
        SelectOption("hi", "Hindi"),
        SelectOption("it", "Italian"),
        SelectOption("ja", "Japanese"),
        SelectOption("pt-BR", "Portuguese (Brazil)"),
        SelectOption("zh", "Chinese"),
    )

val AUDIO_FORMATS = listOf(SelectOption("wav", "WAV"), SelectOption("mp3", "MP3"), SelectOption("opus", "Opus (Ogg)"))

val SAMPLE_RATES =
    listOf(16000, 22050, 24000, 44100, 48000).map {
        SelectOption(
            "$it",
            "$it Hz" + if (it == 24000) " (the model's own)" else "",
        )
    }

val SPLIT_ON =
    listOf(
        SelectOption("sentences", "Sentences"),
        SelectOption("paragraphs", "Paragraphs"),
        SelectOption("none", "Don't split"),
    )

val KOKORO_PRECISIONS =
    listOf(
        SelectOption("int8", "int8: 88 MB, fastest on CPUs"),
        SelectOption("fp16", "fp16: 169 MB"),
        SelectOption("fp32", "fp32: 310 MB"),
    )

val UNLOAD_AFTER =
    listOf(
        SelectOption("never", "Never"),
        SelectOption("immediately", "Right after each use"),
        SelectOption("after_2_minutes", "After 2 idle minutes"),
        SelectOption("after_5_minutes", "After 5 idle minutes"),
        SelectOption("after_10_minutes", "After 10 idle minutes"),
        SelectOption("after_15_minutes", "After 15 idle minutes"),
        SelectOption("after_1_hour", "After an idle hour"),
    )

/** Audio checks the page can make before saving (the server checks the rest, e.g. an espeak-ng that isn't one). */
fun checkAudio(d: JsonObject): FieldErrors =
    buildMap {
        for (p in listOf(stt("openai", "baseUrl"), tts("openai", "baseUrl"))) checkUrl(d.text(p))?.let { put(pathKey(p), it) }
        if (d.text(tts("engine")) == "openai" && d.text(tts("voice")).isBlank()) {
            put(pathKey(tts("voice")), "The speech service needs a default voice.")
        }
        for (k in listOf("modelDir", "optimizedModelCacheDir", "espeakPath", "espeakDataPath")) {
            val v = d.text(kokoro(k)).trim()
            if (v.isNotEmpty() && !v.startsWith("/")) put(pathKey(kokoro(k)), "Use an absolute path (starting with /).")
        }
    }

/** The voices an admin allows (empty = all), read from the draft. */
fun allowedVoicesOf(d: JsonObject?): List<String> = (d?.at(tts("allowedVoices")) as? JsonArray)?.mapNotNull { it.str }.orEmpty()

/** One line per fact of the engine's `state` (rule 16). */
fun kokoroStateLines(state: JsonObject?): List<CheckLine> {
    val k = state?.get("kokoro") as? JsonObject ?: return emptyList()

    fun flag(key: String) = k.flag(path(key))
    return listOf(
        CheckLine("Model files", flag("modelFilesPresent"), if (flag("modelFilesPresent")) null else "missing or not the expected files"),
        CheckLine(
            "Model in memory",
            flag("loaded"),
            k.text(path("loadedPrecision")).ifEmpty { null }?.let { "precision $it" } ?: "loaded on first use",
        ),
        CheckLine("Workers and threads", true, "${k.text(path("workers"))} workers, ${k.text(path("onnxThreads"))} threads each"),
        CheckLine(
            "espeak-ng",
            flag("espeakAvailable"),
            k.text(path("espeakVersion")).ifEmpty { null } ?: "not found: voices that need it are unavailable",
        ),
        CheckLine(
            "MP3 encoder",
            state.flag(path("mp3EncoderAvailable")),
            if (state.flag(path("mp3EncoderAvailable"))) null else "MP3 isn't offered",
        ),
    ) + listOfNotNull(k.text(path("lastError")).ifEmpty { null }?.let { CheckLine("Last error", false, it) })
}

/** Admin › Settings › Audio: dictation and reading aloud (features/audio.md), every knob of the `audio` section. */
val AudioSection =
    FC<Props>("AdminSettingsAudio") {
        val form = useKnobForm("audio", "audio", AUDIO_RULES, AUDIO_LISTS)
        val (voices, setVoices) = useState<List<AudioVoice>?>(null)
        val savedEngine = form.state.original?.text(tts("engine"))
        useEffect(savedEngine, form.state.original?.sectionVersion()) {
            if (savedEngine == null) return@useEffect
            setVoices(
                try {
                    Server.audio.listAudioVoices().items
                } catch (_: ApiProblem) {
                    emptyList()
                },
            )
        }
        val ttsEngine = form.text(tts("engine"))
        val sttEngine = form.text(stt("engine"))
        FormFrame {
            this.form = form
            testId = "as-audio-form"
            onSave = { form.saveKnob(AUDIO_SECRETS, check = ::checkAudio) }
            Section {
                title = t("admin-settings.audio.stt", "Dictation (speech to text)")
                description =
                    t("admin-settings.audio.stt-desc", "People talk instead of typing; the recording is turned into text by this service.")
                testId = "as-audio-stt"
                selectInput(form, stt("engine"), t("admin-settings.audio.stt-engine", "Engine"), STT_ENGINES)
                if (sttEngine == "openai") {
                    FieldGrid {
                        textInput(
                            form,
                            stt("openai", "baseUrl"),
                            "Service URL",
                            hint = "Empty: https://api.openai.com/v1",
                            type = "url",
                            nullable = true,
                        )
                        knobSecret(form, stt("openai", "apiKey"), "API key")
                        textInput(form, stt("model"), "Default model", hint = "Empty: whisper-1", nullable = true)
                        listInput(form, stt("models"), "Other models people may choose", hint = "Separated by commas; at most 20.")
                    }
                }
                FieldGrid {
                    numberInput(form, stt("maxDurationSeconds"), "Longest recording (seconds)", hint = "10 to 3600.")
                }
            }
            Section {
                title = t("admin-settings.audio.tts", "Reading aloud (text to speech)")
                description =
                    t("admin-settings.audio.tts-desc", "Replies read aloud, with the voice, speed and language people start with.")
                testId = "as-audio-tts"
                SelectField {
                    label = t("admin-settings.audio.tts-engine", "Engine")
                    value = ttsEngine
                    options = TTS_ENGINES
                    inputId = form.fieldId(tts("engine"))
                    disabled = form.locked(tts("engine"))
                    hint =
                        form.lockedHint(tts("engine"))
                            ?: t(
                                "admin-settings.audio.engine-hint",
                                "Voices belong to an engine: changing it clears the default voice and the allowed voices.",
                            )
                    error = form.error(tts("engine"))
                    onChange = { v ->
                        if (v != ttsEngine) {
                            form.setText(tts("engine"), v)
                            form.set(tts("voice"), JsonNull)
                            form.set(tts("allowedVoices"), JsonArray(emptyList()))
                        }
                    }
                }
                if (ttsEngine == "openai") {
                    FieldGrid {
                        textInput(
                            form,
                            tts("openai", "baseUrl"),
                            "Service URL",
                            hint = "Empty: https://api.openai.com/v1",
                            type = "url",
                            nullable = true,
                        )
                        knobSecret(form, tts("openai", "apiKey"), "API key")
                        textInput(form, tts("openai", "model"), "Model", hint = "Empty: gpt-4o-mini-tts", nullable = true)
                        listInput(
                            form,
                            tts("openai", "voices"),
                            "Voices the service offers",
                            hint = "Separated by commas. Empty: OpenAI's own voices.",
                        )
                    }
                }
                FieldGrid {
                    val voiceOptions =
                        listOf(SelectOption("", if (ttsEngine == "kokoro") "Default (af_heart)" else "Choose a voice…")) +
                            voices.orEmpty().filter { it.engine.value == ttsEngine || ttsEngine == "browser" }.map {
                                SelectOption(
                                    it.id,
                                    it.name + (it.language?.let { l -> " · $l" } ?: "") + if (it.available) "" else " (unavailable)",
                                )
                            }
                    if (ttsEngine == "kokoro") {
                        selectInput(form, tts("voice"), "Default voice", voiceOptions)
                    } else {
                        textInput(form, tts("voice"), "Default voice", hint = "A voice id of the service, e.g. alloy.", nullable = true)
                    }
                    numberInput(form, tts("speed"), "Default speed", hint = "0.5 to 2.")
                    if (ttsEngine == "kokoro") selectInput(form, tts("language"), "Default language", AUDIO_LANGUAGES)
                    selectInput(form, tts("splitOn"), "Read long replies in pieces of", SPLIT_ON)
                }
                AllowedVoices {
                    this.form = form
                    this.voices = voices
                    engine = ttsEngine
                }
            }
            Section {
                title = t("admin-settings.audio.output", "Output and limits")
                description = t("admin-settings.audio.output-desc", "What the server sends back and how much people may have read aloud.")
                testId = "as-audio-output"
                FieldGrid {
                    selectInput(
                        form,
                        tts("format"),
                        "Format",
                        AUDIO_FORMATS,
                        hint = "MP3 from the built-in engine needs an MP3 encoder on the server.",
                    )
                    selectInput(
                        form,
                        tts("sampleRate"),
                        "Sample rate",
                        SAMPLE_RATES,
                        hint = "WAV and MP3 of the built-in engine; Opus is always 48 kHz.",
                    )
                    numberInput(
                        form,
                        tts("maxCharsPerRequest"),
                        "Longest text per request (characters)",
                        hint = "100 to 20000; 4096 at most with a speech service.",
                    )
                    numberInput(
                        form,
                        tts("dailyCharsPerUser"),
                        "Characters per person per day",
                        hint = "0 means no limit. Counted per UTC day.",
                    )
                }
                toggleRow(form, tts("cacheEnabled"), "Phrase cache", "Keep spoken texts so repeated phrases aren't synthesised again.")
                FieldGrid {
                    numberInput(form, tts("cacheDays"), "Keep cached speech (days)", hint = "1 to 365.")
                }
            }
            if (ttsEngine == "kokoro") {
                Section {
                    title = t("admin-settings.audio.kokoro", "Built-in engine")
                    description =
                        t(
                            "admin-settings.audio.kokoro-desc",
                            "The voice model running on this server: which model file, how many workers, and when it leaves memory.",
                        )
                    testId = "as-audio-kokoro"
                    val lines = kokoroStateLines(form.state.original?.get("state") as? JsonObject)
                    if (lines.isNotEmpty()) {
                        CheckResult {
                            this.lines = lines
                            testId = "as-audio-state"
                        }
                    }
                    FieldGrid {
                        selectInput(form, kokoro("precision"), "Model file", KOKORO_PRECISIONS)
                        selectInput(form, kokoro("unloadAfter"), "Free the memory", UNLOAD_AFTER)
                        numberInput(form, kokoro("workers"), "Workers", hint = "0 to 8; 0 sizes it to the machine.")
                        numberInput(form, kokoro("onnxThreads"), "Threads per worker", hint = "0 to 64; 0 sizes it to the machine.")
                        numberInput(
                            form,
                            kokoro("styleIndex"),
                            "Style row (advanced)",
                            hint = "0 to 509. Empty picks the row from each piece's length.",
                        )
                    }
                    FieldGrid {
                        textInput(
                            form,
                            kokoro("modelDir"),
                            "Model folder",
                            hint = "Empty: the data folder's models/kokoro.",
                            nullable = true,
                        )
                        textInput(
                            form,
                            kokoro("optimizedModelCacheDir"),
                            "Optimised model cache folder",
                            hint = "Empty: the data folder's cache/kokoro.",
                            nullable = true,
                        )
                        textInput(form, kokoro("espeakPath"), "espeak-ng program", hint = "Empty: espeak-ng on the PATH.", nullable = true)
                        textInput(
                            form,
                            kokoro("espeakDataPath"),
                            "espeak-ng data folder",
                            hint = "Empty: the program's own.",
                            nullable = true,
                        )
                    }
                }
            }
        }
    }

private external interface AllowedVoicesProps : Props {
    var form: ConfigForm
    var voices: List<AudioVoice>?
    var engine: String
}

/** The voices people may choose: a tick per voice of the engine; none ticked allows every voice. */
private val AllowedVoices =
    FC<AllowedVoicesProps>("AdminSettingsAllowedVoices") { props ->
        val form = props.form
        val p = tts("allowedVoices")
        val allowed = allowedVoicesOf(form.draft)
        val locked = form.locked(p)
        val list = props.voices.orEmpty().filter { it.engine.value == props.engine }
        val extra = allowed.filter { id -> list.none { it.id == id } }

        fun write(next: List<String>) = form.set(p, stringArray(next))
        div {
            className = cx("admin-settings-voices")
            asDynamic()["data-testid"] = "as-audio-allowed"
            role = role("group")
            ariaLabel = t("admin-settings.audio.allowed", "Voices people may choose")
            div {
                className = cx("admin-settings-voices-head")
                span {
                    className = cx("admin-settings-row-label")
                    +t("admin-settings.audio.allowed", "Voices people may choose")
                }
                Tag {
                    tone = TagTone.Muted
                    +if (allowed.isEmpty()) "All voices" else "${allowed.size} chosen"
                }
                if (allowed.isNotEmpty()) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        disabled = locked
                        testId = "as-audio-allow-all"
                        onClick = { write(emptyList()) }
                        +t("admin-settings.audio.allow-all", "Allow all")
                    }
                }
            }
            form.lockedHint(p)?.let { note(it) }
            form.error(p)?.let { fieldProblem(it) }
            if (list.isEmpty() && extra.isEmpty()) {
                note(
                    if (props.voices == null) {
                        t("admin-settings.audio.voices-loading", "Loading voices…")
                    } else {
                        t("admin-settings.audio.voices-none", "This engine lists no voices here; every voice it has is allowed.")
                    },
                )
            } else {
                ul {
                    className = cx("admin-settings-voice-grid")
                    for (v in list.map { it.id to "${it.name}${it.language?.let { l -> " · $l" } ?: ""}" } + extra.map { it to it }) {
                        li {
                            key = react.Key(v.first)
                            label {
                                className = cx("admin-settings-voice")
                                input {
                                    type = InputType.checkbox
                                    checked = v.first in allowed
                                    disabled = locked
                                    asDynamic()["data-voice"] = v.first
                                    onChange = { e -> write(if (e.target.checked) allowed + v.first else allowed - v.first) }
                                }
                                span { +v.second }
                            }
                        }
                    }
                }
            }
        }
    }

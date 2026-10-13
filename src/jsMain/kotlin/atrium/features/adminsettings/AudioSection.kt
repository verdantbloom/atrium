package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.api.arr
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.ui.SelectOption
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import react.FC
import react.Props
import react.useEffect
import react.useState

private fun tts(k: String) = path("tts", k)

private fun stt(k: String) = path("stt", k)

val TTS_ENGINES =
    listOf(
        SelectOption("", "None"),
        SelectOption("openai", "OpenAI-compatible API"),
        SelectOption("elevenlabs", "ElevenLabs"),
        SelectOption("azure", "Azure Speech"),
        SelectOption("mistral", "Mistral"),
        SelectOption("transformers", "Built in (runs on the server)"),
    )

val STT_ENGINES =
    listOf(
        SelectOption("", "Built in (Whisper, runs on the server)"),
        SelectOption("openai", "OpenAI-compatible API"),
        SelectOption("deepgram", "Deepgram"),
        SelectOption("azure", "Azure Speech"),
        SelectOption("mistral", "Mistral"),
    )

/** Audio checks: URLs that are set must be URLs; a remote speech engine needs a voice. */
fun checkAudio(d: JsonObject): FieldErrors =
    buildMap {
        for (p in listOf(
            tts("OPENAI_API_BASE_URL"),
            tts("MISTRAL_API_BASE_URL"),
            stt("OPENAI_API_BASE_URL"),
            stt("MISTRAL_API_BASE_URL"),
            stt("AZURE_BASE_URL"),
        )) {
            checkUrl(d.text(p))?.let { put(pathKey(p), it) }
        }
        if (d.text(tts("ENGINE")) in setOf("openai", "elevenlabs", "azure", "mistral") && d.text(tts("VOICE")).isBlank()) {
            put(pathKey(tts("VOICE")), "Choose a voice.")
        }
    }

/** `{"voices": [{id, name}]}` → options. */
fun voiceOptions(response: JsonObject): List<SelectOption> =
    response["voices"]
        .arr
        .orEmpty()
        .mapNotNull { v ->
            val id = v.obj?.get("id").str ?: return@mapNotNull null
            SelectOption(
                id,
                v.obj
                    ?.get("name")
                    .str
                    ?.takeIf { it.isNotBlank() } ?: id,
            )
        }

/** Admin › Settings › Audio: the speech-to-text and text-to-speech engines and voices. */
val AudioSection =
    FC<Props>("AdminSettingsAudio") {
        val form = useConfigForm("audio") { AdminSettingsApi.audio() }
        val savedEngine = form.state.original?.text(tts("ENGINE"))
        val (voices, setVoices) = useState<List<SelectOption>>(emptyList())
        // The server lists the voices of the saved engine; ask again after every save.
        useEffect(form.state.original) {
            setVoices(emptyList())
            if (savedEngine.isNullOrEmpty()) return@useEffect
            try {
                setVoices(voiceOptions(AdminSettingsApi.voices()))
            } catch (_: ApiError) {
                // No list: the voice is typed instead.
            }
        }
        val ttsEngine = form.text(tts("ENGINE"))
        val sttEngine = form.text(stt("ENGINE"))
        FormFrame {
            this.form = form
            testId = "as-audio-form"
            onSave = {
                form.save(::checkAudio) { body, _ ->
                    val saved = AdminSettingsApi.saveAudio(body)
                    AppScope.launch { runCatching { Config.load() } }
                    saved
                }
            }
            Section {
                title = t("admin-settings.audio.stt", "Speech to text")
                description = t("admin-settings.audio.stt-desc", "Turns voice input into text.")
                selectInput(form, stt("ENGINE"), "Engine", STT_ENGINES)
                when (sttEngine) {
                    "" -> {
                        textInput(form, stt("WHISPER_MODEL"), "Whisper model", hint = "tiny, base, small, medium or large.")
                    }

                    "openai" -> {
                        FieldGrid {
                            textInput(form, stt("OPENAI_API_BASE_URL"), "API URL", type = "url")
                            secretInput(form, stt("OPENAI_API_KEY"), "API key")
                            textInput(form, stt("MODEL"), "Model", placeholder = "whisper-1")
                        }
                    }

                    "deepgram" -> {
                        FieldGrid {
                            secretInput(form, stt("DEEPGRAM_API_KEY"), "API key")
                            textInput(form, stt("MODEL"), "Model", placeholder = "nova-2")
                        }
                    }

                    "azure" -> {
                        FieldGrid {
                            secretInput(form, stt("AZURE_API_KEY"), "API key")
                            textInput(form, stt("AZURE_REGION"), "Region", placeholder = "westeurope")
                            textInput(form, stt("AZURE_LOCALES"), "Languages", hint = "Comma-separated, like en-US,de-DE.")
                            textInput(form, stt("AZURE_BASE_URL"), "Endpoint", type = "url")
                            textInput(form, stt("AZURE_MAX_SPEAKERS"), "Most speakers")
                        }
                    }

                    "mistral" -> {
                        FieldGrid {
                            secretInput(form, stt("MISTRAL_API_KEY"), "API key")
                            textInput(form, stt("MISTRAL_API_BASE_URL"), "API URL", type = "url")
                            textInput(form, stt("MODEL"), "Model")
                        }
                        toggleRow(form, stt("MISTRAL_USE_CHAT_COMPLETIONS"), "Transcribe through chat completions")
                    }
                }
            }
            Section {
                title = t("admin-settings.audio.tts", "Text to speech")
                description = t("admin-settings.audio.tts-desc", "Reads replies aloud.")
                selectInput(form, tts("ENGINE"), "Engine", TTS_ENGINES)
                when (ttsEngine) {
                    "openai" -> {
                        FieldGrid {
                            textInput(form, tts("OPENAI_API_BASE_URL"), "API URL", type = "url")
                            secretInput(form, tts("OPENAI_API_KEY"), "API key")
                        }
                    }

                    "elevenlabs" -> {
                        secretInput(form, tts("API_KEY"), "API key")
                    }

                    "azure" -> {
                        FieldGrid {
                            secretInput(form, tts("API_KEY"), "API key")
                            textInput(form, tts("AZURE_SPEECH_REGION"), "Region", placeholder = "westeurope")
                            textInput(form, tts("AZURE_SPEECH_BASE_URL"), "Endpoint", type = "url")
                            textInput(form, tts("AZURE_SPEECH_OUTPUT_FORMAT"), "Output format")
                        }
                    }

                    "mistral" -> {
                        FieldGrid {
                            secretInput(form, tts("MISTRAL_API_KEY"), "API key")
                            textInput(form, tts("MISTRAL_API_BASE_URL"), "API URL", type = "url")
                        }
                    }
                }
                if (ttsEngine.isNotEmpty()) {
                    FieldGrid {
                        textInput(form, tts("MODEL"), "Model")
                        if (voices.isNotEmpty() && ttsEngine == savedEngine) {
                            selectInput(form, tts("VOICE"), "Voice", listOf(SelectOption("", "Choose a voice")) + voices)
                        } else {
                            textInput(
                                form,
                                tts("VOICE"),
                                "Voice",
                                hint = if (ttsEngine != savedEngine) "Save to load this engine's voices." else null,
                            )
                        }
                    }
                    selectInput(
                        form,
                        tts("SPLIT_ON"),
                        "Speak in pieces of",
                        listOf(
                            SelectOption("punctuation", "Sentences"),
                            SelectOption("paragraphs", "Paragraphs"),
                            SelectOption("none", "The whole reply at once"),
                        ),
                    )
                } else {
                    note("Replies aren't read aloud by the server.")
                }
            }
        }
    }

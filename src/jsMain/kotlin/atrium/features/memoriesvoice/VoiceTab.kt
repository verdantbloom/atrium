package atrium.features.memoriesvoice

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.settings.UserSettings
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useState

/** The id read-aloud uses for the sample in settings. */
private const val SAMPLE_ID = "memories-voice-sample"

/** The voices of the server's engine: null while loading. */
private data class Voices(
    val list: List<Voice>? = null,
    val error: String? = null,
)

/** Settings › Voice: read-aloud voice and speed (with a sample), and sending after dictation. */
val VoiceTab =
    FC<Props>("VoiceTab") {
        val settings = useStore(UserSettings)
        val config = useStore(Config)
        val user = useStore(Session).user ?: return@FC
        val player = useStore(SpeechPlayer)
        val (voices, setVoices) = useState(Voices())
        val canListen = VoiceAccess.canListen(user)
        val canDictate = VoiceAccess.canDictate(user)
        val prefs = VoicePrefs.fromUi(settings.ui)
        val serverVoice = VoiceAccess.defaultVoice(config)

        useEffect(canListen) {
            if (!canListen) return@useEffect
            try {
                setVoices(Voices(AudioApi.voices()))
            } catch (e: ApiError) {
                setVoices(Voices(emptyList(), e.detail))
            }
        }
        // Leaving the tab ends the sample.
        useEffect(Unit) {
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                if (SpeechPlayer.value.messageId == SAMPLE_ID) SpeechPlayer.stop()
            }
        }

        fun save(next: VoicePrefs) = saveSetting(VoicePrefs.UI_KEY, next.toJson())

        div {
            className = cx("memories-voice-stack")
            asDynamic()["data-testid"] = "voice-settings"
            Card {
                title = t("memories-voice.voice.read", "Read aloud")
                description =
                    t(
                        "memories-voice.voice.read-desc",
                        "Replies are spoken by the server's speech engine. Use the speaker button under a reply.",
                    )
                if (!canListen) {
                    Notice {
                        kind = NoticeKind.Plain
                        +t("memories-voice.voice.tts-denied", "Your administrator hasn't enabled read-aloud for your account.")
                    }
                } else {
                    val list = voices.list
                    val chosen = prefs.voice.orEmpty()
                    div {
                        asDynamic()["data-testid"] = "voice-select"
                        SelectField {
                            label = t("memories-voice.voice.voice", "Voice")
                            value = chosen
                            disabled = list == null
                            hint =
                                when {
                                    list == null -> {
                                        t("memories-voice.voice.loading", "Loading voices…")
                                    }

                                    voices.error != null -> {
                                        t(
                                            "memories-voice.voice.voices-failed",
                                            "Couldn't load the voices: {detail}",
                                            "detail" to voices.error,
                                        )
                                    }

                                    list.isEmpty() -> {
                                        t(
                                            "memories-voice.voice.no-list",
                                            "The speech engine doesn't list its voices, so the server's default is used.",
                                        )
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            options =
                                buildList {
                                    add(
                                        SelectOption(
                                            "",
                                            serverVoice?.let {
                                                t(
                                                    "memories-voice.voice.default-named",
                                                    "Server default ({name})",
                                                    "name" to it,
                                                )
                                            }
                                                ?: t("memories-voice.voice.default", "Server default"),
                                        ),
                                    )
                                    if (chosen.isNotEmpty() && list != null && list.none { it.id == chosen }) {
                                        add(
                                            SelectOption(
                                                chosen,
                                                t("memories-voice.voice.missing", "{id} (not offered now)", "id" to chosen),
                                            ),
                                        )
                                    }
                                    list?.forEach { add(SelectOption(it.id, it.name.ifBlank { it.id })) }
                                }
                            onChange = { id -> save(prefs.copy(voice = id.ifEmpty { null })) }
                        }
                    }
                    div {
                        asDynamic()["data-testid"] = "voice-speed"
                        SelectField {
                            label = t("memories-voice.voice.speed", "Speed")
                            value = prefs.speed.toString()
                            options =
                                buildList {
                                    if (prefs.speed !in
                                        VoicePrefs.SPEEDS
                                    ) {
                                        add(SelectOption(prefs.speed.toString(), speedLabel(prefs.speed)))
                                    }
                                    VoicePrefs.SPEEDS.forEach { add(SelectOption(it.toString(), speedLabel(it))) }
                                }
                            onChange = { v ->
                                val speed = v.toDoubleOrNull() ?: 1.0
                                SpeechPlayer.setSpeed(speed)
                                save(prefs.copy(speed = speed))
                            }
                        }
                    }
                    div {
                        className = cx("memories-voice-sample")
                        val sampling = player.messageId == SAMPLE_ID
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
                                    SpeechPlayer.play(
                                        SAMPLE_ID,
                                        t(
                                            "memories-voice.voice.sample-text",
                                            "Hello! This is how replies will sound when Atrium reads them to you.",
                                        ),
                                        SplitMode.Whole,
                                    )
                                }
                            }
                            +if (sampling) {
                                t(
                                    "memories-voice.voice.sample-stop",
                                    "Stop sample",
                                )
                            } else {
                                t("memories-voice.voice.sample", "Play a sample")
                            }
                        }
                    }
                }
            }
            Card {
                title = t("memories-voice.voice.dictation", "Dictation")
                description =
                    t(
                        "memories-voice.voice.dictation-desc",
                        "Speak instead of typing: press the microphone in the message box, then Done. Escape cancels.",
                    )
                if (!canDictate) {
                    Notice {
                        kind = NoticeKind.Plain
                        +t("memories-voice.voice.stt-denied", "Your administrator hasn't enabled dictation for your account.")
                    }
                } else {
                    SettingLine {
                        label = t("memories-voice.voice.auto-send", "Send after dictation")
                        description = t("memories-voice.voice.auto-send-desc", "Send the message as soon as your words are transcribed.")
                        Toggle {
                            label = t("memories-voice.voice.auto-send", "Send after dictation")
                            hideLabel = true
                            checked = prefs.autoSend
                            disabled = !settings.loaded
                            onChange = { on -> save(prefs.copy(autoSend = on)) }
                        }
                    }
                }
            }
        }
    }

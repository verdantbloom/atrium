package atrium.features.workspacemodels

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.AudioVoice
import atrium.core.session.Auth
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState

/** A voice as an option label: "Heart (en-US)", marked when the server can't speak with it now. */
fun voiceLabel(v: AudioVoice): String {
    val lang = v.language?.let { " ($it)" }.orEmpty()
    return v.name + lang + if (v.available) "" else " — not available now"
}

/** The voice options, plus [current] when the list does not have it (another engine's voice, or one removed). */
fun voiceOptions(
    voices: List<AudioVoice>,
    current: String?,
): List<SelectOption> {
    val known = voices.map { SelectOption(it.id, voiceLabel(it)) }
    val extra =
        if (!current.isNullOrBlank() && voices.none { it.id == current }) {
            listOf(SelectOption(current, "$current — not available any more"))
        } else {
            emptyList()
        }
    return listOf(SelectOption("", "Choose a voice…")) + extra + known
}

external interface VoiceEditorProps : Props {
    var draft: ModelDraft
    var onChange: ((ModelDraft) -> ModelDraft) -> Unit
    var disabled: Boolean
    var errors: Map<String, String>
}

/**
 * The voice the model's replies are read aloud with (features/models.md rule 20a, audio.md rules 12 and 18): the
 * listener's own, one voice, or a mix of two or three; and a speed. Empty parts fall back to the listener's settings.
 */
val VoiceEditor =
    FC<VoiceEditorProps>("WorkspaceModelsVoice") { props ->
        val d = props.draft
        val change = props.onChange
        val off = props.disabled
        val ttsOn = Auth.feature("text_to_speech")
        val (voices, setVoices) = useState<List<AudioVoice>?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        useEffect(ttsOn) {
            if (!ttsOn) {
                setVoices(emptyList())
                return@useEffect
            }
            try {
                val list = WorkspaceModelsApi.voices()
                setVoices(list.items)
                setLoadError(list.error)
            } catch (e: ApiProblem) {
                setVoices(emptyList())
                setLoadError(problemText(e))
            }
        }
        val list = voices.orEmpty()
        div {
            className = cx("workspace-models-voice")
            asDynamic()["data-testid"] = "workspace-models-voice"
            if (!ttsOn) {
                Notice {
                    kind = NoticeKind.Plain
                    +t(
                        "workspace-models.voice-off",
                        "Reading aloud is turned off on this server. A voice set here is kept and used when it is on.",
                    )
                }
            } else if (loadError != null) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("workspace-models.voice-list-failed", "The voices couldn't be listed: {error}", "error" to loadError)
                }
            }
            SelectField {
                label = t("workspace-models.voice-mode", "Voice")
                inputId = "workspace-models-voice-mode"
                value = d.voiceMode.name
                disabled = off
                options =
                    listOf(
                        SelectOption(VoiceMode.Default.name, t("workspace-models.voice-default", "The listener's own voice")),
                        SelectOption(VoiceMode.Single.name, t("workspace-models.voice-single", "One voice")),
                        SelectOption(VoiceMode.Blend.name, t("workspace-models.voice-blend", "A mix of voices")),
                    )
                onChange = { v ->
                    val mode = VoiceMode.valueOf(v)
                    change {
                        it.copy(
                            voiceMode = mode,
                            blend =
                                if (mode == VoiceMode.Blend &&
                                    it.blend.isEmpty()
                                ) {
                                    listOf(BlendPart(weight = "0.5"), BlendPart(weight = "0.5"))
                                } else {
                                    it.blend
                                },
                        )
                    }
                }
            }
            when (d.voiceMode) {
                VoiceMode.Default -> {}

                VoiceMode.Single -> {
                    SelectField {
                        label = t("workspace-models.voice-id", "Read with")
                        inputId = "workspace-models-voice-id"
                        value = d.voiceId
                        disabled = off
                        options = voiceOptions(list, d.voiceId)
                        error = props.errors["voice"]
                        onChange = { v -> change { it.copy(voiceId = v) } }
                    }
                }

                VoiceMode.Blend -> {
                    ul {
                        className = cx("workspace-models-blend")
                        asDynamic()["data-testid"] = "workspace-models-blend"
                        for ((i, part) in d.blend.withIndex()) {
                            li {
                                key = react.Key("b$i")
                                className = cx("workspace-models-blend-row")
                                SelectField {
                                    label = t("workspace-models.blend-voice", "Voice {n}", "n" to (i + 1))
                                    inputId = "workspace-models-blend-voice-$i"
                                    value = part.voiceId
                                    disabled = off
                                    options = voiceOptions(list, part.voiceId)
                                    onChange =
                                        { v ->
                                            change {
                                                it.copy(
                                                    blend =
                                                        it.blend.mapIndexed { j, p ->
                                                            if (j ==
                                                                i
                                                            ) {
                                                                p.copy(voiceId = v)
                                                            } else {
                                                                p
                                                            }
                                                        },
                                                )
                                            }
                                        }
                                }
                                TextField {
                                    label = t("workspace-models.blend-weight", "Weight {n}", "n" to (i + 1))
                                    inputId = "workspace-models-blend-weight-$i"
                                    value = part.weight
                                    disabled = off
                                    autoComplete = "off"
                                    onChange =
                                        { v ->
                                            change {
                                                it.copy(
                                                    blend =
                                                        it.blend.mapIndexed { j, p ->
                                                            if (j ==
                                                                i
                                                            ) {
                                                                p.copy(weight = v)
                                                            } else {
                                                                p
                                                            }
                                                        },
                                                )
                                            }
                                        }
                                }
                                if (!off && d.blend.size > 2) {
                                    IconButton {
                                        icon = IconName.Close
                                        label = t("workspace-models.blend-remove", "Remove voice {n}", "n" to (i + 1))
                                        onClick = { change { it.copy(blend = it.blend.filterIndexed { j, _ -> j != i }) } }
                                    }
                                }
                            }
                        }
                    }
                    props.errors["voice"]?.let {
                        span {
                            className = cx("ui-field-error")
                            role = atrium.core.ui.role("alert")
                            asDynamic()["data-testid"] = "workspace-models-voice-error"
                            +it
                        }
                    }
                    if (!off && d.blend.size < MAX_BLEND_VOICES) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            icon = IconName.Plus
                            testId = "workspace-models-blend-add"
                            onClick = { change { it.copy(blend = it.blend + BlendPart()) } }
                            +t("workspace-models.blend-add", "Add a voice")
                        }
                    }
                }
            }
            TextField {
                label = t("workspace-models.voice-speed", "Speed")
                inputId = "workspace-models-voice-speed"
                value = d.speed
                disabled = off
                autoComplete = "off"
                placeholder = t("workspace-models.voice-speed-placeholder", "The listener's own")
                hint = t("workspace-models.voice-speed-hint", "0.5 to 2. Empty: the listener's own speed.")
                error = props.errors["speed"]
                onChange = { v -> change { it.copy(speed = v) } }
            }
        }
    }

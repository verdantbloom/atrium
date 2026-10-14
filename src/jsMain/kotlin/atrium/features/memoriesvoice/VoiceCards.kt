package atrium.features.memoriesvoice

import atrium.core.format.Format
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.server.AudioVoicePreviewRequest
import atrium.core.server.UserSettingsUpdate
import atrium.core.server.UserSettingsUpdateDictation
import atrium.core.server.UserSettingsUpdateVoice
import atrium.core.server.UserSettingsUpdateVoiceHistory
import atrium.core.server.UserSettingsUpdateVoiceSoundCues
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Kbd
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import web.html.ButtonType

/** A voice blend of two or three built-in voices with weights (rule 12): edit, preview, use. */
val BlendCard =
    FC<Props>("MemoriesVoiceBlend") {
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val player = useStore(SpeechPlayer)
        val prefs = VoicePrefs.of(settings?.voice)
        val max = setup.config?.tts?.maxBlendVoices ?: Blends.MAX_VOICES
        val voices =
            setup.voices
                ?.items
                .orEmpty()
                .filter { it.available }
        val editable = VoiceAccess.canChangeSettings()
        val stored = prefs.blend
        val initial =
            stored?.let { Blends.parts(it) } ?: listOfNotNull(
                voices.getOrNull(0)?.let { BlendPart(prefs.voiceId ?: it.id, 50) },
                voices.firstOrNull { it.id != (prefs.voiceId ?: voices.getOrNull(0)?.id) }?.let { BlendPart(it.id, 50) },
            )
        val (parts, setParts) = useState(initial)
        val storedKey = stored?.joinToString { "${it.voiceId}:${it.weight}" }
        useEffect(storedKey, voices.size) { if (stored != null || parts.isEmpty()) setParts(initial) }
        val problem = Blends.problem(parts, max)
        val normalized = if (problem == null) Blends.normalize(parts) else emptyList()
        val nameOf = { id: String ->
            setup.voices
                ?.items
                ?.firstOrNull { it.id == id }
                ?.name ?: id
        }
        val previewing = player.key == "preview:blend"

        Card {
            title = t("memories-voice.blend.title", "Voice blend")
            description =
                t(
                    "memories-voice.blend.desc",
                    "Mix up to {n} voices into one of your own. The weights set how much of each you hear.",
                    "n" to max,
                )
            testId = "voice-blend"
            if (stored != null) {
                p {
                    className = cx("memories-voice-count")
                    asDynamic()["data-testid"] = "voice-blend-current"
                    +t("memories-voice.blend.current", "In use: {blend}", "blend" to Blends.label(stored, nameOf))
                }
            }
            if (voices.size < 2) {
                Notice {
                    kind = NoticeKind.Plain
                    +t("memories-voice.blend.few", "A blend needs at least two voices that this server can use.")
                }
                return@Card
            }
            ul {
                className = cx("memories-voice-blend")
                for ((i, part) in parts.withIndex()) {
                    li {
                        key = react.Key("part-$i")
                        className = cx("memories-voice-blend-part")
                        asDynamic()["data-testid"] = "voice-blend-part"
                        div {
                            asDynamic()["data-testid"] = "voice-blend-voice-$i"
                            SelectField {
                                label = t("memories-voice.blend.voice", "Voice {n}", "n" to (i + 1))
                                value = part.voiceId
                                disabled = !editable
                                options = voices.map { SelectOption(it.id, "${it.name} · ${it.language ?: ""}".trimEnd(' ', '·')) }
                                onChange = { v -> setParts(parts.mapIndexed { j, p -> if (j == i) p.copy(voiceId = v) else p }) }
                            }
                        }
                        Range {
                            label = t("memories-voice.blend.weight", "Weight of voice {n}", "n" to (i + 1))
                            inputId = "voice-blend-weight-$i"
                            min = 1.0
                            this.max = 99.0
                            step = 1.0
                            value = part.percent.toDouble()
                            disabled = !editable
                            text = normalized.getOrNull(i)?.let { percent(it.weight) } ?: "${part.percent} %"
                            onChange = { v -> setParts(parts.mapIndexed { j, p -> if (j == i) p.copy(percent = v.toInt()) else p }) }
                        }
                        if (parts.size > 2) {
                            IconButton {
                                icon = IconName.Close
                                label = t("memories-voice.blend.remove", "Remove voice {n}", "n" to (i + 1))
                                size = ButtonSize.Sm
                                disabled = !editable
                                testId = "voice-blend-remove"
                                onClick = { setParts(parts.filterIndexed { j, _ -> j != i }) }
                            }
                        }
                    }
                }
            }
            problem?.let {
                p {
                    className = cx("ui-field-error")
                    role = atrium.core.ui.role("alert")
                    +it
                }
            }
            div {
                className = cx("memories-voice-actions")
                if (parts.size < max) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Plus
                        disabled = !editable
                        testId = "voice-blend-add"
                        onClick = {
                            val next = voices.firstOrNull { v -> parts.none { it.voiceId == v.id } } ?: voices.first()
                            setParts(parts + BlendPart(next.id, 30))
                        }
                        +t("memories-voice.blend.add", "Add a voice")
                    }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = if (previewing) IconName.Stop else IconName.Volume
                    disabled = problem != null
                    loading = previewing && player.status == PlayerState.Status.Loading
                    testId = "voice-blend-preview"
                    onClick = {
                        if (previewing) {
                            SpeechPlayer.stop()
                        } else {
                            SpeechPlayer.preview(
                                "preview:blend",
                                AudioVoicePreviewRequest(blend = normalized, speed = prefs.speed, language = prefs.language),
                                "",
                                SpeechChoice(blend = normalized, speed = prefs.speed),
                            )
                        }
                    }
                    +if (previewing) t("memories-voice.blend.stop", "Stop") else t("memories-voice.blend.preview", "Preview blend")
                }
                Button {
                    variant = ButtonVariant.Primary
                    size = ButtonSize.Sm
                    disabled = problem != null || !editable || (stored != null && Blends.valid(stored) && stored == normalized)
                    testId = "voice-blend-use"
                    onClick = { saveVoice(UserSettingsUpdateVoice(blend = normalized)) }
                    +t("memories-voice.blend.use", "Use this blend")
                }
                if (stored != null) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        disabled = !editable
                        testId = "voice-blend-clear"
                        onClick = { saveVoice(UserSettingsUpdateVoice(), clear = setOf("blend")) }
                        +t("memories-voice.blend.clear", "Stop using the blend")
                    }
                }
            }
        }
    }

/** Volume, output device, fast start, streaming playback, sound cues, auto-read, model voices. */
val PlaybackCard =
    FC<Props>("MemoriesVoicePlayback") {
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val prefs = VoicePrefs.of(settings?.voice)
        val editable = VoiceAccess.canChangeSettings()
        val browserMode = VoiceAccess.browserMode(setup.config)
        val (volume, setVolume) = useState(prefs.volume)
        val (cueVolume, setCueVolume) = useState(prefs.cuesVolume)
        val (outputs, setOutputs) = useState<List<Pair<String, String>>?>(null)
        useEffect(prefs.volume) { setVolume(prefs.volume) }
        useEffect(prefs.cuesVolume) { setCueVolume(prefs.cuesVolume) }
        useEffect(volume) {
            SpeechPlayer.setVolume(volume)
            if (volume == prefs.volume) return@useEffect
            delay(400)
            saveVoice(UserSettingsUpdateVoice(volume = volume), quiet = true)
        }
        useEffect(cueVolume) {
            if (cueVolume == prefs.cuesVolume) return@useEffect
            delay(400)
            saveVoice(UserSettingsUpdateVoice(soundCues = UserSettingsUpdateVoiceSoundCues(volume = cueVolume)), quiet = true)
        }
        useEffect(Unit) { if (AudioOut.canChooseOutput) setOutputs(audioOutputs()) }

        Card {
            title = t("memories-voice.playback.title", "Playback")
            testId = "voice-playback"
            Range {
                label = t("memories-voice.playback.volume", "Volume")
                inputId = "voice-volume"
                min = 0.0
                max = 1.0
                step = 0.05
                value = volume
                disabled = !editable
                text = percent(volume)
                onChange = { setVolume(it) }
            }
            if (AudioOut.canChooseOutput && !browserMode) {
                div {
                    asDynamic()["data-testid"] = "voice-output"
                    SelectField {
                        label = t("memories-voice.playback.output", "Output device")
                        value = prefs.outputDeviceId.orEmpty()
                        disabled = !editable || outputs == null
                        hint = t("memories-voice.playback.output-hint", "Kept on every device; where it doesn't exist, the default plays.")
                        options =
                            buildList {
                                add(SelectOption("", t("memories-voice.playback.output-default", "System default")))
                                outputs.orEmpty().forEach { (id, name) -> add(SelectOption(id, name)) }
                                prefs.outputDeviceId?.takeIf { id -> outputs.orEmpty().none { it.first == id } }?.let {
                                    add(SelectOption(it, t("memories-voice.playback.output-missing", "A device not connected now")))
                                }
                            }
                        onChange = { v ->
                            if (v.isEmpty()) {
                                saveVoice(UserSettingsUpdateVoice(), clear = setOf("outputDeviceId"))
                            } else {
                                saveVoice(UserSettingsUpdateVoice(outputDeviceId = v))
                            }
                        }
                    }
                }
            }
            if (!browserMode) {
                ToggleLine {
                    label = t("memories-voice.playback.fast", "Fast start")
                    description = t("memories-voice.playback.fast-desc", "Speak a short first part right away while the rest is made.")
                    checked = prefs.fastStart
                    disabled = !editable
                    onChange = { saveVoice(UserSettingsUpdateVoice(fastStart = it)) }
                }
                ToggleLine {
                    label = t("memories-voice.playback.stream", "Play while it arrives")
                    description = t("memories-voice.playback.stream-desc", "Off: wait until each part has arrived, then play it.")
                    checked = prefs.streamingPlayback
                    disabled = !editable
                    onChange = { saveVoice(UserSettingsUpdateVoice(streamingPlayback = it)) }
                }
            }
            ToggleLine {
                label = t("memories-voice.playback.auto", "Read new replies aloud")
                description = t("memories-voice.playback.auto-desc", "Each reply in the open chat is read as soon as it is finished.")
                checked = prefs.autoRead
                disabled = !editable
                onChange = { saveVoice(UserSettingsUpdateVoice(autoRead = it)) }
            }
            ToggleLine {
                label = t("memories-voice.playback.model", "Use models' own voices")
                description = t("memories-voice.playback.model-desc", "Custom models with a voice of their own read their replies with it.")
                checked = prefs.useModelVoices
                disabled = !editable
                onChange = { saveVoice(UserSettingsUpdateVoice(useModelVoices = it)) }
            }
            ToggleLine {
                label = t("memories-voice.playback.cues", "Sound cues")
                description = t("memories-voice.playback.cues-desc", "A short sound when reading starts and stops.")
                checked = prefs.cuesEnabled
                disabled = !editable
                onChange = { saveVoice(UserSettingsUpdateVoice(soundCues = UserSettingsUpdateVoiceSoundCues(enabled = it))) }
            }
            if (prefs.cuesEnabled) {
                div {
                    className = cx("memories-voice-subsettings")
                    div {
                        asDynamic()["data-testid"] = "voice-cue-theme"
                        SelectField {
                            label = t("memories-voice.playback.cue-theme", "Sound")
                            value = prefs.cuesTheme.value
                            disabled = !editable
                            options =
                                listOf(
                                    SelectOption(CueTheme.Soft.value, t("memories-voice.cue.soft", "Soft")),
                                    SelectOption(CueTheme.Bright.value, t("memories-voice.cue.bright", "Bright")),
                                    SelectOption(CueTheme.Minimal.value, t("memories-voice.cue.minimal", "Minimal")),
                                )
                            onChange = { v ->
                                saveVoice(UserSettingsUpdateVoice(soundCues = UserSettingsUpdateVoiceSoundCues(theme = v)))
                                AppScope.launch { SoundCues.play(CueTheme.of(v), Cue.Start, cueVolume, prefs.outputDeviceId) }
                            }
                        }
                    }
                    Range {
                        label = t("memories-voice.playback.cue-volume", "Cue volume")
                        inputId = "voice-cue-volume"
                        min = 0.0
                        max = 1.0
                        step = 0.05
                        value = cueVolume
                        disabled = !editable
                        text = percent(cueVolume)
                        onChange = { setCueVolume(it) }
                    }
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Volume
                        testId = "voice-cue-try"
                        onClick = { AppScope.launch { SoundCues.play(prefs.cuesTheme, Cue.Start, cueVolume, prefs.outputDeviceId) } }
                        +t("memories-voice.playback.cue-try", "Hear it")
                    }
                }
            }
        }
    }

private external interface ToggleLineProps : Props {
    var label: String
    var description: String?
    var checked: Boolean
    var disabled: Boolean?
    var onChange: (Boolean) -> Unit
}

private val ToggleLine =
    FC<ToggleLineProps>("MemoriesVoiceToggleLine") { props ->
        SettingLine {
            label = props.label
            description = props.description
            Toggle {
                label = props.label
                hideLabel = true
                checked = props.checked
                disabled = props.disabled
                onChange = props.onChange
            }
        }
    }

/** The read-selection and stop shortcuts (press a new combination to change one). */
val ShortcutsCard =
    FC<Props>("MemoriesVoiceShortcuts") {
        val settings = useStore(MySettings)
        val prefs = VoicePrefs.of(settings?.voice)
        val editable = VoiceAccess.canChangeSettings()
        Card {
            title = t("memories-voice.keys.title", "Shortcuts")
            description =
                t(
                    "memories-voice.keys.desc",
                    "Work anywhere in Atrium. Click a shortcut, then press the new keys (with Alt, Ctrl or Meta).",
                )
            testId = "voice-shortcuts"
            SettingLine {
                label = t("memories-voice.keys.read", "Read the selected text")
                ShortcutField {
                    value = prefs.readSelectionShortcut
                    fallback = VoicePrefs.READ_SELECTION
                    other = prefs.stopShortcut
                    label = t("memories-voice.keys.read", "Read the selected text")
                    testId = "voice-key-read"
                    disabled = !editable
                    onChange = { saveVoice(UserSettingsUpdateVoice(readSelectionShortcut = it)) }
                }
            }
            SettingLine {
                label = t("memories-voice.keys.stop", "Stop reading")
                ShortcutField {
                    value = prefs.stopShortcut
                    fallback = VoicePrefs.STOP
                    other = prefs.readSelectionShortcut
                    label = t("memories-voice.keys.stop", "Stop reading")
                    testId = "voice-key-stop"
                    disabled = !editable
                    onChange = { saveVoice(UserSettingsUpdateVoice(stopShortcut = it)) }
                }
            }
        }
    }

private external interface ShortcutFieldProps : Props {
    var value: String
    var fallback: String
    var other: String
    var label: String
    var testId: String
    var disabled: Boolean?
    var onChange: (String) -> Unit
}

/** A button that records the next key combination (Escape keeps the old one, Backspace restores the default). */
private val ShortcutField =
    FC<ShortcutFieldProps>("MemoriesVoiceShortcutField") { props ->
        val (listening, setListening) = useState(false)
        val (problem, setProblem) = useState<String?>(null)
        div {
            className = cx("memories-voice-key")
            button {
                type = "button".unsafeCast<ButtonType>()
                className = cx("ui-btn", "ui-btn--sm", "memories-voice-key-btn", "memories-voice-key-btn--live".takeIf { listening })
                ariaLabel =
                    if (listening) {
                        t("memories-voice.keys.press", "{label}: press the new keys", "label" to props.label)
                    } else {
                        t("memories-voice.keys.change", "{label}: {keys}. Change", "label" to props.label, "keys" to props.value)
                    }
                disabled = props.disabled == true
                asDynamic()["data-testid"] = props.testId
                asDynamic()["data-shortcut-field"] = "true"
                onClick = {
                    setProblem(null)
                    setListening(!listening)
                }
                onBlur = { setListening(false) }
                onKeyDown = { e ->
                    if (listening) {
                        e.preventDefault()
                        e.stopPropagation()
                        when (e.key) {
                            "Escape" -> {
                                setListening(false)
                            }

                            "Backspace", "Delete" -> {
                                setListening(false)
                                if (props.value != props.fallback) props.onChange(props.fallback)
                            }

                            else -> {
                                val combo =
                                    KeyCombo.fromEvent(
                                        e.key,
                                        e.code.unsafeCast<String>(),
                                        e.ctrlKey,
                                        e.altKey,
                                        e.shiftKey,
                                        e.metaKey,
                                    )
                                when {
                                    combo == null -> {
                                        if (e.key.length ==
                                            1
                                        ) {
                                            setProblem(
                                                t("memories-voice.keys.need-mod", "Use Alt, Ctrl or Meta with a letter or digit."),
                                            )
                                        }
                                    }

                                    combo.text == props.other -> {
                                        setProblem(t("memories-voice.keys.taken", "That's already the other shortcut."))
                                    }

                                    else -> {
                                        setListening(false)
                                        setProblem(null)
                                        if (combo.text != props.value) props.onChange(combo.text)
                                    }
                                }
                            }
                        }
                    }
                }
                if (listening) {
                    span { +t("memories-voice.keys.listening", "Press keys…") }
                } else {
                    Kbd { keys = props.value.split('+') }
                }
            }
            problem?.let {
                span {
                    className = cx("ui-field-error")
                    role = atrium.core.ui.role("alert")
                    +it
                }
            }
        }
    }

/** The texts read aloud on this device, with the limit and how long they are kept (rule 17). */
val HistoryCard =
    FC<Props>("MemoriesVoiceHistory") {
        val settings = useStore(MySettings)
        val history = useStore(ReadingHistory)
        val player = useStore(SpeechPlayer)
        val prefs = VoicePrefs.of(settings?.voice)
        val editable = VoiceAccess.canChangeSettings()
        val (confirm, setConfirm) = useState(false)
        val (shown, setShown) = useState(10)
        useEffect(prefs.historyLimit, prefs.historyRetention) { ReadingHistory.applySettings() }
        Card {
            title = t("memories-voice.history.title", "Reading history")
            description = t("memories-voice.history.desc", "What you had read aloud, kept only in this browser.")
            testId = "voice-history"
            actions =
                if (history.isNotEmpty()) {
                    Button.create {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        icon = IconName.Trash
                        testId = "voice-history-clear"
                        onClick = { setConfirm(true) }
                        +t("memories-voice.history.clear", "Clear")
                    }
                } else {
                    null
                }
            div {
                className = cx("memories-voice-pair")
                div {
                    asDynamic()["data-testid"] = "voice-history-limit"
                    SelectField {
                        label = t("memories-voice.history.limit", "Keep up to")
                        value = prefs.historyLimit.toString()
                        disabled = !editable
                        options =
                            (listOf(0, 10, 20, 50, 100, 500, 1000) + prefs.historyLimit).distinct().sorted().map {
                                SelectOption(
                                    it.toString(),
                                    if (it ==
                                        0
                                    ) {
                                        t("memories-voice.history.none", "Nothing")
                                    } else {
                                        plural(it, "text", "texts")
                                    },
                                )
                            }
                        onChange = { v ->
                            saveVoice(UserSettingsUpdateVoice(history = UserSettingsUpdateVoiceHistory(limit = v.toIntOrNull() ?: 20)))
                        }
                    }
                }
                div {
                    asDynamic()["data-testid"] = "voice-history-retention"
                    SelectField {
                        label = t("memories-voice.history.retention", "For")
                        value = prefs.historyRetention.value
                        disabled = !editable
                        options =
                            listOf(
                                SelectOption(Retention.Never.value, t("memories-voice.history.never", "Don't keep")),
                                SelectOption(Retention.OneDay.value, t("memories-voice.history.day", "One day")),
                                SelectOption(Retention.SevenDays.value, t("memories-voice.history.week", "Seven days")),
                                SelectOption(Retention.ThirtyDays.value, t("memories-voice.history.month", "Thirty days")),
                                SelectOption(Retention.Forever.value, t("memories-voice.history.forever", "Until I clear it")),
                            )
                        onChange = { v ->
                            saveVoice(UserSettingsUpdateVoice(history = UserSettingsUpdateVoiceHistory(retention = v)))
                        }
                    }
                }
            }
            if (history.isEmpty()) {
                p {
                    className = cx("memories-voice-none")
                    asDynamic()["data-testid"] = "voice-history-empty"
                    +if (prefs.historyRetention == Retention.Never || prefs.historyLimit == 0) {
                        t("memories-voice.history.off", "Nothing is kept.")
                    } else {
                        t("memories-voice.history.empty", "Nothing read aloud yet.")
                    }
                }
            } else {
                ul {
                    className = cx("memories-voice-list", "memories-voice-list--compact")
                    asDynamic()["data-testid"] = "voice-history-list"
                    for (h in history.take(shown)) {
                        val key = "history:${h.id}"
                        li {
                            this.key = react.Key(h.id)
                            className = cx("memories-voice-item")
                            asDynamic()["data-testid"] = "voice-history-entry"
                            div {
                                className = cx("memories-voice-item-body")
                                p {
                                    className = cx("memories-voice-item-text", "memories-voice-clamp")
                                    +h.text
                                }
                                div {
                                    className = cx("memories-voice-item-meta")
                                    span {
                                        title = Format.dateTime((h.at / 1000).toLong())
                                        +Format.age((h.at / 1000).toLong())
                                    }
                                    h.chatId?.let { chat ->
                                        Link {
                                            to = "/c/$chat"
                                            +t("memories-voice.history.chat", "Open the chat")
                                        }
                                    }
                                }
                            }
                            div {
                                className = cx("memories-voice-item-actions")
                                if (player.key == key) {
                                    StopButton {}
                                } else {
                                    IconButton {
                                        icon = IconName.Volume
                                        label = t("memories-voice.history.again", "Read again")
                                        size = ButtonSize.Sm
                                        testId = "voice-history-read"
                                        onClick = {
                                            SpeechPlayer.read(
                                                ReadRequest(
                                                    key,
                                                    h.text,
                                                    speechChoice(VoiceAccess.prefs, null),
                                                    h.chatId,
                                                    h.messageId,
                                                    history = true,
                                                ),
                                            )
                                        }
                                    }
                                }
                                IconButton {
                                    icon = IconName.Trash
                                    label = t("memories-voice.history.remove", "Remove from history")
                                    size = ButtonSize.Sm
                                    testId = "voice-history-remove"
                                    onClick = { ReadingHistory.remove(h.id) }
                                }
                            }
                        }
                    }
                }
                if (history.size > shown) {
                    Button {
                        variant = ButtonVariant.Ghost
                        size = ButtonSize.Sm
                        onClick = { setShown(shown + 20) }
                        +t("memories-voice.history.more", "Show more ({n} left)", "n" to (history.size - shown))
                    }
                }
            }
        }
        ConfirmDialog {
            open = confirm
            title = t("memories-voice.history.clear-title", "Clear the reading history?")
            message = t("memories-voice.history.clear-body", "Every text read aloud in this browser is forgotten.")
            confirmLabel = t("memories-voice.history.clear", "Clear")
            danger = true
            onConfirm = {
                ReadingHistory.clear()
                setConfirm(false)
            }
            onCancel = { setConfirm(false) }
        }
    }

/** Spoken languages offered for dictation (BCP 47; the service also detects the language when none is set). */
private val DICTATION_LANGUAGES =
    listOf(
        "en" to "English",
        "de" to "German",
        "fr" to "French",
        "es" to "Spanish",
        "it" to "Italian",
        "pt" to "Portuguese",
        "nl" to "Dutch",
        "pl" to "Polish",
        "sv" to "Swedish",
        "da" to "Danish",
        "no" to "Norwegian",
        "fi" to "Finnish",
        "cs" to "Czech",
        "tr" to "Turkish",
        "ru" to "Russian",
        "uk" to "Ukrainian",
        "ar" to "Arabic",
        "hi" to "Hindi",
        "ja" to "Japanese",
        "ko" to "Korean",
        "zh" to "Chinese",
    )

/** Dictation: toggle or push-to-talk, language, model, prompt, send after dictation (rule 17 `dictation`). */
val DictationCard =
    FC<Props>("MemoriesVoiceDictationSettings") {
        val settings = useStore(MySettings)
        val setup = useStore(AudioSetup)
        val prefs = DictationPrefs.of(settings?.dictation)
        val editable = VoiceAccess.canChangeSettings()
        val models =
            setup.config
                ?.stt
                ?.models
                .orEmpty()
        val (prompt, setPrompt) = useState(prefs.prompt.orEmpty())
        useEffect(prefs.prompt) { setPrompt(prefs.prompt.orEmpty()) }

        fun save(
            change: UserSettingsUpdateDictation,
            clear: Set<String> = emptySet(),
        ) = saveSetting(UserSettingsUpdate(dictation = change), clear.map { "dictation.$it" }.toSet())

        Card {
            title = t("memories-voice.voice.dictation", "Dictation")
            description =
                t(
                    "memories-voice.voice.dictation-desc",
                    "Speak instead of typing: the microphone in the message box turns what you say into text.",
                )
            testId = "voice-dictation"
            div {
                asDynamic()["data-testid"] = "dictation-mode"
                SelectField {
                    label = t("memories-voice.dictation.mode", "How the microphone works")
                    value = if (prefs.pushToTalk) "push_to_talk" else "toggle"
                    disabled = !editable
                    options =
                        listOf(
                            SelectOption("toggle", t("memories-voice.dictation.toggle", "Press to start, press Done to finish")),
                            SelectOption("push_to_talk", t("memories-voice.dictation.ptt", "Hold while speaking (push to talk)")),
                        )
                    onChange = { save(UserSettingsUpdateDictation(mode = it)) }
                }
            }
            div {
                asDynamic()["data-testid"] = "dictation-language"
                SelectField {
                    label = t("memories-voice.dictation.language", "Spoken language")
                    value = prefs.language.orEmpty()
                    disabled = !editable
                    options =
                        buildList {
                            add(SelectOption("", t("memories-voice.dictation.detect", "Detect")))
                            DICTATION_LANGUAGES.forEach { (code, name) -> add(SelectOption(code, name)) }
                            prefs.language?.takeIf { l -> DICTATION_LANGUAGES.none { it.first == l } }?.let { add(SelectOption(it, it)) }
                        }
                    onChange =
                        { v ->
                            if (v.isEmpty()) {
                                save(
                                    UserSettingsUpdateDictation(),
                                    setOf("language"),
                                )
                            } else {
                                save(UserSettingsUpdateDictation(language = v))
                            }
                        }
                }
            }
            if (models.size > 1) {
                div {
                    asDynamic()["data-testid"] = "dictation-model"
                    SelectField {
                        label = t("memories-voice.dictation.model", "Transcription model")
                        value = prefs.model.orEmpty()
                        disabled = !editable
                        options =
                            buildList {
                                add(
                                    SelectOption(
                                        "",
                                        setup.config?.stt?.defaultModel?.let {
                                            t(
                                                "memories-voice.dictation.model-default",
                                                "Server default ({name})",
                                                "name" to it,
                                            )
                                        }
                                            ?: t("memories-voice.dictation.model-server", "Server default"),
                                    ),
                                )
                                models.forEach { add(SelectOption(it, it)) }
                            }
                        onChange =
                            { v ->
                                if (v.isEmpty()) {
                                    save(
                                        UserSettingsUpdateDictation(),
                                        setOf("model"),
                                    )
                                } else {
                                    save(UserSettingsUpdateDictation(model = v))
                                }
                            }
                    }
                }
            }
            TextArea {
                label = t("memories-voice.dictation.prompt", "Words to expect (optional)")
                value = prompt
                rows = 2
                disabled = !editable
                inputId = "dictation-prompt"
                placeholder = t("memories-voice.dictation.prompt-hint", "Names and terms you often use, e.g. Atrium, Kokoro, Dana Reyes")
                error = if (prompt.length > 1000) t("memories-voice.dictation.prompt-long", "Use at most 1000 characters.") else null
                onChange = { setPrompt(it) }
            }
            if (prompt != prefs.prompt.orEmpty()) {
                div {
                    className = cx("memories-voice-actions")
                    Button {
                        variant = ButtonVariant.Primary
                        size = ButtonSize.Sm
                        disabled = prompt.length > 1000 || !editable
                        testId = "dictation-prompt-save"
                        onClick = {
                            if (prompt.isBlank()) {
                                save(
                                    UserSettingsUpdateDictation(),
                                    setOf("prompt"),
                                )
                            } else {
                                save(UserSettingsUpdateDictation(prompt = prompt))
                            }
                        }
                        +t("memories-voice.dictation.prompt-save", "Save words")
                    }
                }
            }
            ToggleLine {
                label = t("memories-voice.voice.auto-send", "Send after dictation")
                description = t("memories-voice.voice.auto-send-desc", "Send the message as soon as your words are transcribed.")
                checked = prefs.autoSend
                disabled = !editable
                onChange = { save(UserSettingsUpdateDictation(autoSend = it)) }
            }
        }
    }

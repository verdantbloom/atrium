package atrium.features.memoriesvoice

import atrium.core.conversation.ReplyActionProps
import atrium.core.i18n.t
import atrium.core.server.Message
import atrium.core.server.TextPart
import atrium.core.session.Auth
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Spinner
import atrium.core.ui.TooltipBubble
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.span
import react.dom.svg.ReactSVG.path
import react.dom.svg.ReactSVG.svg
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.HTMLButtonElement

/** The text read aloud for a reply: its text parts (reasoning, tool calls and files are not read), else `content`. */
fun spokenText(m: Message): String =
    m.parts
        .filterIsInstance<TextPart>()
        .joinToString("") { it.text }
        .ifBlank { m.content }

/** Read [m] aloud with the user's voice, or its custom model's (rule 18). */
fun readReply(
    m: Message,
    chatId: String?,
) {
    val prefs = VoiceAccess.prefs
    val model = ModelCatalog.byId(m.model)?.voice
    val blend =
        AudioSetup.value.config
            ?.tts
            ?.blendSupported ?: true
    SpeechPlayer.read(ReadRequest(m.id, spokenText(m), speechChoice(prefs, model, blend), chatId = chatId ?: m.chatId, messageId = m.id))
}

/**
 * Read aloud on a finished reply: "Read aloud", then Pause/Resume and Stop while it plays. One text at a time;
 * starting another stops the first. Hidden without `text_to_speech` / `chat.tts`, or when the reply has no text.
 */
val ReadAloudAction =
    FC<ReplyActionProps>("MemoriesVoiceReadAloud") { props ->
        useStore(Auth)
        useStore(MySettings)
        val setup = useStore(AudioSetup)
        val player = useStore(SpeechPlayer)
        val m = props.message
        if (!VoiceAccess.canListen(setup.config) || spokenText(m).isBlank()) return@FC
        when (player.of(m.id)) {
            PlayerState.Status.Idle -> {
                IconButton {
                    icon = IconName.Volume
                    label = t("memories-voice.read", "Read aloud")
                    size = ButtonSize.Sm
                    testId = "read-aloud"
                    onClick = { readReply(m, props.chatId) }
                }
            }

            PlayerState.Status.Loading -> {
                span {
                    className = cx("memories-voice-read-busy")
                    asDynamic()["data-testid"] = "read-aloud-loading"
                    Spinner {
                        small = true
                        label = t("memories-voice.read.loading", "Preparing speech…")
                    }
                }
                StopButton {}
            }

            PlayerState.Status.Playing -> {
                GlyphButton {
                    glyph = Glyph.Pause
                    label = t("memories-voice.read.pause", "Pause reading")
                    testId = "read-aloud-pause"
                    onClick = { SpeechPlayer.pause() }
                }
                StopButton {}
            }

            PlayerState.Status.Paused -> {
                GlyphButton {
                    glyph = Glyph.Play
                    label = t("memories-voice.read.resume", "Resume reading")
                    testId = "read-aloud-resume"
                    onClick = { SpeechPlayer.resume() }
                }
                StopButton {}
            }
        }
    }

val StopButton =
    FC<Props>("MemoriesVoiceReadStop") {
        IconButton {
            icon = IconName.Stop
            label = t("memories-voice.read.stop", "Stop reading")
            size = ButtonSize.Sm
            testId = "read-aloud-stop"
            onClick = { SpeechPlayer.stop() }
        }
    }

/** Play and pause glyphs (the kit's icon set has none; drawn on the same 24-unit grid, filled). */
enum class Glyph(
    val d: String,
) {
    Play("M8 5.5v13l10.5-6.5z"),
    Pause("M7 5h3.5v14H7zM13.5 5H17v14h-3.5z"),
}

external interface GlyphButtonProps : Props {
    var glyph: Glyph
    var label: String
    var onClick: () -> Unit
    var testId: String?
}

/** A small icon button like the kit's `IconButton` (same classes and tooltip) for a [Glyph]. */
val GlyphButton =
    FC<GlyphButtonProps>("MemoriesVoiceGlyphButton") { props ->
        val ref = useRef<HTMLButtonElement>(null)
        val (tip, setTip) = useState(false)
        button {
            this.ref = ref
            type = "button".unsafeCast<ButtonType>()
            className = cx("ui-icon-btn", "ui-icon-btn--sm", "memories-voice-glyph")
            ariaLabel = props.label
            props.testId?.let { asDynamic()["data-testid"] = it }
            onClick = { props.onClick() }
            onMouseEnter = { setTip(true) }
            onMouseLeave = { setTip(false) }
            onFocus = { e -> if (e.target.asDynamic().matches(":focus-visible") == true) setTip(true) }
            onBlur = { setTip(false) }
            svg {
                className = cx("ui-icon")
                viewBox = "0 0 24 24"
                ariaHidden = true
                asDynamic().focusable = "false"
                path { d = props.glyph.d }
            }
        }
        if (tip) {
            TooltipBubble {
                text = props.label
                anchor = ref.current
            }
        }
    }

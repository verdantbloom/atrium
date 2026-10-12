package atrium.features.memoriesvoice

import atrium.core.auth.Session
import atrium.core.i18n.t
import atrium.core.seams.MessageActionProps
import atrium.core.state.useStore
import atrium.core.streaming.OutputItems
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

/** The text read-aloud speaks for a reply: its content, or the text of its output items. */
fun spokenText(
    content: String,
    output: kotlinx.serialization.json.JsonArray?,
): String = content.ifBlank { OutputItems.text(output) }

/**
 * Read-aloud on a finished reply: "Read aloud", then Pause/Resume and Stop while it plays. One reply at a time;
 * starting another stops the first. Hidden without the `chat.tts` permission or when the reply has no text.
 */
val ReadAloudAction =
    FC<MessageActionProps>("MemoriesVoiceReadAloud") { props ->
        val user = useStore(Session).user
        val player = useStore(SpeechPlayer)
        val m = props.message
        val text = spokenText(m.content, m.output)
        if (!VoiceAccess.canListen(user) || text.isBlank()) return@FC
        when (player.of(m.id)) {
            PlayerState.Status.Idle -> {
                IconButton {
                    icon = IconName.Volume
                    label = t("memories-voice.read", "Read aloud")
                    size = ButtonSize.Sm
                    testId = "read-aloud"
                    onClick = { SpeechPlayer.play(m.id, text) }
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

private val StopButton =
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

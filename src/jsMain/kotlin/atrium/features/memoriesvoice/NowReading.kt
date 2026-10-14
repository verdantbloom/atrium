package atrium.features.memoriesvoice

import atrium.app.TopBarItemProps
import atrium.core.i18n.t
import atrium.core.state.useStore
import atrium.core.ui.Spinner
import atrium.core.ui.cx
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span

/**
 * In the top bar while something is read aloud (a reply, the selection, the history): what is happening, pause or
 * resume, and stop, wherever the user is on the page.
 */
val NowReading =
    FC<TopBarItemProps>("MemoriesVoiceNowReading") {
        val player = useStore(SpeechPlayer)
        if (!player.active) return@FC
        div {
            className = cx("memories-voice-now")
            role = atrium.core.ui.role("group")
            ariaLabel = t("memories-voice.now.label", "Reading aloud")
            asDynamic()["data-testid"] = "now-reading"
            asDynamic()["data-status"] = player.status.name.lowercase()
            if (player.status == PlayerState.Status.Loading) {
                Spinner {
                    small = true
                    label = t("memories-voice.read.loading", "Preparing speech…")
                }
            }
            span {
                className = cx("memories-voice-now-text")
                +when {
                    player.status == PlayerState.Status.Paused -> {
                        t("memories-voice.now.paused", "Paused")
                    }

                    player.pieces > 1 -> {
                        t(
                            "memories-voice.now.pieces",
                            "Reading {n}/{total}",
                            "n" to (player.piece + 1),
                            "total" to player.pieces,
                        )
                    }

                    else -> {
                        t("memories-voice.now.reading", "Reading aloud")
                    }
                }
            }
            when (player.status) {
                PlayerState.Status.Playing -> {
                    GlyphButton {
                        glyph = Glyph.Pause
                        label = t("memories-voice.read.pause", "Pause reading")
                        testId = "now-reading-pause"
                        onClick = { SpeechPlayer.pause() }
                    }
                }

                PlayerState.Status.Paused -> {
                    GlyphButton {
                        glyph = Glyph.Play
                        label = t("memories-voice.read.resume", "Resume reading")
                        testId = "now-reading-resume"
                        onClick = { SpeechPlayer.resume() }
                    }
                }

                else -> {}
            }
            StopButton {}
        }
    }

package atrium.features.settingsaccount

import atrium.core.js.browser
import atrium.core.settings.UserSettings
import atrium.core.socket.Socket
import atrium.core.streaming.MessageEvents

/**
 * The notification sound: a short two-note chime (Web Audio, no sound file) when a reply finishes while the page is
 * in the background, if the user has the sound on.
 */
object Chime {
    private var unsubscribe: (() -> Unit)? = null
    private var context: dynamic = null

    fun start() {
        stop()
        unsubscribe =
            Socket.onEvent { call ->
                if (call.type == "chat:completion" &&
                    MessageEvents.isTerminal(call.type, call.payload) &&
                    browser.document.hidden == true &&
                    UserSettings.notificationSound
                ) {
                    play()
                }
            }
    }

    fun stop() {
        unsubscribe?.invoke()
        unsubscribe = null
    }

    fun play() {
        try {
            val ctx = context ?: js("new (window.AudioContext || window.webkitAudioContext)()")
            context = ctx
            val now = ctx.currentTime as Double
            for ((i, freq) in listOf(880.0, 1320.0).withIndex()) {
                val start = now + i * 0.12
                val osc = ctx.createOscillator()
                val gain = ctx.createGain()
                osc.type = "sine"
                osc.frequency.value = freq
                gain.gain.setValueAtTime(0.0001, start)
                gain.gain.exponentialRampToValueAtTime(0.12, start + 0.02)
                gain.gain.exponentialRampToValueAtTime(0.0001, start + 0.25)
                osc.connect(gain)
                gain.connect(ctx.destination)
                osc.start(start)
                osc.stop(start + 0.3)
            }
        } catch (_: Throwable) {
            // No audio (autoplay policy, no device): the sound is a nicety.
        }
    }
}

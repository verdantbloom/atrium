package atrium.features.messagerender

import atrium.app.Feature
import atrium.core.conversation.MessageView
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.runs.CodeConsent
import atrium.core.runs.Runs
import atrium.core.server.Me
import atrium.core.session.Auth
import atrium.core.session.AuthStatus

/**
 * Feature `message-render`: reply bodies (markdown, code, math, tables, citations and sources, reasoning, tool calls,
 * code runs, generated files and images, embeds, progress lines, errors) — the `MessageView` seam — and running code
 * in the browser with Pyodide: the Run button on Python blocks, and the code interpreter's `browser_code` requests
 * (`Runs.browserCodeRunner`).
 */
object MessageRenderFeature : Feature {
    override val id = "message-render"
    override val messageView: MessageView = MessageBody

    private var unsubscribe: List<() -> Unit> = emptyList()

    override fun onSignedIn(me: Me) {
        CodeSupport.reload()
        Runs.browserCodeRunner = { request -> CodeRuns.answerBrowserCode(request) }
        unsubscribe.forEach { it() }
        var seen = me
        unsubscribe =
            listOf(
                // Feature flags and permissions decide the Run button and where code runs. A change to the person
                // reloads once `GET /me` has (a deactivation then ends the session there, without a second read).
                Realtime.on(RealtimeEvents.InstanceChanged) { _, _ -> CodeSupport.reload() },
                Auth.subscribe { state ->
                    val now = state.me
                    if (state.status == AuthStatus.SignedIn && now != null && now != seen) {
                        seen = now
                        CodeSupport.reload()
                    }
                },
                Realtime.onReconnect { CodeSupport.reload() },
            )
    }

    override fun onSignedOut() {
        unsubscribe.forEach { it() }
        unsubscribe = emptyList()
        Runs.browserCodeRunner = null
        CodeSupport.clear()
        CodeRuns.clear()
        CodeConsent.clear()
        Pyodide.reset()
    }
}

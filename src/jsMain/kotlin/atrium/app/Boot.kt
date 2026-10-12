package atrium.app

import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.auth.SessionState
import atrium.core.auth.SessionStatus
import atrium.core.config.Config
import atrium.core.config.Models
import atrium.core.settings.UserSettings
import atrium.core.socket.Socket
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class BootState(
    /** Config and session restored (or failed). */
    val started: Boolean = false,
    /** The signed-in user's data (full config, models, socket) is loaded. */
    val userReady: Boolean = false,
    /** Startup failed (server unreachable): shown with a retry. */
    val error: String? = null,
)

/**
 * Startup and the session lifecycle: load `/api/config`, restore the session, and after every sign-in load the full
 * config and the models, connect the socket and call [Feature.onSessionStart]; undo it on sign-out.
 */
object Boot : Store<BootState>(BootState()) {
    private var lastStatus: SessionStatus = SessionStatus.Unknown

    fun start() {
        Session.subscribe { onSession(it) }
        retry()
    }

    fun retry() {
        set(BootState())
        AppScope.launch {
            try {
                Config.load()
                Session.restore()
                update { it.copy(started = true) }
            } catch (e: ApiError) {
                set(BootState(error = e.detail))
            }
        }
    }

    private fun onSession(state: SessionState) {
        val status = state.status
        if (status == lastStatus) return
        lastStatus = status
        when (status) {
            SessionStatus.SignedIn -> {
                afterSignIn()
            }

            SessionStatus.SignedOut -> {
                afterSignOut()
            }

            SessionStatus.Unknown -> {}
        }
    }

    private fun afterSignIn() {
        val user = Session.user ?: return
        update { it.copy(userReady = false) }
        AppScope.launch {
            if (!user.isPending) {
                val config = async { runCatching { Config.load() } }
                val models = async { runCatching { Models.load() } }
                val settings = async { runCatching { UserSettings.load() } }
                config.await()
                settings.await()
                models.await().exceptionOrNull()?.let { Toasts.show("Couldn't load the models: ${it.message}", ToastKind.Error) }
                val features = Config.value?.features
                Session.token?.let { token ->
                    Socket.connect(
                        token,
                        websocket = features?.enableWebsocket ?: true,
                        heartbeatSeconds =
                            features?.websocketHeartbeatInterval ?: 30,
                    )
                }
                for (f in Registry.features) {
                    try {
                        f.onSessionStart(user)
                    } catch (e: Throwable) {
                        console.error("onSessionStart failed for ${f.id}", e)
                    }
                }
            }
            update { it.copy(userReady = true) }
        }
    }

    private fun afterSignOut() {
        Socket.disconnect()
        Models.set(emptyList())
        UserSettings.clear()
        for (f in Registry.features) {
            try {
                f.onSessionEnd()
            } catch (e: Throwable) {
                console.error("onSessionEnd failed for ${f.id}", e)
            }
        }
        update { it.copy(userReady = false) }
        AppScope.launch { runCatching { Config.load() } }
    }
}

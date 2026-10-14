package atrium.app

import atrium.core.realtime.Realtime
import atrium.core.server.ApiProblem
import atrium.core.server.Me
import atrium.core.session.Auth
import atrium.core.session.AuthState
import atrium.core.session.AuthStatus
import atrium.core.session.ModelCatalog
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class BootState(
    /** The instance and the session are known (or startup failed). */
    val started: Boolean = false,
    /** The signed-in user's data (settings, models) is loaded and the realtime connection is opening. */
    val userReady: Boolean = false,
    /** Startup failed (server unreachable or an unexpected answer): shown with a retry. */
    val error: ApiProblem? = null,
)

/**
 * Startup and the session lifecycle on Atrium API v1: [Auth.boot] (`GET /instance`, `/auth/methods`, `/me`); after
 * every sign-in load `/me/settings` and the model catalogue, open the realtime connection and call the active
 * features' [Feature.onSignedIn]; undo it all on sign-out.
 */
object Boot : Store<BootState>(BootState()) {
    private var signedInAs: String? = null

    fun start() {
        Auth.subscribe { onAuth(it) }
        retry()
    }

    fun retry() {
        set(BootState())
        AppScope.launch {
            try {
                Auth.boot()
                update { it.copy(started = true) }
            } catch (e: ApiProblem) {
                set(BootState(error = e))
            }
        }
    }

    private fun onAuth(state: AuthState) {
        val me = state.me
        val id = if (state.status == AuthStatus.SignedIn && me != null) "${me.id}:${me.pending}" else null
        if (id == signedInAs) return
        val was = signedInAs
        signedInAs = id
        if (was != null) afterSignOut()
        if (id != null && me != null) afterSignIn(me)
    }

    private fun afterSignIn(me: Me) {
        update { it.copy(userReady = false) }
        AppScope.launch {
            // Pending accounts may connect (to learn when they are approved) but load nothing else (auth.md rule 10).
            Realtime.connect()
            if (!me.pending) {
                val settings = async { MySettings.load() }
                val models = async { ModelCatalog.load() }
                settings.await()
                models.await()
                Banners.reload()
                val legacy = me.toLegacyUser()
                for (f in Registry.active) {
                    try {
                        f.onSignedIn(me)
                        f.onSessionStart(legacy)
                    } catch (e: Throwable) {
                        console.error("onSignedIn failed for ${f.id}", e)
                    }
                }
            }
            update { it.copy(userReady = true) }
        }
    }

    private fun afterSignOut() {
        Realtime.disconnect()
        MySettings.clear()
        ModelCatalog.clear()
        Banners.set(emptyList())
        for (f in Registry.active) {
            try {
                f.onSignedOut()
                f.onSessionEnd()
            } catch (e: Throwable) {
                console.error("onSignedOut failed for ${f.id}", e)
            }
        }
        update { it.copy(userReady = false) }
    }
}

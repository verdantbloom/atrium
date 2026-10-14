package atrium.core.session

import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.UserSettings
import atrium.core.server.UserSettingsUpdate
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.launch

/**
 * The signed-in user's interface settings (`GET /me/settings`, features/auth.md rule 23), loaded by the shell after
 * sign-in and refetched when another tab or device changes them (`user.settings_changed`). Null while signed out.
 *
 * Change them with [patch] (a merge patch: only the fields you set are sent; name fields to reset in `clear`).
 */
object MySettings : Store<UserSettings?>(null) {
    init {
        Realtime.on(RealtimeEvents.UserSettingsChanged) { data, _ ->
            if (data.userId == Auth.me?.id && data.version != value?.version) AppScope.launch { load() }
        }
    }

    suspend fun load() {
        try {
            val loaded = Server.auth.getMySettings()
            // A refetch that started before a newer PATCH answered must not put the older version back.
            val current = value
            if (current == null || loaded.version >= current.version) set(loaded)
        } catch (_: ApiProblem) {
            // keep what we have; the shell works without settings
        }
    }

    /** Apply a merge patch and keep the stored result. Throws [ApiProblem] (`403 permission_denied`, `422`). */
    suspend fun patch(
        change: UserSettingsUpdate,
        clear: Set<String> = emptySet(),
    ): UserSettings = Server.auth.updateMySettings(change, clear).also { set(it) }

    fun clear() = set(null)
}

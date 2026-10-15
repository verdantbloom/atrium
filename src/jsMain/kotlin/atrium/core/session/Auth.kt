package atrium.core.session

import atrium.core.js.browser
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.AuthLdapSignIn
import atrium.core.server.AuthMethods
import atrium.core.server.AuthResult
import atrium.core.server.AuthSetup
import atrium.core.server.AuthSignIn
import atrium.core.server.AuthSignOut
import atrium.core.server.AuthSignUp
import atrium.core.server.Http
import atrium.core.server.Instance
import atrium.core.server.Me
import atrium.core.server.RequestOptions
import atrium.core.server.Server
import atrium.core.server.UserRole
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import web.storage.localStorage

/** Where the session is. `Unknown` until [Auth.boot] has run. */
enum class AuthStatus { Unknown, SignedOut, SignedIn }

data class AuthState(
    val status: AuthStatus = AuthStatus.Unknown,
    /** `GET /instance`: name, features, limits, realtime (public; loaded before sign-in). */
    val instance: Instance? = null,
    /** `GET /auth/methods`: what the sign-in page offers (public). */
    val methods: AuthMethods? = null,
    /** `GET /me`: the signed-in user with role, permissions and feature flags. */
    val me: Me? = null,
    /** Why the session ended, for the sign-in page ("Your session has ended..."). */
    val notice: String? = null,
) {
    val signedIn: Boolean get() = status == AuthStatus.SignedIn && me != null
}

/**
 * The session store: the instance, the sign-in methods and the signed-in user (spec/features/auth.md).
 *
 * Sessions are cookies (`atrium_session`, HttpOnly): there is no token in the page. The browser sends the cookie and
 * the `Origin` header the CSRF rule needs. A `401 session_expired` (or `unauthenticated`) on any request of a signed-in
 * page ends the session here and the router shows the sign-in page with [AuthState.notice]; so do a `session.revoked`
 * for this session and the realtime close code 4401.
 *
 * Read it with `useStore(Auth)`; check rights with [can] (permission keys, permissions.md §3) and [feature] (instance
 * feature flags, permissions.md §5).
 */
object Auth : Store<AuthState>(AuthState()) {
    private const val SIGNED_OUT_KEY = "atrium.signedOut"
    private const val SIGNED_OUT_ELSEWHERE = "You were signed out in another tab or on another device. Sign in again to continue."
    private var verifying: Job? = null

    val me: Me? get() = value.me
    val instance: Instance? get() = value.instance
    val isAdmin: Boolean get() = value.me?.role == UserRole.Admin
    val isPending: Boolean get() = value.me?.pending == true

    /** The signed-in user has the permission key (`chat.share`, `workspace.models`, ...). Admins have every key. */
    fun can(permission: String): Boolean = value.me?.permissions?.get(permission) == true

    /**
     * The feature is on (`notes`, `channels`, `web_search`, ...): from `GET /me` when signed in (it reflects the
     * user's groups), else from `GET /instance`.
     */
    fun feature(name: String): Boolean = (value.me?.features ?: value.instance?.features)?.get(name) == true

    init {
        Http.onProblem = { problem, opts -> onProblem(problem, opts) }
        Realtime.onSessionEnded = { verify() }
        Realtime.on(RealtimeEvents.SessionRevoked) { data, _ ->
            val mine = value.me?.sessionId
            if (mine != null && mine in data.sessionIds) expire(noticeFor(data.reason))
        }
        Realtime.on(RealtimeEvents.UserChanged) { data, _ -> if (data.userId == value.me?.id) AppScope.launch { refreshMe() } }
        // Signing out in another tab of this browser ends the session here too (it writes SIGNED_OUT_KEY).
        val onStorage: (dynamic) -> Unit = { e ->
            if (e.key == SIGNED_OUT_KEY && e.newValue != null) expire(SIGNED_OUT_ELSEWHERE)
        }
        browser.window.addEventListener("storage", onStorage)
        // A feature switched on or off changes `/me` too (its `features` drive the sidebar and the route guards).
        Realtime.on(RealtimeEvents.InstanceChanged) { _, _ ->
            AppScope.launch {
                refreshInstance()
                refreshMe()
            }
        }
    }

    /**
     * Startup: the instance and sign-in methods (public), then `GET /me`. Throws [ApiProblem] when the server cannot be
     * reached or answers with something unexpected (the app shows a retry screen); a `401` is "signed out".
     */
    suspend fun boot() {
        val instance = AppScope.async { Server.platform.getInstance() }
        val methods = AppScope.async { Server.auth.getAuthMethods() }
        val i = instance.await()
        val m = methods.await()
        update { it.copy(instance = i, methods = m) }
        val me =
            try {
                Server.auth.getMe(opts = QUIET)
            } catch (e: ApiProblem) {
                if (e.status != 401) throw e
                null
            }
        if (me != null) {
            signedIn(me)
            return
        }
        // Behind an authenticating proxy: sign in from its header, unless the user just signed out (auth.md rule 11).
        if (m.trustedHeader && localStorage.getItem(SIGNED_OUT_KEY) == null) {
            try {
                signedIn(Server.auth.signInWithTrustedHeader(opts = QUIET).user)
                return
            } catch (_: ApiProblem) {
                // fall through to the sign-in page
            }
        }
        set(value.copy(status = AuthStatus.SignedOut, me = null))
    }

    suspend fun signIn(
        email: String,
        password: String,
    ): Me = adopt(Server.auth.signIn(AuthSignIn(email = email.trim(), password = password), opts = QUIET))

    suspend fun signInWithLdap(
        username: String,
        password: String,
    ): Me = adopt(Server.auth.signInWithLdap(AuthLdapSignIn(username = username.trim(), password = password), opts = QUIET))

    /** "Continue" after a sign-out behind an authenticating proxy. */
    suspend fun signInWithTrustedHeader(): Me = adopt(Server.auth.signInWithTrustedHeader(opts = QUIET))

    suspend fun signUp(
        name: String,
        email: String,
        password: String,
    ): Me = adopt(Server.auth.signUp(AuthSignUp(name = name.trim(), email = email.trim(), password = password), opts = QUIET))

    /** First-run setup: creates the admin and signs them in. */
    suspend fun setup(
        name: String,
        email: String,
        password: String,
    ): Me {
        val me = adopt(Server.auth.setupFirstAdmin(AuthSetup(name = name.trim(), email = email.trim(), password = password), opts = QUIET))
        refreshMethods()
        return me
    }

    /**
     * Sign out on the server (this session, or [everywhere]) and locally. When the session came from a single sign-on
     * provider with an end-session URL, the browser goes there.
     */
    suspend fun signOut(everywhere: Boolean = false) {
        val idp =
            try {
                Server.auth.signOut(AuthSignOut(scope = if (everywhere) "all" else "current"), opts = QUIET).idpLogoutUrl
            } catch (_: ApiProblem) {
                null
            }
        localStorage.setItem(SIGNED_OUT_KEY, "1")
        // Single sign-on: sign out at the provider too; it sends the browser back to /auth (a new page load).
        val provider = idp?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (provider != null) {
            browser.location.assign(provider)
            return
        }
        set(value.copy(status = AuthStatus.SignedOut, me = null, notice = null))
    }

    /** End the session locally (it ended on the server) with a message for the sign-in page. */
    fun expire(notice: String) {
        if (value.status != AuthStatus.SignedIn) return
        set(value.copy(status = AuthStatus.SignedOut, me = null, notice = notice))
    }

    /** Reload `GET /me` (after a profile change, a role change, approval). */
    suspend fun refreshMe() {
        if (value.status != AuthStatus.SignedIn) return
        try {
            val me = Server.auth.getMe()
            if (value.status == AuthStatus.SignedIn) update { it.copy(me = me) }
        } catch (_: ApiProblem) {
            // a 401 already ended the session through onProblem
        }
    }

    /** Replace the signed-in user's record (after `PATCH /me`, an avatar upload). */
    fun updateMe(me: Me) {
        if (value.status == AuthStatus.SignedIn && value.me?.id == me.id) update { it.copy(me = me) }
    }

    suspend fun refreshInstance() {
        try {
            val i = Server.platform.getInstance()
            update { it.copy(instance = i) }
        } catch (_: ApiProblem) {
            // keep the last one
        }
    }

    suspend fun refreshMethods() {
        try {
            val m = Server.auth.getAuthMethods()
            update { it.copy(methods = m) }
        } catch (_: ApiProblem) {
            // keep the last one
        }
    }

    /** The sign-in page shows [AuthState.notice] once; it clears it. */
    fun clearNotice() {
        if (value.notice != null) update { it.copy(notice = null) }
    }

    private fun adopt(result: AuthResult): Me {
        signedIn(result.user)
        return result.user
    }

    private fun signedIn(me: Me) {
        localStorage.removeItem(SIGNED_OUT_KEY)
        set(value.copy(status = AuthStatus.SignedIn, me = me, notice = null))
    }

    private fun onProblem(
        problem: ApiProblem,
        opts: RequestOptions?,
    ) {
        if (opts?.quiet == true || value.status != AuthStatus.SignedIn) return
        when {
            problem.status == 401 -> {
                expire(
                    if (problem.code ==
                        ApiProblem.SESSION_EXPIRED
                    ) {
                        "Your session has ended. Sign in again to continue."
                    } else {
                        "Please sign in to continue."
                    },
                )
            }

            problem.code == ApiProblem.ACCOUNT_DEACTIVATED -> {
                expire("This account has been deactivated.")
            }

            problem.code == ApiProblem.ACCOUNT_PENDING && !isPending -> {
                AppScope.launch { refreshMe() }
            }
        }
    }

    /** The socket was closed because the session ended (4401): confirm with `GET /me`, then end it here. */
    private fun verify() {
        if (verifying?.isActive == true || value.status != AuthStatus.SignedIn) return
        verifying =
            AppScope.launch {
                try {
                    Server.auth.getMe(opts = QUIET)
                    Realtime.connect()
                } catch (e: ApiProblem) {
                    if (e.status == 401) expire("Your session has ended. Sign in again to continue.")
                }
            }
    }

    private fun noticeFor(reason: String): String =
        when (reason) {
            "sign_out" -> SIGNED_OUT_ELSEWHERE
            "revoked" -> "This session was ended from your account's sessions. Sign in again to continue."
            "provider_logout" -> "You signed out at your sign-in provider. Sign in again to continue."
            "password_changed" -> "Your password was changed. Sign in again to continue."
            "deactivated" -> "This account has been deactivated."
            "deleted" -> "This account has been deleted."
            else -> "You were signed out. Sign in again to continue."
        }

    private val QUIET = RequestOptions(quiet = true)
}

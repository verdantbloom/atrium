package atrium.core.auth

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.AuthApi
import atrium.core.api.SessionUser
import atrium.core.api.SigninForm
import atrium.core.api.SignupForm
import atrium.core.js.browser
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import web.storage.localStorage
import kotlin.js.Date

/** Where the session is. `Unknown` until [Session.restore] has run. */
enum class SessionStatus { Unknown, SignedOut, SignedIn }

data class SessionState(
    val status: SessionStatus = SessionStatus.Unknown,
    val user: SessionUser? = null,
    /** Why the session ended, for the sign-in screen ("Your session expired..."). */
    val notice: String? = null,
)

/**
 * The session store: the signed-in user and the token.
 *
 * The token is kept in `localStorage["atrium.token"]` and sent as a Bearer header by [Api]; the server also sets an
 * HttpOnly `token` cookie (used for `<img>` URLs). Any 401 on an authenticated request signs out locally.
 * Listeners (socket, stores) subscribe to react to sign-in and sign-out.
 */
object Session : Store<SessionState>(SessionState()) {
    private const val TOKEN_KEY = "atrium.token"
    private var expiryWatch: Job? = null

    val user: SessionUser? get() = value.user
    val token: String? get() = localStorage.getItem(TOKEN_KEY)

    private var checking: Job? = null

    init {
        Api.token = { token }
        // The server also answers 401 for things that aren't session problems (e.g. a chat that doesn't exist), so
        // a 401 only ends the session when `GET /api/v1/auths/` confirms the token is no longer valid.
        Api.onUnauthorized = { verify() }
    }

    private fun verify() {
        if (checking?.isActive == true || value.status != SessionStatus.SignedIn) return
        checking =
            AppScope.launch {
                try {
                    AuthApi.session()
                } catch (e: ApiError) {
                    if (e.status == 401) expire("Your session has ended. Sign in again to continue.")
                }
            }
    }

    /** Load the user for a stored token, or mark the session signed out. */
    suspend fun restore() {
        if (token == null) {
            set(SessionState(SessionStatus.SignedOut))
            return
        }
        try {
            signedIn(AuthApi.session())
        } catch (e: ApiError) {
            if (e.status == 0) {
                // Server unreachable: stay unknown; the app shows the error screen with a retry.
                throw e
            }
            clearToken()
            set(SessionState(SessionStatus.SignedOut, notice = "Your session has expired. Sign in again to continue."))
        }
    }

    suspend fun signIn(
        email: String,
        password: String,
    ): SessionUser = withProfile(AuthApi.signIn(SigninForm(email.trim(), password))).also { signedIn(it) }

    suspend fun signUp(
        name: String,
        email: String,
        password: String,
    ): SessionUser = withProfile(AuthApi.signUp(SignupForm(name.trim(), email.trim(), password))).also { signedIn(it) }

    /**
     * The sign-in response has a generic profile image URL and no profile fields; `GET /api/v1/auths/` has the
     * stored ones (`/user.png` = no picture). Best effort: keep the sign-in record if it fails.
     */
    private suspend fun withProfile(user: SessionUser): SessionUser {
        val token = user.token ?: return user
        localStorage.setItem(TOKEN_KEY, token)
        return try {
            AuthApi.session().copy(token = token, expiresAt = user.expiresAt, permissions = user.permissions)
        } catch (_: ApiError) {
            user
        }
    }

    /** Use a token obtained elsewhere (OAuth callback `#token=`), then load the user. */
    suspend fun adoptToken(token: String) {
        localStorage.setItem(TOKEN_KEY, token)
        restore()
    }

    /**
     * Sign out on the server (clears the cookie) and locally. When the server names a page to go to afterwards
     * (`WEBUI_AUTH_SIGNOUT_REDIRECT_URL`, an identity provider's logout), the browser goes there. Returns that URL.
     */
    suspend fun signOut(): String? {
        val redirect =
            try {
                AuthApi.signOut().redirectUrl
            } catch (_: ApiError) {
                null
            }
        clearToken()
        set(SessionState(SessionStatus.SignedOut))
        redirect
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") || (it.startsWith("/") && !it.startsWith("//")) }
            ?.let { browser.location.assign(it) }
        return redirect
    }

    /** End the session locally (401 or token expiry) with a message for the sign-in screen. */
    fun expire(notice: String) {
        if (value.status != SessionStatus.SignedIn) return
        clearToken()
        set(SessionState(SessionStatus.SignedOut, notice = notice))
    }

    /** Replace the user record (after a profile update). */
    fun updateUser(transform: (SessionUser) -> SessionUser) {
        val u = value.user ?: return
        set(value.copy(user = transform(u)))
    }

    private fun signedIn(user: SessionUser) {
        user.token?.let { localStorage.setItem(TOKEN_KEY, it) }
        set(SessionState(SessionStatus.SignedIn, user))
        watchExpiry(user.expiresAt)
    }

    private fun clearToken() {
        localStorage.removeItem(TOKEN_KEY)
        expiryWatch?.cancel()
        expiryWatch = null
    }

    /** Sign out 60 s before the token expires (checked every 15 s). */
    private fun watchExpiry(expiresAt: Long?) {
        expiryWatch?.cancel()
        if (expiresAt == null) return
        expiryWatch =
            AppScope.launch {
                while (true) {
                    val now = Date.now() / 1000
                    if (expiresAt - now < 60) {
                        expire("Your session expired. Sign in again to continue.")
                        return@launch
                    }
                    delay(15_000)
                }
            }
    }
}

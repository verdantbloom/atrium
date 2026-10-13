package atrium.features.authscreens

import atrium.core.auth.Session
import atrium.core.auth.SessionStatus
import atrium.core.js.browser
import atrium.core.state.AppScope
import kotlinx.coroutines.launch
import web.storage.localStorage
import web.storage.sessionStorage

/**
 * Keeps every open tab on the same session: signing out (or expiring) in one tab signs out the others, and signing
 * in on one sign-in screen signs in the others. Also remembers whether a session ended while this page was open, so
 * the screens that could sign in by themselves (trusted header, auto-redirect) wait for a click instead.
 */
object SessionSync {
    /** The session store's localStorage key (core/auth/Session.kt). */
    private const val TOKEN_KEY = "atrium.token"
    private var installed = false
    private var wasSignedIn = false

    /** A session ended in this page (sign-out, expiry, another tab). */
    var endedHere = false
        private set

    fun install() {
        if (installed) return
        installed = true
        wasSignedIn = Session.value.status == SessionStatus.SignedIn
        Session.subscribe { s ->
            when (s.status) {
                SessionStatus.SignedIn -> {
                    wasSignedIn = true
                }

                SessionStatus.SignedOut -> {
                    if (wasSignedIn) endedHere = true
                    wasSignedIn = false
                }

                SessionStatus.Unknown -> {}
            }
        }
        browser.addEventListener("storage", { e: dynamic -> onStorage(e.key as String?, e.newValue as String?) })
        // Back after signing out can restore the signed-in page from the back/forward cache, with the old session's
        // data on screen and the storage events it missed while frozen. If the session changed since, start over.
        browser.addEventListener("pageshow", { e: dynamic ->
            if (e.persisted == true && localStorage.getItem(TOKEN_KEY) != Session.user?.token) browser.location.reload()
        })
    }

    /** A `storage` event from another tab (`key` null = the storage was cleared). */
    private fun onStorage(
        key: String?,
        newValue: String?,
    ) {
        if (key != null && key != TOKEN_KEY) return
        val status = Session.value.status
        when {
            newValue == null && status == SessionStatus.SignedIn -> {
                Session.expire("You were signed out in another tab.")
            }

            newValue != null && status == SessionStatus.SignedOut -> {
                AppScope.launch { Session.adoptToken(newValue) }
            }

            // Someone signed in again elsewhere while this tab still holds the old session: start over with the new one.
            newValue != null && status == SessionStatus.SignedIn && newValue != Session.user?.token -> {
                browser.location.reload()
            }
        }
    }
}

/** Where to go after an OAuth round trip (the provider sends the browser back to `/auth` without it). */
object ReturnTo {
    private const val KEY = "atrium.auth.redirect"

    fun remember(target: String?) {
        val safe = safeRedirect(target)
        if (safe == null) sessionStorage.removeItem(KEY) else sessionStorage.setItem(KEY, safe)
    }

    fun take(): String? {
        val v = sessionStorage.getItem(KEY)
        sessionStorage.removeItem(KEY)
        return safeRedirect(v)
    }
}

/** The sign-in method the user picked last time (when the server offers both). */
object PreferredMethod {
    private const val KEY = "atrium.auth.method"

    fun get(): Method? = Method.entries.firstOrNull { it.name == localStorage.getItem(KEY) }

    fun set(m: Method) = localStorage.setItem(KEY, m.name)
}

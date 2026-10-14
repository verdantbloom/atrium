package atrium.features.authscreens

import atrium.core.server.ApiProblem
import atrium.core.server.AuthMethods
import atrium.core.server.ServerJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What `/auth` offers for each server set-up, from `GET /auth/methods` answers (features/auth.md rule 1). */
class AuthOptionsTest {
    private fun methods(json: String) = ServerJson.decodeFromString(AuthMethods.serializer(), json)

    // A fresh server's answer after setup (recorded from atrium-server).
    private val plain =
        """{"setupRequired":false,"passwordLogin":true,"signupEnabled":false,"signupPasswordConfirmation":false,
        "ldap":null,"oauthProviders":[],"oauthAutoRedirect":false,"trustedHeader":false}"""

    private fun problem(
        status: Int,
        code: String,
        extra: String = "",
    ) = ApiProblem.fromResponse(status, "", """{"status":$status,"code":"$code","title":"t","detail":"Server text"$extra}""", null)

    @Test
    fun plainServerOffersTheEmailFormOnly() {
        val o = authOptions(methods(plain))
        assertTrue(o.passwordForm)
        assertFalse(o.signUp)
        assertFalse(o.ldap)
        assertFalse(o.setup)
        assertFalse(o.nothing)
        assertTrue(o.providers.isEmpty())
        assertNull(o.autoRedirect)
    }

    @Test
    fun setupShowsTheAdminFormWhateverElseIsOn() {
        val o = authOptions(methods(plain.replace("\"setupRequired\":false", "\"setupRequired\":true").replace("\"passwordLogin\":true", "\"passwordLogin\":false")))
        assertTrue(o.setup)
        assertTrue(o.passwordForm)
        assertTrue(o.confirmPassword)
        assertFalse(o.nothing)
    }

    @Test
    fun signUpNeedsPasswordSignIn() {
        val on = authOptions(methods(plain.replace("\"signupEnabled\":false", "\"signupEnabled\":true")))
        assertTrue(on.signUp)
        val noPassword =
            authOptions(methods(plain.replace("\"signupEnabled\":false", "\"signupEnabled\":true").replace("\"passwordLogin\":true", "\"passwordLogin\":false")))
        assertFalse(noPassword.signUp)
    }

    @Test
    fun providersAreSortedByLabelAndAutoRedirectNeedsOneProvider() {
        val json =
            """{"setupRequired":false,"passwordLogin":false,"signupEnabled":false,"signupPasswordConfirmation":false,"ldap":null,
            "oauthProviders":[{"id":"oidc","label":"Zeta SSO"},{"id":"github","label":"GitHub"},{"id":"google","label":"google"}],
            "oauthAutoRedirect":true,"trustedHeader":false}"""
        val o = authOptions(methods(json))
        assertEquals(listOf("GitHub", "google", "Zeta SSO"), o.providers.map { it.label })
        assertNull(o.autoRedirect, "several providers: the user chooses")
        val one = authOptions(methods(json.replace("""{"id":"github","label":"GitHub"},{"id":"google","label":"google"}""", "").replace("\"Zeta SSO\"},", "\"Zeta SSO\"}")))
        assertEquals("oidc", one.autoRedirect?.id)
    }

    @Test
    fun ldapAndPasswordGiveAChoiceAndLdapAloneStartsThere() {
        val both = authOptions(methods(plain.replace("\"ldap\":null", "\"ldap\":{\"label\":\"Company directory\"}")))
        assertTrue(both.methodChoice)
        assertEquals("Company directory", both.ldapLabel)
        assertEquals(Method.Password, both.initialMethod(null))
        assertEquals(Method.Ldap, both.initialMethod(Method.Ldap))
        val alone = authOptions(methods(plain.replace("\"ldap\":null", "\"ldap\":{\"label\":\"\"}").replace("\"passwordLogin\":true", "\"passwordLogin\":false")))
        assertFalse(alone.methodChoice)
        assertEquals("LDAP", alone.ldapLabel)
        assertEquals(Method.Ldap, alone.initialMethod(Method.Password))
    }

    @Test
    fun nothingOnMeansSignInIsTurnedOff() {
        val o = authOptions(methods(plain.replace("\"passwordLogin\":true", "\"passwordLogin\":false")))
        assertTrue(o.nothing)
        val proxy = authOptions(methods(plain.replace("\"passwordLogin\":true", "\"passwordLogin\":false").replace("\"trustedHeader\":false", "\"trustedHeader\":true")))
        assertFalse(proxy.nothing)
        assertTrue(proxy.trustedHeader)
        assertFalse(authOptions(null).passwordForm)
    }

    @Test
    fun signInErrorsAreInWords() {
        assertEquals("Wrong email or password.", signInError(problem(401, "auth.invalid_credentials")))
        assertEquals("Sign-ups are closed on this server.", signInError(problem(403, "feature_disabled", ""","feature":"signup"""")))
        assertEquals("This account has been deactivated. Ask an administrator.", signInError(problem(403, "account_deactivated")))
        assertTrue(signInError(ApiProblem.fromResponse(429, "", """{"status":429,"code":"rate_limited","title":"t"}""", "900")).contains("15 minutes"))
        assertEquals("Can't reach the server. Check your connection and try again.", signInError(ApiProblem.network()))
        val v = ApiProblem.fromResponse(422, "", """{"status":422,"code":"validation_failed","title":"t","errors":[{"field":"password","code":"length","message":"At least 8 characters."}]}""", null)
        assertEquals("Password: At least 8 characters.", signInError(v))
        assertEquals("Server text", signInError(problem(409, "something.else")))
    }

    @Test
    fun oauthErrorCodesAreInWords() {
        assertTrue(oauthErrorText("oauth.email_taken").contains("already exists"))
        assertTrue(oauthErrorText("oauth.domain_not_allowed").contains("domain"))
        assertTrue(oauthErrorText("weird").contains("weird"))
    }

    @Test
    fun redirectsStayInTheAppAndOffTheSignInScreen() {
        assertEquals("/c/abc", safeRedirect("/c/abc"))
        assertEquals("/notes?x=1", safeRedirect(" /notes?x=1 "))
        assertNull(safeRedirect("//evil.example/x"))
        assertNull(safeRedirect("https://evil.example"))
        assertNull(safeRedirect("/auth?mode=signup"))
        assertNull(safeRedirect("/auth"))
        assertEquals("/authors", safeRedirect("/authors"))
        assertEquals("/auth?mode=signup&redirect=%2Fc%2Fabc", authPath(signUp = true, redirect = "/c/abc"))
        assertEquals("/auth", authPath(signUp = false, redirect = "//x"))
    }

    @Test
    fun passwordsCountCodePointsAndMustMatch() {
        assertEquals("The passwords don't match.", signUpProblem("abcdefgh", "abcdefgx"))
        assertNull(signUpProblem("abcdefgh", null))
        assertEquals(2, "😀a".codePointCount())
        assertNull(signUpProblem("😀".repeat(256), null))
        assertEquals("Use at most 256 characters.", signUpProblem("a".repeat(257), null))
        assertEquals("45 seconds", retryText(45))
        assertEquals("2 minutes", retryText(100))
    }
}

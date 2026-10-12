package atrium.features.authscreens

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.Banner
import atrium.core.api.SessionUser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What `/auth` offers for each server set-up, from recorded `/api/config` shapes (contract/fixtures). */
class AuthOptionsTest {
    private fun config(json: String) = ApiJson.decodeFromString(AppConfig.serializer(), json)

    // contract/fixtures/boot/config.json, anonymous shape of a server with an admin and sign-up closed.
    private val plain =
        """{"status":true,"name":"x","version":"0.11.4","default_locale":"","i18n":{},
        "oauth":{"providers":{},"auto_redirect":false},
        "features":{"slim":false,"auth":true,"auth_trusted_header":false,"enable_signup_password_confirmation":false,
        "enable_ldap":false,"enable_signup":false,"enable_login_form":true,"enable_websocket":true}}"""

    // contract/fixtures/oauth/login.json, step "providers".
    private val oauthServer =
        """{"status":true,"name":"x","version":"0.11.4","default_locale":"","i18n":{},
        "oauth":{"providers":{"microsoft":"microsoft","github":"github","oidc":"Fake IdP"},"auto_redirect":false},
        "features":{"slim":false,"auth":true,"auth_trusted_header":true,"enable_signup_password_confirmation":false,
        "enable_ldap":false,"enable_signup":true,"enable_login_form":true,"enable_websocket":true}}"""

    private fun features(vararg pairs: Pair<String, Any>): String {
        val base =
            mutableMapOf<String, Any>(
                "auth" to true,
                "auth_trusted_header" to false,
                "enable_signup_password_confirmation" to false,
                "enable_ldap" to false,
                "enable_signup" to false,
                "enable_login_form" to true,
            )
        base.putAll(pairs)
        return base.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }
    }

    private fun server(
        onboarding: Boolean = false,
        providers: String = "{}",
        autoRedirect: Boolean = false,
        vararg flags: Pair<String, Any>,
    ) = config(
        """{"onboarding":$onboarding,"oauth":{"providers":$providers,"auto_redirect":$autoRedirect},"features":${features(*flags)}}""",
    )

    @Test
    fun plainServerOffersEmailSignInOnly() {
        val o = authOptions(config(plain))
        assertTrue(o.passwordForm)
        assertFalse(o.signUp)
        assertFalse(o.ldap)
        assertFalse(o.onboarding)
        assertFalse(o.automatic)
        assertTrue(o.providers.isEmpty())
        assertNull(o.autoRedirect)
        assertTrue(o.hasAnyMethod)
        assertEquals(Method.Password, o.initialMethod(null))
    }

    @Test
    fun trustedHeaderMeansNoForm() {
        val o = authOptions(config(oauthServer))
        assertTrue(o.automatic)
        assertFalse(o.passwordForm)
        assertFalse(o.signUp)
        assertTrue(o.providers.isEmpty())
    }

    @Test
    fun serverWithoutAccountsSignsInByItself() {
        val o = authOptions(server(flags = arrayOf("auth" to false)))
        assertTrue(o.automatic)
        assertFalse(o.passwordForm)
    }

    @Test
    fun providersGetReadableLabelsSorted() {
        val o = authOptions(server(providers = """{"microsoft":"microsoft","github":"github","oidc":"Fake IdP"}"""))
        assertEquals(listOf("Fake IdP", "GitHub", "Microsoft"), o.providers.map { it.label })
        assertEquals("/oauth/github/login", o.providers.first { it.id == "github" }.loginUrl)
        assertEquals("single sign-on", providerLabel("oidc", "oidc"))
        assertEquals("Acme", providerLabel("acme", "acme"))
    }

    @Test
    fun onboardingCreatesTheAdminAndHidesTheRest() {
        val o = authOptions(server(onboarding = true, providers = """{"github":"github"}""", flags = arrayOf("enable_ldap" to true)))
        assertTrue(o.onboarding)
        assertTrue(o.signUp)
        assertTrue(o.passwordForm)
        assertFalse(o.ldap)
        assertTrue(o.providers.isEmpty())
        // Even when the login form is off: the first account can still be made.
        assertTrue(authOptions(server(onboarding = true, flags = arrayOf("enable_login_form" to false))).passwordForm)
    }

    @Test
    fun signUpNeedsBothSwitches() {
        assertTrue(authOptions(server(flags = arrayOf("enable_signup" to true))).signUp)
        assertFalse(authOptions(server(flags = arrayOf("enable_signup" to true, "enable_login_form" to false))).signUp)
        assertTrue(authOptions(server(flags = arrayOf("enable_signup" to true, "enable_signup_password_confirmation" to true))).confirmPassword)
    }

    @Test
    fun ldapAloneOrAsAChoice() {
        val both = authOptions(server(flags = arrayOf("enable_ldap" to true)))
        assertTrue(both.methodChoice)
        assertEquals(Method.Password, both.initialMethod(null))
        assertEquals(Method.Ldap, both.initialMethod(Method.Ldap))
        val only = authOptions(server(flags = arrayOf("enable_ldap" to true, "enable_login_form" to false)))
        assertFalse(only.methodChoice)
        assertEquals(Method.Ldap, only.initialMethod(Method.Password))
    }

    @Test
    fun nothingEnabledIsReported() {
        assertFalse(authOptions(server(flags = arrayOf("enable_login_form" to false))).hasAnyMethod)
        assertTrue(authOptions(server(providers = """{"google":"google"}""", flags = arrayOf("enable_login_form" to false))).hasAnyMethod)
    }

    @Test
    fun autoRedirectOnlyWithOneProvider() {
        assertEquals("oidc", authOptions(server(providers = """{"oidc":"SSO"}""", autoRedirect = true)).autoRedirect?.id)
        assertNull(authOptions(server(providers = """{"oidc":"SSO","github":"github"}""", autoRedirect = true)).autoRedirect)
        assertNull(authOptions(server(providers = """{"oidc":"SSO"}""", autoRedirect = false)).autoRedirect)
    }

    @Test
    fun redirectsStayInsideTheApp() {
        assertEquals("/c/123?x=1", safeRedirect("/c/123?x=1"))
        assertEquals("/", safeRedirect("/"))
        assertNull(safeRedirect("https://evil.test/"))
        assertNull(safeRedirect("//evil.test/x"))
        assertNull(safeRedirect("/\\evil.test"))
        assertNull(safeRedirect("/auth"))
        assertNull(safeRedirect("/auth?redirect=/x"))
        assertNull(safeRedirect("notes"))
        assertNull(safeRedirect(null))
        assertEquals("/authors", safeRedirect("/authors"))
    }

    @Test
    fun signInLinksKeepTheTarget() {
        assertEquals("/auth", authPath(signUp = false, redirect = null))
        assertEquals("/auth?mode=signup", authPath(signUp = true, redirect = null))
        assertEquals("/auth?mode=signup&redirect=%2Fc%2F1%3Fx%3D1", authPath(signUp = true, redirect = "/c/1?x=1"))
        assertEquals("/auth", authPath(signUp = false, redirect = "https://evil.test"))
    }

    @Test
    fun tokensFromTheOAuthLanding() {
        assertEquals("eyJ.a.b", cookieValue("theme=dark; token=eyJ.a.b; other=1", "token"))
        assertNull(cookieValue("theme=dark", "token"))
        assertNull(cookieValue("token=", "token"))
        assertNull(cookieValue("mytoken=abc", "token"))
        assertEquals("abc", hashToken("#token=abc&x=1"))
        assertNull(hashToken(""))
        assertNull(hashToken("#token="))
    }

    @Test
    fun errorMessages() {
        assertEquals(
            "The email or password provided is incorrect. Please check for typos and try logging in again.",
            signInError(ApiError(400, "The email or password provided is incorrect. Please check for typos and try logging in again.")),
        )
        assertTrue(signInError(ApiError(429, "API rate limit exceeded")).startsWith("Too many attempts"))
        assertTrue(signInError(ApiError(0, "Failed to fetch")).startsWith("Can't reach the server"))
        assertTrue(signInError(ApiError(502, "Bad gateway")).contains("502"))
        assertEquals("The passwords don't match.", signUpProblem("a", "b"))
        assertNull(signUpProblem("a", "a"))
        assertNull(signUpProblem("a", null))
    }

    @Test
    fun bannersHideOnceDismissedUntilEdited() {
        // contract/fixtures/configs/banners.json, "read as user"
        val json =
            """[{"i18n":null,"id":"b1","type":"warning","title":null,"content":"Hello","dismissible":true,"timestamp":1700000001},
            {"i18n":{"de":{"content":"Hallo"}},"id":"b2","type":"custom-type","title":"T","content":"","dismissible":false,"timestamp":1700000002},
            {"id":"b3","type":"info","title":null,"content":"   ","dismissible":true,"timestamp":1}]"""
        val banners = ApiJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Banner.serializer()), json)
        assertEquals(listOf("b1", "b2"), visibleBanners(banners, emptySet()).map { it.id })
        assertEquals(listOf("b2"), visibleBanners(banners, setOf("b1:1700000001")).map { it.id })
        // Edited (new timestamp): shown again.
        assertEquals(listOf("b1", "b2"), visibleBanners(banners.map { if (it.id == "b1") it.copy(timestamp = 5) else it }, setOf("b1:1700000001")).map { it.id })
        // Not dismissible: a stale dismissal doesn't hide it.
        assertEquals(listOf("b2"), visibleBanners(banners, setOf("b1:1700000001", "b2:1700000002")).map { it.id })
        assertEquals(BannerTone.Warning, bannerTone("warning"))
        assertEquals(BannerTone.Info, bannerTone("custom-type"))
        assertEquals(BannerTone.Error, bannerTone("error"))
        assertEquals(BannerTone.Success, bannerTone("success"))
    }

    @Test
    fun ldapResponseIsASessionRecord() {
        // contract/fixtures/oauth/ldap.json, "ldap alice"
        val json =
            """{"id":"u-1","name":"Alice Liddell","role":"pending","email":"alice@ldap.test",
            "profile_image_url":"/api/v1/users/u-1/profile/image","token":"eyJ","token_type":"Bearer","expires_at":1793998957,
            "permissions":{"workspace":{"models":false}}}"""
        val u = ApiJson.decodeFromString(SessionUser.serializer(), json)
        assertTrue(u.isPending)
        assertEquals("eyJ", u.token)
        assertEquals("""{"user":"alice","password":"alicepw"}""", ApiJson.encodeToString(LdapForm.serializer(), LdapForm("alice", "alicepw")))
        assertEquals("Admin", ApiJson.decodeFromString(AdminDetails.serializer(), """{"name":"Admin","email":"admin@example.com"}""").name)
    }
}

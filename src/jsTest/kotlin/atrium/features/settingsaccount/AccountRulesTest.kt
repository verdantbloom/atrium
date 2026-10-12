package atrium.features.settingsaccount

import atrium.app.SettingsHash
import atrium.core.api.ApiJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountRulesTest {
    @Test
    fun passwordFormChecks() {
        assertTrue(PasswordRules.check("old-pass", "new-pass-1", "new-pass-1").isEmpty)
        val empty = PasswordRules.check("", "", "")
        assertNotNull(empty.current)
        assertNotNull(empty.next)
        assertNull(empty.confirm, "no mismatch shown before a new password is typed")
        assertNotNull(PasswordRules.check("a", "b", "c").confirm)
        assertNotNull(PasswordRules.check("same", "same", "same").next)
    }

    @Test
    fun passwordLimitCountsUtf8Bytes() {
        val ascii72 = "a".repeat(72)
        assertNull(PasswordRules.check("x", ascii72, ascii72).next)
        val ascii73 = "a".repeat(73)
        assertNotNull(PasswordRules.check("x", ascii73, ascii73).next)
        // 36 two-byte letters = 72 bytes (fine); 37 = 74 bytes (too long)
        assertNull(PasswordRules.check("x", "é".repeat(36), "é".repeat(36)).next)
        assertNotNull(PasswordRules.check("x", "é".repeat(37), "é".repeat(37)).next)
    }

    @Test
    fun apiKeyMask() {
        assertEquals("sk-••••••••••••9f3a", ApiKeys.mask("sk-0123456789abcdef0123456789ab9f3a"))
        assertEquals("••••", ApiKeys.mask("abcd"))
        assertEquals("••••••••••••wxyz", ApiKeys.mask("nodashesatallwxyz"))
    }

    @Test
    fun squareCrop() {
        assertEquals(SquareCrop(100, 0, 600), cropSquare(800, 600))
        assertEquals(SquareCrop(0, 50, 300), cropSquare(300, 400))
        assertEquals(SquareCrop(0, 0, 256), cropSquare(256, 256))
    }

    @Test
    fun settingsHash() {
        assertEquals("#settings", SettingsHash.of(null))
        assertEquals("#settings/chats", SettingsHash.of("chats"))
        assertEquals("", SettingsHash.tabOf("#settings"))
        assertEquals("general", SettingsHash.tabOf("#settings/general"))
        assertNull(SettingsHash.tabOf(""))
        assertNull(SettingsHash.tabOf("#token=abc"))
        assertNull(SettingsHash.tabOf("#settingsx"))
    }

    @Test
    fun decodesTheProfileUpdateResponse() {
        // contract/fixtures/auth/profile.json, "update profile"
        val r = ApiJson.decodeFromString(ProfileResponse.serializer(), """{"id": "00000000-0000-0000-0000-000000000002", "name": "Renamed", "role": "user", "email": "user@example.com", "profile_image_url": "/user.png"}""")
        assertEquals("Renamed", r.name)
        assertEquals(DEFAULT_PROFILE_IMAGE, r.profileImageUrl)
    }
}

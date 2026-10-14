package atrium.features.settingsaccount

import atrium.core.server.ApiKey
import atrium.core.server.ApiProblem
import atrium.core.server.Http
import atrium.core.server.ServerJson
import atrium.core.server.Session
import atrium.core.server.UserSettingsUpdate
import atrium.core.server.UserSettingsUpdateVoice
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountRulesTest {
    @Test
    fun passwordChecksBeforeTheServer() {
        assertTrue(PasswordRules.check("old-password", "new-password-1", "new-password-1").isEmpty)
        assertNotNull(PasswordRules.check("", "new-password-1", "new-password-1").current)
        assertNotNull(PasswordRules.check("same-one", "same-one", "same-one").next)
        assertNotNull(PasswordRules.check("old", "new-password-1", "new-password-2").confirm)
        assertNotNull(PasswordRules.check("old", "x".repeat(257), "x".repeat(257)).next)
        assertNull(PasswordRules.check("old", "é".repeat(256), "é".repeat(256)).next)
    }

    @Test
    fun serverPasswordProblemsLandOnTheirField() {
        val wrong = ApiProblem.fromResponse(422, "", """{"status":422,"code":"auth.wrong_password","title":"t"}""", null)
        assertNotNull(PasswordRules.fromProblem(wrong).current)
        val same =
            ApiProblem.fromResponse(
                422,
                "",
                """{"status":422,"code":"validation_failed","title":"t","errors":[{"field":"newPassword","code":"same_as_current","message":"m"}]}""",
                null,
            )
        assertEquals("Choose a password different from the current one.", PasswordRules.fromProblem(same).next)
        val short =
            ApiProblem.fromResponse(
                422,
                "",
                """{"status":422,"code":"validation_failed","title":"t","errors":[{"field":"newPassword","code":"length","message":"At least 8."}]}""",
                null,
            )
        assertEquals("At least 8.", PasswordRules.fromProblem(short).next)
        assertTrue(PasswordRules.fromProblem(ApiProblem.network()).isEmpty)
    }

    @Test
    fun allowedPathsAreParsedAndChecked() {
        assertEquals(null to null, ApiKeys.parsePaths("  \n "))
        assertEquals(listOf("/api/v1/chats", "/api/v1/notes") to null, ApiKeys.parsePaths("/api/v1/chats\n /api/v1/notes , /api/v1/chats"))
        assertNotNull(ApiKeys.parsePaths("/chats").second)
        assertNotNull(ApiKeys.parsePaths((1..21).joinToString("\n") { "/api/v1/p$it" }).second)
        assertNotNull(ApiKeys.parsePaths("/api/v1/../admin").second)
    }

    @Test
    fun expiryIsADateInTheFuture() {
        val now = Date.UTC(2026, 9, 14, 12, 0, 0)
        assertNull(ApiKeys.expiresAt(null, now))
        assertEquals("2026-11-13T12:00:00.000Z", ApiKeys.expiresAt(30, now))
        val key =
            ServerJson.decodeFromString(
                ApiKey.serializer(),
                """{"id":"k1","name":"Backup","hint":"atk_…3f9a","allowedPaths":null,"expiresAt":"2026-10-01T00:00:00Z","lastUsedAt":null,"createdAt":"2026-09-01T00:00:00Z"}""",
            )
        assertTrue(ApiKeys.expired(key, now))
        assertFalse(ApiKeys.expired(key.copy(expiresAt = null), now))
    }

    private fun session(
        id: String,
        current: Boolean,
        seen: String,
        method: String = "password",
        provider: String? = null,
    ) = ServerJson.decodeFromString(
        Session.serializer(),
        """{"id":"$id","current":$current,"method":"$method","provider":${provider?.let { "\"$it\"" } ?: "null"},"deviceLabel":"Chrome on Linux",
        "userAgent":null,"ipAddress":"127.0.0.1","tokenDelivery":"cookie","createdAt":"2026-10-01T00:00:00Z","lastSeenAt":"$seen",
        "expiresAt":"2026-11-01T00:00:00Z"}""",
    )

    @Test
    fun sessionsPutThisDeviceFirstThenTheNewest() {
        val list =
            listOf(
                session("a", false, "2026-10-10T00:00:00Z"),
                session("b", true, "2026-10-01T00:00:00Z"),
                session("c", false, "2026-10-12T00:00:00Z", "oauth", "google"),
            )
        assertEquals(listOf("b", "c", "a"), Sessions.sorted(list).map { it.id })
        assertEquals("Single sign-on (google)", Sessions.methodLabel(list[2]))
        assertEquals("Password", Sessions.methodLabel(list[0]))
    }

    @Test
    fun picturesAreCroppedToTheCentredSquare() {
        assertEquals(SquareCrop(500, 0, 1000), cropSquare(2000, 1000))
        assertEquals(SquareCrop(0, 50, 100), cropSquare(100, 200))
        assertEquals(SquareCrop(0, 0, 64), cropSquare(64, 64))
    }

    @Test
    fun clearingANestedSettingSendsNullInsideItsObject() {
        val body =
            Http.jsonBody(
                UserSettingsUpdate.serializer(),
                UserSettingsUpdate(voice = UserSettingsUpdateVoice(speed = 1.5)),
                setOf("voice.blend", "systemPrompt"),
            ) as Http.RequestBody.JsonBody
        assertEquals("""{"voice":{"speed":1.5,"blend":null},"systemPrompt":null}""", body.json.toString())
        val onlyNested = Http.jsonBody(UserSettingsUpdate.serializer(), UserSettingsUpdate(), setOf("voice.voiceId")) as Http.RequestBody.JsonBody
        assertEquals("""{"voice":{"voiceId":null}}""", onlyNested.json.toString())
    }
}

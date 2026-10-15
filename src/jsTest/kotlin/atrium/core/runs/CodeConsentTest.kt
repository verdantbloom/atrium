package atrium.core.runs

import atrium.core.server.RecordedResponses
import atrium.core.server.ServerJson
import atrium.core.server.UserSettings
import atrium.core.session.MySettings
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.promise
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(DelicateCoroutinesApi::class)
class CodeConsentTest {
    private fun settings(client: String) {
        val base = ServerJson.decodeFromString(UserSettings.serializer(), RecordedResponses.mySettings)
        MySettings.set(base.copy(client = Json.parseToJsonElement(client) as JsonObject))
    }

    @AfterTest
    fun reset() {
        CodeConsent.clear()
        MySettings.clear()
    }

    @Test
    fun policyIsReadFromTheClientSettings() {
        assertEquals(CodeRunPolicy.Ask, CodeConsent.policyOf(null), "asking is the default")
        assertEquals(CodeRunPolicy.Ask, CodeConsent.policyOf(Json.parseToJsonElement("""{"codeRuns":{"policy":"sometimes"}}""") as JsonObject))
        assertEquals(CodeRunPolicy.Always, CodeConsent.policyOf(Json.parseToJsonElement("""{"codeRuns":{"policy":"always"}}""") as JsonObject))
        assertEquals(CodeRunPolicy.Ask, CodeConsent.policy, "signed out: ask")
    }

    @Test
    fun patchesTouchOnlyTheirFields() {
        assertEquals("""{"codeRuns":{"policy":"always"}}""", CodeConsent.patchOf(policy = CodeRunPolicy.Always).toString())
        assertEquals("""{"codeRuns":{"chats":["c1","c2"]}}""", CodeConsent.patchOf(chats = listOf("c1", "c2")).toString())
    }

    @Test
    fun chatsAllowedInSettingsRunWithoutAsking() {
        settings("""{"codeRuns":{"policy":"ask","chats":["c1"]}}""")
        assertTrue(CodeConsent.runsWithoutAsking("c1"))
        assertFalse(CodeConsent.runsWithoutAsking("c2"))
        assertFalse(CodeConsent.runsWithoutAsking(null), "a temporary chat always asks")
        settings("""{"codeRuns":{"policy":"always"}}""")
        assertTrue(CodeConsent.runsWithoutAsking("c2"))
        assertTrue(CodeConsent.runsWithoutAsking(null))
    }

    @Test
    fun alwaysRunsAtOnce(): Promise<Unit> =
        GlobalScope.promise {
            settings("""{"codeRuns":{"policy":"always"}}""")
            assertEquals(CodeDecision.Run, CodeConsent.ask(CodeQuestion("r1", "c1", "python", "print(1)")))
            assertTrue(CodeConsent.value.isEmpty(), "nothing was asked")
        }

    @Test
    fun aQuestionWaitsForTheUser(): Promise<Unit> =
        GlobalScope.promise {
            settings("""{}""")
            val answer = async { CodeConsent.ask(CodeQuestion("r1", "c1", "python", "print(1)")) }
            yield()
            assertEquals(setOf("r1"), CodeConsent.value.keys, "the card is shown")
            assertEquals("print(1)", CodeConsent.value.getValue("r1").code)
            CodeConsent.decide("r1", CodeDecision.DontRun)
            assertEquals(CodeDecision.DontRun, answer.await())
            assertTrue(CodeConsent.value.isEmpty(), "the card is gone")
        }

    @Test
    fun aStaleQuestionIsDroppedAsDontRun(): Promise<Unit> =
        GlobalScope.promise {
            settings("""{}""")
            val answer = async { CodeConsent.ask(CodeQuestion("r2", "c1", "python", "1")) }
            yield()
            CodeConsent.cancel("r2")
            assertEquals(CodeDecision.DontRun, answer.await())
            CodeConsent.cancel("r2")
            assertTrue(CodeConsent.value.isEmpty())
        }
}

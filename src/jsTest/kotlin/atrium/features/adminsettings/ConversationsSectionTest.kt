package atrium.features.adminsettings

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class ConversationsSectionTest {
    private fun draft(model: String) = JsonObject(mapOf("contextSummary" to JsonObject(mapOf("model" to JsonPrimitive(model), "triggerPercent" to JsonPrimitive("80")))))

    @Test
    fun defaultModelIsSentAsNull() {
        val (out, errors) = finishConversations(draft(""))
        assertEquals(JsonNull, out.at(SUMMARY_MODEL))
        assertEquals(emptyMap(), errors)
        assertEquals(JsonPrimitive("mock"), finishConversations(draft("mock")).first.at(SUMMARY_MODEL))
    }

    @Test
    fun limitsOfTheSpec() {
        val rule = CONVERSATION_RULES.first { it.path == path("contextSummary", "triggerPercent") }
        assertEquals(null, checkNumber("80", rule))
        assertEquals("Must be 10 or more.", checkNumber("5", rule))
        assertEquals("Must be 100 or less.", checkNumber("101", rule))
        val keep = CONVERSATION_RULES.first { it.path == path("contextSummary", "keepRecentTokens") }
        assertEquals(null, checkNumber("", keep))
        assertEquals(JsonNull, numberJson("", keep))
    }
}

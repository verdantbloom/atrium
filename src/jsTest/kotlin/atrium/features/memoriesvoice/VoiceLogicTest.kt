package atrium.features.memoriesvoice

import atrium.core.api.ApiJson
import atrium.core.api.AppConfig
import atrium.core.api.SessionUser
import atrium.core.api.jsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoicePrefsTest {
    @Test
    fun defaultsWhenNothingIsStored() {
        assertEquals(VoicePrefs(), VoicePrefs.fromUi(JsonObject(emptyMap())))
        assertFalse(VoicePrefs.memoryOn(JsonObject(emptyMap())))
    }

    @Test
    fun roundTripsThroughTheSettingsObject() {
        val prefs = VoicePrefs(voice = "nova", speed = 1.25, autoSend = true)
        val ui = JsonObject(mapOf(VoicePrefs.UI_KEY to prefs.toJson()))
        assertEquals(prefs, VoicePrefs.fromUi(ui))
        // The server default voice is left out, not stored as null.
        assertFalse("voice" in VoicePrefs().toJson())
    }

    @Test
    fun ignoresBrokenValues() {
        val ui = ApiJson.parseToJsonElement("""{"speech": {"voice": "", "speed": 99, "autoSend": "yes"}, "memory": true}""") as JsonObject
        assertEquals(VoicePrefs(), VoicePrefs.fromUi(ui))
        assertTrue(VoicePrefs.memoryOn(ui))
        assertEquals(VoicePrefs(), VoicePrefs.fromUi(JsonObject(mapOf("speech" to JsonPrimitive("x")))))
    }

    @Test
    fun speedLabels() {
        assertEquals("1×", speedLabel(1.0))
        assertEquals("0.75×", speedLabel(0.75))
        assertEquals("1.5×", speedLabel(1.5))
        assertEquals("2×", speedLabel(2.0))
        assertEquals(
            VoicePrefs.SPEEDS.size,
            VoicePrefs.SPEEDS
                .map(::speedLabel)
                .toSet()
                .size,
        )
    }
}

class RecordingLogicTest {
    @Test
    fun clock() {
        assertEquals("0:00", formatClock(0.0))
        assertEquals("0:07", formatClock(7_900.0))
        assertEquals("1:05", formatClock(65_000.0))
        assertEquals("12:30", formatClock(750_000.0))
        assertEquals("0:00", formatClock(-5.0))
    }

    @Test
    fun levelIsZeroForSilenceAndGrowsWithLoudness() {
        assertEquals(0.0, levelOf(IntArray(64) { 128 }))
        assertEquals(0.0, levelOf(IntArray(0)))
        val quiet = levelOf(IntArray(64) { if (it % 2 == 0) 132 else 124 })
        val loud = levelOf(IntArray(64) { if (it % 2 == 0) 170 else 86 })
        assertTrue(quiet > 0.0 && quiet < loud)
        assertEquals(1.0, levelOf(IntArray(64) { if (it % 2 == 0) 255 else 0 }))
    }

    @Test
    fun picksTheBestSupportedFormat() {
        assertEquals("audio/webm;codecs=opus", pickRecordingType { true })
        assertEquals("audio/mp4", pickRecordingType { it == "audio/mp4" || it == "audio/wav" })
        assertNull(pickRecordingType { false })
    }

    @Test
    fun uploadNamesMatchTheType() {
        assertEquals("audio/webm" to "dictation.webm", uploadNameFor("audio/webm;codecs=opus"))
        assertEquals("audio/ogg" to "dictation.ogg", uploadNameFor("audio/ogg; codecs=opus"))
        assertEquals("audio/mp4" to "dictation.m4a", uploadNameFor("audio/mp4"))
        assertEquals("audio/wav" to "dictation.wav", uploadNameFor("audio/wav"))
        assertEquals("audio/webm" to "dictation.webm", uploadNameFor(null))
        assertEquals("audio/webm" to "dictation.webm", uploadNameFor(""))
    }
}

class SpeechTextTest {
    @Test
    fun cleanDropsMarkupCodeAndReasoning() {
        val md =
            """
            <details type="reasoning" done="true"><summary>Thought</summary>hidden</details>
            # Plan

            Use **bold** and _soft_ words, see [the docs](https://x.test) and `npm i` [1].

            ```kotlin
            fun main() {}
            ```
            - first item
            1. numbered
            > quoted
            ![img](a.png)
            """.trimIndent()
        val out = SpeechText.clean(md)
        assertEquals("Plan\n\nUse bold and soft words, see the docs and npm i.\n\nfirst item\nnumbered\nquoted", out)
    }

    @Test
    fun cleanKeepsPlainText() {
        assertEquals("Hello there. How are you?", SpeechText.clean("Hello there. How are you?"))
        assertEquals("a * b = c", SpeechText.clean("a * b = c"))
        assertEquals("call my_var_name now", SpeechText.clean("call my_var_name now"))
        assertEquals("", SpeechText.clean("```\nonly code\n```"))
    }

    @Test
    fun splitBySentencesJoinsShortOnes() {
        val text = "Yes. That is right! The model reads every sentence on its own? Indeed it does, one piece after another."
        assertEquals(
            listOf("Yes. That is right! The model reads every sentence on its own?", "Indeed it does, one piece after another."),
            SpeechText.split(text, SplitMode.Sentences),
        )
        // A short last sentence joins the one before it.
        assertEquals(listOf("The model reads every sentence on its own, one by one. Done."), SpeechText.split("The model reads every sentence on its own, one by one. Done.", SplitMode.Sentences))
        // A heading joined to the next sentence ends with a full stop.
        assertEquals(
            listOf("Watering plan. Water the tomatoes deeply on Fridays, early in the morning."),
            SpeechText.split(SpeechText.clean("## Watering plan\n\nWater the tomatoes deeply on Fridays, early in the morning."), SplitMode.Sentences),
        )
        // Decimal points and versions don't end a sentence.
        assertEquals(1, SpeechText.split("Version 1.5 costs 3.20 euros per month here.", SplitMode.Sentences).size)
    }

    @Test
    fun splitByParagraphsAndWhole() {
        val text = "First paragraph, line one.\nline two.\n\nSecond paragraph."
        assertEquals(listOf("First paragraph, line one. line two.", "Second paragraph."), SpeechText.split(text, SplitMode.Paragraphs))
        assertEquals(listOf("First paragraph, line one. line two. Second paragraph."), SpeechText.split(text, SplitMode.Whole))
        assertEquals(emptyList(), SpeechText.split("   ", SplitMode.Sentences))
    }

    @Test
    fun longPiecesAreCapped() {
        val long = (1..400).joinToString(" ") { "word$it" }
        val pieces = SpeechText.split(long, SplitMode.Whole)
        assertTrue(pieces.size > 1)
        assertTrue(pieces.all { it.length <= SpeechText.MAX_PIECE })
        assertEquals(long, pieces.joinToString(" "))
    }

    @Test
    fun splitModeFollowsTheServerSetting() {
        assertEquals(SplitMode.Sentences, SplitMode.of("punctuation"))
        assertEquals(SplitMode.Paragraphs, SplitMode.of("paragraphs"))
        assertEquals(SplitMode.Whole, SplitMode.of("none"))
        assertEquals(SplitMode.Sentences, SplitMode.of(null))
    }

    @Test
    fun spokenTextFallsBackToOutputItems() {
        assertEquals("plain", spokenText("plain", null))
        val output =
            ApiJson.parseToJsonElement(
                """[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"from output"}]}]""",
            ) as kotlinx.serialization.json.JsonArray
        assertEquals("from output", spokenText("", output))
    }
}

class AccessTest {
    private val config = ApiJson.decodeFromString(AppConfig.serializer(), """{"features":{"enable_memories":true},"audio":{"tts":{"engine":"","voice":"alloy","split_on":"punctuation"},"stt":{"engine":""}}}""")

    @Test
    fun permissionsDecide() {
        val admin = SessionUser(id = "a", role = "admin")
        val user = SessionUser(id = "u", role = "user", permissions = jsonObject("chat" to mapOf("stt" to true, "tts" to false), "features" to mapOf("memories" to false)))
        assertTrue(VoiceAccess.canDictate(admin) && VoiceAccess.canListen(admin) && VoiceAccess.canUseMemories(admin))
        assertTrue(VoiceAccess.canDictate(user))
        assertFalse(VoiceAccess.canListen(user))
        assertFalse(VoiceAccess.canUseMemories(user))
        assertFalse(VoiceAccess.canDictate(null))
    }

    @Test
    fun configDecides() {
        assertTrue(VoiceAccess.memoriesEnabled(config))
        assertTrue(VoiceAccess.memoriesEnabled(null))
        assertFalse(VoiceAccess.memoriesEnabled(config.copy(features = config.features.copy(enableMemories = false))))
        assertEquals("alloy", VoiceAccess.defaultVoice(config))
        assertNull(VoiceAccess.defaultVoice(AppConfig()))
    }
}

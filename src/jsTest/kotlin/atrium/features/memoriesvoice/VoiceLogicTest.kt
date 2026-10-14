package atrium.features.memoriesvoice

import atrium.core.server.AudioSplitOn
import atrium.core.server.AudioVoiceList
import atrium.core.server.ModelVoice
import atrium.core.server.ServerJson
import atrium.core.server.UserSettings
import atrium.core.server.VoiceBlendItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceLogicTest {
    // `GET /me/settings` of a fresh account (recorded from atrium-server): every field null.
    private val fresh =
        """{"defaultModelIds":null,"sendWithEnter":null,"notificationSound":null,"systemPrompt":null,"memoriesEnabled":null,
        "voice":{"voiceId":null,"blend":null,"language":null,"speed":null,"volume":null,"outputDeviceId":null,"fastStart":null,
        "streamingPlayback":null,"soundCues":{"enabled":null,"volume":null,"theme":null},"autoRead":null,"readSelectionShortcut":null,
        "stopShortcut":null,"useModelVoices":null,"history":{"limit":null,"retention":null}},
        "dictation":{"language":null,"model":null,"prompt":null,"mode":null,"autoSend":null},"chatSort":null,"client":{},"version":1,
        "updatedAt":null}"""

    private fun settings(json: String) = ServerJson.decodeFromString(UserSettings.serializer(), json)

    @Test
    fun nullSettingsMeanTheDocumentedDefaults() {
        val s = settings(fresh)
        val p = VoicePrefs.of(s.voice)
        assertEquals(VoicePrefs(), p)
        assertEquals(1.0, p.speed)
        assertTrue(p.fastStart)
        assertTrue(p.streamingPlayback)
        assertFalse(p.cuesEnabled)
        assertEquals(CueTheme.Soft, p.cuesTheme)
        assertEquals("Alt+Shift+R", p.readSelectionShortcut)
        assertEquals("Alt+Shift+S", p.stopShortcut)
        assertEquals(20, p.historyLimit)
        assertEquals(Retention.SevenDays, p.historyRetention)
        assertTrue(p.useModelVoices)
        val d = DictationPrefs.of(s.dictation)
        assertFalse(d.pushToTalk)
        assertFalse(d.autoSend)
    }

    @Test
    fun storedSettingsAreRead() {
        val json =
            fresh
                .replace("\"voiceId\":null", "\"voiceId\":\"bf_emma\"")
                .replace("\"speed\":null", "\"speed\":1.37")
                .replace("\"theme\":null", "\"theme\":\"bright\"")
                .replace("\"retention\":null", "\"retention\":\"forever\"")
                .replace("\"stopShortcut\":null", "\"stopShortcut\":\"Ctrl+Alt+X\"")
                .replace("\"mode\":null", "\"mode\":\"push_to_talk\"")
        val s = settings(json)
        val p = VoicePrefs.of(s.voice)
        assertEquals("bf_emma", p.voiceId)
        assertEquals(1.35, p.speed)
        assertEquals(CueTheme.Bright, p.cuesTheme)
        assertEquals(Retention.Forever, p.historyRetention)
        assertEquals("Ctrl+Alt+X", p.stopShortcut)
        assertTrue(DictationPrefs.of(s.dictation).pushToTalk)
    }

    @Test
    fun speedsSnapToStepsOfFiveHundredths() {
        assertEquals(1.25, Speeds.snap(1.26))
        assertEquals(0.5, Speeds.snap(0.2))
        assertEquals(2.0, Speeds.snap(3.0))
        assertEquals(1.05, Speeds.snap(1.049))
        assertEquals("1×", Speeds.label(1.0))
        assertEquals("1.25×", Speeds.label(1.25))
        assertEquals("0.5×", Speeds.label(0.5))
        assertEquals("1.05×", Speeds.label(1.05))
    }

    @Test
    fun aCustomModelsVoiceWinsUnlessTheUserTurnedThatOff() {
        val prefs = VoicePrefs(voiceId = "af_heart", speed = 1.5, language = "en-GB")
        val model = ModelVoice(voiceId = "bm_george", blend = null, speed = null)
        assertEquals(SpeechChoice("bm_george", null, 1.5, "en-GB"), speechChoice(prefs, model))
        assertEquals(SpeechChoice("af_heart", null, 1.5, "en-GB"), speechChoice(prefs.copy(useModelVoices = false), model))
        val blend = listOf(VoiceBlendItem("af_heart", 0.5), VoiceBlendItem("am_adam", 0.5))
        val withBlend = speechChoice(prefs, ModelVoice(voiceId = null, blend = blend, speed = 0.75))
        assertEquals(blend, withBlend.blend)
        assertNull(withBlend.voice)
        assertEquals(0.75, withBlend.speed)
        // Blends only where the engine has them: the user's own falls back to their voice.
        assertEquals(SpeechChoice("af_heart", null, 1.5, "en-GB"), speechChoice(prefs.copy(blend = blend), null, blendSupported = false))
        assertEquals(blend, speechChoice(prefs.copy(blend = blend), null).blend)
    }

    @Test
    fun blendsAreNormalisedToExactlyOne() {
        val n = Blends.normalize(listOf(BlendPart("a", 70), BlendPart("b", 30)))
        assertEquals(listOf(VoiceBlendItem("a", 0.7), VoiceBlendItem("b", 0.3)), n)
        val thirds = Blends.normalize(listOf(BlendPart("a", 1), BlendPart("b", 1), BlendPart("c", 1)))
        assertEquals(1000, thirds.sumOf { kotlin.math.round(it.weight * 1000).toInt() })
        assertTrue(Blends.valid(thirds))
        assertTrue(Blends.valid(Blends.normalize(listOf(BlendPart("a", 60), BlendPart("b", 30)))), "60/30 becomes 0.667/0.333")
        assertFalse(Blends.valid(listOf(VoiceBlendItem("a", 0.6), VoiceBlendItem("b", 0.3))), "AUDIO-22: a sum of 0.9 is refused")
        assertFalse(Blends.valid(listOf(VoiceBlendItem("a", 0.5), VoiceBlendItem("a", 0.5))))
        assertFalse(Blends.valid(listOf(VoiceBlendItem("a", 1.0), VoiceBlendItem("b", 0.0))))
        assertFalse(Blends.valid((1..4).map { VoiceBlendItem("v$it", 0.25) }))
        assertNotNull(Blends.problem(listOf(BlendPart("a", 50))))
        assertNotNull(Blends.problem(listOf(BlendPart("a", 50), BlendPart("a", 50))))
        assertNotNull(Blends.problem((1..4).map { BlendPart("v$it", 25) }))
        assertNull(Blends.problem(listOf(BlendPart("a", 50), BlendPart("b", 20))))
        assertEquals(listOf(BlendPart("a", 70), BlendPart("b", 30)), Blends.parts(n))
        assertEquals("A 70 % · B 30 %", Blends.label(n) { it.uppercase() })
    }

    @Test
    fun voicesAreGroupedInTheOrderOfLanguages() {
        val list =
            ServerJson.decodeFromString(
                AudioVoiceList.serializer(),
                """{"items":[
                {"id":"am_adam","name":"Adam","language":"en-US","gender":"male","engine":"kokoro","available":true,"unavailableReason":null},
                {"id":"bf_emma","name":"Emma","language":"en-GB","gender":"female","engine":"kokoro","available":true,"unavailableReason":null},
                {"id":"ef_dora","name":"Dora","language":"es","gender":"female","engine":"kokoro","available":false,"unavailableReason":"phonemizer_missing"},
                {"id":"af_heart","name":"Heart","language":"en-US","gender":"female","engine":"kokoro","available":true,"unavailableReason":null},
                {"id":"nova","name":"Nova","language":null,"gender":null,"engine":"openai","available":true,"unavailableReason":null}],
                "languages":[{"code":"en-US","name":"American English","available":true},{"code":"en-GB","name":"British English","available":true},
                {"code":"es","name":"Spanish","available":false},{"code":"fr","name":"French","available":false}],
                "defaultVoice":"af_heart","defaultSpeed":1.0,"defaultLanguage":null,"error":null}""",
            )
        val groups = groupVoices(list.items, list.languages, "Other")
        assertEquals(listOf("American English", "British English", "Spanish", "Other"), groups.map { it.name })
        assertEquals(listOf("am_adam", "af_heart"), groups[0].voices.map { it.id })
        assertFalse(groups[2].available)
        assertNull(groups[3].code)
    }

    @Test
    fun shortcutsParseMatchAndRecord() {
        val c = KeyCombo.parse("Alt+Shift+R")!!
        assertTrue(c.matches("R", "KeyR", ctrl = false, alt = true, shift = true, meta = false))
        // macOS: Alt+Shift+R types "‰", the physical key still matches.
        assertTrue(c.matches("‰", "KeyR", ctrl = false, alt = true, shift = true, meta = false))
        assertFalse(c.matches("R", "KeyR", ctrl = false, alt = true, shift = false, meta = false))
        assertFalse(c.matches("S", "KeyS", ctrl = false, alt = true, shift = true, meta = false))
        assertNull(KeyCombo.parse("Alt+Shift+"))
        assertNull(KeyCombo.parse("Hyper+R"))
        assertEquals("Ctrl+Alt+5", KeyCombo.fromEvent("%", "Digit5", ctrl = true, alt = true, shift = false, meta = false)?.text)
        assertEquals("Alt+Shift+P", KeyCombo.fromEvent("π", "KeyP", ctrl = false, alt = true, shift = true, meta = false)?.text)
        assertNull(KeyCombo.fromEvent("r", "KeyR", ctrl = false, alt = false, shift = true, meta = false), "no modifier: it would fire while typing")
        assertNull(KeyCombo.fromEvent("Alt", "AltLeft", ctrl = false, alt = true, shift = false, meta = false))
    }

    @Test
    fun historyKeepsTheNewestWithinLimitAndRetention() {
        val day = 86_400_000.0
        val now = 100 * day
        val entries = (0 until 5).map { HistoryEntry("e$it", "text $it", now - it * 3 * day) }
        assertEquals(listOf("e0", "e1", "e2"), History.prune(entries, 20, Retention.SevenDays, now).map { it.id })
        assertEquals(listOf("e0", "e1"), History.prune(entries, 2, Retention.Forever, now).map { it.id })
        assertTrue(History.prune(entries, 20, Retention.Never, now).isEmpty())
        assertTrue(History.prune(entries, 0, Retention.Forever, now).isEmpty())
        val again = History.add(entries, HistoryEntry("new", "text 3", now + 1), 20, Retention.Forever)
        assertEquals(listOf("e3", "e0", "e1", "e2", "e4"), again.map { it.id }, "reading a text again moves it to the top")
        assertEquals(now + 1, again.first().at)
    }

    @Test
    fun markdownIsCleanedBeforeItIsSpoken() {
        val md = "## Plan\n\nUse **bold** and `code` and [a link](https://x.example) [1].\n\n```kotlin\nval x = 1\n```\n- one\n- two"
        assertEquals("Plan\n\nUse bold and code and a link.\n\none\ntwo", SpeechText.clean(md))
    }

    @Test
    fun sentencesArePackedIntoPiecesAndCutOnlyAtSentenceEnds() {
        val text = "First one. Second one! Third? Fourth… Fifth"
        assertEquals(listOf("First one.", "Second one!", "Third?", "Fourth…", "Fifth"), SpeechText.sentences(text))
        assertEquals(listOf(text), SpeechText.split(text, AudioSplitOn.Sentences, maxPiece = 600))
        assertEquals(listOf("First one. Second one!", "Third? Fourth… Fifth"), SpeechText.split(text, AudioSplitOn.Sentences, maxPiece = 22))
        // 3.14 and e.g. inside a sentence don't end it (no space after the dot).
        assertEquals(listOf("Pi is 3.14 today."), SpeechText.sentences("Pi is 3.14 today."))
        assertEquals(listOf("你好。", "再见！"), SpeechText.sentences("你好。再见！"))
        assertEquals(listOf("Heading.", "Body text."), SpeechText.sentences("Heading\nBody text."))
    }

    @Test
    fun paragraphsAndWholeTextAndLongPieces() {
        val text = "One para. Still one.\n\nTwo para."
        assertEquals(listOf("One para. Still one.", "Two para."), SpeechText.split(text, AudioSplitOn.Paragraphs))
        assertEquals(listOf("One para. Still one. Two para."), SpeechText.split(text, AudioSplitOn.None))
        val long = (1..50).joinToString(" ") { "word$it" }
        val pieces = SpeechText.split(long, AudioSplitOn.Sentences, maxPiece = 60)
        assertTrue(pieces.all { it.length <= 60 })
        assertEquals(long, pieces.joinToString(" "))
        assertEquals(listOf("abcdef", "ghij"), SpeechText.cap("abcdefghij", 6))
        assertTrue(SpeechText.split("   ", AudioSplitOn.Sentences).isEmpty())
    }

    private fun s(text: String) = text.map { it.code }

    private fun u32(v: Int) = (0 until 4).map { (v ushr (8 * it)) and 0xFF }

    private fun u16(v: Int) = (0 until 2).map { (v ushr (8 * it)) and 0xFF }

    private fun bytes(vararg parts: List<Int>): IntArray = parts.flatMap { it }.toIntArray()

    @Test
    fun theStreamingWavHeaderIsRead() {
        // The server's streaming header: RIFF and data sizes 0xFFFFFFFF, 24 kHz mono 16-bit.
        val head =
            bytes(s("RIFF"), u32(-1), s("WAVE"), s("fmt "), u32(16), u16(1), u16(1), u32(24000), u32(48000), u16(2), u16(16), s("data"), u32(-1))
        assertEquals(WavFormat(24000, 1, 16, 44), Wav.header(head))
        assertNull(Wav.header(head.copyOf(30)), "not all there yet")
        val withList =
            bytes(
                s("RIFF"),
                u32(-1),
                s("WAVE"),
                s("LIST"),
                u32(4),
                s("INFO"),
                s("fmt "),
                u32(16),
                u16(1),
                u16(2),
                u32(16000),
                u32(64000),
                u16(4),
                u16(16),
                s("data"),
                u32(0),
            )
        assertEquals(WavFormat(16000, 2, 16, 56), Wav.header(withList))
        assertFailsWith<IllegalArgumentException> { Wav.header(bytes(s("OggS"), u32(0), s("xxxx"))) }
        assertEquals(listOf(0.0, 0.5, -1.0, -0.5), Wav.pcm16(intArrayOf(0, 0, 0, 0x40, 0, 0x80, 0, 0xC0)).toList())
    }

    @Test
    fun recordingsAreNamedForTheServer() {
        assertEquals("audio/webm" to "dictation.webm", uploadNameFor("audio/webm;codecs=opus"))
        assertEquals("audio/mp4" to "dictation.m4a", uploadNameFor("audio/mp4"))
        assertEquals("audio/webm" to "dictation.webm", uploadNameFor(null))
        assertEquals("audio/ogg;codecs=opus", pickRecordingType(listOf("audio/ogg")) { true })
        assertEquals("audio/webm;codecs=opus", pickRecordingType(emptyList()) { true })
        assertNull(pickRecordingType(listOf("audio/flac")) { true })
        assertEquals("0:07", formatClock(7400.0))
        assertEquals(0.0, levelOf(IntArray(64) { 128 }))
        assertTrue(levelOf(IntArray(64) { if (it % 2 == 0) 0 else 255 }) > 0.9)
    }

    @Test
    fun soundCuesRiseAtTheStartAndFallAtTheEnd() {
        for (theme in CueTheme.entries) {
            val start = SoundCues.notes(theme, Cue.Start)
            val stop = SoundCues.notes(theme, Cue.Stop)
            assertTrue(start.isNotEmpty())
            if (start.size > 1) {
                assertTrue(start.last().freq > start.first().freq, "$theme rises at the start")
                assertTrue(stop.last().freq < stop.first().freq, "$theme falls at the end")
            } else {
                assertTrue(start.first().freq > stop.first().freq)
            }
            assertTrue(SoundCues.duration(theme, Cue.Start) < 0.5)
        }
        assertEquals(CueTheme.Soft, CueTheme.of("unknown"))
        assertEquals(Retention.SevenDays, Retention.of(null))
    }
}

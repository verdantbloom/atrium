package atrium.features.memoriesvoice

import atrium.core.server.AudioSplitOn
import atrium.core.server.AudioVoice
import atrium.core.server.AudioVoiceLanguage
import atrium.core.server.ModelVoice
import atrium.core.server.UserSettingsDictation
import atrium.core.server.UserSettingsVoice
import atrium.core.server.VoiceBlendItem
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Pure voice logic (no DOM): unit-tested in src/jsTest/kotlin/atrium/features/memoriesvoice.

/** Sound cue sets shipped with Atrium (features/audio.md rule 17). */
enum class CueTheme(
    val value: String,
) {
    Soft("soft"),
    Bright("bright"),
    Minimal("minimal"),
    ;

    companion object {
        fun of(v: String?): CueTheme = entries.firstOrNull { it.value == v } ?: Soft
    }
}

/** How long the reading history is kept on this device. */
enum class Retention(
    val value: String,
    val days: Int?,
) {
    Never("never", 0),
    OneDay("one_day", 1),
    SevenDays("seven_days", 7),
    ThirtyDays("thirty_days", 30),
    Forever("forever", null),
    ;

    companion object {
        fun of(v: String?): Retention = entries.firstOrNull { it.value == v } ?: SevenDays
    }
}

/**
 * The user's reading-aloud settings (`/me/settings` `voice`) with every null replaced by its default (rule 17). The
 * client applies them; the server only stores them.
 */
data class VoicePrefs(
    /** The chosen voice; null = the admin's default. Ignored while [blend] is set. */
    val voiceId: String? = null,
    val blend: List<VoiceBlendItem>? = null,
    /** Pronunciation; null = from the voice. */
    val language: String? = null,
    val speed: Double = 1.0,
    val volume: Double = 1.0,
    val outputDeviceId: String? = null,
    val fastStart: Boolean = true,
    val streamingPlayback: Boolean = true,
    val cuesEnabled: Boolean = false,
    val cuesVolume: Double = 1.0,
    val cuesTheme: CueTheme = CueTheme.Soft,
    val autoRead: Boolean = false,
    val readSelectionShortcut: String = READ_SELECTION,
    val stopShortcut: String = STOP,
    val useModelVoices: Boolean = true,
    val historyLimit: Int = 20,
    val historyRetention: Retention = Retention.SevenDays,
) {
    companion object {
        const val READ_SELECTION = "Alt+Shift+R"
        const val STOP = "Alt+Shift+S"

        fun of(v: UserSettingsVoice?): VoicePrefs {
            if (v == null) return VoicePrefs()
            return VoicePrefs(
                voiceId = v.voiceId?.takeIf { it.isNotBlank() },
                blend = v.blend?.takeIf { it.size >= 2 },
                language = v.language?.takeIf { it.isNotBlank() },
                speed = Speeds.snap(v.speed ?: 1.0),
                volume = (v.volume ?: 1.0).coerceIn(0.0, 1.0),
                outputDeviceId = v.outputDeviceId?.takeIf { it.isNotBlank() },
                fastStart = v.fastStart ?: true,
                streamingPlayback = v.streamingPlayback ?: true,
                cuesEnabled = v.soundCues.enabled ?: false,
                cuesVolume = (v.soundCues.volume ?: 1.0).coerceIn(0.0, 1.0),
                cuesTheme = CueTheme.of(v.soundCues.theme),
                autoRead = v.autoRead ?: false,
                readSelectionShortcut = v.readSelectionShortcut?.takeIf { KeyCombo.parse(it) != null } ?: READ_SELECTION,
                stopShortcut = v.stopShortcut?.takeIf { KeyCombo.parse(it) != null } ?: STOP,
                useModelVoices = v.useModelVoices ?: true,
                historyLimit = (v.history.limit ?: 20).coerceIn(0, 1000),
                historyRetention = Retention.of(v.history.retention),
            )
        }
    }
}

/** Dictation settings (`/me/settings` `dictation`) with defaults. */
data class DictationPrefs(
    val language: String? = null,
    val model: String? = null,
    val prompt: String? = null,
    val pushToTalk: Boolean = false,
    val autoSend: Boolean = false,
) {
    companion object {
        fun of(d: UserSettingsDictation?): DictationPrefs =
            if (d == null) {
                DictationPrefs()
            } else {
                DictationPrefs(
                    language = d.language?.takeIf { it.isNotBlank() },
                    model = d.model?.takeIf { it.isNotBlank() },
                    prompt = d.prompt?.takeIf { it.isNotBlank() },
                    pushToTalk = d.mode == "push_to_talk",
                    autoSend = d.autoSend ?: false,
                )
            }
    }
}

/** Speed presets and steps (`GET /audio/config`: 0.5–2, steps of 0.05). */
object Speeds {
    const val MIN = 0.5
    const val MAX = 2.0
    const val STEP = 0.05
    val PRESETS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0)

    /** Clamp to 0.5–2 and round to the nearest 0.05 (as the server does). */
    fun snap(speed: Double): Double = ((speed.coerceIn(MIN, MAX) / STEP).roundToInt() * STEP * 100).roundToInt() / 100.0

    /** "1×", "1.25×", "0.5×". */
    fun label(speed: Double): String {
        val hundredths = (speed * 100).roundToInt()
        val text =
            when {
                hundredths % 100 == 0 -> "${hundredths / 100}"
                hundredths % 10 == 0 -> "${hundredths / 100}.${(hundredths % 100) / 10}"
                else -> "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
            }
        return "$text×"
    }
}

/** What one speech request says: a voice or a blend, the speed and the language. */
data class SpeechChoice(
    val voice: String? = null,
    val blend: List<VoiceBlendItem>? = null,
    val speed: Double = 1.0,
    val language: String? = null,
)

/**
 * The voice for reading a reply (rule 18): the custom model's voice and speed when it has one and the user lets models
 * use their voices (each null field falls back to the user's), else the user's. Blends only where the engine has them.
 */
fun speechChoice(
    prefs: VoicePrefs,
    model: ModelVoice? = null,
    blendSupported: Boolean = true,
): SpeechChoice {
    val m = model?.takeIf { prefs.useModelVoices }
    val modelBlend = m?.blend?.takeIf { it.size >= 2 && blendSupported }
    val modelVoice = m?.voiceId?.takeIf { it.isNotBlank() }
    val userBlend = prefs.blend?.takeIf { blendSupported }
    val (voice, blend) =
        when {
            modelBlend != null -> null to modelBlend
            modelVoice != null -> modelVoice to null
            userBlend != null -> null to userBlend
            else -> prefs.voiceId to null
        }
    return SpeechChoice(voice, blend, Speeds.snap(m?.speed ?: prefs.speed), prefs.language)
}

/** One voice of a blend being edited: weight in percent (1–99). */
data class BlendPart(
    val voiceId: String,
    val percent: Int,
)

/** Voice blends: two or three distinct voices, weights above 0 that add up to 1 (rule 12). */
object Blends {
    const val MAX_VOICES = 3

    /** The weights as the server wants them: fractions with three decimals that add up to exactly 1. */
    fun normalize(parts: List<BlendPart>): List<VoiceBlendItem> {
        val total = parts.sumOf { it.percent.coerceAtLeast(0) }
        if (parts.isEmpty() || total <= 0) return emptyList()
        val thousandths = parts.map { (it.percent.coerceAtLeast(0) * 1000.0 / total).roundToInt() }.toMutableList()
        // Rounding may leave the sum at 999 or 1001: the heaviest part takes the difference.
        val diff = 1000 - thousandths.sum()
        val heaviest = thousandths.indices.maxByOrNull { thousandths[it] } ?: 0
        thousandths[heaviest] += diff
        return parts.mapIndexed { i, p -> VoiceBlendItem(p.voiceId, thousandths[i] / 1000.0) }
    }

    /** Percentages for editing a stored blend. */
    fun parts(blend: List<VoiceBlendItem>): List<BlendPart> =
        blend.map { BlendPart(it.voiceId, (it.weight * 100).roundToInt().coerceIn(1, 99)) }

    /** What is wrong with a blend, or null when the server will accept its shape. */
    fun problem(
        parts: List<BlendPart>,
        max: Int = MAX_VOICES,
    ): String? =
        when {
            parts.size < 2 -> "Choose at least two voices."
            parts.size > max -> "A blend mixes at most $max voices."
            parts.map { it.voiceId }.distinct().size != parts.size -> "Each voice can be used once."
            parts.any { it.voiceId.isBlank() } -> "Choose a voice for every part."
            parts.any { it.percent <= 0 } -> "Every voice needs a weight above 0."
            else -> null
        }

    /** The weights add up to 1 within 0.001 and every weight is above 0 (what the server checks). */
    fun valid(items: List<VoiceBlendItem>): Boolean =
        items.size in 2..MAX_VOICES &&
            items.map { it.voiceId }.distinct().size == items.size &&
            items.all { it.weight > 0 } &&
            abs(items.sumOf { it.weight } - 1.0) <= 0.001

    /** "Heart 70 % · Emma 30 %". */
    fun label(
        items: List<VoiceBlendItem>,
        nameOf: (String) -> String,
    ): String = items.joinToString(" · ") { "${nameOf(it.voiceId)} ${(it.weight * 100).roundToInt()} %" }
}

/** A language with its voices, for the grouped voice picker. */
data class VoiceGroup(
    val code: String?,
    val name: String,
    val available: Boolean,
    val voices: List<AudioVoice>,
)

/** Voices grouped by language in the order of `languages` (rule 9); voices without a language come last. */
fun groupVoices(
    voices: List<AudioVoice>,
    languages: List<AudioVoiceLanguage>,
    otherLabel: String = "Other voices",
): List<VoiceGroup> {
    val out = mutableListOf<VoiceGroup>()
    for (lang in languages) {
        val vs = voices.filter { it.language == lang.code }
        if (vs.isNotEmpty()) out += VoiceGroup(lang.code, lang.name, lang.available && vs.any { it.available }, vs)
    }
    val known = languages.map { it.code }.toSet()
    val unknownLangs = voices.mapNotNull { it.language }.filter { it !in known }.distinct()
    for (code in unknownLangs) out += VoiceGroup(code, code, true, voices.filter { it.language == code })
    val rest = voices.filter { it.language == null }
    if (rest.isNotEmpty()) out += VoiceGroup(null, otherLabel, true, rest)
    return out
}

/** A key combination like `Alt+Shift+R` (the settings pattern: modifiers, then one key of letters or digits). */
data class KeyCombo(
    val ctrl: Boolean,
    val alt: Boolean,
    val shift: Boolean,
    val meta: Boolean,
    val key: String,
) {
    val text: String
        get() =
            buildList {
                if (ctrl) add("Ctrl")
                if (alt) add("Alt")
                if (shift) add("Shift")
                if (meta) add("Meta")
                add(key)
            }.joinToString("+")

    /**
     * A key press matches: the same modifiers and the same key. The key is compared by its physical position
     * ([code], `KeyR`, `Digit1`) as well as its value, because Alt changes the character on some layouts (macOS).
     */
    fun matches(
        key: String,
        code: String,
        ctrl: Boolean,
        alt: Boolean,
        shift: Boolean,
        meta: Boolean,
    ): Boolean {
        if (ctrl != this.ctrl || alt != this.alt || shift != this.shift || meta != this.meta) return false
        val want = this.key.uppercase()
        val byCode =
            when {
                code.startsWith("Key") -> code.removePrefix("Key").uppercase()
                code.startsWith("Digit") -> code.removePrefix("Digit")
                else -> null
            }
        return byCode == want || key.uppercase() == want
    }

    companion object {
        private val pattern = Regex("^((Ctrl|Alt|Shift|Meta)\\+){0,4}[A-Za-z0-9]{1,12}$")

        fun parse(text: String): KeyCombo? {
            if (!pattern.matches(text)) return null
            val parts = text.split('+')
            val mods = parts.dropLast(1).toSet()
            return KeyCombo("Ctrl" in mods, "Alt" in mods, "Shift" in mods, "Meta" in mods, parts.last())
        }

        /**
         * The combination a key press in a shortcut field means, or null while only modifiers are held or no modifier
         * is (a plain letter would fire while typing). Letters are upper case.
         */
        fun fromEvent(
            key: String,
            code: String,
            ctrl: Boolean,
            alt: Boolean,
            shift: Boolean,
            meta: Boolean,
        ): KeyCombo? {
            if (!ctrl && !alt && !meta) return null
            val k =
                when {
                    code.startsWith("Key") -> code.removePrefix("Key")
                    code.startsWith("Digit") -> code.removePrefix("Digit")
                    key.length == 1 && key[0].isLetterOrDigit() -> key.uppercase()
                    else -> return null
                }
            return KeyCombo(ctrl, alt, shift, meta, k.uppercase())
        }
    }
}

/** One text read aloud on this device. */
data class HistoryEntry(
    val id: String,
    val text: String,
    /** When it was read (epoch ms). */
    val at: Double,
    val chatId: String? = null,
    val messageId: String? = null,
)

/** The reading history's rules (rule 17: client-side only, within the user's limit and retention). */
object History {
    /** Longest text kept per entry. */
    const val MAX_TEXT = 20_000

    /** Newest first, without entries older than [retention] and beyond [limit]. */
    fun prune(
        entries: List<HistoryEntry>,
        limit: Int,
        retention: Retention,
        nowMs: Double,
    ): List<HistoryEntry> {
        if (retention == Retention.Never || limit <= 0) return emptyList()
        val oldest = retention.days?.let { nowMs - it * 86_400_000.0 }
        return entries
            .filter { oldest == null || it.at >= oldest }
            .sortedByDescending { it.at }
            .distinctBy { it.text }
            .take(limit)
    }

    /** Add [entry] (newest) and prune; reading the same text again moves that entry (same id) to the top. */
    fun add(
        entries: List<HistoryEntry>,
        entry: HistoryEntry,
        limit: Int,
        retention: Retention,
    ): List<HistoryEntry> {
        val text = entry.text.take(MAX_TEXT)
        val same = entries.firstOrNull { it.text == text }
        val top =
            entry.copy(
                id = same?.id ?: entry.id,
                text = text,
                chatId = entry.chatId ?: same?.chatId,
                messageId =
                    entry.messageId ?: same?.messageId,
            )
        return prune(listOf(top) + entries.filterNot { it.id == top.id }, limit, retention, entry.at)
    }
}

/** How a reply is cut into speech requests (`GET /audio/config` `splitOn`, `maxCharsPerPiece`, `maxTextLength`). */
object SpeechText {
    private val fence = Regex("```[\\s\\S]*?(```|$)")
    private val details = Regex("<details[\\s\\S]*?</details>", RegexOption.IGNORE_CASE)
    private val think = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val image = Regex("!\\[[^\\]]*\\]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
    private val tag = Regex("</?[a-zA-Z][^>]*>")
    private val inlineCode = Regex("`([^`]*)`")
    private val heading = Regex("^[ \\t]{0,3}#{1,6}[ \\t]+", RegexOption.MULTILINE)
    private val quote = Regex("^[ \\t]{0,3}>[ \\t]?", RegexOption.MULTILINE)
    private val bullet = Regex("^[ \\t]*([-*+]|\\d+[.)])[ \\t]+", RegexOption.MULTILINE)
    private val rule = Regex("^[ \\t]*([-*_][ \\t]*){3,}$", RegexOption.MULTILINE)
    private val tableRule = Regex("^[ \\t]*\\|?[ \\t]*:?-{3,}.*$", RegexOption.MULTILINE)
    private val emphasis = Regex("(?<!\\w)(\\*\\*|__|\\*|_|~~)(?=\\S)([\\s\\S]*?\\S)\\1(?!\\w)")
    private val citation = Regex("\\s*\\[\\d+(,\\s*\\d+)*\\]")
    private val math = Regex("\\$\\$[\\s\\S]*?\\$\\$")
    private val spaces = Regex("[ \\t]+")
    private val blankLines = Regex("\\n{3,}")

    /** The words of a reply as they should be spoken (rule 4: the client removes Markdown). */
    fun clean(markdown: String): String {
        var s = markdown.replace("\r\n", "\n")
        s = details.replace(s, "")
        s = think.replace(s, "")
        s = fence.replace(s, "\n")
        s = math.replace(s, "\n")
        s = image.replace(s, "")
        s = link.replace(s) { it.groupValues[1] }
        s = tag.replace(s, "")
        s = inlineCode.replace(s) { it.groupValues[1] }
        s = tableRule.replace(s, "")
        s = rule.replace(s, "")
        s = heading.replace(s, "")
        s = quote.replace(s, "")
        s = bullet.replace(s, "")
        s = emphasis.replace(s) { it.groupValues[2] }
        s = citation.replace(s, "")
        s = s.replace('|', ' ')
        s = s.lines().joinToString("\n") { spaces.replace(it, " ").trim() }
        s = blankLines.replace(s, "\n\n")
        return s.trim()
    }

    /**
     * Cut cleaned text into the requests read aloud one after the other (rule 11). `sentences`: cuts only after `.`,
     * `!`, `?`, `…` followed by a space or the end (and after `。`, `！`, `？`), with sentences packed into pieces of at
     * most [maxPiece] characters (fewer requests; the server makes the first sound short itself). `paragraphs`: one
     * piece per paragraph. `none`: the whole text up to [maxText]. A piece still too long is cut at its last space.
     */
    fun split(
        text: String,
        splitOn: AudioSplitOn,
        maxPiece: Int = 600,
        maxText: Int = 4096,
    ): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        return when (splitOn) {
            AudioSplitOn.None -> {
                cap(collapse(t), maxText)
            }

            AudioSplitOn.Paragraphs -> {
                t
                    .split(Regex("\\n\\s*\\n"))
                    .map(::collapse)
                    .filter { it.isNotEmpty() }
                    .flatMap { cap(it, maxPiece) }
            }

            else -> {
                pack(sentences(t).map(::collapse).filter { it.isNotEmpty() }.flatMap { cap(it, maxPiece) }, maxPiece)
            }
        }
    }

    /** Sentences of [text]; a line break also ends one (headings and list items read as their own sentences). */
    fun sentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for (i in text.indices) {
            val c = text[i]
            if (c == '\n') {
                if (sb.isNotBlank()) out += stop(sb.toString().trim())
                sb.clear()
                continue
            }
            sb.append(c)
            val next = text.getOrNull(i + 1)
            val ends =
                when (c) {
                    '.', '!', '?', '…' -> next == null || next == ' ' || next == '\n'
                    '。', '！', '？' -> true
                    else -> false
                }
            if (ends) {
                if (sb.isNotBlank()) out += sb.toString().trim()
                sb.clear()
            }
        }
        if (sb.isNotBlank()) out += sb.toString().trim()
        return out
    }

    /** A line without an end mark (a heading, a list item) gets a full stop, so the voice pauses. */
    private fun stop(line: String): String {
        val t = line.trimEnd()
        return if (t.isEmpty() || t.last() in ".!?…:;,。！？") t else "$t."
    }

    private fun collapse(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    /** Join consecutive sentences while they fit in [max]. */
    private fun pack(
        sentences: List<String>,
        max: Int,
    ): List<String> {
        val out = mutableListOf<String>()
        var current = ""
        for (s in sentences) {
            current =
                when {
                    current.isEmpty() -> {
                        s
                    }

                    current.length + 1 + s.length <= max -> {
                        "$current $s"
                    }

                    else -> {
                        out += current
                        s
                    }
                }
        }
        if (current.isNotEmpty()) out += current
        return out
    }

    /** Break an over-long piece at its last space before [max] (or at [max] when there is none). */
    fun cap(
        piece: String,
        max: Int,
    ): List<String> {
        if (piece.length <= max) return listOf(piece)
        val out = mutableListOf<String>()
        var rest = piece
        while (rest.length > max) {
            val cut = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}

/** The header of a WAV stream: where the samples start and how to read them. */
data class WavFormat(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    /** Byte offset of the first sample. */
    val dataOffset: Int,
)

/** WAV header parsing for streaming playback (the server streams 16-bit PCM with open-ended sizes, rule 6). */
object Wav {
    /**
     * The format of a WAV whose first bytes are [bytes] (unsigned 0–255), or null while the header is incomplete.
     * Throws [IllegalArgumentException] when it is not a PCM WAV.
     */
    fun header(bytes: IntArray): WavFormat? {
        if (bytes.size < 12) return null
        require(ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WAVE") { "not a WAV file" }
        var pos = 12
        var fmt: Triple<Int, Int, Int>? = null
        while (pos + 8 <= bytes.size) {
            val id = ascii(bytes, pos, 4)
            val size = u32(bytes, pos + 4)
            val body = pos + 8
            require(size >= 0 || id == "data") { "chunk too large" }
            when (id) {
                "fmt " -> {
                    if (body + 16 > bytes.size) return null
                    val format = u16(bytes, body)
                    require(format == 1 || format == 0xFFFE) { "not PCM" }
                    fmt = Triple(u32(bytes, body + 4), u16(bytes, body + 2), u16(bytes, body + 14))
                }

                "data" -> {
                    val f = fmt ?: throw IllegalArgumentException("data before fmt")
                    require(f.third == 16) { "only 16-bit PCM is streamed" }
                    return WavFormat(f.first, f.second, f.third, body)
                }
            }
            // Open-ended sizes (0xFFFFFFFF) only appear on `data`; other chunks have real sizes (padded to even).
            pos = body + size + (size and 1)
        }
        return null
    }

    private fun ascii(
        b: IntArray,
        at: Int,
        n: Int,
    ): String = (at until at + n).joinToString("") { b[it].toChar().toString() }

    private fun u16(
        b: IntArray,
        at: Int,
    ): Int = b[at] or (b[at + 1] shl 8)

    private fun u32(
        b: IntArray,
        at: Int,
    ): Int = b[at] or (b[at + 1] shl 8) or (b[at + 2] shl 16) or (b[at + 3] shl 24)

    /** Little-endian signed 16-bit samples to −1…1 floats ([bytes] unsigned, an even count). */
    fun pcm16(bytes: IntArray): DoubleArray =
        DoubleArray(bytes.size / 2) { i ->
            val v = bytes[2 * i] or (bytes[2 * i + 1] shl 8)
            val signed = if (v >= 0x8000) v - 0x10000 else v
            signed / 32768.0
        }
}

/** Recording time as `m:ss` (`0:07`, `12:30`). */
fun formatClock(ms: Double): String {
    val total = (ms / 1000).toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}

/**
 * Loudness 0..1 of one frame of time-domain samples from an `AnalyserNode` (`getByteTimeDomainData`: silence is 128).
 * RMS, scaled up so that normal speech fills most of the meter.
 */
fun levelOf(samples: IntArray): Double {
    if (samples.isEmpty()) return 0.0
    var sum = 0.0
    for (v in samples) {
        val x = (v - 128) / 128.0
        sum += x * x
    }
    return (sqrt(sum / samples.size) * 3.0).coerceIn(0.0, 1.0)
}

/** Recording formats MediaRecorder may offer, best first (all accepted by the server, rule 2). */
val RECORDING_TYPES = listOf("audio/webm;codecs=opus", "audio/webm", "audio/ogg;codecs=opus", "audio/mp4", "audio/wav")

/** The first of [RECORDING_TYPES] the browser records and the server accepts ([accepted] from `/audio/config`). */
fun pickRecordingType(
    accepted: List<String> = emptyList(),
    supported: (String) -> Boolean,
): String? = RECORDING_TYPES.firstOrNull { t -> supported(t) && (accepted.isEmpty() || t.substringBefore(';') in accepted) }

/** The bare content type (`audio/webm;codecs=opus` → `audio/webm`) and a file name with the matching extension. */
fun uploadNameFor(type: String?): Pair<String, String> {
    val bare =
        type
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .takeUnless { it.isNullOrEmpty() } ?: "audio/webm"
    val ext =
        when (bare) {
            "audio/ogg" -> "ogg"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/mpeg" -> "mp3"
            "audio/flac" -> "flac"
            else -> "webm"
        }
    return bare to "dictation.$ext"
}

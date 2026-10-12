package atrium.features.memoriesvoice

import atrium.core.api.bool
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Pure voice and memory logic (no DOM): unit-tested in src/jsTest/kotlin/atrium/features/memoriesvoice.

/** The user's voice preferences, stored in the user settings as `ui.speech` (`{voice, speed, autoSend}`). */
data class VoicePrefs(
    /** Voice id for read-aloud; null = the server's default voice. */
    val voice: String? = null,
    /** Playback speed of read-aloud (1.0 = normal). */
    val speed: Double = 1.0,
    /** Send the message as soon as a dictation is transcribed. */
    val autoSend: Boolean = false,
) {
    fun toJson(): JsonObject =
        JsonObject(
            buildMap {
                voice?.let { put("voice", JsonPrimitive(it)) }
                put("speed", JsonPrimitive(speed))
                put("autoSend", JsonPrimitive(autoSend))
            },
        )

    companion object {
        /** `ui` key of the voice preferences. */
        const val UI_KEY = "speech"

        /** `ui` key of "use memories in chats" (sent as the completion's `features.memory`). */
        const val MEMORY_KEY = "memory"

        val SPEEDS = listOf(0.75, 1.0, 1.25, 1.5, 1.75, 2.0)

        fun fromUi(ui: JsonObject): VoicePrefs {
            val o = ui[UI_KEY].obj ?: return VoicePrefs()
            val speed = (o["speed"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 0.25..4.0 } ?: 1.0
            return VoicePrefs(o["voice"].str?.takeIf { it.isNotBlank() }, speed, o["autoSend"].bool == true)
        }

        fun memoryOn(ui: JsonObject): Boolean = ui[MEMORY_KEY].bool == true
    }
}

/** "1×", "1.25×". */
fun speedLabel(speed: Double): String {
    val hundredths = (speed * 100).roundToInt()
    val text =
        when {
            hundredths % 100 == 0 -> "${hundredths / 100}"
            hundredths % 10 == 0 -> "${hundredths / 100}.${(hundredths % 100) / 10}"
            else -> "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
        }
    return "$text×"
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

/** Recording formats MediaRecorder may offer, best first (all are accepted by the server's transcription). */
val RECORDING_TYPES = listOf("audio/webm;codecs=opus", "audio/webm", "audio/ogg;codecs=opus", "audio/mp4", "audio/wav")

/** The first type in [RECORDING_TYPES] the browser can record (null: let the browser choose). */
fun pickRecordingType(supported: (String) -> Boolean): String? = RECORDING_TYPES.firstOrNull(supported)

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
            else -> "webm"
        }
    return bare to "dictation.$ext"
}

/** How read-aloud splits a reply (the server's `audio.tts.split_on`): one request per piece. */
enum class SplitMode {
    Sentences,
    Paragraphs,
    Whole,
    ;

    companion object {
        fun of(value: String?): SplitMode =
            when (value) {
                "paragraphs" -> Paragraphs
                "none" -> Whole
                else -> Sentences
            }
    }
}

object SpeechText {
    /** Longest piece sent in one speech request. */
    const val MAX_PIECE = 600

    /** Pieces shorter than this are joined with the next one (fewer requests, smoother speech). */
    private const val MIN_PIECE = 40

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
    private val spaces = Regex("[ \\t]+")
    private val blankLines = Regex("\\n{3,}")

    /** The words of a reply as they should be spoken: no code blocks, reasoning, markup, links or citation marks. */
    fun clean(markdown: String): String {
        var s = markdown.replace("\r\n", "\n")
        s = details.replace(s, "")
        s = think.replace(s, "")
        s = fence.replace(s, "\n")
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

    /** Split cleaned text into the pieces read-aloud requests one at a time. */
    fun split(
        text: String,
        mode: SplitMode,
    ): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val raw =
            when (mode) {
                SplitMode.Whole -> listOf(t)
                SplitMode.Paragraphs -> t.split(Regex("\\n\\s*\\n"))
                SplitMode.Sentences -> sentences(t)
            }
        val pieces = raw.map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.flatMap(::cap)
        if (mode != SplitMode.Sentences) return pieces
        // Join very short sentences ("Yes.", "1.") with the next one.
        val out = mutableListOf<String>()
        var pending = ""
        for (p in pieces) {
            pending = if (pending.isEmpty()) p else "${sentence(pending)} $p"
            if (pending.length >= MIN_PIECE) {
                out += pending
                pending = ""
            }
        }
        if (pending.isNotEmpty()) {
            if (out.isNotEmpty() &&
                out.last().length + pending.length < MAX_PIECE
            ) {
                out[out.size - 1] = sentence(out.last()) + " " + pending
            } else {
                out += pending
            }
        }
        return out
    }

    /** Sentences: ends at `.`, `!`, `?`, `…` (or `:`/`;` ending a line) followed by a space, or a line break. */
    private fun sentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') {
                out += sb.toString()
                sb.clear()
            } else {
                sb.append(c)
                val next = text.getOrNull(i + 1)
                if ((c == '.' || c == '!' || c == '?' || c == '…') && (next == null || next == ' ' || next == '\n')) {
                    out += sb.toString()
                    sb.clear()
                }
            }
            i++
        }
        out += sb.toString()
        return out
    }

    /** A heading or list line joined to the next sentence gets a full stop, so the voice pauses. */
    private fun sentence(piece: String): String = if (piece.last() in ".!?…:;,") piece else "$piece."

    /** Break an over-long piece at spaces. */
    private fun cap(piece: String): List<String> {
        if (piece.length <= MAX_PIECE) return listOf(piece)
        val out = mutableListOf<String>()
        var rest = piece
        while (rest.length > MAX_PIECE) {
            val cut = rest.lastIndexOf(' ', MAX_PIECE).takeIf { it > MAX_PIECE / 2 } ?: MAX_PIECE
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}

object MemoryLogic {
    /** Every word of [query] appears in the memory's text or path (case-insensitive). */
    fun matches(
        m: Memory,
        query: String,
    ): Boolean {
        val words =
            query
                .trim()
                .lowercase()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val hay = (m.content + " " + (m.path ?: "")).lowercase()
        return words.all { it in hay }
    }

    /** Newest change first; within the same second, later in [list] first (the server lists oldest rows first). */
    fun sorted(list: List<Memory>): List<Memory> =
        list
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Memory>> { it.value.updatedAt }
                    .thenByDescending { it.value.createdAt }
                    .thenByDescending { it.index },
            ).map { it.value }

    /** A path as typed, trimmed of spaces and outer slashes (the server does the full cleaning). */
    fun tidyPath(path: String): String = path.trim().trim('/').trim()

    fun typeLabel(type: String): String = if (type == MemoryType.USER) "About you" else "Context"
}

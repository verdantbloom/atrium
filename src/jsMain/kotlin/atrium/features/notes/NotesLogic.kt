package atrium.features.notes

import atrium.core.api.path
import atrium.core.api.str
import atrium.core.format.Format
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Date

/** How far someone may go with a note. */
enum class AccessLevel(
    val label: String,
) {
    Read("Can read"),
    Write("Can edit"),
}

/** One person or group in the access dialog. */
data class AccessEntry(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val level: AccessLevel,
)

/** The access dialog's model: who besides the owner may open the note, and whether everyone signed in may. */
data class AccessState(
    /** Access for everyone signed in, or null when the note is not public. */
    val everyone: AccessLevel? = null,
    val entries: List<AccessEntry> = emptyList(),
)

/** What the editor's save indicator shows. */
enum class SaveState(
    val label: String,
) {
    Loading("Connecting…"),
    Saved("Saved"),
    Saving("Saving…"),
    Offline("Offline: changes are kept here until you reconnect"),
    Failed("Not saved"),

    /** Someone who can only read, connected: other people's edits appear live. */
    ReadOnly("Live"),
}

/** One section of the notes list ("Today", "Previous 7 days", ...). */
data class NoteGroupSection(
    val label: String,
    val notes: List<Note>,
)

/** Pure helpers of the notes feature (unit tested). */
object NotesLogic {
    const val UNTITLED = "Untitled note"

    /** The `data` the server stores for a note's text. */
    fun contentData(markdown: String): JsonObject = JsonObject(mapOf("content" to JsonObject(mapOf("md" to JsonPrimitive(markdown)))))

    /** `data.content.md`, or "" (no data, `{}`, a non-string). */
    fun markdownOf(data: JsonElement?): String = data.path("content", "md").str ?: ""

    fun titleOf(title: String?): String = title?.trim().takeUnless { it.isNullOrEmpty() } ?: UNTITLED

    /**
     * Server timestamps to epoch seconds. Notes use nanoseconds; the same helper accepts milliseconds and seconds so
     * a mixed backend can't produce dates in the year 50000.
     */
    fun seconds(value: Long): Long =
        when {
            value > 100_000_000_000_000_000L -> value / 1_000_000_000
            value > 100_000_000_000_000L -> value / 1_000_000
            value > 100_000_000_000L -> value / 1000
            else -> value
        }

    private val linkPattern = Regex("!?\\[([^\\]]*)\\]\\([^)]*\\)")
    private val linePrefix = Regex("^\\s{0,3}(#{1,6}\\s+|>\\s?|[-*+]\\s+(\\[[ xX]\\]\\s+)?|\\d+[.)]\\s+)")
    private val marks = Regex("[*_`~]+")
    private val spaces = Regex("\\s+")

    /** A one-line plain-text preview of a note's markdown (links keep their text, markup is dropped). */
    fun preview(
        markdown: String,
        max: Int = 160,
    ): String {
        val text =
            markdown
                .lineSequence()
                .map { it.replace(linePrefix, "") }
                .filterNot { it.trim().startsWith("```") }
                .joinToString(" ")
                .replace(linkPattern, "$1")
                .replace(marks, "")
                .replace(spaces, " ")
                .trim()
        return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
    }

    /** Notes grouped by when they were last edited (newest first within each group, as the server sorts). */
    fun groupByDay(
        notes: List<Note>,
        nowMs: Double = Date.now(),
    ): List<NoteGroupSection> {
        val out = LinkedHashMap<String, MutableList<Note>>()
        for (n in notes) out.getOrPut(Format.dayBucket(seconds(n.updatedAt), nowMs)) { mutableListOf() } += n
        return out.map { (label, list) -> NoteGroupSection(label, list) }
    }

    /** The list without the notes already shown as pinned. */
    fun withoutPinned(
        notes: List<Note>,
        pinned: List<Note>,
    ): List<Note> {
        val ids = pinned.mapTo(HashSet()) { it.id }
        return notes.filterNot { it.id in ids }
    }

    // ---- access ------------------------------------------------------------------------------------------------

    /** Grants to the dialog's model. A write grant alone can't open a note, so any write grant counts as "can edit". */
    fun accessOf(grants: List<AccessGrant>): AccessState {
        var everyone: AccessLevel? = null
        val entries = LinkedHashMap<Pair<String, String>, AccessLevel>()
        for (g in grants) {
            val level = if (g.permission == "write") AccessLevel.Write else AccessLevel.Read
            if (g.principalType == "user" && g.principalId == "*") {
                everyone = maxOf(everyone ?: level, level)
            } else if (g.principalType == "user" || g.principalType == "group") {
                val key = g.principalType to g.principalId
                entries[key] = maxOf(entries[key] ?: level, level)
            }
        }
        return AccessState(everyone, entries.map { (k, level) -> AccessEntry(k.first, k.second, level) })
    }

    /** The dialog's model to grants: "can edit" is a read grant plus a write grant. */
    fun grantsOf(state: AccessState): List<AccessGrant> {
        fun forPrincipal(
            type: String,
            id: String,
            level: AccessLevel,
        ) = listOfNotNull(
            AccessGrant(principalType = type, principalId = id, permission = "read"),
            if (level == AccessLevel.Write) AccessGrant(principalType = type, principalId = id, permission = "write") else null,
        )
        val out = mutableListOf<AccessGrant>()
        state.everyone?.let { out += forPrincipal("user", "*", it) }
        for (e in state.entries) out += forPrincipal(e.type, e.id, e.level)
        return out
    }

    /** Add [entry] (or change its level when the principal is already in the list). */
    fun withEntry(
        state: AccessState,
        entry: AccessEntry,
    ): AccessState {
        val existing = state.entries.indexOfFirst { it.type == entry.type && it.id == entry.id }
        val entries = if (existing >= 0) state.entries.toMutableList().also { it[existing] = entry } else state.entries + entry
        return state.copy(entries = entries)
    }

    fun withoutEntry(
        state: AccessState,
        type: String,
        id: String,
    ): AccessState = state.copy(entries = state.entries.filterNot { it.type == type && it.id == id })

    /** A short summary for the editor's header: "Private", "Shared with 3", "Everyone can read". */
    fun accessSummary(grants: List<AccessGrant>): String {
        val s = accessOf(grants)
        return when {
            s.everyone == AccessLevel.Write -> "Everyone can edit"
            s.everyone == AccessLevel.Read -> "Everyone can read"
            s.entries.isEmpty() -> "Private"
            else -> "Shared with ${s.entries.size}"
        }
    }

    // ---- collaboration -----------------------------------------------------------------------------------------

    /** The Yjs document id of a note. */
    fun documentId(noteId: String): String = "note:$noteId"

    /**
     * The Yjs client id that writes a note's initial text. Every tab that finds the shared document empty seeds it
     * with the same text under the same client id, so the seeds are identical and merge into one copy instead of
     * duplicating the text. (FNV-1a over the text; never 0.)
     */
    fun seedClientId(markdown: String): Int {
        var h = 0x811c9dc5.toInt()
        for (c in markdown) {
            h = h xor c.code
            h *= 0x01000193
        }
        val positive = h and 0x3fffffff
        return if (positive == 0) 1 else positive
    }

    /** The smallest change that turns [old] into [new]: replace `[from, from + remove)` with [insert]. */
    data class TextChange(
        val from: Int,
        val remove: Int,
        val insert: String,
    )

    fun diff(
        old: String,
        new: String,
    ): TextChange? {
        if (old == new) return null
        var start = 0
        val max = minOf(old.length, new.length)
        while (start < max && old[start] == new[start]) start++
        var endOld = old.length
        var endNew = new.length
        while (endOld > start && endNew > start && old[endOld - 1] == new[endNew - 1]) {
            endOld--
            endNew--
        }
        return TextChange(start, endOld - start, new.substring(start, endNew))
    }

    /**
     * Whether a note event's text (an edit made outside the live session, e.g. by a tool) should be written into the
     * shared document by this tab: only by a tab that may write, is the session's leader (so one tab applies it), and
     * hasn't seen document traffic for [quietMs] (a save of the live text itself arrives a moment after the edit).
     */
    fun shouldApplyExternal(
        incoming: String,
        current: String,
        msSinceLastUpdate: Double,
        leader: Boolean,
        canWrite: Boolean,
        quietMs: Double = 2500.0,
    ): Boolean = canWrite && leader && incoming != current && msSinceLastUpdate >= quietMs

    /** The tab that applies outside edits: the one with the smallest socket id in the document's room. */
    fun isLeader(
        mySid: String?,
        sessions: List<String>,
    ): Boolean = mySid != null && (sessions.isEmpty() || sessions.minOrNull() == mySid)

    /** Cursor colours for people in a note (readable on the dark theme), picked by user id. */
    val cursorColors = listOf("#46c7dc", "#e0b04a", "#4cc38a", "#ef6b6b", "#b48cf2", "#f08fc0", "#6aa8f0", "#f0a060")

    fun colorFor(userId: String): String {
        var h = 0
        for (c in userId) h = (h * 31 + c.code) and 0x7fffffff
        return cursorColors[h % cursorColors.size]
    }

    /** A file name for "Download": the title without characters file systems reject. */
    fun fileName(title: String): String =
        titleOf(title)
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]+"), " ")
            .replace(spaces, " ")
            .trim()
            .take(120)
            .ifEmpty { "note" } + ".md"
}

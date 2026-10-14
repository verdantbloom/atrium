package atrium.features.notes

import atrium.core.format.Format
import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ApiProblem
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import atrium.core.server.NoteAssistAction
import atrium.core.server.NoteAssistRequest
import atrium.core.server.NoteSummary
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.io.encoding.Base64
import kotlin.js.Date

/** What the editor's status shows (features/notes.md, realtime protocol: "Saving…", "Saved", "Live (read-only)", ...). */
enum class SaveState(
    val label: String,
) {
    Connecting("Connecting…"),
    Saving("Saving…"),
    Saved("Saved"),

    /** Someone who can only read, joined: other people's edits appear live. */
    ReadOnly("Live (read-only)"),
    Offline("Offline: changes are kept here"),
    Failed("Not saved"),

    /** The note was deleted or is no longer shared with you. */
    Gone("Gone"),
}

/** Why a live session ended for good. */
enum class GoneReason { Deleted, Revoked }

/** One person or group in the share dialog. */
data class ShareEntry(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val name: String,
    /** Email for people, member count for groups. */
    val sub: String,
    val level: AccessLevel,
)

/** The share dialog's model: what everyone signed in may do, and the people and groups with a grant. */
data class ShareState(
    val everyone: EveryoneAccess = EveryoneAccess.None,
    val entries: List<ShareEntry> = emptyList(),
)

/** One section of the notes list ("Today", "Previous 7 days", ...). */
data class NoteDaySection(
    val label: String,
    val notes: List<NoteSummary>,
)

/** The list's sort orders (`sort` of `GET /notes`). */
enum class NoteSort(
    val value: String,
    val label: String,
) {
    Updated("-updatedAt", "Last edited"),
    Created("-createdAt", "Created"),
    Title("title", "Title"),
}

/** Which notes the list shows (`ownership`). */
enum class NoteScope(
    val value: String,
    val label: String,
) {
    All("all", "All"),
    Mine("mine", "Created by me"),
    Shared("shared", "Shared with me"),
}

/** The AI help actions (`NoteAssistAction`) in the order the panel offers them. */
enum class AssistChoice(
    val action: NoteAssistAction,
    val label: String,
) {
    Improve(NoteAssistAction.Improve, "Improve writing"),
    FixGrammar(NoteAssistAction.FixGrammar, "Fix spelling and grammar"),
    Shorten(NoteAssistAction.Shorten, "Make shorter"),
    Expand(NoteAssistAction.Expand, "Make longer"),
    Summarize(NoteAssistAction.Summarize, "Summarise"),
    Continue(NoteAssistAction.Continue, "Continue writing"),
    Translate(NoteAssistAction.Translate, "Translate"),
    Custom(NoteAssistAction.Custom, "Custom instruction"),
}

/** Pure helpers of the notes feature (unit tested). */
object NotesLogic {
    /** How an empty title is shown (rule 2). */
    const val UNTITLED = "Untitled"

    /** `q` needs 2–200 characters after trimming. */
    const val MIN_QUERY = 2

    fun titleOf(title: String?): String = title?.trim().takeUnless { it.isNullOrEmpty() } ?: UNTITLED

    /** Whether [query] can be sent as `q` (shorter is a 400). */
    fun searchable(query: String): Boolean = query.trim().length >= MIN_QUERY

    fun canWrite(access: MyAccess): Boolean = access == MyAccess.Write || access == MyAccess.Owner

    fun isOwner(access: MyAccess): Boolean = access == MyAccess.Owner

    /** Notes grouped by when they were last edited (newest first within each group, as the server sorts). */
    fun groupByDay(
        notes: List<NoteSummary>,
        nowMs: Double = Date.now(),
    ): List<NoteDaySection> {
        val out = LinkedHashMap<String, MutableList<NoteSummary>>()
        for (n in notes) out.getOrPut(Format.dayBucket(Format.epochSeconds(n.updatedAt), nowMs)) { mutableListOf() } += n
        return out.map { (label, list) -> NoteDaySection(label, list) }
    }

    /** Append [more] to [rows], dropping ids already shown (a note edited between two pages moves up). */
    fun appendPage(
        rows: List<NoteSummary>,
        more: List<NoteSummary>,
    ): List<NoteSummary> {
        val seen = rows.mapTo(HashSet()) { it.id }
        return rows + more.filterNot { it.id in seen }
    }

    // ---- access ------------------------------------------------------------------------------------------------

    /** The note's access to the dialog's model; names come from each grant's read-only `principal`. */
    fun shareOf(access: AccessControl?): ShareState {
        if (access == null) return ShareState()
        val entries =
            access.grants.map { g ->
                val p = g.principal
                val name = p.string("name") ?: if (g.principalType == "group") "Unknown group" else "Unknown person"
                val sub =
                    if (g.principalType == "group") {
                        groupSub(p?.get("memberCount")?.let { (it as? JsonPrimitive)?.intOrNull })
                    } else {
                        p.string("email") ?: ""
                    }
                ShareEntry(g.principalType, g.principalId, name, sub, g.level)
            }
        return ShareState(access.everyone, entries)
    }

    /** The dialog's model to the `access` the server stores. */
    fun accessOf(state: ShareState): AccessControl =
        AccessControl(state.everyone, state.entries.map { AccessGrant(principalType = it.type, principalId = it.id, level = it.level) })

    /** Add [entry] (or change its level when the principal is already in the list). */
    fun withEntry(
        state: ShareState,
        entry: ShareEntry,
    ): ShareState {
        val i = state.entries.indexOfFirst { it.type == entry.type && it.id == entry.id }
        val entries = if (i >= 0) state.entries.toMutableList().also { it[i] = entry } else state.entries + entry
        return state.copy(entries = entries)
    }

    fun withoutEntry(
        state: ShareState,
        type: String,
        id: String,
    ): ShareState = state.copy(entries = state.entries.filterNot { it.type == type && it.id == id })

    /** A short summary for the editor's header and list rows: "Private", "Shared with 3", "Everyone can read". */
    fun accessSummary(
        everyone: EveryoneAccess,
        grants: Int?,
        shared: Boolean,
    ): String =
        when {
            everyone == EveryoneAccess.Write -> "Everyone can edit"
            everyone == EveryoneAccess.Read -> "Everyone can read"
            grants != null && grants > 0 -> if (grants == 1) "Shared with 1" else "Shared with $grants"
            shared -> "Shared"
            else -> "Private"
        }

    fun groupSub(members: Int?): String =
        when (members) {
            null -> "Group"
            1 -> "Group · 1 member"
            else -> "Group · $members members"
        }

    /**
     * Field problems of a refused access change (permissions.md §4.3: `access.everyone`, `access.grants[i]`, code
     * `not_allowed` or `not_found`), as messages by grant index; `-1` is `everyone`.
     */
    fun shareErrors(problem: ApiProblem): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        val grant = Regex("^access\\.grants\\[(\\d+)\\]")
        for (e in problem.errors) {
            val index =
                when {
                    e.field == "access.everyone" -> {
                        -1
                    }

                    else -> {
                        grant
                            .find(e.field)
                            ?.groupValues
                            ?.get(1)
                            ?.toIntOrNull() ?: continue
                    }
                }
            out[index] =
                when (e.code) {
                    "not_allowed" -> {
                        if (index <
                            0
                        ) {
                            "Your account can't share notes with everyone."
                        } else {
                            "Your account can't share with them."
                        }
                    }

                    "not_found" -> {
                        "This person or group no longer exists."
                    }

                    else -> {
                        e.message
                    }
                }
        }
        return out
    }

    // ---- live session ------------------------------------------------------------------------------------------

    /** The topic of a note on the realtime socket. */
    fun topic(noteId: String): String = "note:$noteId"

    /** What the save indicator shows. */
    fun saveState(
        gone: Boolean,
        canWrite: Boolean,
        joined: Boolean,
        /** Synced over HTTP while the socket can't be used. */
        httpSynced: Boolean,
        socketDown: Boolean,
        unsaved: Boolean,
        failed: Boolean,
        /** The browser says it is offline (`navigator.onLine`): changes wait here whatever the socket thinks. */
        browserOffline: Boolean = false,
    ): SaveState =
        when {
            gone -> {
                SaveState.Gone
            }

            browserOffline -> {
                SaveState.Offline
            }

            !canWrite -> {
                if (joined) {
                    SaveState.ReadOnly
                } else if (socketDown) {
                    SaveState.Offline
                } else {
                    SaveState.Connecting
                }
            }

            failed -> {
                SaveState.Failed
            }

            joined || httpSynced -> {
                if (unsaved) SaveState.Saving else SaveState.Saved
            }

            socketDown || unsaved -> {
                SaveState.Offline
            }

            else -> {
                SaveState.Connecting
            }
        }

    /** A `ref` for a sent update (1–64 visible ASCII characters, echoed in `yjs.saved` / `yjs.error`). */
    fun ref(n: Int): String = "c-$n"

    /** Cursor colours for people in a note (readable on the dark theme), picked by user id. */
    val cursorColors = listOf("#46c7dc", "#e0b04a", "#4cc38a", "#ef6b6b", "#b48cf2", "#f08fc0", "#6aa8f0", "#f0a060")

    fun colorFor(userId: String): String {
        var h = 0
        for (c in userId) h = (h * 31 + c.code) and 0x7fffffff
        return cursorColors[h % cursorColors.size]
    }

    /** The people in a note from awareness states: one per user (several tabs show once), sorted by name. */
    fun peersOf(
        states: List<NotePeer>,
        ownClientId: Double,
    ): List<NotePeer> =
        states
            .filter { it.clientId != ownClientId }
            .distinctBy { it.userId.ifEmpty { "c${it.clientId}" } }
            .sortedBy { it.name.lowercase() }

    /** Names of users who left: in [before] but with no client left in [after]. */
    fun leftNames(
        before: List<NotePeer>,
        after: List<NotePeer>,
    ): List<String> {
        val still = after.mapTo(HashSet()) { it.userId }
        return before.filter { it.userId !in still }.map { it.name }
    }

    // ---- bytes -------------------------------------------------------------------------------------------------

    /** Standard base64 with padding (RFC 4648 §4): every Yjs payload in socket frames. */
    fun toBase64(bytes: ByteArray): String = Base64.Default.encode(bytes)

    fun fromBase64(text: String): ByteArray = Base64.Default.decode(text)

    /** base64url without padding: the `stateVector` query parameter. */
    fun toBase64Url(bytes: ByteArray): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)

    /** The empty Yjs update (`0x00 0x00`: no structs, no deletes), `AAA=` in base64. */
    fun isEmptyUpdate(bytes: ByteArray): Boolean = bytes.size == 2 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte()

    // ---- AI help -----------------------------------------------------------------------------------------------

    /** Why the AI help request can't be sent yet, or null. */
    fun assistProblem(
        choice: AssistChoice,
        instruction: String,
        language: String,
    ): String? =
        when {
            choice == AssistChoice.Custom && instruction.isBlank() -> "Say what the model should do."
            choice == AssistChoice.Translate && language.isBlank() -> "Name the language to translate into."
            else -> null
        }

    /**
     * The request body: `language` only with `translate` (anything else is refused), `instruction` trimmed or left
     * out, `selection` left out when empty (the whole note), the model left to the server when null.
     */
    fun assistRequest(
        choice: AssistChoice,
        selection: String,
        instruction: String,
        language: String,
        modelId: String?,
    ): NoteAssistRequest =
        NoteAssistRequest(
            action = choice.action,
            instruction = instruction.trim().takeIf { it.isNotEmpty() }?.take(2000),
            selection = selection.takeIf { it.isNotEmpty() }?.take(20000),
            language = if (choice == AssistChoice.Translate) language.trim().take(64) else null,
            modelId = modelId,
        )

    /** Where an accepted suggestion goes: replace the range, or insert after it (`continue`, "Insert below"). */
    fun insertion(
        suggestion: String,
        textBefore: String,
        continuing: Boolean,
    ): String =
        when {
            continuing || textBefore.isEmpty() -> suggestion
            textBefore.endsWith("\n\n") -> suggestion
            textBefore.endsWith("\n") -> "\n" + suggestion
            else -> "\n\n" + suggestion
        }

    // ---- files -------------------------------------------------------------------------------------------------

    /** The Markdown for an uploaded file (rule 24): an image, or a link for anything else. */
    fun fileMarkdown(
        name: String,
        fileId: String,
        mediaType: String,
    ): String {
        val url = "/api/v1/files/$fileId/content"
        val label =
            name
                .replace(Regex("[\\[\\]]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifEmpty { "file" }
        return if (mediaType.startsWith("image/")) "![$label]($url)" else "[$label]($url)"
    }

    /** A download name when the server sends none: the title with characters file systems reject replaced. */
    fun fileName(title: String): String =
        titleOf(title)
            .replace(Regex("[^\\p{L}\\p{N} _-]+"), "_")
            .take(100) + ".md"

    private fun JsonObject?.string(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
}

/** Someone else with the note open (from their awareness state). */
data class NotePeer(
    /** Yjs client ids are unsigned 32-bit: kept as a JS number (an Int would wrap). */
    val clientId: Double,
    val userId: String,
    val name: String,
    val color: String,
)

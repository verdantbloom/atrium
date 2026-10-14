package atrium.features.memoriesvoice

import atrium.core.server.Memory
import atrium.core.server.MemoryKind
import atrium.core.server.MemorySource
import atrium.core.server.MemoryStatsGroupsItem

/** The list's filters (features/memories.md rule 6); every filter is applied by the server. */
data class MemoryFilter(
    val query: String = "",
    val kind: MemoryKind? = null,
    val source: MemorySource? = null,
    val group: String? = null,
    /** `-createdAt` (newest) or `-updatedAt` (recently edited). */
    val sort: String = "-createdAt",
) {
    /** The `q` sent: 2–200 characters, else none (one letter would be a 400). */
    val q: String? get() = query.trim().takeIf { it.length in 2..200 }

    val narrowed: Boolean get() = q != null || kind != null || source != null || group != null

    /** A search of one character: say why nothing is searched yet. */
    val tooShort: Boolean get() = query.trim().length == 1
}

object MemoryLogic {
    const val MAX_CONTENT = 2000
    const val MAX_GROUP = 200
    const val MAX_SEGMENTS = 10
    const val MAX_SEGMENT = 50

    fun kindLabel(kind: MemoryKind): String = if (kind == MemoryKind.AboutYou) "About you" else "Context"

    /** A group as the server stores it: segments trimmed, outer slashes dropped (rule 3). Null = no group. */
    fun tidyGroup(group: String): String? =
        group
            .trim()
            .trim('/')
            .split('/')
            .joinToString("/") { it.trim() }
            .takeIf { it.isNotEmpty() }

    /** What is wrong with a group before it is sent, or null (the server checks the same, `422` on `group`). */
    fun groupProblem(group: String): String? {
        val g = tidyGroup(group) ?: return null
        val parts = g.split('/')
        return when {
            parts.any { it.isEmpty() } -> "A group can't have empty parts (like a//b)."
            parts.size > MAX_SEGMENTS -> "Use at most $MAX_SEGMENTS levels."
            parts.any { it.length > MAX_SEGMENT } -> "Each part can have at most $MAX_SEGMENT characters."
            g.length > MAX_GROUP -> "Use at most $MAX_GROUP characters."
            else -> null
        }
    }

    /** What is wrong with the content, or null. */
    fun contentProblem(content: String): String? {
        val c = content.trim()
        return when {
            c.isEmpty() -> "Write what should be remembered."
            c.length > MAX_CONTENT -> "Use at most $MAX_CONTENT characters (now ${c.length})."
            else -> null
        }
    }

    /**
     * The groups to filter by: every group in use and the groups above them (`work` for `work/projects`, which matches
     * both, rule 6), sorted, with the number of memories at or below each.
     */
    fun groupOptions(groups: List<MemoryStatsGroupsItem>): List<Pair<String, Int>> {
        val counts = linkedMapOf<String, Int>()
        for (g in groups) {
            val parts = g.group.split('/')
            for (i in 1..parts.size) {
                val prefix = parts.take(i).joinToString("/")
                counts[prefix] = (counts[prefix] ?: 0) + g.count
            }
        }
        return counts.entries.sortedBy { it.key.lowercase() }.map { it.key to it.value }
    }

    /** `matchedBy` of `POST /memories/query` in words. */
    fun matchedLabel(matchedBy: String): String =
        when (matchedBy) {
            "always" -> "Always included"
            "similarity" -> "Related"
            "keyword" -> "Shares words"
            "recent" -> "Recent"
            else -> matchedBy
        }

    /** A model wrote it, in a chat that still exists. */
    fun sourceChat(m: Memory): String? = m.sourceChatId?.takeIf { m.source == MemorySource.Model }
}

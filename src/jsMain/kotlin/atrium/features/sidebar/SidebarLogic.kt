package atrium.features.sidebar

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.ChatSearchSnippetHighlightsItem
import atrium.core.server.ChatSummary
import atrium.core.server.ChatUsageSummary
import atrium.core.server.Project
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.js.Date

/** How chat lists are ordered: the server's `sort` values (`GET /chats?sort=`). */
enum class ChatSort(
    val id: String,
    val label: String,
    val server: String,
) {
    Updated("updated", "Last updated", "-updatedAt"),
    Created("created", "Date created", "-createdAt"),
    Title("title", "Title", "title"),
    ;

    /** The time (epoch seconds) the time groups use (none for [Title]). */
    fun timeOf(c: ChatSummary): Long = Format.epochSeconds(if (this == Created) c.createdAt else c.updatedAt)

    companion object {
        fun parse(id: String?): ChatSort = entries.firstOrNull { it.id == id } ?: Updated
    }
}

/** A run of chats under one heading ("Today", "Previous 7 days", "March", "2024"); [label] is empty for no heading. */
data class ChatGroup(
    val label: String,
    val chats: List<ChatSummary>,
)

/** A project and its subprojects, ready to draw; [depth] 0 for a top-level project (indentation). */
data class ProjectNode(
    val project: Project,
    val children: List<ProjectNode>,
    val depth: Int,
)

/** A piece of a search snippet: plain text or a matched range. */
data class SnippetRun(
    val text: String,
    val match: Boolean,
)

/** Pure list logic of the sidebar (unit-tested). */
object SidebarLogic {
    /** Projects nest at most this deep (features/projects.md Rule 3). */
    const val MAX_DEPTH = 8

    /** Search needs 2–200 characters (`q`, features/chats.md Rule 12). */
    const val MIN_QUERY = 2
    const val MAX_QUERY = 200

    /** The title to show: untitled chats are "New chat". */
    fun titleOf(title: String?): String = title?.trim()?.ifEmpty { null } ?: "New chat"

    /**
     * A chat's usage for its row (`usageSummary`, features/context-usage.md rule 6): the cost when the server sends one
     * ("~" when some calls had no price), else the tokens; null for a chat that used nothing yet.
     */
    fun usageText(u: ChatUsageSummary): String? {
        val cost = u.costMicros
        return when {
            cost != null -> "${if (u.costComplete) "" else "~"}${Format.cost(cost.toLong(), u.currency)}"
            u.totalTokens > 0 -> "${Format.count(u.totalTokens.toLong())} tokens"
            else -> null
        }
    }

    /** Search results, most expensive first (then most tokens; chats without a cost after those with one). */
    fun byCost(chats: List<ChatSummary>): List<ChatSummary> =
        chats.sortedWith(
            compareByDescending<ChatSummary> { it.usageSummary.costMicros ?: -1 }.thenByDescending { it.usageSummary.totalTokens },
        )

    /** Append a page, dropping rows already listed (a chat that moved between pages while paging). */
    fun merge(
        existing: List<ChatSummary>,
        page: List<ChatSummary>,
    ): List<ChatSummary> {
        val seen = existing.mapTo(HashSet()) { it.id }
        return existing + page.filter { seen.add(it.id) }
    }

    /**
     * Time groups: consecutive rows with the same [Format.dayBucket] of their sort time. Title order has no time
     * groups (one group without a heading).
     */
    fun group(
        chats: List<ChatSummary>,
        sort: ChatSort,
        nowMs: Double = Date.now(),
    ): List<ChatGroup> {
        if (chats.isEmpty()) return emptyList()
        if (sort == ChatSort.Title) return listOf(ChatGroup("", chats))
        val out = mutableListOf<ChatGroup>()
        var label: String? = null
        var run = mutableListOf<ChatSummary>()
        for (c in chats) {
            val b = Format.dayBucket(sort.timeOf(c), nowMs)
            if (b != label) {
                if (label != null) out += ChatGroup(label, run)
                label = b
                run = mutableListOf()
            }
            run += c
        }
        if (label != null) out += ChatGroup(label, run)
        return out
    }

    // ---- where a chat is listed (features/chats.md Rule 8) ----------------------------------------------------

    fun inPinned(c: ChatSummary): Boolean = !c.archived && c.pinned

    /** The Chats section: neither pinned nor in a project (in no project only while projects are on). */
    fun inChats(
        c: ChatSummary,
        projectsOn: Boolean = true,
    ): Boolean = !c.archived && !c.pinned && (c.projectId == null || !projectsOn)

    /** A project's list: directly in it, pinned or not. */
    fun inProject(
        c: ChatSummary,
        projectId: String,
    ): Boolean = !c.archived && c.projectId == projectId

    // ---- realtime (`chat.updated`) ------------------------------------------------------------------------------

    /** Fields of `changes` that move a chat between sections or out of every list. */
    private val placement = setOf("pinned", "archived", "archivedAt", "projectId")

    /**
     * Whether a `chat.updated` can be applied in place, or moves the chat between sections or in the [sort] order
     * (then the lists are read again).
     */
    fun movesRows(
        changes: JsonObject,
        updatedAt: String?,
        before: ChatSummary?,
        sort: ChatSort,
    ): Boolean {
        if (changes.keys.any { it in placement }) return true
        if (sort == ChatSort.Title && "title" in changes) return true
        if (sort == ChatSort.Updated && updatedAt != null && before != null && updatedAt != before.updatedAt) return true
        return false
    }

    /** The summary after a `chat.updated` (`changes` holds the new values of the changed fields). */
    fun applyChanges(
        c: ChatSummary,
        changes: JsonObject,
        updatedAt: String?,
    ): ChatSummary {
        fun str(key: String): String? = (changes[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

        fun bool(key: String): Boolean? = (changes[key] as? JsonPrimitive)?.booleanOrNull

        var out = c
        if ("title" in changes) out = out.copy(title = str("title"))
        bool("pinned")?.let { out = out.copy(pinned = it) }
        bool("archived")?.let { out = out.copy(archived = it) }
        if ("archivedAt" in changes) out = out.copy(archivedAt = str("archivedAt"))
        if ("projectId" in changes) out = out.copy(projectId = str("projectId"))
        (changes["tags"] as? JsonArray)?.let { arr ->
            out = out.copy(tags = arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
        }
        (changes["messageCount"] as? JsonPrimitive)?.intOrNull?.let { out = out.copy(messageCount = it) }
        if ("lastMessageAt" in changes) out = out.copy(lastMessageAt = str("lastMessageAt"))
        if ("lastReadAt" in changes) out = out.copy(lastReadAt = str("lastReadAt"))
        if (updatedAt != null) out = out.copy(updatedAt = updatedAt)
        if ("lastReadAt" in changes || updatedAt != null) out = out.copy(unread = unread(out.lastReadAt, out.updatedAt))
        return out
    }

    /** Rule 4: unread when never read or read before the last change of the conversation. */
    fun unread(
        lastReadAt: String?,
        updatedAt: String,
    ): Boolean {
        if (lastReadAt == null) return true
        val read = Date.parse(lastReadAt)
        val changed = Date.parse(updatedAt)
        return !read.isNaN() && !changed.isNaN() && read < changed
    }

    // ---- projects -------------------------------------------------------------------------------------------------

    /**
     * The project tree: top-level projects (no parent, or a parent that isn't listed) with their subprojects, each
     * level sorted by name. A parent loop can't hang it: every project is placed once.
     */
    fun tree(projects: List<Project>): List<ProjectNode> {
        val ids = projects.mapTo(HashSet()) { it.id }
        val byParent = projects.groupBy { it.parentId?.takeIf { p -> p in ids } }
        val placed = HashSet<String>()

        fun build(
            parent: String?,
            depth: Int,
        ): List<ProjectNode> =
            byParent[parent]
                .orEmpty()
                .sortedWith(compareBy<Project> { it.name.lowercase() }.thenBy { it.id })
                .filter { placed.add(it.id) }
                .map { ProjectNode(it, build(it.id, depth + 1), depth) }

        val roots = build(null, 0)
        return roots + projects.filter { it.id !in placed }.map { ProjectNode(it, emptyList(), 0) }
    }

    /** [id] and every project below it. */
    fun subtree(
        projects: List<Project>,
        id: String,
    ): Set<String> {
        val children = projects.groupBy { it.parentId }
        val out = LinkedHashSet<String>()
        val queue = ArrayDeque(listOf(id))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            if (!out.add(next)) continue
            children[next].orEmpty().forEach { queue.add(it.id) }
        }
        return out
    }

    /** Levels of [id]'s subtree (1 for a project without subprojects). */
    fun height(
        projects: List<Project>,
        id: String,
    ): Int {
        val children = projects.groupBy { it.parentId }
        val seen = HashSet<String>()

        fun h(p: String): Int = if (!seen.add(p)) 0 else 1 + (children[p].orEmpty().maxOfOrNull { h(it.id) } ?: 0)
        return h(id)
    }

    /** Depth (1 = top level) of a project, from its parents (not trusting a stale `depth`). */
    fun depthOf(
        projects: List<Project>,
        id: String,
    ): Int {
        val byId = projects.associateBy { it.id }
        var d = 0
        val seen = HashSet<String>()
        var cur = byId[id]
        while (cur != null && seen.add(cur.id)) {
            d++
            cur = cur.parentId?.let { byId[it] }
        }
        return d
    }

    /**
     * Can project [id] move under [parentId] (null: top level)? Not into itself or below itself, not a no-op, and not
     * deeper than [MAX_DEPTH] levels for any of its subprojects.
     */
    fun canNest(
        projects: List<Project>,
        id: String,
        parentId: String?,
    ): Boolean {
        val p = projects.firstOrNull { it.id == id } ?: return false
        if (p.parentId == parentId) return false
        if (parentId == null) return true
        if (parentId in subtree(projects, id)) return false
        return depthOf(projects, parentId) + height(projects, id) <= MAX_DEPTH
    }

    /** Can a subproject be created under [parentId]? */
    fun canAddUnder(
        projects: List<Project>,
        parentId: String,
    ): Boolean = depthOf(projects, parentId) < MAX_DEPTH

    /** "Work / Clients / Acme": the project's path for menus and dialogs. */
    fun path(
        projects: List<Project>,
        id: String,
    ): String {
        val byId = projects.associateBy { it.id }
        val names = mutableListOf<String>()
        val seen = HashSet<String>()
        var cur = byId[id]
        while (cur != null && seen.add(cur.id)) {
            names.add(0, cur.name)
            cur = cur.parentId?.let { byId[it] }
        }
        return names.joinToString(" / ")
    }

    // ---- search and tags ------------------------------------------------------------------------------------------

    /** Whether [q] can be sent as `q` (2–200 characters after trimming). */
    fun searchable(q: String): Boolean = q.trim().length in MIN_QUERY..MAX_QUERY

    /**
     * The `archived` parameter to send with a search: none when [q] has its own `archived:` operator (both at once is
     * `400 invalid_query`), else `false` (the sidebar lists chats that are not archived).
     */
    fun archivedParam(q: String): String? = if (Regex("(^|\\s)archived:", RegexOption.IGNORE_CASE).containsMatchIn(q)) null else "false"

    /** The `tag:` operator for a tag name (quoted when it has spaces or quotes). */
    fun tagFilter(name: String): String =
        if (name.any { it.isWhitespace() || it == '"' || it == ':' }) "tag:\"${name.replace("\"", "")}\"" else "tag:$name"

    /** Rule 9: trimmed, runs of white space collapsed. */
    fun normalizeTag(name: String): String = name.trim().replace(Regex("\\s+"), " ")

    /** Add [name] to [tags] unless a tag with the same key (lower case) is there; blanks are ignored. */
    fun addTag(
        tags: List<String>,
        name: String,
    ): List<String> {
        val n = normalizeTag(name)
        if (n.isEmpty() || tags.any { it.lowercase() == n.lowercase() }) return tags
        return tags + n
    }

    /** The snippet split into plain and matched runs (`highlights` are UTF-16 ranges; bad ranges are ignored). */
    fun snippetRuns(
        text: String,
        highlights: List<ChatSearchSnippetHighlightsItem>,
    ): List<SnippetRun> {
        val out = mutableListOf<SnippetRun>()
        var at = 0
        for (h in highlights.sortedBy { it.start }) {
            val start = h.start.coerceIn(at, text.length)
            val end = (h.start + h.length).coerceIn(start, text.length)
            if (end <= start) continue
            if (start > at) out += SnippetRun(text.substring(at, start), false)
            out += SnippetRun(text.substring(start, end), true)
            at = end
        }
        if (at < text.length) out += SnippetRun(text.substring(at), false)
        return out
    }

    // ---- problems -------------------------------------------------------------------------------------------------

    /** Display text for a failed sidebar call, in our words for the problem codes of chats and projects. */
    fun problemText(e: ApiProblem): String =
        when (e.code) {
            "projects.name_taken" -> {
                "A project with that name already exists here."
            }

            "projects.too_deep" -> {
                "Projects can be nested at most $MAX_DEPTH levels deep."
            }

            "projects.cycle" -> {
                "A project can't go inside itself or one of its subprojects."
            }

            "projects.limit_reached" -> {
                "You have reached the limit of 1,000 projects."
            }

            "chats.too_many_tags" -> {
                "You have reached the limit of 1,000 tags."
            }

            "chats.run_in_progress" -> {
                "A reply is still being written. Stop it first."
            }

            "feature_disabled" -> {
                "This is turned off on this server."
            }

            "permission_denied" -> {
                "You don't have permission to do that."
            }

            else -> {
                when {
                    e.isNetwork -> e.text
                    e.isNotFound -> "That item no longer exists."
                    e.errors.isNotEmpty() -> e.errors.first().message
                    else -> e.text
                }
            }
        }
}

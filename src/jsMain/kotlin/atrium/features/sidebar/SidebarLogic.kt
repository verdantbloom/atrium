package atrium.features.sidebar

import atrium.core.api.ChatListItem
import atrium.core.api.FolderListItem
import atrium.core.format.Format
import kotlin.js.Date

/**
 * How chat lists are ordered. The server orders by `updated_at` or `title` only, so [Created] loads every page and
 * sorts here ([clientSorted]); the archived list orders by any column ([archivedKey]).
 */
enum class ChatSort(
    val id: String,
    val label: String,
    val serverKey: String,
    val serverDir: String,
    val archivedKey: String,
) {
    Updated("updated", "Last updated", "updated_at", "desc", "updated_at"),
    Created("created", "Date created", "updated_at", "desc", "created_at"),
    Title("title", "Title", "title", "asc", "title"),
    ;

    val clientSorted: Boolean get() = this == Created

    /** The timestamp the time groups use (none for [Title]). */
    fun timeOf(c: ChatListItem): Long = if (this == Created) c.createdAt else c.updatedAt

    companion object {
        fun parse(id: String?): ChatSort = entries.firstOrNull { it.id == id } ?: Updated
    }
}

/** A run of chats under one heading ("Today", "Previous 7 days", "March", "2024"); [label] is empty for no heading. */
data class ChatGroup(
    val label: String,
    val chats: List<ChatListItem>,
)

/** A project and its subprojects, ready to draw. */
data class FolderNode(
    val folder: FolderListItem,
    val children: List<FolderNode>,
    val depth: Int,
)

/** Pure list logic of the sidebar (unit-tested). */
object SidebarLogic {
    /** Append a page, dropping rows already listed (a chat that moved between pages while paging). */
    fun merge(
        existing: List<ChatListItem>,
        page: List<ChatListItem>,
    ): List<ChatListItem> {
        val seen = existing.mapTo(HashSet()) { it.id }
        return existing + page.filter { seen.add(it.id) }
    }

    /** Order rows for [sort]: the server's order is kept, except for the sorts the server can't do. */
    fun order(
        chats: List<ChatListItem>,
        sort: ChatSort,
    ): List<ChatListItem> =
        if (sort.clientSorted) {
            chats.sortedWith(compareByDescending<ChatListItem> { it.createdAt }.thenBy { it.id })
        } else {
            chats
        }

    /**
     * Time groups for the sessions list: consecutive rows with the same [Format.dayBucket] of their sort time. Title
     * order has no time groups (one group without a heading).
     */
    fun group(
        chats: List<ChatListItem>,
        sort: ChatSort,
        nowMs: Double = Date.now(),
    ): List<ChatGroup> {
        if (chats.isEmpty()) return emptyList()
        if (sort == ChatSort.Title) return listOf(ChatGroup("", chats))
        val out = mutableListOf<ChatGroup>()
        var label: String? = null
        var run = mutableListOf<ChatListItem>()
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

    /**
     * The project tree: top-level projects (no parent, or a parent that isn't listed) with their subprojects, each
     * level sorted by name. A parent loop can't hang it: every project is placed once.
     */
    fun tree(folders: List<FolderListItem>): List<FolderNode> {
        val ids = folders.mapTo(HashSet()) { it.id }
        val byParent = folders.groupBy { it.parentId?.takeIf { p -> p in ids } }
        val placed = HashSet<String>()

        fun build(
            parent: String?,
            depth: Int,
        ): List<FolderNode> =
            byParent[parent]
                .orEmpty()
                .sortedWith(compareBy<FolderListItem> { it.name.lowercase() }.thenBy { it.id })
                .filter { placed.add(it.id) }
                .map { FolderNode(it, build(it.id, depth + 1), depth) }

        val roots = build(null, 0)
        // Projects caught in a parent loop never hang off a root; show them at the top level.
        return roots + folders.filter { it.id !in placed }.map { FolderNode(it, emptyList(), 0) }
    }

    /** [id] and every project below it. */
    fun subtree(
        folders: List<FolderListItem>,
        id: String,
    ): Set<String> {
        val children = folders.groupBy { it.parentId }
        val out = LinkedHashSet<String>()
        val queue = ArrayDeque(listOf(id))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            if (!out.add(next)) continue
            children[next].orEmpty().forEach { queue.add(it.id) }
        }
        return out
    }

    /** Can project [id] move under [parentId] (null: top level)? Not into itself or below itself, and not a no-op. */
    fun canNest(
        folders: List<FolderListItem>,
        id: String,
        parentId: String?,
    ): Boolean {
        val folder = folders.firstOrNull { it.id == id } ?: return false
        if (folder.parentId == parentId) return false
        return parentId == null || parentId !in subtree(folders, id)
    }

    /** "Work / Clients / Acme": the project's path for menus and dialogs. */
    fun path(
        folders: List<FolderListItem>,
        id: String,
    ): String {
        val byId = folders.associateBy { it.id }
        val names = mutableListOf<String>()
        val seen = HashSet<String>()
        var cur = byId[id]
        while (cur != null && seen.add(cur.id)) {
            names.add(0, cur.name)
            cur = cur.parentId?.let { byId[it] }
        }
        return names.joinToString(" / ")
    }

    /** Remove a chat from a list (after it moved, was archived or deleted). */
    fun without(
        chats: List<ChatListItem>?,
        id: String,
    ): List<ChatListItem>? = chats?.filterNot { it.id == id }

    /** Replace a chat's title in a list. */
    fun retitled(
        chats: List<ChatListItem>?,
        id: String,
        title: String,
    ): List<ChatListItem>? = chats?.map { if (it.id == id) it.copy(title = title) else it }
}

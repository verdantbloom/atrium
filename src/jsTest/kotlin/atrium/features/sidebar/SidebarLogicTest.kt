package atrium.features.sidebar

import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.ChatListItem
import atrium.core.api.FolderListItem
import kotlinx.serialization.builtins.ListSerializer
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun chat(
    id: String,
    updated: Long,
    created: Long = updated,
    title: String = id,
) = ChatListItem(id = id, title = title, updatedAt = updated, createdAt = created)

private fun folder(
    id: String,
    name: String,
    parent: String? = null,
) = FolderListItem(id = id, name = name, parentId = parent)

class SidebarLogicTest {
    // Noon, so "hours ago" stays on the same calendar day.
    private val now = Date(2026, 9, 12, 12, 0, 0).getTime()
    private val nowS = (now / 1000).toLong()

    private fun daysAgo(d: Int) = nowS - d * 86_400L

    @Test
    fun mergeDropsRowsAlreadyListed() {
        val merged = SidebarLogic.merge(listOf(chat("a", 3), chat("b", 2)), listOf(chat("b", 2), chat("c", 1)))
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }

    @Test
    fun serverOrderIsKeptExceptForCreated() {
        val rows = listOf(chat("a", 30, created = 1), chat("b", 20, created = 25), chat("c", 10, created = 5))
        assertEquals(listOf("a", "b", "c"), SidebarLogic.order(rows, ChatSort.Updated).map { it.id })
        assertEquals(listOf("a", "b", "c"), SidebarLogic.order(rows, ChatSort.Title).map { it.id })
        assertEquals(listOf("b", "c", "a"), SidebarLogic.order(rows, ChatSort.Created).map { it.id })
    }

    @Test
    fun createdOrderWithRealTimestamps() {
        val rows =
            listOf(
                chat("001", 1791830314, created = 1791830214),
                chat("002", 1791828694, created = 1791828594),
                chat("003", 1791823294, created = 1787503294),
                chat("004", 1791736894, created = 1791736794),
            )
        assertEquals(listOf("001", "002", "004", "003"), SidebarLogic.order(rows, ChatSort.Created).map { it.id })
    }

    @Test
    fun timeGroupsInOrder() {
        val rows =
            listOf(
                chat("t1", nowS - 60),
                chat("t2", nowS - 3600),
                chat("y", daysAgo(1)),
                chat("w", daysAgo(4)),
                chat("m", daysAgo(20)),
                chat("old", daysAgo(400)),
            )
        val groups = SidebarLogic.group(rows, ChatSort.Updated, now)
        assertEquals(listOf("Today", "Yesterday", "Previous 7 days", "Previous 30 days", "2025"), groups.map { it.label })
        assertEquals(listOf("t1", "t2"), groups[0].chats.map { it.id })
    }

    @Test
    fun createdGroupsUseCreationTime() {
        val rows = listOf(chat("a", nowS, created = daysAgo(1)))
        assertEquals(listOf("Yesterday"), SidebarLogic.group(rows, ChatSort.Created, now).map { it.label })
        assertEquals(listOf("Today"), SidebarLogic.group(rows, ChatSort.Updated, now).map { it.label })
    }

    @Test
    fun titleOrderHasNoTimeGroups() {
        val groups = SidebarLogic.group(listOf(chat("a", nowS), chat("b", daysAgo(90))), ChatSort.Title, now)
        assertEquals(1, groups.size)
        assertEquals("", groups[0].label)
        assertTrue(SidebarLogic.group(emptyList(), ChatSort.Updated, now).isEmpty())
    }

    @Test
    fun treeNestsAndSortsByName() {
        val folders = listOf(folder("w", "work"), folder("c", "Clients", "w"), folder("a", "Archive"), folder("x", "acme", "c"))
        val tree = SidebarLogic.tree(folders)
        assertEquals(listOf("Archive", "work"), tree.map { it.folder.name })
        val work = tree[1]
        assertEquals(listOf("Clients"), work.children.map { it.folder.name })
        assertEquals(2, work.children[0].children[0].depth)
    }

    @Test
    fun treeSurvivesMissingParentsAndLoops() {
        val folders = listOf(folder("a", "A", "missing"), folder("b", "B", "c"), folder("c", "C", "b"))
        val tree = SidebarLogic.tree(folders)
        assertEquals(setOf("A", "B", "C"), tree.map { it.folder.name }.toSet())
    }

    @Test
    fun nestingRules() {
        val folders = listOf(folder("w", "Work"), folder("c", "Clients", "w"), folder("x", "Acme", "c"), folder("h", "Home"))
        assertEquals(setOf("w", "c", "x"), SidebarLogic.subtree(folders, "w"))
        assertFalse(SidebarLogic.canNest(folders, "w", "x"), "into its own subproject")
        assertFalse(SidebarLogic.canNest(folders, "w", "w"), "into itself")
        assertFalse(SidebarLogic.canNest(folders, "c", "w"), "already there")
        assertFalse(SidebarLogic.canNest(folders, "w", null), "already top level")
        assertTrue(SidebarLogic.canNest(folders, "c", null))
        assertTrue(SidebarLogic.canNest(folders, "h", "x"))
        assertEquals("Work / Clients / Acme", SidebarLogic.path(folders, "x"))
    }

    @Test
    fun listEdits() {
        val rows = listOf(chat("a", 1, title = "One"), chat("b", 2, title = "Two"))
        assertEquals(listOf("b"), SidebarLogic.without(rows, "a")?.map { it.id })
        assertEquals(listOf("New", "Two"), SidebarLogic.retitled(rows, "a", "New")?.map { it.title })
    }

    @Test
    fun sortIdsRoundTrip() {
        for (s in ChatSort.entries) assertEquals(s, ChatSort.parse(s.id))
        assertEquals(ChatSort.Updated, ChatSort.parse(null))
        assertEquals(ChatSort.Updated, ChatSort.parse("bogus"))
        assertEquals("created_at", ChatSort.Created.archivedKey)
        assertEquals("title", ChatSort.Title.serverKey)
        assertEquals("asc", ChatSort.Title.serverDir)
    }

    @Test
    fun errorsInOurWords() {
        assertEquals("A project with that name already exists here.", friendlyError(ApiError(400, "[ERROR: Folder already exists]")))
        assertEquals(
            "A project can't go inside itself or one of its subprojects.",
            friendlyError(ApiError(400, "[ERROR: Cannot move a folder into itself or one of its subfolders]")),
        )
        assertEquals("That item no longer exists.", friendlyError(ApiError(401, "Something went wrong :/")))
        assertEquals("Odd", friendlyError(ApiError(500, "[ERROR: Odd]")))
    }

    /** contract/fixtures/chats/list.json, folders/crud.json: the list rows decode. */
    @Test
    fun fixtureRowsDecode() {
        val chats =
            ApiJson.decodeFromString(
                ListSerializer(ChatListItem.serializer()),
                """[{"id": "c0000000-0000-0000-0000-000000000061", "title": "Chat 61", "updated_at": 1700000610,
                "created_at": 1700000610, "last_read_at": null, "snippet": null, "active": false, "archived": false}]""",
            )
        assertEquals(1700000610L, chats[0].createdAt)
        assertFalse(chats[0].unread)
        val folders =
            ApiJson.decodeFromString(
                ListSerializer(FolderListItem.serializer()),
                """[{"id": "f1", "name": "Work", "meta": null, "parent_id": null, "is_expanded": true, "unread_count": 0,
                "created_at": 1700002000, "updated_at": 1700002001},
                {"id": "f2", "name": "Renamed", "meta": {"icon": "star"}, "parent_id": "f3", "is_expanded": false,
                "unread_count": 0, "created_at": 1700002100, "updated_at": 1700002101}]""",
            )
        assertTrue(folders[0].isExpanded)
        assertEquals("f3", folders[1].parentId)
    }
}

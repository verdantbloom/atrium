package atrium.features.sidebar

import atrium.core.server.ApiProblem
import atrium.core.server.ChatPage
import atrium.core.server.ChatSearchSnippetHighlightsItem
import atrium.core.server.FieldError
import atrium.core.server.ServerJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SidebarLogicTest {
    // Noon, so "hours ago" stays on the same calendar day.
    private val now = Date(2026, 9, 12, 12, 0, 0).getTime()
    private val nowS = (now / 1000).toLong()

    private fun daysAgo(d: Int) = nowS - d * 86_400L

    @Test
    fun mergeDropsRowsAlreadyListed() {
        val merged = SidebarLogic.merge(listOf(summary("a"), summary("b")), listOf(summary("b"), summary("c")))
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
    }

    @Test
    fun sortsAreTheServerValues() {
        assertEquals(listOf("-updatedAt", "-createdAt", "title"), ChatSort.entries.map { it.server })
        assertEquals(ChatSort.Created, ChatSort.parse("created"))
        assertEquals(ChatSort.Updated, ChatSort.parse("bogus"))
        assertEquals(ChatSort.Updated, ChatSort.parse(null))
    }

    @Test
    fun timeGroupsFollowTheSortTime() {
        val rows =
            listOf(
                summary("a", updated = nowS - 60),
                summary("b", updated = nowS - 3600),
                summary("c", updated = daysAgo(1)),
                summary("d", updated = daysAgo(3)),
                summary("e", updated = daysAgo(20)),
            )
        val groups = SidebarLogic.group(rows, ChatSort.Updated, now)
        assertEquals(listOf("Today", "Yesterday", "Previous 7 days", "Previous 30 days"), groups.map { it.label })
        assertEquals(listOf("a", "b"), groups[0].chats.map { it.id })
        // Created order groups by creation time.
        val created = SidebarLogic.group(listOf(summary("x", updated = nowS, created = daysAgo(2))), ChatSort.Created, now)
        assertEquals("Previous 7 days", created.single().label)
        // Title order: one group without a heading.
        assertEquals(listOf(""), SidebarLogic.group(rows, ChatSort.Title, now).map { it.label })
        assertTrue(SidebarLogic.group(emptyList(), ChatSort.Updated, now).isEmpty())
    }

    @Test
    fun sectionsFollowRule8() {
        val pinnedInProject = summary("p", pinned = true, projectId = "x")
        assertTrue(SidebarLogic.inPinned(pinnedInProject))
        assertTrue(SidebarLogic.inProject(pinnedInProject, "x"))
        assertFalse(SidebarLogic.inChats(pinnedInProject))
        assertTrue(SidebarLogic.inChats(summary("c")))
        val archived = summary("a", archived = true, pinned = true)
        assertFalse(SidebarLogic.inPinned(archived))
        assertFalse(SidebarLogic.inChats(summary("a", archived = true)))
    }

    @Test
    fun chatUpdatedIsAppliedInPlace() {
        val c = summary("a", updated = 100, lastRead = 100, tags = listOf("x"))
        val changes =
            JsonObject(
                mapOf(
                    "title" to JsonPrimitive("Trip"),
                    "tags" to JsonArray(listOf(JsonPrimitive("Work"), JsonPrimitive("Home"))),
                    "messageCount" to JsonPrimitive(4),
                ),
            )
        val next = SidebarLogic.applyChanges(c, changes, null)
        assertEquals("Trip", next.title)
        assertEquals(listOf("Work", "Home"), next.tags)
        assertEquals(4, next.messageCount)
        assertFalse(next.unread)
        // A null title makes it untitled; a later updatedAt makes it unread (read before the change).
        val later = SidebarLogic.applyChanges(c, JsonObject(mapOf("title" to JsonNull)), iso(200))
        assertNull(later.title)
        assertTrue(later.unread)
        // Mark as unread: lastReadAt null.
        assertTrue(SidebarLogic.applyChanges(c, JsonObject(mapOf("lastReadAt" to JsonNull)), null).unread)
        // Read again after the change.
        val read = SidebarLogic.applyChanges(later, JsonObject(mapOf("lastReadAt" to JsonPrimitive(iso(300)))), null)
        assertFalse(read.unread)
        assertEquals("New chat", SidebarLogic.titleOf(later.title))
        assertEquals("New chat", SidebarLogic.titleOf("   "))
    }

    @Test
    fun whichChangesMoveRows() {
        val c = summary("a", updated = 100)

        fun ch(vararg keys: String) = JsonObject(keys.associateWith { JsonPrimitive(true) })
        assertTrue(SidebarLogic.movesRows(ch("pinned"), null, c, ChatSort.Updated))
        assertTrue(SidebarLogic.movesRows(ch("projectId"), null, c, ChatSort.Title))
        assertTrue(SidebarLogic.movesRows(ch("archived"), null, c, ChatSort.Created))
        assertFalse(SidebarLogic.movesRows(ch("title"), null, c, ChatSort.Updated))
        assertTrue(SidebarLogic.movesRows(ch("title"), null, c, ChatSort.Title))
        assertFalse(SidebarLogic.movesRows(ch("tags"), iso(100), c, ChatSort.Updated))
        assertTrue(SidebarLogic.movesRows(ch("messageCount"), iso(200), c, ChatSort.Updated))
        assertFalse(SidebarLogic.movesRows(ch("messageCount"), iso(200), c, ChatSort.Created))
    }

    @Test
    fun unreadComparesInstants() {
        assertTrue(SidebarLogic.unread(null, iso(5)))
        assertTrue(SidebarLogic.unread("2026-10-13T14:05:09.120Z", "2026-10-13T14:05:09.121Z"))
        assertFalse(SidebarLogic.unread("2026-10-13T14:05:09.121Z", "2026-10-13T14:05:09.121Z"))
    }

    private val projects =
        listOf(
            project("w", "Work"),
            project("c", "clients", parent = "w", depth = 2),
            project("a", "Acme", parent = "c", depth = 3),
            project("h", "Home"),
            project("o", "orphan", parent = "missing", depth = 2),
        )

    @Test
    fun treeSortsByNameAndPlacesOrphansAtTheTop() {
        val tree = SidebarLogic.tree(projects)
        assertEquals(listOf("Home", "orphan", "Work"), tree.map { it.project.name })
        val work = tree.first { it.project.id == "w" }
        assertEquals(
            "c",
            work.children
                .single()
                .project.id,
        )
        assertEquals(
            2,
            work.children
                .single()
                .children
                .single()
                .depth,
        )
    }

    @Test
    fun treeSurvivesAParentLoop() {
        val loop = listOf(project("x", parent = "y"), project("y", parent = "x"))
        assertEquals(setOf("x", "y"), SidebarLogic.tree(loop).map { it.project.id }.toSet())
    }

    @Test
    fun nestingRules() {
        assertEquals(setOf("w", "c", "a"), SidebarLogic.subtree(projects, "w"))
        assertEquals(3, SidebarLogic.height(projects, "w"))
        assertEquals(3, SidebarLogic.depthOf(projects, "a"))
        assertFalse(SidebarLogic.canNest(projects, "w", "a"), "not under its own descendant")
        assertFalse(SidebarLogic.canNest(projects, "w", "w"), "not into itself")
        assertFalse(SidebarLogic.canNest(projects, "c", "w"), "already there")
        assertTrue(SidebarLogic.canNest(projects, "h", "a"))
        assertTrue(SidebarLogic.canNest(projects, "c", null))
        assertFalse(SidebarLogic.canNest(projects, "w", null), "already top level")
        assertEquals("Work / clients / Acme", SidebarLogic.path(projects, "a"))
    }

    @Test
    fun depthLimitOfEightLevels() {
        // A chain p1 > p2 > ... > p8, and a project q with one subproject.
        val chain = (1..8).map { project("p$it", parent = if (it == 1) null else "p${it - 1}", depth = it) }
        val all = chain + project("q") + project("q2", parent = "q", depth = 2)
        assertFalse(SidebarLogic.canAddUnder(all, "p8"))
        assertTrue(SidebarLogic.canAddUnder(all, "p7"))
        assertTrue(SidebarLogic.canNest(all, "q", "p6"), "q at 7, q2 at 8")
        assertFalse(SidebarLogic.canNest(all, "q", "p7"), "q2 would be at depth 9")
    }

    @Test
    fun snippetRunsMarkTheMatches() {
        val text = "We set the budget for Q3 budgeting"
        val runs = SidebarLogic.snippetRuns(text, listOf(ChatSearchSnippetHighlightsItem(11, 6), ChatSearchSnippetHighlightsItem(25, 6)))
        assertEquals(listOf("We set the ", "budget", " for Q3 ", "budget", "ing"), runs.map { it.text })
        assertEquals(listOf(false, true, false, true, false), runs.map { it.match })
        // Out-of-range and overlapping ranges never throw or repeat text.
        val odd = SidebarLogic.snippetRuns("abc", listOf(ChatSearchSnippetHighlightsItem(1, 10), ChatSearchSnippetHighlightsItem(0, 2), ChatSearchSnippetHighlightsItem(9, 1)))
        assertEquals("abc", odd.joinToString("") { it.text })
        assertEquals(listOf(SnippetRun("abc", false)), SidebarLogic.snippetRuns("abc", emptyList()))
    }

    @Test
    fun searchQueries() {
        assertFalse(SidebarLogic.searchable(" a "))
        assertTrue(SidebarLogic.searchable("ab"))
        assertFalse(SidebarLogic.searchable("x".repeat(201)))
        assertEquals("tag:work", SidebarLogic.tagFilter("work"))
        assertEquals("tag:\"road trip\"", SidebarLogic.tagFilter("road trip"))
        assertEquals("false", SidebarLogic.archivedParam("budget"))
        assertNull(SidebarLogic.archivedParam("budget archived:true"))
        assertNull(SidebarLogic.archivedParam("ARCHIVED:any"))
    }

    @Test
    fun tagsAreNormalisedAndDeduplicatedByKey() {
        assertEquals("Home Office", SidebarLogic.normalizeTag("  Home   Office "))
        assertEquals(listOf("Work"), SidebarLogic.addTag(listOf("Work"), " work "))
        assertEquals(listOf("Work", "Home Office"), SidebarLogic.addTag(listOf("Work"), "Home  Office"))
        assertEquals(listOf("Work"), SidebarLogic.addTag(listOf("Work"), "   "))
    }

    @Test
    fun problemsInOurWords() {
        fun p(
            status: Int,
            code: String,
            errors: List<FieldError> = emptyList(),
        ) = ApiProblem(status = status, code = code, title = "t", detail = "server text", errors = errors)
        assertEquals("A project with that name already exists here.", SidebarLogic.problemText(p(409, "projects.name_taken")))
        assertEquals("Projects can be nested at most 8 levels deep.", SidebarLogic.problemText(p(409, "projects.too_deep")))
        assertTrue("inside itself" in SidebarLogic.problemText(p(409, "projects.cycle")))
        assertEquals("That item no longer exists.", SidebarLogic.problemText(p(404, "not_found")))
        assertEquals("Too long", SidebarLogic.problemText(p(422, "validation_failed", listOf(FieldError("title", "length", "Too long")))))
        assertEquals("server text", SidebarLogic.problemText(p(500, "internal")))
    }

    @Test
    fun fileNamesFromTitles() {
        assertEquals("Q3 budget.md", SidebarApi.fileName("Q3 budget", "md"))
        assertEquals("a b c.txt", SidebarApi.fileName("a/b:c", "txt"))
        assertEquals("chat.json", SidebarApi.fileName(null, "json"))
        assertEquals("chat.json", SidebarApi.fileName("  ", "json"))
    }

    @Test
    fun decodesAServerChatPage() {
        val json =
            """{"items":[{"id":"0192a","title":null,"pinned":true,"archived":false,"archivedAt":null,"projectId":"p1",
            "tags":["Work"],"messageCount":2,"lastMessageAt":"2026-10-13T14:05:09.120Z","lastReadAt":null,"unread":true,
            "active":true,"createdAt":"2026-10-13T14:05:00.000Z","updatedAt":"2026-10-13T14:05:09.120Z",
            "snippet":{"messageId":"m1","text":"the budget","highlights":[{"start":4,"length":6}]},"future":1,
            "usageSummary":{"inputTokens":900,"outputTokens":0,"reasoningTokens":0,"cachedInputTokens":0,"totalTokens":900,"modelCalls":0,"costMicros":null,"costComplete":true,"currency":"USD"}}],
            "nextCursor":"abc"}"""
        val page = ServerJson.decodeFromString(ChatPage.serializer(), json)
        val c = page.items.single()
        assertEquals("abc", page.nextCursor)
        assertNull(c.title)
        assertTrue(c.unread && c.active && c.pinned)
        val snippet = c.snippet!!
        assertEquals(listOf("the ", "budget"), SidebarLogic.snippetRuns(snippet.text, snippet.highlights).map { it.text })
    }
}

class SidebarUsageTest {
    private fun usage(
        tokens: Int,
        cost: Int?,
        complete: Boolean = true,
    ) = atrium.core.server.ChatUsageSummary(tokens, 0, 0, 0, tokens, 1, cost, complete, if (cost == null) null else "USD")

    @kotlin.test.Test
    fun rowsShowCostElseTokens() {
        kotlin.test.assertEquals("$0.042", SidebarLogic.usageText(usage(18_400, 42_000)))
        kotlin.test.assertEquals("~$0.042", SidebarLogic.usageText(usage(18_400, 42_000, complete = false)))
        kotlin.test.assertEquals("18.4k tokens", SidebarLogic.usageText(usage(18_400, null)))
        kotlin.test.assertEquals(null, SidebarLogic.usageText(usage(0, null)))
    }

    @kotlin.test.Test
    fun searchResultsByCost() {
        val chats =
            listOf(
                summary("cheap", usage = usage(100, 10)),
                summary("none", usage = usage(9_000, null)),
                summary("dear", usage = usage(50, 900)),
                summary("big", usage = usage(20_000, null)),
            )
        kotlin.test.assertEquals(listOf("dear", "cheap", "big", "none"), SidebarLogic.byCost(chats).map { it.id })
    }
}

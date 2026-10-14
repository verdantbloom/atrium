package atrium.features.sidebar

import atrium.app.PaletteItem
import atrium.core.server.ChatSearchSnippet
import atrium.core.ui.IconName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaletteLogicTest {
    private val now = 1_800_000_000_000.0
    private val nowS = (now / 1000).toLong()

    private fun chat(
        id: String,
        updated: Long,
        snippet: String? = null,
        archived: Boolean = false,
    ) = summary(id, updated = updated, title = "Chat $id", archived = archived).copy(
        snippet = snippet?.let { ChatSearchSnippet(messageId = "m-$id", text = it, highlights = emptyList()) },
    )

    private fun item(
        id: String,
        label: String,
        keywords: List<String> = emptyList(),
    ) = PaletteItem(id, label, null, keywords, null) {}

    private val features =
        listOf(
            item("sidebar.search", "Search chats"),
            item("go:/settings", "Go to Settings", listOf("preferences")),
            item("go:/archived", "Go to Archived chats"),
            item("go:/notes", "Go to Notes"),
        )

    @Test
    fun blankQueryShowsRecentChatsThenFeatures() {
        val rows = PaletteLogic.rows("  ", listOf(chat("a", nowS - 7200), chat("b", nowS - 60), chat("a", nowS - 7200)), null, features, now)
        assertEquals(listOf("chat:b", "chat:a"), rows.filter { it.group == "chats" }.map { it.id })
        assertEquals("1m", rows.first().sub)
        // The palette's own command is never listed in itself.
        assertEquals(listOf("cmd:go:/settings", "cmd:go:/archived", "cmd:go:/notes"), rows.filter { it.group == "features" }.map { it.id })
    }

    @Test
    fun queryUsesServerResultsAndMatchesFeatures() {
        val found = listOf(chat("k", nowS - 60, snippet = "banana bread"), chat("z", nowS, archived = true))
        val rows = PaletteLogic.rows("arch", listOf(chat("r", nowS)), found, features, now)
        assertEquals(listOf("chat:k", "chat:z", "cmd:go:/archived"), rows.map { it.id })
        assertEquals("banana bread", rows[0].sub)
        assertEquals(IconName.Archive, rows[1].icon)
    }

    @Test
    fun keywordsMatchAndManyResultsOfferSeeAll() {
        val found = (1..12).map { chat("c$it", nowS - it) }
        val rows = PaletteLogic.rows("preferences", emptyList(), found, features, now)
        assertEquals(PaletteLogic.MAX_CHATS, rows.count { it.id.startsWith("chat:") })
        assertTrue(rows.any { it.id == "search:all" })
        assertEquals("cmd:go:/settings", rows.last().id)
    }

    @Test
    fun noResultsWhileSearchingIsEmpty() {
        assertTrue(PaletteLogic.rows("zzz", emptyList(), null, features, now).isEmpty())
    }
}

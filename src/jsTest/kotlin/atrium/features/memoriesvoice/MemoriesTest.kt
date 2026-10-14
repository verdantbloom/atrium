package atrium.features.memoriesvoice

import atrium.core.server.Memory
import atrium.core.server.MemoryKind
import atrium.core.server.MemorySource
import atrium.core.server.MemoryStatsGroupsItem
import atrium.core.server.ServerJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoriesTest {
    @Test
    fun searchNeedsTwoLetters() {
        assertNull(MemoryFilter(query = "a").q)
        assertTrue(MemoryFilter(query = " a ").tooShort)
        assertEquals("proj nim", MemoryFilter(query = " proj nim ").q)
        assertFalse(MemoryFilter().narrowed)
        assertTrue(MemoryFilter(kind = MemoryKind.AboutYou).narrowed)
        assertNull(MemoryFilter(query = "x".repeat(201)).q)
    }

    @Test
    fun groupsAreTidiedAndCheckedLikeTheServerDoes() {
        assertEquals("work/projects", MemoryLogic.tidyGroup("  work / projects/ "))
        assertNull(MemoryLogic.tidyGroup(" / "))
        assertNull(MemoryLogic.tidyGroup(""))
        assertNotNull(MemoryLogic.groupProblem("a//b"))
        assertNotNull(MemoryLogic.groupProblem((1..11).joinToString("/") { "g$it" }))
        assertNotNull(MemoryLogic.groupProblem("x".repeat(51)))
        assertNull(MemoryLogic.groupProblem("work/projects"))
        assertNull(MemoryLogic.groupProblem(""))
    }

    @Test
    fun contentMustBeOneToTwoThousandCharacters() {
        assertNotNull(MemoryLogic.contentProblem("   "))
        assertNotNull(MemoryLogic.contentProblem("x".repeat(2001)))
        assertNull(MemoryLogic.contentProblem(" Likes tea "))
    }

    @Test
    fun groupFilterOffersParentsWithTheirCounts() {
        val opts = MemoryLogic.groupOptions(listOf(MemoryStatsGroupsItem("work/projects", 2), MemoryStatsGroupsItem("work", 1), MemoryStatsGroupsItem("home", 4)))
        assertEquals(listOf("home" to 4, "work" to 3, "work/projects" to 2), opts)
    }

    @Test
    fun modelSavedMemoriesLinkToTheirChat() {
        val m =
            ServerJson.decodeFromString(
                Memory.serializer(),
                """{"id":"m1","content":"Project is called Nimbus","kind":"context","group":null,"source":"model","sourceChatId":"c1",
                "sourceMessageId":"msg1","sourceModelId":"mock-tools","indexStatus":"unavailable","createdAt":"2026-10-14T00:00:00Z",
                "updatedAt":"2026-10-14T00:00:00Z"}""",
            )
        assertEquals(MemorySource.Model, m.source)
        assertEquals("c1", MemoryLogic.sourceChat(m))
        assertNull(MemoryLogic.sourceChat(m.copy(source = MemorySource.Manual)))
        assertNull(MemoryLogic.sourceChat(m.copy(sourceChatId = null)))
        assertEquals("About you", MemoryLogic.kindLabel(MemoryKind.AboutYou))
        assertEquals("Always included", MemoryLogic.matchedLabel("always"))
    }
}

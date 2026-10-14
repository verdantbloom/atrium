package atrium.core.server

import atrium.core.conversation.Draft
import atrium.core.conversation.DraftAttachment
import atrium.core.conversation.DraftController
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.promise
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakePage(
    override val items: List<Int>,
    override val nextCursor: String?,
) : CursorPage<Int>

/** Three pages: 1..3, 3..5 (3 again: it moved between pages), 6. */
private val pages = mapOf(null to FakePage(listOf(1, 2, 3), "a"), "a" to FakePage(listOf(3, 4, 5), "b"), "b" to FakePage(listOf(6), null))

class PagingTest {
    @Test
    fun allFollowsCursors(): Promise<Unit> =
        GlobalScope.promise {
            val seen = mutableListOf<String?>()
            val all = Paging.all { c -> pages.getValue(c).also { seen += c } }
            assertEquals(listOf(1, 2, 3, 3, 4, 5, 6), all)
            assertEquals(listOf(null, "a", "b"), seen)
            assertEquals(listOf(1, 2, 3, 3, 4, 5), Paging.all(maxPages = 2) { c -> pages.getValue(c) })
        }

    @Test
    fun pagerLoadsMoreAndDropsDuplicates(): Promise<Unit> =
        GlobalScope.promise {
            val pager = Pager({ c -> pages.getValue(c) }, key = { it })
            pager.reload()
            while (pager.value.loading) delay(5)
            assertEquals(listOf(1, 2, 3), pager.value.items)
            assertTrue(pager.value.hasMore)
            pager.loadMore()
            while (pager.value.loading) delay(5)
            assertEquals(listOf(1, 2, 3, 4, 5), pager.value.items)
            pager.loadMore()
            while (pager.value.loading) delay(5)
            assertEquals(listOf(1, 2, 3, 4, 5, 6), pager.value.items)
            assertFalse(pager.value.hasMore)
            pager.edit { it - 4 }
            assertEquals(listOf(1, 2, 3, 5, 6), pager.value.items)
        }

    @Test
    fun pagerKeepsProblems(): Promise<Unit> =
        GlobalScope.promise {
            val pager = Pager<Int>({ throw ApiProblem(400, ApiProblem.INVALID_CURSOR, "Bad cursor") })
            pager.reload()
            while (pager.value.loading) delay(5)
            assertEquals(ApiProblem.INVALID_CURSOR, pager.value.error?.code)
            assertTrue(pager.value.items.isEmpty())
        }
}

class DraftTest {
    @Test
    fun canSendNeedsTextOrAReadyAttachmentAndNoUpload() {
        assertFalse(Draft().canSend)
        assertTrue(Draft(text = "hi").canSend)
        val file = FileAttachment(fileId = "f")
        assertTrue(Draft(attachments = listOf(DraftAttachment("1", "a.txt", attachment = file))).canSend)
        val uploading = DraftAttachment("2", "b.png", status = DraftAttachment.Status.Uploading)
        assertFalse(Draft(text = "hi", attachments = listOf(uploading)).canSend)
        assertEquals(listOf<Attachment>(file), Draft(attachments = listOf(DraftAttachment("1", "a", attachment = file), uploading)).ready)
    }

    @Test
    fun controllerEdits() {
        val c = DraftController()
        c.setText("Summarise")
        c.append("this file")
        assertEquals("Summarise this file", c.value.text)
        val id = c.attach(KnowledgeAttachment(knowledgeBaseId = "k"), "Handbook")
        c.setFeatures { it.copy(webSearch = true) }
        c.setToolIds(listOf("builtin:note_search"))
        assertEquals(1, c.value.ready.size)
        c.clearMessage()
        assertEquals("", c.value.text)
        assertTrue(c.value.attachments.isEmpty())
        assertEquals(true, c.value.features.webSearch, "switches survive a send")
        assertEquals(listOf("builtin:note_search"), c.value.toolIds)
        c.attach(NoteAttachment(noteId = "n"), "Minutes")
        c.remove(
            c.value.attachments
                .single()
                .localId,
        )
        assertTrue(c.value.attachments.isEmpty())
        assertTrue(id.isNotEmpty())
    }
}

package atrium.core

import atrium.core.api.ChatHistory
import atrium.core.api.ChatMessage
import atrium.core.chat.MessageTree
import atrium.core.chat.newId
import atrium.core.format.Format
import atrium.core.i18n.I18n
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.seams.ComposerController
import atrium.core.seams.ComposerFile
import atrium.core.state.Store
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StoreTest {
    @Test
    fun notifiesOnChangeOnly() {
        val s = Store(1)
        val seen = mutableListOf<Int>()
        val off = s.subscribe { seen += it }
        s.set(2)
        s.set(2)
        s.update { it + 1 }
        off()
        s.set(10)
        assertEquals(listOf(2, 3), seen)
        assertEquals(10, s.value)
    }
}

class MessageTreeTest {
    private fun msg(
        id: String,
        parent: String?,
        role: String = "user",
        ts: Long = 0,
    ) = ChatMessage(id = id, parentId = parent, role = role, timestamp = ts)

    private fun tree(): ChatHistory {
        var h = ChatHistory()
        h = MessageTree.append(h, msg("u1", null))
        h = MessageTree.append(h, msg("a1", "u1", "assistant"))
        h = MessageTree.append(h, msg("u2", "a1"))
        h = MessageTree.append(h, msg("a2", "u2", "assistant"))
        h = MessageTree.append(h, msg("a2b", "u2", "assistant"))
        return h
    }

    @Test
    fun appendLinksChildrenAndMovesCurrent() {
        val h = tree()
        assertEquals("a2b", h.currentId)
        assertEquals(listOf("a2", "a2b"), h.messages.getValue("u2").childrenIds)
        assertEquals(listOf("u1", "a1", "u2", "a2b"), MessageTree.branch(h).map { it.id })
    }

    @Test
    fun siblingsAndBranchSwitching() {
        val h = tree()
        assertEquals(listOf("a2", "a2b"), MessageTree.siblings(h, "a2"))
        val switched = h.copy(currentId = MessageTree.latestLeaf(h, "a2"))
        assertEquals(listOf("u1", "a1", "u2", "a2"), MessageTree.branch(switched).map { it.id })
        assertEquals("a2b", MessageTree.latestLeaf(h, "u1"))
    }

    @Test
    fun rootSiblingsAndCycles() {
        var h = ChatHistory()
        h = MessageTree.append(h, msg("r1", null, ts = 1))
        h = MessageTree.append(h, msg("r2", null, ts = 2))
        assertEquals(listOf("r1", "r2"), MessageTree.siblings(h, "r2"))
        val cyclic = ChatHistory(mapOf("x" to msg("x", "y"), "y" to msg("y", "x")), "x")
        assertEquals(2, MessageTree.branch(cyclic).size, "a broken tree must not loop forever")
    }

    @Test
    fun updateReplacesOneMessage() {
        val h = MessageTree.update(tree(), "a1") { it.copy(content = "changed") }
        assertEquals("changed", h.messages.getValue("a1").content)
        assertEquals(tree(), MessageTree.update(tree(), "missing") { it.copy(content = "x") })
    }

    @Test
    fun idsAreUuids() {
        val a = newId()
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(a), a)
        assertNotEquals(a, newId())
    }
}

class FormatTest {
    // Thu 12 Oct 2026 15:00 local time
    private val now = Date(2026, 9, 12, 15, 0, 0).getTime()

    private fun at(
        y: Int,
        m: Int,
        d: Int,
        h: Int = 12,
    ) = (Date(y, m, d, h, 0, 0).getTime() / 1000).toLong()

    @Test
    fun dayBuckets() {
        assertEquals("Today", Format.dayBucket(at(2026, 9, 12, 1), now))
        assertEquals("Yesterday", Format.dayBucket(at(2026, 9, 11, 23), now))
        assertEquals("Previous 7 days", Format.dayBucket(at(2026, 9, 5), now))
        assertEquals("Previous 30 days", Format.dayBucket(at(2026, 8, 20), now))
        assertEquals("March", Format.dayBucket(at(2026, 2, 3), now))
        assertEquals("2025", Format.dayBucket(at(2025, 11, 31), now))
    }

    @Test
    fun ages() {
        val s = (now / 1000).toLong()
        assertEquals("now", Format.age(s - 30, now))
        assertEquals("5m", Format.age(s - 300, now))
        assertEquals("3h", Format.age(s - 3 * 3600, now))
        assertEquals("2d", Format.age(s - 2 * 86400, now))
        assertEquals("2w", Format.age(s - 15 * 86400, now))
        assertEquals("Mar 4", Format.age(at(2026, 2, 4), now))
        assertEquals("Mar 4, 2024", Format.age(at(2024, 2, 4), now))
    }

    @Test
    fun dateTimes() {
        assertEquals("Today 09:05", Format.dateTime((Date(2026, 9, 12, 9, 5, 0).getTime() / 1000).toLong(), now))
        assertEquals("Yesterday 23:59", Format.dateTime((Date(2026, 9, 11, 23, 59, 0).getTime() / 1000).toLong(), now))
    }

    @Test
    fun sizesCountsInitials() {
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("20 MB", Format.bytes(20L * 1024 * 1024))
        assertEquals("1.2 GB", Format.bytes((1.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("950", Format.count(950))
        assertEquals("1.2k", Format.count(1200))
        assertEquals("3.4M", Format.count(3_400_000))
        assertEquals("AL", Format.initials("Ada  Lovelace"))
        assertEquals("EX", Format.initials("excal"))
        assertEquals("?", Format.initials(" "))
    }
}

class I18nTest {
    @Test
    fun fallbackPlaceholdersAndCatalogue() {
        assertEquals("3 chats", t("test.count", "{n} chats", "n" to 3))
        I18n.register("en", mapOf("test.hello" to "Hello {name}"))
        assertEquals("Hello Ada", t("test.hello", "Hi {name}", "name" to "Ada"))
        assertEquals("1 chat", plural(1, "chat", "chats"))
        assertEquals("2 chats", plural(2, "chat", "chats"))
    }
}

class ComposerControllerTest {
    @Test
    fun draftFilesAndOptions() {
        val c = ComposerController()
        assertFalse(c.value.canSend)
        c.setText("hello")
        c.append("world")
        assertEquals("hello world", c.value.text)
        c.addFile(ComposerFile("l1", "a.txt"))
        assertFalse(c.value.canSend, "can't send while a file uploads")
        c.updateFile("l1") { it.copy(status = ComposerFile.Status.Ready, fileId = "f1") }
        assertTrue(c.value.canSend)
        c.toggleFeature("web_search")
        c.toggleFeature("code_interpreter")
        c.toggleFeature("code_interpreter")
        assertEquals(setOf("web_search"), c.value.options.features)
        val sub = c.submission()
        assertEquals("hello world", sub.text)
        assertEquals("f1", sub.files.single().fileId)
        c.clearDraft()
        assertEquals("", c.value.text)
        assertTrue(c.value.files.isEmpty())
        assertEquals(setOf("web_search"), c.value.options.features, "toggles survive a send")
        c.addFile(ComposerFile("l2", "b.txt"))
        c.removeFile("l2")
        assertTrue(c.value.files.isEmpty())
    }
}

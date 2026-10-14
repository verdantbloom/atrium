package atrium.core

import atrium.core.format.Format
import atrium.core.i18n.I18n
import atrium.core.i18n.plural
import atrium.core.i18n.t
import atrium.core.state.Store
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals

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

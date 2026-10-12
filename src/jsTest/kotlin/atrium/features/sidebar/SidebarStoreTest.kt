package atrium.features.sidebar

import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.promise
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [SidebarStore] against a fake server (a routing `fetch`): 130 chats in pages of 60, newest first; chat 3 was
 * created long before it was last updated.
 */
@OptIn(DelicateCoroutinesApi::class)
class SidebarStoreTest {
    private var realFetch: dynamic = null
    private val requests = mutableListOf<String>()
    private val pinned = mutableSetOf<String>()

    private fun row(i: Int): String {
        val updated = 1_800_000_000L - i * 3600L
        val created = if (i == 3) updated - 90 * 86_400L else updated - 10
        return """{"id":"c$i","title":"Chat $i","updated_at":$updated,"created_at":$created,"last_read_at":null,
            "snippet":null,"active":false,"archived":false}"""
    }

    private fun answer(url: String): String {
        requests += url
        val path = url.substringBefore('?')
        val page =
            Regex("page=(\\d+)")
                .find(url)
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: 1
        return when {
            path == "/api/v1/chats/pinned" -> {
                pinned.joinToString(",", "[", "]") { row(it.removePrefix("c").toInt()) }
            }

            path == "/api/v1/chats/archived/count" -> {
                "2"
            }

            path.endsWith("/pin") -> {
                val id = path.split('/')[4]
                if (!pinned.add(id)) pinned.remove(id)
                """{"id":"$id"}"""
            }

            path == "/api/v1/chats/" -> {
                val all = (1..130).map { "c$it" }.filterNot { it in pinned }
                all
                    .drop((page - 1) * PAGE_SIZE)
                    .take(PAGE_SIZE)
                    .joinToString(",", "[", "]") { row(it.removePrefix("c").toInt()) }
            }

            else -> {
                "null"
            }
        }
    }

    @BeforeTest
    fun fakeServer() {
        realFetch = js("window.fetch")
        val route: (String) -> String = { answer(it) }
        js(
            """
            window.fetch = function (url, init) {
                return Promise.resolve(new Response(route(url), {status: 200, headers: {'Content-Type': 'application/json'}}));
            };
            """,
        )
        SidebarStore.stop()
        SidebarStore.setSort(ChatSort.Updated)
        SidebarStore.stop()
    }

    @AfterTest
    fun restore() {
        SidebarStore.stop()
        val f = realFetch
        js("window.fetch = f")
    }

    private suspend fun until(
        what: String,
        cond: () -> Boolean,
    ) {
        repeat(200) {
            if (cond()) return
            delay(10)
        }
        throw AssertionError("timed out waiting for $what")
    }

    @Test
    fun reloadThenInfiniteScroll(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.reload()
            until("first load") { SidebarStore.value.loaded }
            val s = SidebarStore.value
            assertEquals(null, s.error)
            assertEquals(60, s.chats.size)
            assertTrue(s.hasMore)
            assertEquals(2, s.archivedCount)
            assertFalse(s.foldersEnabled, "no signed-in user: no projects")
            SidebarStore.loadMore()
            until("page 2") { SidebarStore.value.chats.size == 120 && !SidebarStore.value.loadingMore }
            SidebarStore.loadMore()
            until("page 3") { SidebarStore.value.chats.size == 130 && !SidebarStore.value.loadingMore }
            assertFalse(SidebarStore.value.hasMore)
            assertEquals(
                130,
                SidebarStore.value.chats
                    .map { it.id }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun createdSortLoadsEveryPage(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.reload()
            until("first load") { SidebarStore.value.loaded }
            requests.clear()
            SidebarStore.setSort(ChatSort.Created)
            until("all pages") { SidebarStore.value.chats.size == 130 }
            val ids = SidebarStore.value.chats.map { it.id }
            assertEquals(listOf("c1", "c2", "c4"), ids.take(3))
            assertEquals("c3", ids.last())
            assertFalse(SidebarStore.value.hasMore)
            assertEquals(3, requests.count { it.startsWith("/api/v1/chats/?") })
            assertTrue(requests.all { "sort_by=title" !in it })
        }

    @Test
    fun pinMovesTheRowAtOnceAndTheReloadAgrees(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.start()
            until("first load") { SidebarStore.value.loaded }
            val chat = SidebarStore.value.chats.first { it.id == "c5" }
            SidebarStore.togglePin(chat, pinned = false)
            assertEquals(listOf("c5"), SidebarStore.value.pinned.map { it.id })
            assertTrue(SidebarStore.value.chats.none { it.id == "c5" })
            until("server pin") { "c5" in pinned }
            until("reload") { requests.count { it == "/api/v1/chats/pinned" } >= 2 && SidebarStore.value.pinned.map { it.id } == listOf("c5") }
            assertTrue(SidebarStore.value.chats.none { it.id == "c5" })
        }
}

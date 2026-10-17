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
 * [SidebarStore] against a fake Atrium API v1 (a routing `fetch`): 130 chats, newest first, paged by an offset
 * cursor; pinning through `PATCH /chats/{id}`.
 */
@OptIn(DelicateCoroutinesApi::class)
class SidebarStoreTest {
    private var realFetch: dynamic = null
    private val requests = mutableListOf<String>()
    private val pinned = mutableSetOf<String>()

    private fun row(i: Int): String {
        val updated = 1_800_000_000L - i * 3600L
        val p = "c$i" in pinned
        return """{"id":"c$i","title":"Chat $i","pinned":$p,"archived":false,"archivedAt":null,"projectId":null,"tags":[],
            "messageCount":2,"lastMessageAt":"${iso(updated)}","lastReadAt":"${iso(updated)}","unread":false,"active":false,
            "createdAt":"${iso(updated - 10)}","updatedAt":"${iso(updated)}","snippet":null,
            "usageSummary":{"inputTokens":0,"outputTokens":0,"reasoningTokens":0,"cachedInputTokens":0,"totalTokens":0,"modelCalls":0,"costMicros":null,"costComplete":true,"currency":"USD"}}"""
    }

    private fun chat(i: Int): String =
        row(i).removeSuffix("}") +
            ""","owner":{"id":"u1","name":"Ann","avatarUrl":null},"models":["mock"],"systemPrompt":null,"params":{},
            "toolIds":[],"features":null,"activeLeafId":null,"contextSummaryEnabled":true}"""

    private fun answer(
        url: String,
        method: String,
        body: String?,
    ): String {
        val u = js("new URL(url, 'http://atrium.test')")
        val path: String = u.pathname.unsafeCast<String>()
        val q = { name: String -> u.searchParams.get(name).unsafeCast<String?>() }
        requests += "$method $path${u.search.unsafeCast<String>()}"
        return when {
            path == "/api/v1/chats/stats" -> {
                """{"total":132,"archived":2,"pinned":${pinned.size}}"""
            }

            path == "/api/v1/chats" && method == "GET" -> {
                val all =
                    (1..130).filter { i ->
                        when (q("pinned")) {
                            "true" -> "c$i" in pinned
                            "false" -> "c$i" !in pinned
                            else -> true
                        }
                    }
                val from = q("cursor")?.toInt() ?: 0
                val limit = q("limit")?.toInt() ?: 60
                val items = all.drop(from).take(limit)
                val next = if (from + limit < all.size) "\"${from + limit}\"" else "null"
                """{"items":${items.joinToString(",", "[", "]") { row(it) }},"nextCursor":$next}"""
            }

            path.startsWith("/api/v1/chats/") && method == "PATCH" -> {
                val id = path.substringAfterLast('/')
                if (body != null && "\"pinned\":true" in body) pinned += id
                if (body != null && "\"pinned\":false" in body) pinned -= id
                chat(id.removePrefix("c").toInt())
            }

            else -> {
                "{}"
            }
        }
    }

    @BeforeTest
    fun fakeServer() {
        realFetch = js("window.fetch")
        val route: (String, String, String?) -> String = { url, method, body -> answer(url, method, body) }
        js(
            """
            window.fetch = function (input, init) {
                var url = typeof input === 'string' ? input : input.url;
                var method = (init && init.method) || 'GET';
                var body = init && typeof init.body === 'string' ? init.body : null;
                return Promise.resolve(new Response(route(url, method, body), {status: 200, headers: {'Content-Type': 'application/json'}}));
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
        repeat(300) {
            if (cond()) return
            delay(10)
        }
        throw AssertionError("timed out waiting for $what")
    }

    @Test
    fun reloadThenInfiniteScrollByCursor(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.reload()
            until("first load") { SidebarStore.value.loaded }
            val s = SidebarStore.value
            assertEquals(null, s.error)
            assertEquals(60, s.chats.items.size)
            assertTrue(s.chats.hasMore)
            assertEquals(2, s.archivedCount)
            assertFalse(s.projectsEnabled, "no signed-in user: no projects")
            val first = requests.first { it.startsWith("GET /api/v1/chats?") && "pinned=false" in it }
            assertTrue("archived=false" in first && "sort=-updatedAt" in first, first)
            // Projects are off (no signed-in user): the Chats section lists project chats too.
            assertFalse("projectId" in first, first)
            SidebarStore.loadMore()
            until("page 2") { SidebarStore.value.chats.items.size == 120 && !SidebarStore.value.chats.loading }
            assertTrue(requests.any { "cursor=60" in it })
            SidebarStore.loadMore()
            until("page 3") { SidebarStore.value.chats.items.size == 130 && !SidebarStore.value.chats.loading }
            assertFalse(SidebarStore.value.chats.hasMore)
            assertEquals(
                130,
                SidebarStore.value.chats.items
                    .map { it.id }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun aReloadReadsAsManyRowsAsWereLoaded(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.reload()
            until("first load") { SidebarStore.value.loaded }
            SidebarStore.loadMore()
            until("page 2") { SidebarStore.value.chats.items.size == 120 && !SidebarStore.value.chats.loading }
            requests.clear()
            SidebarStore.reload()
            until("reload") { requests.any { it.startsWith("GET /api/v1/chats/stats") } }
            delay(50)
            assertEquals(120, SidebarStore.value.chats.items.size)
            assertEquals(2, requests.count { it.startsWith("GET /api/v1/chats?") && "pinned=false" in it })
        }

    @Test
    fun sortChangeAsksTheServerInThatOrder(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.reload()
            until("first load") { SidebarStore.value.loaded }
            requests.clear()
            SidebarStore.setSort(ChatSort.Created)
            until("reload") { requests.any { "sort=-createdAt" in it } && requests.any { it.startsWith("GET /api/v1/chats/stats") } }
            SidebarStore.setSort(ChatSort.Title)
            until("title") { requests.any { "sort=title" in it } }
        }

    @Test
    fun pinMovesTheRowAtOnceAndTheReloadAgrees(): Promise<Unit> =
        GlobalScope.promise {
            SidebarStore.start()
            until("first load") { SidebarStore.value.loaded }
            val chat =
                SidebarStore.value.chats.items
                    .first { it.id == "c5" }
            SidebarStore.togglePin(chat)
            assertEquals(
                listOf("c5"),
                SidebarStore.value.pinned.items
                    .map { it.id },
            )
            assertTrue(
                SidebarStore.value.chats.items
                    .none { it.id == "c5" },
            )
            until("server pin") { "c5" in pinned }
            until("reload") {
                requests.count { it.startsWith("GET /api/v1/chats?") && "pinned=true" in it } >= 2 &&
                    SidebarStore.value.pinned.items
                        .map { it.id } == listOf("c5")
            }
            assertTrue(
                SidebarStore.value.chats.items
                    .none { it.id == "c5" },
            )
            assertTrue(requests.any { it == "PATCH /api/v1/chats/c5" })
        }
}

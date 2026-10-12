package atrium.features.knowledge

import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Request shapes against a fake `fetch` that answers from a small scripted table (path → body). */
@OptIn(DelicateCoroutinesApi::class)
class KnowledgeApiTest {
    private var realFetch: dynamic = null

    @BeforeTest
    fun fakeFetch() {
        realFetch = js("window.fetch")
        js(
            """
            window.__kbCalls = [];
            window.__kbRoutes = [];
            window.fetch = function (url, init) {
                window.__kbCalls.push({url: url, method: init.method, body: init.body});
                var body = '{}';
                for (var i = 0; i < window.__kbRoutes.length; i++) {
                    var r = window.__kbRoutes[i];
                    if (url.indexOf(r.match) >= 0) { body = r.body; break; }
                }
                return Promise.resolve(new Response(body, {status: 200, headers: {'Content-Type': 'application/json'}}));
            };
            """,
        )
    }

    @AfterTest
    fun restoreFetch() {
        val f = realFetch
        js("window.fetch = f")
    }

    private fun route(
        match: String,
        body: String,
    ) {
        js("window.__kbRoutes.push({match: match, body: body})")
    }

    private fun calls(): List<Triple<String, String, String?>> {
        val list: dynamic = js("window.__kbCalls")
        val n = list.length.unsafeCast<Int>()
        return (0 until n).map { i -> Triple(list[i].method.unsafeCast<String>(), list[i].url.unsafeCast<String>(), list[i].body?.unsafeCast<String>()) }
    }

    @Test
    fun createSendsDescriptionAndGrants(): Promise<Unit> =
        GlobalScope.promise {
            route("/create", """{"id":"k","name":"N","description":"","access_grants":[]}""")
            KnowledgeApi.create("N", "", KnowledgeLogic.grantsOf(AccessState(public = true)))
            val (method, url, body) = calls().single()
            assertEquals("POST", method)
            assertEquals("/api/v1/knowledge/create", url)
            assertEquals("""{"name":"N","description":"","access_grants":[{"principal_type":"user","principal_id":"*","permission":"read"}]}""", body)
        }

    @Test
    fun updateLeavesGrantsAlone(): Promise<Unit> =
        GlobalScope.promise {
            route("/update", """{"id":"k","name":"N"}""")
            KnowledgeApi.update("k", "N", "d")
            assertEquals("""{"name":"N","description":"d"}""", calls().single().third)
        }

    @Test
    fun filesAtTheRootSendAnEmptyDirectoryId(): Promise<Unit> =
        GlobalScope.promise {
            route("/files", """{"items":[],"directories":[],"breadcrumbs":[],"total":0}""")
            KnowledgeApi.files("k", "", "", KbSort.Name, 1)
            KnowledgeApi.files("k", null, "needle", KbSort.Updated, 2)
            val urls = calls().map { it.second }
            assertEquals("/api/v1/knowledge/k/files?directory_id=&order_by=name&direction=asc&page=1", urls[0])
            assertEquals("/api/v1/knowledge/k/files?query=needle&include_content=true&order_by=updated_at&direction=desc&page=2", urls[1])
        }

    @Test
    fun moveToTheRootSendsAnExplicitNull(): Promise<Unit> =
        GlobalScope.promise {
            route("/file/move", "null")
            KnowledgeApi.moveFile("k", "f", null)
            assertEquals("""{"file_id":"f","directory_id":null}""", calls().single().third)
        }

    @Test
    fun syncBodies(): Promise<Unit> =
        GlobalScope.promise {
            route("/sync/diff", """{"added":[],"modified":[],"deleted":[],"mkdir":[],"rmdir":[],"unmodified_count":0,"directory_map":{}}""")
            route("/sync/cleanup", """{"status":true}""")
            KnowledgeApi.syncDiff("k", listOf(SyncManifestEntry("a.md", "docs", "abc", 3)))
            KnowledgeApi.syncCleanup("k", listOf("f1"), emptyList())
            val c = calls()
            assertEquals("""{"manifest":[{"filename":"a.md","path":"docs","checksum":"abc","size":3}]}""", c[0].third)
            assertEquals("""{"file_ids":["f1"],"dir_ids":[]}""", c[1].third)
        }

    @Test
    fun folderResolverReusesExistingFoldersAndCreatesMissingOnes(): Promise<Unit> =
        GlobalScope.promise {
            // The root has "docs"; "docs" has nothing; "docs/api" is created.
            route(
                "/files?directory_id=&",
                """{"items":[],"directories":[{"id":"d-docs","knowledge_id":"k","parent_id":null,"name":"docs"}],"breadcrumbs":[],"total":0}""",
            )
            route("/files?directory_id=d-docs", """{"items":[],"directories":[],"breadcrumbs":[],"total":0}""")
            route("/dirs/create", """{"id":"d-api","knowledge_id":"k","parent_id":"d-docs","name":"api"}""")
            val r = FolderResolver("k", null)
            assertEquals(null, r.resolve(""))
            assertEquals("d-docs", r.resolve("docs"))
            assertEquals("d-api", r.resolve("docs/api"))
            assertEquals("d-api", r.resolve("docs/api"))
            val c = calls()
            assertEquals(3, c.size, c.toString())
            assertEquals("/api/v1/knowledge/k/dirs/create", c[2].second)
            assertEquals("""{"name":"api","parent_id":"d-docs"}""", c[2].third)
        }

    @Test
    fun folderResolverStartsFromKnownPaths(): Promise<Unit> =
        GlobalScope.promise {
            val r = FolderResolver("k", null, mapOf("docs" to "d1"))
            assertEquals("d1", r.resolve("docs"))
            assertEquals(0, calls().size)
        }
}

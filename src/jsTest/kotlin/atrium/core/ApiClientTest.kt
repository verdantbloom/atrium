package atrium.core

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.jsonObject
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.promise
import kotlinx.serialization.json.JsonElement
import kotlin.js.Promise
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/** The HTTP client against a fake `fetch` (records the request, answers with a canned response). */
@OptIn(DelicateCoroutinesApi::class)
class ApiClientTest {
    private var realFetch: dynamic = null

    @BeforeTest
    fun fakeFetch() {
        realFetch = js("window.fetch")
        js(
            """
            window.__atriumNext = {status: 200, body: '{"ok":true}'};
            window.fetch = function (url, init) {
                window.__atriumLast = {url: url, init: init};
                var n = window.__atriumNext;
                return Promise.resolve(new Response(n.body, {status: n.status, headers: {'Content-Type': 'application/json'}}));
            };
            """,
        )
    }

    @AfterTest
    fun restoreFetch() {
        val f = realFetch
        js("window.fetch = f")
    }

    private fun last(): dynamic = js("window.__atriumLast")

    private fun respond(
        status: Int,
        body: String,
    ) {
        js("window.__atriumNext = {status: status, body: body}")
    }

    @Test
    fun jsonObjectBodyIsSentAsTheBody(): Promise<Unit> =
        GlobalScope.promise {
            Api.post<JsonElement, kotlinx.serialization.json.JsonObject>("/api/chat/completions", jsonObject("parent_id" to null, "model" to "m"))
            val l = last()
            assertEquals("/api/chat/completions", l.url)
            assertEquals("POST", l.init.method)
            assertEquals("""{"parent_id":null,"model":"m"}""", l.init.body)
            assertEquals("application/json", l.init.headers["Content-Type"])
        }

    @Test
    fun queryParametersSkipNulls(): Promise<Unit> =
        GlobalScope.promise {
            Api.get<JsonElement>("/api/v1/chats/", mapOf("page" to 2, "include_pinned" to null, "q" to "a b"))
            assertEquals("/api/v1/chats/?page=2&q=a%20b", last().url)
        }

    @Test
    fun errorsCarryTheDetail(): Promise<Unit> =
        GlobalScope.promise {
            respond(400, """{"detail":"The email or password provided is incorrect."}""")
            try {
                Api.get<JsonElement>("/api/v1/auths/")
                fail("expected an ApiError")
            } catch (e: ApiError) {
                assertEquals(400, e.status)
                assertTrue(e.detail.startsWith("The email"))
            }
        }

    @Test
    fun emptyBodyIsNull(): Promise<Unit> =
        GlobalScope.promise {
            respond(200, "")
            assertEquals("null", Api.json("POST", "/api/tasks/chat/x/stop").toString())
        }
}

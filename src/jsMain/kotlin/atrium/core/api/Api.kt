package atrium.core.api

import atrium.core.js.FetchResponse
import atrium.core.js.FormData
import atrium.core.js.fetch
import kotlinx.coroutines.await
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer
import kotlin.js.json

/**
 * An HTTP error from the server, or a network failure (`status == 0`).
 *
 * [detail] is the server's `{"detail": ...}` as display text: a string as is, FastAPI-style validation lists
 * (`[{"loc": [...], "msg": "..."}]`) as `field: message` lines.
 */
class ApiError(
    val status: Int,
    val detail: String,
    val body: JsonElement? = null,
) : Exception(if (status == 0) detail else "$status: $detail") {
    val isUnauthorized: Boolean get() = status == 401
    val isNotFound: Boolean get() = status == 404

    companion object {
        /** The display text of an error body. */
        fun detailOf(
            body: JsonElement?,
            fallback: String,
        ): String {
            val detail = body.obj?.get("detail") ?: body.obj?.get("error") ?: return body.str ?: fallback
            detail.str?.let { return it }
            detail.obj
                ?.get("message")
                ?.str
                ?.let { return it }
            detail.arr?.let { items ->
                return items.joinToString("\n") { item ->
                    val loc =
                        item.obj
                            ?.get("loc")
                            ?.arr
                            ?.mapNotNull { it.strOrNumber }
                            ?.filter { it != "body" }
                            ?.joinToString(".")
                    val msg = item.obj?.get("msg")?.str ?: item.toString()
                    if (loc.isNullOrEmpty()) msg else "$loc: $msg"
                }
            }
            return detail.toString()
        }
    }
}

/**
 * The one HTTP client. Same origin as the page; sends `Authorization: Bearer <token>` when signed in.
 *
 * Typed calls: `Api.get<List<ChatListItem>>("/api/v1/chats/", query = mapOf("page" to 1))`,
 * `Api.post<ChatResponse>("/api/v1/chats/new", ChatForm(...))`. Non-2xx responses throw [ApiError]. A 401 on an
 * authenticated call also reports to [onUnauthorized] (the session store signs out).
 */
object Api {
    /** Prefix for every path; empty = same origin. */
    var baseUrl: String = ""

    /** The bearer token, if any (wired to the session store at startup). */
    var token: () -> String? = { null }

    /** Called on a 401 from a request that carried a token. */
    var onUnauthorized: (ApiError) -> Unit = {}

    fun url(
        path: String,
        query: Map<String, Any?> = emptyMap(),
    ): String {
        val q =
            query.entries
                .filter { it.value != null }
                .joinToString("&") { (k, v) -> "${encodeURIComponent(k)}=${encodeURIComponent(v.toString())}" }
        return baseUrl + path + if (q.isEmpty()) "" else (if ('?' in path) "&" else "?") + q
    }

    /**
     * Send a request and return the raw response (2xx only). [body] is a [JsonElement], a [FormData] or a String.
     * [signal] is an `AbortSignal` (see [atrium.core.js.AbortController]).
     */
    suspend fun send(
        method: String,
        path: String,
        body: Any? = null,
        query: Map<String, Any?> = emptyMap(),
        signal: dynamic = null,
        accept: String = "application/json",
    ): FetchResponse {
        val headers = json("Accept" to accept)
        val bearer = token()
        if (bearer != null) headers["Authorization"] = "Bearer $bearer"
        val init = json("method" to method, "headers" to headers, "credentials" to "same-origin")
        when (body) {
            null -> {}

            is FormData -> {
                init["body"] = body
            }

            is String -> {
                headers["Content-Type"] = "text/plain"
                init["body"] = body
            }

            is JsonElement -> {
                headers["Content-Type"] = "application/json"
                init["body"] = body.toString()
            }

            else -> {
                error("unsupported body type")
            }
        }
        if (signal != null) init["signal"] = signal
        val response: FetchResponse =
            try {
                fetch(url(path, query), init).await()
            } catch (e: Throwable) {
                if (signal != null && signal.aborted == true) throw e
                throw ApiError(0, "Can't reach the server. Check your connection and try again.")
            }
        if (!response.ok) {
            val text =
                try {
                    response.text().await()
                } catch (_: Throwable) {
                    ""
                }
            val parsed = runCatching { ApiJson.parseToJsonElement(text) }.getOrNull()
            val error = ApiError(response.status, ApiError.detailOf(parsed, response.statusText.ifEmpty { "Request failed" }), parsed)
            if (response.status == 401 && bearer != null) onUnauthorized(error)
            throw error
        }
        return response
    }

    /** Send a request and parse the JSON response (an empty body is `null`). */
    suspend fun json(
        method: String,
        path: String,
        body: Any? = null,
        query: Map<String, Any?> = emptyMap(),
        signal: dynamic = null,
    ): JsonElement {
        val response = send(method, path, body, query, signal)
        val text = response.text().await()
        if (text.isBlank()) return JsonNull
        return try {
            ApiJson.parseToJsonElement(text)
        } catch (_: Throwable) {
            throw ApiError(response.status, "The server sent an unexpected response.")
        }
    }

    suspend fun <T> decode(
        serializer: KSerializer<T>,
        method: String,
        path: String,
        body: Any? = null,
        query: Map<String, Any?> = emptyMap(),
        signal: dynamic = null,
    ): T = ApiJson.decodeFromJsonElement(serializer, json(method, path, body, query, signal))

    suspend inline fun <reified T> get(
        path: String,
        query: Map<String, Any?> = emptyMap(),
        signal: dynamic = null,
    ): T = decode(serializer<T>(), "GET", path, null, query, signal)

    /** POST with a serializable body (or a [JsonElement] / [FormData] as is). */
    suspend inline fun <reified T, reified B> post(
        path: String,
        body: B,
        query: Map<String, Any?> = emptyMap(),
        signal: dynamic = null,
    ): T = decode(serializer<T>(), "POST", path, encodeBody(body), query, signal)

    /** POST without a body. (No `query` parameter here: `post(path, jsonObject)` must pick the body overload.) */
    suspend inline fun <reified T> post(path: String): T = decode(serializer<T>(), "POST", path, null)

    suspend inline fun <reified T> delete(
        path: String,
        query: Map<String, Any?> = emptyMap(),
    ): T = decode(serializer<T>(), "DELETE", path, null, query)

    /** DELETE with a JSON body (a separate name so a `Map` body can't be taken for the query). */
    suspend inline fun <reified T, reified B> deleteWithBody(
        path: String,
        body: B,
    ): T = decode(serializer<T>(), "DELETE", path, encodeBody(body))

    suspend inline fun <reified T, reified B> put(
        path: String,
        body: B,
    ): T = decode(serializer<T>(), "PUT", path, encodeBody(body))

    inline fun <reified B> encodeBody(body: B): Any? =
        when (body) {
            null -> null
            is JsonElement -> body
            is FormData -> body
            else -> ApiJson.encodeToJsonElement(serializer<B>(), body)
        }
}

/** `{}` for endpoints that take an empty object. */
val EmptyBody: JsonObject = JsonObject(emptyMap())

private external fun encodeURIComponent(s: String): String

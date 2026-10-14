package atrium.core.server

import atrium.core.js.AbortController
import atrium.core.js.BrowserWebSocket
import atrium.core.js.BrowserXhr
import atrium.core.js.FetchResponse
import atrium.core.js.FormData
import atrium.core.js.browser
import atrium.core.js.fetch
import atrium.core.js.randomUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import web.blob.Blob
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.json

/**
 * Decoding responses: unknown fields are ignored (README §4), a missing nullable field is null, and an unknown
 * value of an enum type is kept as is (enum types are value classes over the string).
 */
val ServerJson: Json =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

/**
 * Encoding requests: optional fields left at their default (`null`) are omitted, so the server applies its own
 * default (and a merge patch leaves them unchanged); a required nullable field set to null is sent as `null`. To
 * clear an optional field in a `PATCH`, name it in the operation's `clear` set.
 */
val ServerJsonOut: Json =
    Json {
        encodeDefaults = false
        explicitNulls = true
    }

/** Per-call options every generated operation accepts as its last parameter. */
class RequestOptions(
    /** An `AbortSignal` (from [AbortController]); cancelling the calling coroutine also aborts the request. */
    val signal: dynamic = null,
    /** Extra request headers (e.g. `Authorization` for SCIM tokens). */
    val headers: Map<String, String> = emptyMap(),
    /**
     * Don't report a `401` to the session store (sign-in forms, probes). By default a 401 on a signed-in session
     * ends it and shows the sign-in page.
     */
    val quiet: Boolean = false,
)

/** `Idempotency-Key` values (README §7.1): every generated create/start operation sends a fresh one by default. */
object Idempotency {
    fun newKey(): String = randomUuid()
}

/**
 * The HTTP layer under the generated operations (and under the run stream). Same origin; the browser sends the
 * session cookie and, on unsafe methods, the `Origin` header the server's CSRF rule checks (README §12).
 */
object Http {
    /** Prefix of every URL; empty = the page's origin. */
    var baseUrl: String = ""

    /**
     * Called with every problem the server returned (not network errors). The session store uses it to end the
     * session on `401` and to notice `account_pending` / `account_deactivated`.
     */
    var onProblem: (ApiProblem, RequestOptions?) -> Unit = { _, _ -> }

    /** Called when a response body could not be decoded into its model (a backend gap or a stale client). */
    var onDecodeError: (method: String, path: String, Throwable) -> Unit = { method, path, e ->
        console.error("atrium.core.server: could not read the response of $method $path: ${e.message}")
    }

    class Progress(
        val loaded: Double,
        val total: Double,
    ) {
        /** 0..1, or null when the total is unknown. */
        val fraction: Double? get() = if (total > 0) (loaded / total).coerceIn(0.0, 1.0) else null
    }

    /** A file part of a multipart body; [fileName] defaults to the `File`'s own name. */
    class FilePart(
        val blob: Blob,
        val fileName: String? = null,
    )

    sealed class RequestBody {
        class JsonBody(
            val json: JsonElement,
            val contentType: String = "application/json",
        ) : RequestBody()

        class Multipart(
            val form: FormData,
        ) : RequestBody()

        class Raw(
            val blob: Blob,
            val contentType: String,
        ) : RequestBody()

        class Text(
            val text: String,
            val contentType: String,
        ) : RequestBody()
    }

    /** One path segment, percent-encoded (model ids may contain `/`: they travel as `%2F`, README §5.1). */
    fun seg(value: Any): String = encodeURIComponent(value.toString())

    /** [path] with the query: null values are left out, lists repeat the parameter (`tag=a&tag=b`). */
    fun url(
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
    ): String {
        val parts = mutableListOf<String>()
        for ((name, value) in query) {
            when (value) {
                null -> {}

                is Collection<*> -> {
                    value.filterNotNull().forEach {
                        parts +=
                            "${encodeURIComponent(name)}=${encodeURIComponent(it.toString())}"
                    }
                }

                else -> {
                    parts += "${encodeURIComponent(name)}=${encodeURIComponent(value.toString())}"
                }
            }
        }
        return baseUrl + path + if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    fun <T> jsonBody(
        serializer: KSerializer<T>,
        value: T,
        clear: Set<String> = emptySet(),
        contentType: String = "application/json",
    ): RequestBody {
        var element = ServerJsonOut.encodeToJsonElement(serializer, value)
        if (clear.isNotEmpty() && element is JsonObject) element = clear.fold(element) { obj, path -> withNull(obj, path.split('.')) }
        return RequestBody.JsonBody(element, contentType)
    }

    /** [obj] with the field at [path] set to null; a dotted path (`voice.blend`) clears a field of a nested object. */
    private fun withNull(
        obj: JsonObject,
        path: List<String>,
    ): JsonObject {
        val head = path.first()
        if (path.size == 1) return JsonObject(obj + (head to JsonNull))
        val inner = obj[head] as? JsonObject ?: JsonObject(emptyMap())
        return JsonObject(obj + (head to withNull(inner, path.drop(1))))
    }

    /** A multipart body: [FilePart]s as files, other values as text fields, nulls left out. */
    fun multipart(vararg parts: Pair<String, Any?>): RequestBody {
        val form = FormData()
        for ((name, value) in parts) {
            when (value) {
                null -> {}

                is FilePart -> {
                    if (value.fileName != null) form.append(name, value.blob, value.fileName) else form.append(name, value.blob)
                }

                else -> {
                    form.append(name, value.toString())
                }
            }
        }
        return RequestBody.Multipart(form)
    }

    fun urlEncoded(values: Map<String, String>): RequestBody =
        RequestBody.Text(
            values.entries.joinToString("&") { (k, v) -> "${encodeURIComponent(k)}=${encodeURIComponent(v)}" },
            "application/x-www-form-urlencoded",
        )

    /** A 2xx response; anything else has been thrown as an [ApiProblem]. */
    class Response(
        val status: Int,
        internal val raw: FetchResponse?,
        private val bodyText: String?,
        private val headerOf: (String) -> String?,
        internal val abort: () -> Unit,
        private val release: () -> Unit,
    ) {
        fun header(name: String): String? = headerOf(name)

        suspend fun text(): String =
            try {
                bodyText ?: raw?.text()?.await() ?: ""
            } catch (e: Throwable) {
                abort()
                throw e
            } finally {
                release()
            }

        /** The body as a `Blob` (downloads, images). */
        suspend fun blob(): dynamic =
            try {
                raw!!.blob().await()
            } catch (e: Throwable) {
                abort()
                throw e
            } finally {
                release()
            }

        /** The streaming body (`ReadableStream<Uint8Array>`); call [close] when done. */
        val body: dynamic get() = raw?.body

        /** Stop reading (aborts the request) and release it. */
        fun close() {
            abort()
            release()
        }
    }

    /** Send a request. Non-2xx answers throw an [ApiProblem]; so does a network failure (status 0). */
    suspend fun send(
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        accept: String = "application/json",
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): Response {
        val url = url(path, query)
        val head = json("Accept" to accept)
        for ((k, v) in headers) if (v != null) head[k] = v
        opts?.headers?.forEach { (k, v) -> head[k] = v }
        if (onProgress != null && body is RequestBody.Multipart) return sendXhr(method, url, head, body, onProgress, opts)

        val controller = AbortController()
        val outer = opts?.signal
        if (outer != null) {
            if (outer.aborted == true) controller.abort()
            outer.addEventListener("abort", { controller.abort() })
        }
        val job = currentCoroutineContext()[Job]
        var handle: DisposableHandle? = job?.invokeOnCompletion { cause -> if (cause != null) controller.abort() }
        val release = {
            handle?.dispose()
            handle = null
        }
        val init = json("method" to method, "headers" to head, "credentials" to "same-origin", "signal" to controller.signal)
        when (body) {
            null -> {}

            is RequestBody.JsonBody -> {
                head["Content-Type"] = body.contentType
                init["body"] = body.json.toString()
            }

            is RequestBody.Multipart -> {
                init["body"] = body.form
            }

            is RequestBody.Raw -> {
                head["Content-Type"] = body.contentType
                init["body"] = body.blob
            }

            is RequestBody.Text -> {
                head["Content-Type"] = body.contentType
                init["body"] = body.text
            }
        }
        val response: FetchResponse =
            try {
                fetch(url, init).await()
            } catch (e: Throwable) {
                // Cancelled while the answer arrived: abort, or its unread body would hold the connection open.
                controller.abort()
                release()
                if (e is CancellationException) throw e
                if (controller.signal.aborted == true && outer?.aborted == true) throw CancellationException("Request aborted")
                throw ApiProblem.network()
            }
        if (!response.ok) {
            val text =
                try {
                    response.text().await()
                } catch (e: Throwable) {
                    controller.abort()
                    if (e is CancellationException) {
                        release()
                        throw e
                    }
                    ""
                } finally {
                    release()
                }
            val problem = ApiProblem.fromResponse(response.status, response.statusText, text, response.headers.get("Retry-After"))
            onProblem(problem, opts)
            throw problem
        }
        return Response(response.status, response, null, { response.headers.get(it) }, { controller.abort() }, release)
    }

    private suspend fun sendXhr(
        method: String,
        url: String,
        head: dynamic,
        body: RequestBody.Multipart,
        onProgress: (Progress) -> Unit,
        opts: RequestOptions?,
    ): Response =
        suspendCancellableCoroutine { cont ->
            val xhr = BrowserXhr()
            xhr.open(method, url)
            xhr.withCredentials = true
            val keys = js("Object.keys")(head).unsafeCast<Array<String>>()
            for (k in keys) xhr.setRequestHeader(k, head[k].unsafeCast<String>())
            xhr.upload.onprogress = { e: dynamic ->
                onProgress(Progress(e.loaded.unsafeCast<Double>(), if (e.lengthComputable == true) e.total.unsafeCast<Double>() else 0.0))
            }
            xhr.onload = {
                val status = xhr.status
                if (status in 200..299) {
                    cont.resume(Response(status, null, xhr.responseText, { xhr.getResponseHeader(it) }, {}, {}))
                } else {
                    val problem = ApiProblem.fromResponse(status, xhr.statusText, xhr.responseText, xhr.getResponseHeader("Retry-After"))
                    onProblem(problem, opts)
                    cont.resumeWithException(problem)
                }
            }
            xhr.onerror = { if (cont.isActive) cont.resumeWithException(ApiProblem.network()) }
            xhr.onabort = { if (cont.isActive) cont.cancel() }
            cont.invokeOnCancellation { xhr.abort() }
            opts?.signal?.addEventListener("abort", { xhr.abort() })
            xhr.send(body.form)
        }

    private fun <T> decode(
        serializer: KSerializer<T>,
        method: String,
        path: String,
        text: String,
        status: Int,
    ): T =
        try {
            ServerJson.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            onDecodeError(method, path, e)
            throw ApiProblem(
                status,
                ApiProblem.UNEXPECTED_RESPONSE,
                "The server sent a response this version of Atrium can't read.",
                e.message,
            )
        } catch (e: IllegalArgumentException) {
            onDecodeError(method, path, e)
            throw ApiProblem(
                status,
                ApiProblem.UNEXPECTED_RESPONSE,
                "The server sent a response this version of Atrium can't read.",
                e.message,
            )
        }

    suspend fun <T> json(
        serializer: KSerializer<T>,
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        accept: String = "application/json",
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): T {
        val r = send(method, path, query, headers, body, accept, onProgress, opts)
        return decode(serializer, method, path, r.text(), r.status)
    }

    /** A JSON answer, or null for a `204`. */
    suspend fun <T> jsonOrNull(
        serializer: KSerializer<T>,
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        accept: String = "application/json",
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): T? {
        val r = send(method, path, query, headers, body, accept, onProgress, opts)
        val text = r.text()
        if (r.status == 204 || text.isBlank()) return null
        return decode(serializer, method, path, text, r.status)
    }

    /** Operations that answer either with a result (`200`) or with a background job (`202`). */
    suspend fun <A, B> okOrAccepted(
        ok: KSerializer<A>,
        accepted: KSerializer<B>,
        acceptedStatus: Int,
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        accept: String = "application/json",
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): OkOrAccepted<A, B> {
        val r = send(method, path, query, headers, body, accept, onProgress, opts)
        val text = r.text()
        return if (r.status == acceptedStatus) {
            OkOrAccepted(r.status, null, decode(accepted, method, path, text, r.status))
        } else {
            OkOrAccepted(r.status, decode(ok, method, path, text, r.status), null)
        }
    }

    suspend fun unit(
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ) {
        send(method, path, query, headers, body, "application/json", onProgress, opts).text()
    }

    /** A non-JSON answer (files, audio, exports): read it with [BinaryResponse.blob] or [BinaryResponse.text]. */
    suspend fun binary(
        accept: String,
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): BinaryResponse = BinaryResponse(send(method, path, query, headers, body, accept, onProgress, opts))

    /** An event stream (`text/event-stream`, streaming.md §3.1); read it with [SseResponse.next]. */
    suspend fun stream(
        method: String,
        path: String,
        query: List<Pair<String, Any?>> = emptyList(),
        headers: List<Pair<String, String?>> = emptyList(),
        body: RequestBody? = null,
        onProgress: ((Progress) -> Unit)? = null,
        opts: RequestOptions? = null,
    ): SseResponse = SseResponse(send(method, path, query, headers, body, "text/event-stream", onProgress, opts))

    /** A WebSocket to [path] on this origin (`ws:` / `wss:` like the page). */
    fun openWebSocket(
        path: String,
        protocol: String,
    ): BrowserWebSocket {
        val base = baseUrl.ifEmpty { browser.location.origin.unsafeCast<String>() }
        val wsBase = base.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return BrowserWebSocket(wsBase + path, protocol)
    }
}

/** The answer of an operation that either completes at once ([ok], `200`) or starts a job ([accepted], `202`). */
class OkOrAccepted<A, B>(
    val status: Int,
    val ok: A?,
    val accepted: B?,
)

private external fun encodeURIComponent(s: String): String

package atrium.core.server

import atrium.core.js.TextDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.await
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.js.Promise
import kotlin.js.json

/** A file-like answer (downloads, audio, avatars, exports). Read it once. */
class BinaryResponse internal constructor(
    private val response: Http.Response,
) {
    val status: Int get() = response.status

    /** `Content-Type` without parameters. */
    val contentType: String? get() = response.header("Content-Type")?.substringBefore(';')?.trim()

    /** The file name from `Content-Disposition`, if any. */
    val fileName: String? get() = contentDispositionFileName(response.header("Content-Disposition"))

    fun header(name: String): String? = response.header(name)

    suspend fun blob(): dynamic = response.blob()

    suspend fun text(): String = response.text()

    /** The body as it arrives (`ReadableStream<Uint8Array>`, e.g. audio played while it streams); then call [close]. */
    val body: dynamic get() = response.body

    /** Stop reading [body] (aborts the request) and release it. */
    fun close() = response.close()
}

/** `filename*=UTF-8''…` or `filename="…"` of a `Content-Disposition` header. */
fun contentDispositionFileName(header: String?): String? {
    if (header == null) return null
    Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let { m ->
        return runCatching { decodeURIComponent(m.groupValues[1].trim()) }.getOrNull()
    }
    return Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
        .find(header)
        ?.groupValues
        ?.get(1)
        ?.trim()
}

/** One server-sent event: `id:`, `event:` (default `message`) and the joined `data:` lines. */
data class SseEvent(
    val id: String?,
    val event: String,
    val data: String,
)

/**
 * Incremental SSE parser (HTML Living Standard §9.2.6): feed text chunks as they arrive, get complete events.
 * Comment lines (`: ping`) are skipped; `retry:` is ignored; a missing `event:` is `message`.
 */
class SseParser {
    private val buffer = StringBuilder()
    private val data = mutableListOf<String>()
    private var id: String? = null
    private var event: String? = null
    private var sawCr = false

    fun feed(chunk: String): List<SseEvent> {
        val out = mutableListOf<SseEvent>()
        for (c in chunk) {
            if (sawCr) {
                sawCr = false
                if (c == '\n') continue
            }
            when (c) {
                '\r' -> {
                    sawCr = true
                    line(buffer.toString(), out)
                    buffer.clear()
                }

                '\n' -> {
                    line(buffer.toString(), out)
                    buffer.clear()
                }

                else -> {
                    buffer.append(c)
                }
            }
        }
        return out
    }

    /** End of stream: an incomplete event at the end is dropped (as browsers do). */
    fun finish(): List<SseEvent> {
        buffer.clear()
        data.clear()
        event = null
        return emptyList()
    }

    private fun line(
        line: String,
        out: MutableList<SseEvent>,
    ) {
        if (line.isEmpty()) {
            if (data.isNotEmpty()) out += SseEvent(id, event ?: "message", data.joinToString("\n"))
            data.clear()
            event = null
            return
        }
        if (line.startsWith(":")) return
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "data" -> {
                data += value
            }

            "event" -> {
                event = value
            }

            "id" -> {
                if ('\u0000' !in value) id = value
            }

            else -> {}
        }
    }
}

/** A streaming `text/event-stream` answer. Read events with [next] until it returns null; [close] stops early. */
class SseResponse internal constructor(
    private val response: Http.Response,
) {
    private val parser = SseParser()
    private val pending = ArrayDeque<SseEvent>()
    private var reader: dynamic = null
    private val decoder = TextDecoder()
    private var ended = false

    val status: Int get() = response.status

    fun header(name: String): String? = response.header(name)

    /** The next event, or null when the stream ended. Throws [ApiProblem] (`network_error`) if it broke. */
    suspend fun next(): SseEvent? {
        while (pending.isEmpty()) {
            if (ended) return null
            if (reader == null) reader = response.body.getReader()
            val result: dynamic =
                try {
                    reader.read().unsafeCast<Promise<dynamic>>().await()
                } catch (e: Throwable) {
                    ended = true
                    response.close()
                    if (e is CancellationException) throw e
                    throw ApiProblem.network()
                }
            if (result.done == true) {
                ended = true
                pending += parser.feed(decoder.decode() + "\n")
                response.close()
            } else {
                pending += parser.feed(decoder.decode(result.value, json("stream" to true)))
            }
        }
        return pending.removeFirst()
    }

    fun close() {
        ended = true
        pending.clear()
        try {
            reader?.cancel()
        } catch (_: Throwable) {
            // already closed
        }
        response.close()
    }
}

// Lenient readers of a JSON object's primitive fields (unknown sealed variants).
internal fun rawString(
    o: JsonObject,
    key: String,
): String? = (o[key] as? JsonPrimitive)?.contentOrNull

internal fun rawInt(
    o: JsonObject,
    key: String,
): Int? = (o[key] as? JsonPrimitive)?.intOrNull

internal fun rawLong(
    o: JsonObject,
    key: String,
): Long? = (o[key] as? JsonPrimitive)?.longOrNull

internal fun rawDouble(
    o: JsonObject,
    key: String,
): Double? = (o[key] as? JsonPrimitive)?.doubleOrNull

internal fun rawBoolean(
    o: JsonObject,
    key: String,
): Boolean? = (o[key] as? JsonPrimitive)?.booleanOrNull

private external fun decodeURIComponent(s: String): String

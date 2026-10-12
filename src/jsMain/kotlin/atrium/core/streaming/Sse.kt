package atrium.core.streaming

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.arr
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.js.TextDecoder
import kotlinx.coroutines.await
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Promise
import kotlin.js.json

/**
 * Server-sent events parsing for direct-mode completions (contract/streaming.md §3): feed text chunks as they
 * arrive, get back the `data:` payloads of complete events. `[DONE]` is returned as is.
 */
class SseParser {
    private val buffer = StringBuilder()
    private val data = mutableListOf<String>()

    fun feed(chunk: String): List<String> {
        buffer.append(chunk)
        val out = mutableListOf<String>()
        while (true) {
            val nl = buffer.indexOf("\n")
            if (nl < 0) break
            val line = buffer.substring(0, nl).removeSuffix("\r")
            buffer.deleteRange(0, nl + 1)
            line(line, out)
        }
        return out
    }

    /** End of stream: a final event without its blank line. */
    fun finish(): List<String> {
        val out = mutableListOf<String>()
        if (buffer.isNotEmpty()) {
            line(buffer.toString(), out)
            buffer.clear()
        }
        if (data.isNotEmpty()) {
            out += data.joinToString("\n")
            data.clear()
        }
        return out
    }

    private fun line(
        line: String,
        out: MutableList<String>,
    ) {
        when {
            line.isEmpty() -> {
                if (data.isNotEmpty()) {
                    out += data.joinToString("\n")
                    data.clear()
                }
            }

            line.startsWith(":") -> {}

            line.startsWith("data:") -> {
                data += line.removePrefix("data:").removePrefix(" ")
            }

            else -> {}
        }
    }
}

/** Read a fetch `ReadableStream<Uint8Array>` as text chunks until it ends. */
suspend fun readText(
    body: dynamic,
    onChunk: (String) -> Unit,
) {
    val reader = body.getReader()
    val decoder = TextDecoder()
    while (true) {
        val result = (reader.read().unsafeCast<Promise<dynamic>>()).await()
        if (result.done == true) break
        onChunk(decoder.decode(result.value, json("stream" to true)))
    }
    val tail = decoder.decode()
    if (tail.isNotEmpty()) onChunk(tail)
}

/** Read an SSE response body, calling [onData] for each `data:` payload (stops at `[DONE]`). */
suspend fun readSse(
    body: dynamic,
    onData: (String) -> Unit,
) {
    val parser = SseParser()
    var done = false
    readText(body) { chunk ->
        if (done) return@readText
        for (d in parser.feed(chunk)) {
            if (d == "[DONE]") done = true
            if (!done) onData(d)
        }
    }
    if (!done) parser.finish().filter { it != "[DONE]" }.forEach(onData)
}

/**
 * Apply one direct-mode chunk (an OpenAI `chat.completion.chunk`, or the backend's `{sources}`, `{usage}`,
 * `{error}`, `{selected_model_id}` frames) to an assistant message.
 */
fun ChatMessage.applyCompletionChunk(payload: String): ChatMessage {
    val chunk = runCatching { ApiJson.parseToJsonElement(payload) }.getOrNull().obj ?: return this
    var m = this
    chunk["error"]?.let { e -> m = m.copy(error = e as? JsonObject ?: JsonObject(mapOf("content" to e))) }
    chunk["sources"].arr?.let { m = m.copy(sources = it) }
    chunk["usage"].obj?.let { m = m.copy(usage = it) }
    chunk["selected_model_id"].str?.let { m = m.copy(selectedModelId = it) }
    val delta =
        chunk["choices"]
            .arr
            ?.firstOrNull()
            ?.obj
            ?.get("delta")
            .obj
    if (delta != null) {
        val reasoning = delta["reasoning_content"].str ?: delta["reasoning"].str
        if (!reasoning.isNullOrEmpty()) {
            val event =
                JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("response.reasoning_text.delta"),
                        "item_id" to JsonPrimitive("reasoning"),
                        "output_index" to JsonPrimitive(0),
                        "content_index" to JsonPrimitive(0),
                        "delta" to JsonPrimitive(reasoning),
                    ),
                )
            m = m.copy(output = OutputItems.applyResponseStreamEvent(m.output ?: JsonArray(emptyList()), event))
        }
        delta["content"].str?.let { m = m.copy(content = m.content + it) }
    }
    return m
}

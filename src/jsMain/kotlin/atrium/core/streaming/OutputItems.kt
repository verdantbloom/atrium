package atrium.core.streaming

import atrium.core.api.arr
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reducers for assistant `output` items (OpenResponses shape, contract/socket.md §4.5).
 *
 * `output` is a list of items: `{"type": "message", "id", "status", "role", "content": [{"type": "output_text",
 * "text"}]}`, `{"type": "reasoning", ...}`, `{"type": "function_call", "call_id", "name", "arguments"}`, ...
 * Streamed `response:completion` events are deltas applied with [applyResponseStreamEvent].
 */
object OutputItems {
    /** The visible answer: the text of every `message` item, joined by a newline (reasoning excluded). */
    fun text(output: JsonArray?): String =
        output
            .orEmpty()
            .filter { it.obj?.get("type").str == "message" }
            .joinToString("\n") { item -> partsText(item.obj?.get("content")) }

    /** The text of every `reasoning` item, joined by a blank line. */
    fun reasoning(output: JsonArray?): String =
        output
            .orEmpty()
            .filter { it.obj?.get("type").str == "reasoning" }
            .joinToString("\n\n") { item -> partsText(item.obj?.get("content")) }

    /** Items of one type (`function_call`, `function_call_output`, `reasoning`, ...). */
    fun ofType(
        output: JsonArray?,
        type: String,
    ): List<JsonObject> = output.orEmpty().mapNotNull { it.obj }.filter { it["type"].str == type }

    private fun partsText(content: JsonElement?): String =
        content.arr.orEmpty().joinToString("") { part ->
            part.obj?.get("text").str ?: ""
        }

    /** Apply one streamed event (`response.output_text.delta`, `response.output_item.added`, ...). Unknown types are ignored. */
    fun applyResponseStreamEvent(
        output: JsonArray?,
        event: JsonObject,
    ): JsonArray {
        val items = output.orEmpty().toMutableList()
        val type = event["type"].str ?: return JsonArray(items)
        val itemId = event["item_id"].str
        val outputIndex = event["output_index"].long?.toInt()
        when (type) {
            "response.output_text.delta" -> {
                val idx = locate(items, itemId, outputIndex) { messageItem(itemId) }
                items[idx] =
                    appendPartText(items[idx].obj!!, "content", event["content_index"].long?.toInt() ?: 0, event["delta"].str ?: "")
            }

            "response.output_text.done" -> {
                val idx = locate(items, itemId, outputIndex) { messageItem(itemId) }
                items[idx] = setPartText(items[idx].obj!!, "content", event["content_index"].long?.toInt() ?: 0, event["text"].str ?: "")
            }

            "response.reasoning_text.delta" -> {
                val idx = locate(items, itemId, outputIndex) { reasoningItem(itemId) }
                items[idx] =
                    appendPartText(items[idx].obj!!, "content", event["content_index"].long?.toInt() ?: 0, event["delta"].str ?: "")
            }

            "response.reasoning_summary_text.delta" -> {
                val idx = locate(items, itemId, outputIndex) { reasoningItem(itemId) }
                items[idx] =
                    appendPartText(items[idx].obj!!, "summary", event["summary_index"].long?.toInt() ?: 0, event["delta"].str ?: "")
            }

            "response.output_item.added", "response.output_item.done" -> {
                val item = event["item"].obj ?: return JsonArray(items)
                val existing = items.indexOfFirst { sameItem(it, item["id"].str ?: item["call_id"].str) }
                when {
                    existing >= 0 -> items[existing] = item
                    outputIndex != null && outputIndex in 0..items.size -> items.add(outputIndex, item)
                    else -> items.add(item)
                }
            }

            "response.function_call_arguments.delta" -> {
                val idx = items.indexOfFirst { sameItem(it, itemId) }
                if (idx >= 0) {
                    val item = items[idx].obj!!
                    items[idx] =
                        JsonObject(item + ("arguments" to JsonPrimitive((item["arguments"].str ?: "") + (event["delta"].str ?: ""))))
                }
            }

            "response.function_call_arguments.done" -> {
                val idx = items.indexOfFirst { sameItem(it, itemId) }
                if (idx >= 0) {
                    items[idx] = JsonObject(items[idx].obj!! + ("arguments" to (event["arguments"] ?: JsonPrimitive(""))))
                }
            }

            "response.completed" -> {
                event["response"]
                    .obj
                    ?.get("output")
                    .arr
                    ?.let { return it }
            }
        }
        return JsonArray(items)
    }

    private fun sameItem(
        item: JsonElement,
        id: String?,
    ): Boolean = id != null && (item.obj?.get("id").str == id || item.obj?.get("call_id").str == id)

    /** Index of the item with [id], or a new item inserted at [outputIndex] (appended when out of range). */
    private fun locate(
        items: MutableList<JsonElement>,
        id: String?,
        outputIndex: Int?,
        create: () -> JsonObject,
    ): Int {
        val found = items.indexOfFirst { sameItem(it, id) }
        if (found >= 0) return found
        if (id == null && outputIndex != null && outputIndex in items.indices) return outputIndex
        val at = if (outputIndex != null && outputIndex in 0..items.size) outputIndex else items.size
        items.add(at, create())
        return at
    }

    private fun messageItem(id: String?) =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("message"),
                "id" to (id?.let { JsonPrimitive(it) } ?: JsonNull),
                "status" to JsonPrimitive("in_progress"),
                "role" to JsonPrimitive("assistant"),
                "content" to JsonArray(emptyList()),
            ),
        )

    private fun reasoningItem(id: String?) =
        JsonObject(
            mapOf(
                "type" to JsonPrimitive("reasoning"),
                "id" to (id?.let { JsonPrimitive(it) } ?: JsonNull),
                "status" to JsonPrimitive("in_progress"),
                "content" to JsonArray(emptyList()),
                "summary" to JsonNull,
            ),
        )

    private fun appendPartText(
        item: JsonObject,
        field: String,
        index: Int,
        delta: String,
    ): JsonObject {
        val parts = item[field].arr.orEmpty().toMutableList()
        while (parts.size <= index) parts.add(textPart(""))
        val old = parts[index].obj?.get("text").str ?: ""
        parts[index] = JsonObject((parts[index].obj ?: textPart("")) + ("text" to JsonPrimitive(old + delta)))
        return JsonObject(item + (field to JsonArray(parts)))
    }

    private fun setPartText(
        item: JsonObject,
        field: String,
        index: Int,
        text: String,
    ): JsonObject {
        val parts = item[field].arr.orEmpty().toMutableList()
        while (parts.size <= index) parts.add(textPart(""))
        parts[index] = JsonObject((parts[index].obj ?: textPart("")) + ("text" to JsonPrimitive(text)))
        return JsonObject(item + (field to JsonArray(parts)))
    }

    private fun textPart(text: String) = JsonObject(mapOf("type" to JsonPrimitive("output_text"), "text" to JsonPrimitive(text)))
}

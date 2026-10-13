package atrium.features.messagerender

import atrium.core.api.ApiJson
import atrium.core.api.ChatMessage
import atrium.core.api.arr
import atrium.core.api.double
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.streaming.OutputItems
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.max
import kotlin.math.roundToLong

/** The result of a tool call (`function_call_output`). */
data class ToolResult(
    val text: String,
    val images: List<String>,
    val failed: Boolean,
)

/** What a code run printed. */
data class CodeOutput(
    val stdout: String,
    val stderr: String,
    val result: String,
    val images: List<String>,
)

/** One piece of a reply's body, in the order the model produced it. */
sealed class Block {
    abstract val key: String

    /** A thinking block. [seconds] is null while it runs (or when unknown). */
    data class Reasoning(
        override val key: String,
        val text: String,
        val done: Boolean,
        val seconds: Long?,
    ) : Block()

    /** Answer text (markdown). */
    data class Text(
        override val key: String,
        val markdown: String,
    ) : Block()

    /** A function/tool call with its arguments (raw text, usually JSON) and result once it ran. */
    data class ToolCall(
        override val key: String,
        val name: String,
        val arguments: String,
        val status: String?,
        val result: ToolResult?,
    ) : Block()

    /** A code-interpreter run (the server's `<namespace>:code_interpreter` items and `code_execution` events). */
    data class CodeRun(
        override val key: String,
        val lang: String,
        val code: String,
        val output: CodeOutput?,
        val done: Boolean,
        val seconds: Long?,
    ) : Block()
}

/**
 * Splits a message into [Block]s. Assistant `output` items are authoritative (contract/streaming.md §4.3); messages
 * without items (user messages, direct-mode replies, older chats) use `content`, where leading reasoning tags
 * (`<think>…</think>` and the other default pairs) become a reasoning block.
 */
object Blocks {
    /** The server namespaces its code-interpreter output items (`<server>:code_interpreter`); match on the name. */
    private const val CODE_INTERPRETER_SUFFIX = ":code_interpreter"

    fun isCodeInterpreter(type: String?): Boolean = type?.endsWith(CODE_INTERPRETER_SUFFIX) == true

    fun of(
        message: ChatMessage,
        streaming: Boolean,
    ): List<Block> {
        val items = message.output.orEmpty().mapNotNull { it.obj }
        val known = items.filter { it["type"].str.let { t -> t in setOf("message", "reasoning", "function_call") || isCodeInterpreter(t) } }
        val blocks = if (known.isEmpty()) fromContent(message.content, streaming) else fromOutput(items, message.content, streaming)
        val runs = codeExecutions(message.codeExecutions, streaming)
        return blocks + runs
    }

    private fun fromOutput(
        items: List<JsonObject>,
        content: String,
        streaming: Boolean,
    ): List<Block> {
        val outputs = items.filter { it["type"].str == "function_call_output" }.associateBy { it["call_id"].str }
        // An edited reply keeps its old output items but has new content: show the content.
        val itemText = OutputItems.text(JsonArray(items))
        val edited = !streaming && content.isNotBlank() && itemText.trim() != content.trim()
        var textShown = false
        val out = mutableListOf<Block>()
        items.forEachIndexed { i, item ->
            val key = item["id"].str ?: item["call_id"].str ?: "item-$i"
            val type = item["type"].str
            when {
                type == "message" -> {
                    if (edited) {
                        if (!textShown) out += Block.Text(key, content)
                        textShown = true
                    } else {
                        val text = partsText(item["content"])
                        if (text.isNotEmpty()) out += Block.Text(key, text)
                    }
                }

                type == "reasoning" -> {
                    val text = partsText(item["content"]).ifEmpty { partsText(item["summary"]) }
                    val done = item["status"].str == "completed" || item["ended_at"] != null || !streaming
                    out += Block.Reasoning(key, text, done, if (done) seconds(item) else null)
                }

                type == "function_call" -> {
                    val callId = item["call_id"].str
                    out +=
                        Block.ToolCall(
                            key = key,
                            name = item["name"].str ?: "tool",
                            arguments = item["arguments"].let { it.str ?: it?.toString() ?: "" },
                            status = item["status"].str,
                            result = outputs[callId]?.let(::toolResult),
                        )
                }

                isCodeInterpreter(type) -> {
                    val done = item["status"].str == "completed" || !streaming
                    out +=
                        Block.CodeRun(
                            key = key,
                            lang = item["lang"].str ?: item.path("attributes", "lang") ?: "python",
                            code = (item["code"].str ?: "").trim('\n'),
                            output = codeOutput(item["output"]),
                            done = done,
                            seconds = if (done) seconds(item) else null,
                        )
                }
            }
        }
        if (edited && !textShown) out += Block.Text("content", content)
        return out
    }

    private fun JsonObject.path(
        a: String,
        b: String,
    ): String? = this[a].obj?.get(b).str

    /** Reasoning tags the server recognises by default (contract/streaming.md §4.3), as open → close. */
    private val reasoningTags =
        listOf(
            "<think>" to "</think>",
            "<thinking>" to "</thinking>",
            "<reason>" to "</reason>",
            "<reasoning>" to "</reasoning>",
            "<thought>" to "</thought>",
            "<Thought>" to "</Thought>",
            "<|begin_of_thought|>" to "<|end_of_thought|>",
            "◁think▷" to "◁/think▷",
        )

    /** `content` with leading reasoning tags split off. An unclosed tag is a reasoning block that is still running. */
    fun fromContent(
        content: String,
        streaming: Boolean,
    ): List<Block> {
        val trimmed = content.trimStart()
        for ((open, close) in reasoningTags) {
            if (!trimmed.startsWith(open)) continue
            val body = trimmed.substring(open.length)
            val end = body.indexOf(close)
            return if (end < 0) {
                listOf(Block.Reasoning("reasoning-0", body.trim(), done = !streaming, seconds = null))
            } else {
                val rest = body.substring(end + close.length)
                listOf(Block.Reasoning("reasoning-0", body.substring(0, end).trim(), done = true, seconds = null)) +
                    fromContent(rest, streaming).map { if (it is Block.Reasoning) it.copy(key = "reasoning-1") else it }
            }
        }
        return if (content.isBlank()) emptyList() else listOf(Block.Text("content", content))
    }

    private fun partsText(content: JsonElement?): String =
        content.str ?: content.arr.orEmpty().joinToString("") { part -> part.obj?.get("text").str ?: "" }

    private fun seconds(item: JsonObject): Long? {
        item["duration"].double?.let { return max(0L, it.roundToLong()) }
        val start = item["started_at"].double ?: return null
        val end = item["ended_at"].double ?: return null
        return max(0L, (end - start).roundToLong())
    }

    private fun toolResult(item: JsonObject): ToolResult {
        val output = item["output"]
        val texts = mutableListOf<String>()
        val images = mutableListOf<String>()
        output.str?.let { texts += it }
        for (part in output.arr.orEmpty()) {
            val p = part.obj ?: continue
            when (p["type"].str) {
                "input_image", "output_image", "image" -> {
                    (p["image_url"].str ?: p["image_url"].obj?.get("url").str ?: p["url"].str)?.let { images += it }
                }

                else -> {
                    p["text"].str?.let { texts += it }
                }
            }
        }
        return ToolResult(texts.joinToString("\n"), images, failed = item["status"].str == "failed")
    }

    private fun codeOutput(output: JsonElement?): CodeOutput? {
        if (output == null || output is kotlinx.serialization.json.JsonNull) return null
        output.str?.let { return CodeOutput(stdout = it, stderr = "", result = "", images = emptyList()) }
        val o = output.obj ?: return null
        val images = o["files"].arr.orEmpty().mapNotNull { it.obj?.get("url").str ?: it.str }
        return CodeOutput(
            stdout = (o["stdout"] ?: o["output"]).str ?: "",
            stderr = (o["stderr"] ?: o["error"]).str ?: "",
            result = o["result"].let { it.str ?: it?.takeIf { e -> e !is kotlinx.serialization.json.JsonNull }?.toString() } ?: "",
            images = images,
        )
    }

    /** `message.code_executions` (from `source` events of type `code_execution`): `{id, name?, code, language, result?}`. */
    private fun codeExecutions(
        list: JsonArray?,
        streaming: Boolean,
    ): List<Block> =
        list.orEmpty().mapIndexedNotNull { i, e ->
            val o = e.obj ?: return@mapIndexedNotNull null
            val result = o["result"].obj
            Block.CodeRun(
                key = "exec-" + (o["id"].str ?: i.toString()),
                lang = o["language"].str ?: "python",
                code = o["code"].str ?: "",
                output = result?.let(::codeOutput),
                done = result != null || !streaming,
                seconds = null,
            )
        }

    /** Pretty-prints JSON text (tool arguments and results); anything else is returned as is. */
    fun prettyJson(text: String): String {
        val t = text.trim()
        if (!(t.startsWith("{") || t.startsWith("["))) return text
        return try {
            val el = ApiJson.parseToJsonElement(t)
            pretty.encodeToString(JsonElement.serializer(), el)
        } catch (_: Throwable) {
            text
        }
    }

    private val pretty =
        kotlinx.serialization.json.Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }

    /** Whether [text] is JSON (so it is shown as a JSON code block). */
    fun isJson(text: String): Boolean {
        val t = text.trim()
        if (!(t.startsWith("{") || t.startsWith("["))) return false
        return try {
            ApiJson.parseToJsonElement(t)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

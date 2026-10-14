package atrium.features.messagerender

import atrium.core.server.CodeExecutionPart
import atrium.core.server.EmbedPart
import atrium.core.server.FilePart
import atrium.core.server.FileRef
import atrium.core.server.Message
import atrium.core.server.MessagePart
import atrium.core.server.MessagePartUnknown
import atrium.core.server.ReasoningPart
import atrium.core.server.ServerJson
import atrium.core.server.TextPart
import atrium.core.server.ToolCallPart
import atrium.core.server.ToolCallStatus
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToLong

/** One piece of a reply's body, in the order the model produced it (the reply's `parts`, streaming.md §3.3). */
sealed class Block {
    abstract val key: String

    /** A thinking block. [seconds] is null while it runs. */
    data class Reasoning(
        override val key: String,
        val text: String,
        val done: Boolean,
        val seconds: Long?,
        val redacted: Boolean,
    ) : Block()

    /** Answer text (markdown). */
    data class Text(
        override val key: String,
        val markdown: String,
    ) : Block()

    /** A tool call: its arguments (JSON text, or the raw draft while the model writes them) and its result. */
    data class ToolCall(
        override val key: String,
        val id: String,
        val name: String,
        val arguments: String,
        val status: ToolCallStatus,
        val resultText: String?,
        val resultFiles: List<FileRef>,
        val failed: Boolean,
        val truncated: Boolean,
    ) : Block()

    /** Code the model ran (the code interpreter), with what it printed. */
    data class CodeRun(
        override val key: String,
        val lang: String,
        val code: String,
        /** `running`, `succeeded`, `failed`, `timeout`, ... */
        val status: String,
        val stdout: String,
        val stderr: String,
        val result: String?,
        val files: List<FileRef>,
        val seconds: Double?,
        /** `browser` (Pyodide) or `jupyter`. */
        val executedBy: String,
    ) : Block() {
        val running: Boolean get() = status == "running" || status == "pending"
        val failed: Boolean get() = status == "failed" || status == "error" || status == "timeout"
    }

    /** A generated file (an image, a plot, a document a tool made). */
    data class File(
        override val key: String,
        val file: FileRef,
        val origin: String,
    ) : Block() {
        val isImage: Boolean get() = file.mediaType.startsWith("image/") && file.mediaType != "image/svg+xml"
    }

    /** Rich content shown in a sandboxed frame. */
    data class Embed(
        override val key: String,
        val title: String?,
        val url: String?,
        val html: String?,
    ) : Block()
}

/**
 * Splits a reply into [Block]s, one per part. Parts the client does not know are skipped (README §4). A reply with
 * no parts at all (imported, or written before parts existed) shows its `content` as one text block.
 */
object Blocks {
    fun of(
        message: Message,
        argumentDrafts: Map<String, String> = emptyMap(),
    ): List<Block> {
        val blocks = message.parts.mapIndexedNotNull { i, part -> block(i, part, argumentDrafts) }
        if (blocks.none { it is Block.Text } && message.content.isNotBlank()) {
            // `content` without text parts (an import); put it after reasoning and before the rest.
            val at = blocks.indexOfFirst { it !is Block.Reasoning }.let { if (it < 0) blocks.size else it }
            return blocks.take(at) + Block.Text("content", message.content) + blocks.drop(at)
        }
        return blocks
    }

    private fun block(
        index: Int,
        part: MessagePart,
        drafts: Map<String, String>,
    ): Block? {
        val key = "p$index"
        return when (part) {
            is TextPart -> {
                if (part.text.isEmpty()) null else Block.Text(key, part.text)
            }

            is ReasoningPart -> {
                Block.Reasoning(
                    key,
                    part.text,
                    done = part.durationMs != null,
                    seconds = part.durationMs?.let { (it / 1000.0).roundToLong() },
                    redacted = part.redacted,
                )
            }

            is ToolCallPart -> {
                val draft = drafts[part.id]
                val args =
                    when {
                        draft != null && draft.isNotEmpty() -> draft
                        part.arguments.isEmpty() && draft != null -> ""
                        else -> json(part.arguments)
                    }
                Block.ToolCall(
                    key = key,
                    id = part.id,
                    name = part.displayName.ifBlank { part.name },
                    arguments = args,
                    status = part.status,
                    resultText = part.result?.text,
                    resultFiles = part.result?.files.orEmpty(),
                    failed = part.result?.isError == true || part.status == ToolCallStatus.Failed,
                    truncated = part.result?.truncated == true,
                )
            }

            is CodeExecutionPart -> {
                Block.CodeRun(
                    key = key,
                    lang = part.language.ifBlank { "python" },
                    code = part.code.trim('\n'),
                    status = part.status,
                    stdout = part.stdout,
                    stderr = part.stderr,
                    result = part.result,
                    files = part.files,
                    seconds = part.durationMs?.let { it / 1000.0 },
                    executedBy = part.executedBy,
                )
            }

            is FilePart -> {
                Block.File(key, part.file, part.origin)
            }

            is EmbedPart -> {
                if (part.html.isNullOrBlank() && part.url.isNullOrBlank()) null else Block.Embed(key, part.title, part.url, part.html)
            }

            is MessagePartUnknown -> {
                null
            }
        }
    }

    private fun json(o: JsonObject): String = pretty.encodeToString(JsonElement.serializer(), o)

    /** Pretty-prints JSON text (tool arguments and results); anything else is returned as is. */
    fun prettyJson(text: String): String {
        val t = text.trim()
        if (!(t.startsWith("{") || t.startsWith("["))) return text
        return try {
            pretty.encodeToString(JsonElement.serializer(), ServerJson.parseToJsonElement(t))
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
            ServerJson.parseToJsonElement(t)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

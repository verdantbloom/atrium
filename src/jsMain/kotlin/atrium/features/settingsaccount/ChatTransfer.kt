package atrium.features.settingsaccount

import atrium.core.api.ApiJson
import atrium.core.api.bool
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.js.Date

/** A file that can't be imported (the message is shown to the user). */
class ImportProblem(
    message: String,
) : Exception(message)

/**
 * Chat export and import files. Export: the server's NDJSON (`GET /api/v1/chats/all`, one chat record per line) saved
 * as one JSON array. Import: that file (or NDJSON, or bare chat objects) turned into `ChatImportForm`s.
 */
object ChatTransfer {
    private val pretty = Json { prettyPrint = true }

    /** The chat records of the server's NDJSON export (blank lines skipped). */
    fun parseNdjson(text: String): List<JsonObject> =
        text
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { runCatching { ApiJson.parseToJsonElement(it) }.getOrNull() as? JsonObject }
            .toList()

    /** The export file's content: a JSON array of the chat records. */
    fun exportFile(records: List<JsonObject>): String = pretty.encodeToString(JsonElement.serializer(), JsonArray(records))

    /** `atrium-chats-2026-10-12.json` */
    fun exportFileName(now: Date = Date()): String {
        fun pad(n: Int) = n.toString().padStart(2, '0')
        return "atrium-chats-${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}.json"
    }

    /**
     * The import forms in a file: a JSON array (or NDJSON) of exported chat records (`{"chat": {...}, "meta": ...}`)
     * or of bare chats (`{"title": ..., "history": ...}`). Entries that aren't chats are skipped; a file without any
     * chat throws [ImportProblem].
     */
    fun importForms(text: String): List<JsonObject> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ImportProblem("The file is empty.")
        val whole = runCatching { ApiJson.parseToJsonElement(trimmed) }.getOrNull()
        val entries: List<JsonElement> =
            when (whole) {
                is JsonArray -> whole
                is JsonObject -> listOf(whole)
                else -> parseNdjson(trimmed).ifEmpty { throw ImportProblem("This file isn't JSON. Choose a chat export (.json).") }
            }
        val forms = entries.mapNotNull { (it as? JsonObject)?.let(::toForm) }
        if (forms.isEmpty()) throw ImportProblem("No chats found in this file.")
        return forms
    }

    /** One `ChatImportForm`, or null when [entry] isn't a chat. */
    fun toForm(entry: JsonObject): JsonObject? {
        val record = entry["chat"].obj
        val chat = record ?: entry.takeIf { "history" in it || "messages" in it } ?: return null
        val title = chat["title"]
        if (title != null && title !is JsonPrimitive) return null
        if (title is JsonPrimitive && !title.isString) return null
        val form = linkedMapOf<String, JsonElement>("chat" to chat)
        form["meta"] = (if (record != null) entry["meta"].obj else null) ?: JsonObject(emptyMap())
        if (record != null) {
            entry["pinned"].bool?.let { form["pinned"] = JsonPrimitive(it) }
            entry["archived"].bool?.let { form["archived"] = JsonPrimitive(it) }
            entry["folder_id"].str?.let { form["folder_id"] = JsonPrimitive(it) }
            entry["created_at"].long?.let { form["created_at"] = JsonPrimitive(it) }
            entry["updated_at"].long?.let { form["updated_at"] = JsonPrimitive(it) }
        }
        return JsonObject(form)
    }
}

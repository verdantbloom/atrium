package atrium.features.messagerender

import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.double
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.api.strOrNumber
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What kind of thing a source is (picks the icon and the label in the sources panel). */
enum class SourceKind {
    File,
    Knowledge,
    Web,
    Tool,
    Other,
}

/** One retrieved passage of a source. */
data class SourcePassage(
    val text: String,
    /** Relevance as the server reports it (`distances[i]`), when it is a number. */
    val score: Double?,
)

/** A numbered source: what the inline `[n]` markers of the reply point at. */
data class CitedSource(
    val n: Int,
    val key: String,
    val title: String,
    /** An http(s) link to the original, when there is one. */
    val url: String?,
    val kind: SourceKind,
    val passages: List<SourcePassage>,
)

/**
 * Turns `message.sources` (`[{source: {...}, document: [...], metadata: [...], distances?: [...]}]`) into numbered
 * sources.
 *
 * The numbering follows the server's RAG context: every document gets `<source id="n">`, where `n` numbers the distinct
 * `metadata.source` (else `source.id`) values in order of appearance. The model cites with those numbers, so `[2]` in
 * the reply means the second distinct key. Sources without documents (rare) are appended after the numbered ones.
 */
object Citations {
    fun of(sources: JsonArray?): List<CitedSource> {
        val groups = LinkedHashMap<String, Group>()
        val extra = mutableListOf<Group>()
        for (element in sources.orEmpty()) {
            val entry = element.obj ?: continue
            val src = entry["source"].obj ?: JsonObject(emptyMap())
            val documents = entry["document"].arr.orEmpty()
            val metadatas = entry["metadata"].arr.orEmpty()
            val distances = entry["distances"].arr.orEmpty()
            val toolResult = entry["tool_result"].bool == true
            if (documents.isEmpty()) {
                val key = truthy(src["id"]) ?: src["url"].str ?: src["name"].str ?: continue
                extra += Group(key, src, null, toolResult)
                continue
            }
            for (i in documents.indices) {
                val meta = metadatas.getOrNull(i).obj ?: JsonObject(emptyMap())
                val key = truthy(meta["source"]) ?: truthy(src["id"]) ?: "N/A"
                val group = groups.getOrPut(key) { Group(key, src, meta, toolResult) }
                group.passages += SourcePassage(documents[i].str ?: documents[i].toString(), distances.getOrNull(i).double)
            }
        }
        val numbered = groups.values.toList()
        val tail = extra.filter { e -> numbered.none { it.key == e.key } }.distinctBy { it.key }
        return (numbered + tail).mapIndexed { i, g -> g.toSource(i + 1) }
    }

    private class Group(
        val key: String,
        val src: JsonObject,
        val meta: JsonObject?,
        val toolResult: Boolean,
    ) {
        val passages = mutableListOf<SourcePassage>()

        fun toSource(n: Int): CitedSource {
            val m = meta ?: JsonObject(emptyMap())
            val url =
                listOf(m["link"].str, m["url"].str, m["source"].str, src["url"].str, key)
                    .firstOrNull { it != null && isWebLink(it) }
            val title =
                listOf(m["title"].str, m["name"].str, src["name"].str, url, key)
                    .firstOrNull { !it.isNullOrBlank() && it != "N/A" } ?: "Source $n"
            val kind =
                when {
                    toolResult -> SourceKind.Tool
                    src["type"].str == "file" -> SourceKind.File
                    src["type"].str == "collection" -> SourceKind.Knowledge
                    src["type"].str == "web_search" || url != null -> SourceKind.Web
                    m["file_id"] != null -> SourceKind.File
                    else -> SourceKind.Other
                }
            return CitedSource(n, key, title, url, kind, passages.toList())
        }
    }

    /** Python truthiness of a JSON scalar, as the key: non-empty strings and non-zero numbers. */
    private fun truthy(e: JsonElement?): String? {
        val p = e as? JsonPrimitive ?: return null
        val s = p.strOrNumber ?: return null
        if (s.isEmpty() || (!p.isString && (s == "0" || s == "0.0" || s == "false"))) return null
        return s
    }

    fun isWebLink(s: String): Boolean = s.startsWith("https://") || s.startsWith("http://")

    /** Host of a link without `www.` (`https://www.example.org/a` → `example.org`), or null. */
    fun host(url: String?): String? {
        if (url == null || !isWebLink(url)) return null
        val rest = url.substringAfter("://")
        val host =
            rest
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
        return host.removePrefix("www.").ifEmpty { null }
    }

    /** Parse the numbers of a citation marker body (`1`, `1, 3`, `2,4`); null when it is not one. */
    fun markerNumbers(body: String): List<Int>? {
        val parts = body.split(',').map { it.trim() }
        if (parts.isEmpty() || parts.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) }) return null
        return parts.map { it.toInt() }
    }
}

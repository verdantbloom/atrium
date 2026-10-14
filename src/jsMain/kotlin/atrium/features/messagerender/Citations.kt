package atrium.features.messagerender

import atrium.core.server.Citation

/** What kind of thing a source is (picks the icon and the label in the sources panel). */
enum class SourceKind {
    File,
    Knowledge,
    Web,
    Note,
    Tool,
    Memory,
    Other,
}

/** One passage of a source the model was given. */
data class SourcePassage(
    val text: String,
    /** Relevance 0–1 after reranking, when known. */
    val score: Double?,
    val page: Int?,
    /** Heading path or section ("Results > Q3"). */
    val location: String?,
)

/** A numbered source: what the inline `[n]` markers of the reply point at. */
data class CitedSource(
    val n: Int,
    val title: String,
    /** An http(s) link to the original, when there is one. */
    val url: String?,
    val kind: SourceKind,
    val passages: List<SourcePassage>,
    /** The stored file, for files and knowledge chunks (a link to its content). */
    val fileId: String?,
)

/**
 * The reply's `citations` (streaming.md §5.4): every source given to the model has a number (`index`, 1-based, in
 * the order sources entered the context); the model cites with `[n]`. Markers without a matching citation stay text.
 */
object Citations {
    fun of(citations: List<Citation>): List<CitedSource> =
        citations
            .sortedBy { it.index }
            .distinctBy { it.index }
            .map { c ->
                val url = c.url?.takeIf { isWebLink(it) } ?: c.sourceId.takeIf { c.sourceType == "web" && isWebLink(it) }
                CitedSource(
                    n = c.index,
                    title = c.title.ifBlank { url?.let { host(it) } ?: "Source ${c.index}" },
                    url = url,
                    kind = kindOf(c.sourceType),
                    passages = c.snippets.map { SourcePassage(it.text, it.score, it.page, it.location) },
                    fileId = c.fileId,
                )
            }

    fun kindOf(sourceType: String): SourceKind =
        when (sourceType) {
            "file" -> SourceKind.File
            "knowledge" -> SourceKind.Knowledge
            "web" -> SourceKind.Web
            "note" -> SourceKind.Note
            "tool" -> SourceKind.Tool
            "memory" -> SourceKind.Memory
            else -> SourceKind.Other
        }

    /**
     * The titles by number for the markdown renderer: `titles[n - 1]` is source n's title; numbers without a source
     * are null (their markers stay plain text).
     */
    fun titlesByNumber(sources: List<CitedSource>): List<String?> {
        val max = sources.maxOfOrNull { it.n } ?: return emptyList()
        val byN = sources.associateBy { it.n }
        return (1..max).map { byN[it]?.title }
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

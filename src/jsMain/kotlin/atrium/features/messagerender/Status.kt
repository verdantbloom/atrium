package atrium.features.messagerender

import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.i18n.t
import kotlinx.serialization.json.JsonArray

/** A link a status step visited (web search results). */
data class StatusLink(
    val url: String,
    val title: String?,
)

/** One visible step of `message.statusHistory`, in our words. */
data class StatusStep(
    val action: String?,
    val text: String,
    val done: Boolean,
    val error: Boolean,
    val links: List<StatusLink>,
    val queries: List<String>,
)

/**
 * The status lines of a reply (contract/socket.md §4.3 `status`): `{action?, description?, done, hidden?, error?,
 * query?, queries?, urls?, items?, count?}`. Hidden steps are dropped; known actions get our own wording, anything
 * else shows the server's `description` (or the action name).
 */
object Status {
    fun steps(history: JsonArray?): List<StatusStep> =
        history.orEmpty().mapNotNull { e ->
            val o = e.obj ?: return@mapNotNull null
            if (o["hidden"].bool == true) return@mapNotNull null
            val action = o["action"].str
            val done = o["done"].bool == true
            val error = o["error"].bool == true
            val queries = o["queries"].arr?.mapNotNull { it.str }?.filter { it.isNotBlank() } ?: listOfNotNull(o["query"].str)
            val items = o["items"].arr.orEmpty().mapNotNull { it.obj }
            val links =
                items.mapNotNull { it["link"].str?.let { url -> StatusLink(url, it["title"].str) } }.ifEmpty {
                    o["urls"].arr?.mapNotNull { it.str?.let { url -> StatusLink(url, null) } }.orEmpty()
                }
            val description = o["description"].str
            val count = o["count"].long?.toInt() ?: links.size
            val text = wording(action, description, done, error, queries, count) ?: return@mapNotNull null
            StatusStep(action, text, done, error, links.filter { Citations.isWebLink(it.url) }, queries)
        }

    private fun quoted(queries: List<String>) = queries.joinToString(", ") { "“$it”" }

    private fun wording(
        action: String?,
        description: String?,
        done: Boolean,
        error: Boolean,
        queries: List<String>,
        count: Int,
    ): String? {
        if (error) return description?.let { fill(it, count) } ?: t("message-render.status.failed", "Something went wrong")
        return when (action) {
            "web_search" -> {
                when {
                    !done -> t("message-render.status.web", "Searching the web")
                    count > 0 -> t("message-render.status.web-done", "Searched {n} sites", "n" to count)
                    else -> description?.let { fill(it, count) } ?: t("message-render.status.web-none", "No web results")
                }
            }

            "web_search_queries_generated" -> {
                if (queries.isEmpty()) {
                    t("message-render.status.web", "Searching the web")
                } else {
                    t("message-render.status.web-queries", "Searching the web for {q}", "q" to quoted(queries))
                }
            }

            "queries_generated" -> {
                if (queries.isEmpty()) {
                    t("message-render.status.files", "Reading your files")
                } else {
                    t("message-render.status.files-queries", "Looking up {q}", "q" to quoted(queries))
                }
            }

            "sources_retrieved" -> {
                when (count) {
                    0 -> t("message-render.status.sources-none", "No matching sources")
                    1 -> t("message-render.status.sources-one", "Found 1 source")
                    else -> t("message-render.status.sources", "Found {n} sources", "n" to count)
                }
            }

            "knowledge_search" -> {
                if (queries.isEmpty()) {
                    t("message-render.status.knowledge", "Searching knowledge")
                } else {
                    t("message-render.status.knowledge-query", "Searching knowledge for {q}", "q" to quoted(queries))
                }
            }

            else -> {
                description?.let { fill(it, count) } ?: action?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
            }
        }
    }

    /** The server's descriptions may carry `{{count}}`. */
    private fun fill(
        text: String,
        count: Int,
    ) = text.replace("{{count}}", count.toString())
}

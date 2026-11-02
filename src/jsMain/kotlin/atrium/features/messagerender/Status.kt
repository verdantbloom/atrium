package atrium.features.messagerender

import atrium.core.i18n.t
import atrium.core.server.MessageProgressEvent
import atrium.core.server.StatusStep

/** A link a status step visited (web search results, fetched pages). */
data class StatusLink(
    val url: String,
    val title: String?,
)

/** One visible step of the reply's progress list (`statusSteps`), in our words. */
data class StatusLine(
    val id: String,
    val kind: String,
    val text: String,
    val done: Boolean,
    val error: Boolean,
    val links: List<StatusLink>,
    val queries: List<String>,
)

/**
 * The progress lines of a reply (`StatusStep`, streaming.md §5): upserted by `id` while the run goes on. Hidden
 * steps are dropped; known kinds get our own wording, anything else shows the server's `text` (which may hold
 * `{{count}}`).
 */
object Status {
    fun lines(steps: List<StatusStep>): List<StatusLine> =
        steps.filter { !it.hidden }.map { s ->
            val queries = s.queries.filter { it.isNotBlank() }
            val links = s.links.filter { Citations.isWebLink(it.url) }.map { StatusLink(it.url, it.title) }
            StatusLine(
                id = s.id,
                kind = s.kind,
                text = wording(s.kind, s.text, s.done, s.error, queries, s.count ?: links.size.takeIf { it > 0 }),
                done = s.done,
                error = s.error,
                links = links,
                queries = queries,
            )
        }

    private fun quoted(queries: List<String>) = queries.joinToString(", ") { "“$it”" }

    fun wording(
        kind: String,
        serverText: String,
        done: Boolean,
        error: Boolean,
        queries: List<String>,
        count: Int?,
    ): String {
        val server = fill(serverText, count)
        if (error) return server.ifBlank { t("message-render.status.failed", "Something went wrong") }
        return when (kind) {
            "query_generation" -> {
                when {
                    !done -> t("message-render.status.queries", "Working out what to search for")
                    queries.isNotEmpty() -> t("message-render.status.queries-done", "Searching for {q}", "q" to quoted(queries))
                    else -> server.ifBlank { t("message-render.status.queries", "Working out what to search for") }
                }
            }

            "web_search" -> {
                when {
                    !done && queries.isNotEmpty() -> {
                        t(
                            "message-render.status.web-queries",
                            "Searching the web for {q}",
                            "q" to quoted(queries),
                        )
                    }

                    !done -> {
                        t("message-render.status.web", "Searching the web")
                    }

                    count == null -> {
                        server.ifBlank { t("message-render.status.web-done", "Searched the web") }
                    }

                    count == 0 -> {
                        t("message-render.status.web-none", "No web results")
                    }

                    count == 1 -> {
                        t("message-render.status.web-one", "Searched 1 site")
                    }

                    else -> {
                        t("message-render.status.web-count", "Searched {n} sites", "n" to count)
                    }
                }
            }

            "knowledge_search" -> {
                when {
                    !done && queries.isNotEmpty() -> {
                        t(
                            "message-render.status.knowledge-query",
                            "Searching knowledge for {q}",
                            "q" to quoted(queries),
                        )
                    }

                    !done -> {
                        t("message-render.status.knowledge", "Searching knowledge")
                    }

                    count == null -> {
                        server.ifBlank { t("message-render.status.knowledge-done", "Searched knowledge") }
                    }

                    count == 0 -> {
                        t("message-render.status.sources-none", "No matching sources")
                    }

                    count == 1 -> {
                        t("message-render.status.sources-one", "Found 1 source")
                    }

                    else -> {
                        t("message-render.status.sources", "Found {n} sources", "n" to count)
                    }
                }
            }

            "file_reading" -> {
                if (done) {
                    server.ifBlank { t("message-render.status.files-done", "Read your files") }
                } else {
                    server.ifBlank { t("message-render.status.files", "Reading your files") }
                }
            }

            "waiting_input" -> {
                if (done) {
                    server.ifBlank {
                        t(
                            "message-render.status.answered",
                            "Answered",
                        )
                    }
                } else {
                    t("message-render.status.waiting", "Waiting for you")
                }
            }

            "code" -> {
                server.ifBlank {
                    if (done) {
                        t(
                            "message-render.status.code-done",
                            "Ran code",
                        )
                    } else {
                        t("message-render.status.code", "Running code")
                    }
                }
            }

            "context_summary" -> {
                if (done) {
                    t("message-render.status.summary-done", "Summarised earlier messages")
                } else {
                    t("message-render.status.summary", "Summarising earlier messages")
                }
            }

            "image" -> {
                server.ifBlank {
                    if (done) {
                        t(
                            "message-render.status.image-done",
                            "Made an image",
                        )
                    } else {
                        t("message-render.status.image", "Making an image")
                    }
                }
            }

            else -> {
                server.ifBlank { kind.replace('_', ' ').replaceFirstChar { it.uppercase() } }
            }
        }
    }

    /** The server's wording may carry `{{count}}`. */
    private fun fill(
        text: String,
        count: Int?,
    ) = if (count == null) text else text.replace("{{count}}", count.toString())

    /**
     * The wording of one cold-start progress event (`message.progress`, wait-progress.md §5): stages before the
     * first token. Percent / time are omitted when the upstream did not report them.
     */
    fun progress(event: MessageProgressEvent): String {
        val pct = event.pct?.let { "$it%" }
        val eta = event.etaSeconds?.let { eta -> t("message-render.progress.eta", "about {n} s", "n" to eta) }
        return when (event.stage) {
            "fetch" -> parts(t("message-render.progress.fetch", "Downloading the model"), pct, eta)
            "load" -> parts(t("message-render.progress.load", "Loading it onto the GPU"), pct, eta)
            "warmup" -> t("message-render.progress.warmup", "Almost ready…")
            "queue" ->
                event.ahead
                    ?.let { ahead -> t("message-render.progress.queue", "In line: {n} ahead of you", "n" to ahead) }
                    ?: t("message-render.progress.queued", "Waiting in line")
            else -> t("message-render.progress.start", "Starting a GPU…")
        }
    }

    private fun parts(
        vararg bits: String?,
    ): String {
        val list = bits.filterNotNull()
        return when (list.size) {
            0 -> ""
            1 -> list[0]
            else -> list[0] + list.drop(1).joinToString(prefix = ": ", separator = ", ")
        }
    }
}

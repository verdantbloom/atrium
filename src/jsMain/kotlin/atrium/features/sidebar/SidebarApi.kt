package atrium.features.sidebar

import atrium.core.js.Downloads
import atrium.core.server.ApiProblem
import atrium.core.server.ChatPage
import atrium.core.server.ChatSummary
import atrium.core.server.CursorPage
import atrium.core.server.Http
import atrium.core.server.Server
import atrium.core.session.Auth

/** Rows per page of every chat list (the server's default; features/chats.md Rule 37). */
const val PAGE_SIZE = 60

/** A file format of the one-chat export (`GET /chats/{id}/export?format=`). */
enum class ExportFormat(
    val id: String,
    val label: String,
    val accept: String,
    val extension: String,
) {
    Markdown("md", "Markdown", "text/markdown", "md"),
    Text("txt", "Plain text", "text/plain", "txt"),
    Json("json", "JSON", "application/json", "json"),
}

/** Calls of the sidebar beyond single generated operations. */
object SidebarApi {
    /** Projects are on for this server and the signed-in user (feature `projects` and `features.projects`). */
    fun projectsAllowed(): Boolean = Auth.feature("projects") && Auth.can("features.projects")

    /** One page of chats for a section (`archived=false` unless [archived] says otherwise). */
    suspend fun page(
        cursor: String?,
        sort: ChatSort,
        pinned: Boolean? = null,
        projectId: String? = null,
        archived: String? = "false",
        q: String? = null,
        limit: Int = PAGE_SIZE,
    ): ChatPage =
        Server.chats.listChats(
            cursor = cursor,
            limit = limit,
            q = q,
            projectId = projectId,
            pinned = pinned,
            archived = archived,
            sort = sort.server,
        )

    /** Pages from the start until at least [atLeast] rows are read or the list ends; returns the rows and the next cursor. */
    suspend fun firstRows(
        atLeast: Int,
        fetch: suspend (String?) -> CursorPage<ChatSummary>,
    ): Pair<List<ChatSummary>, String?> {
        var rows = emptyList<ChatSummary>()
        var cursor: String? = null
        do {
            val page = fetch(cursor)
            rows = SidebarLogic.merge(rows, page.items)
            cursor = page.nextCursor
        } while (cursor != null && rows.size < atLeast)
        return rows to cursor
    }

    /**
     * Download one chat (`exportChat`): a transcript of the active branch (Markdown, text) or the whole tree (JSON).
     * Read through the raw client: the generated operation decodes only the JSON answer.
     */
    suspend fun downloadChat(
        chatId: String,
        title: String?,
        format: ExportFormat,
    ) {
        val r =
            Http.binary(
                accept = format.accept,
                method = "GET",
                path = "/api/v1/chats/${Http.seg(chatId)}/export",
                query = listOf("format" to format.id),
            )
        Downloads.blob(r.fileName ?: fileName(title, format.extension), r.blob())
    }

    /** Download every chat as JSON Lines (`exportChats`, `atrium.chats.v1`). */
    suspend fun downloadAll() {
        val r = Server.chats.exportChats()
        Downloads.blob(r.fileName ?: "atrium-chats.jsonl", r.blob())
    }

    /** A file name from a chat title (characters file systems dislike removed). */
    fun fileName(
        title: String?,
        extension: String,
    ): String {
        val base =
            title
                ?.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]+"), " ")
                ?.trim()
                ?.take(80)
                ?.ifEmpty { null } ?: "chat"
        return "$base.$extension"
    }
}

/** Shorthand used by the views. */
fun friendly(e: ApiProblem): String = SidebarLogic.problemText(e)

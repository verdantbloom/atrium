package atrium.features.sidebar

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.Chat
import atrium.core.api.ChatListItem
import atrium.core.api.ChatsApi
import atrium.core.api.Folder
import atrium.core.api.jsonObject

// Chat and folder calls the sidebar needs beyond core's ChatsApi / FoldersApi.
// Shapes: contract/fixtures/chats/{list,pin,archive,search,folder}.json, contract/fixtures/folders/{crud,delete}.json.

/** Rows per page of every paged chat list (`GET /api/v1/chats/`, `/folder/{id}/list`, `/archived`, `/search`). */
const val PAGE_SIZE = 60

object SidebarApi {
    /** One page of chats that are neither pinned nor in a project, in the server's order for [sort]. */
    suspend fun chats(
        page: Int,
        sort: ChatSort,
    ): List<ChatListItem> = Api.get("/api/v1/chats/", mapOf("page" to page, "sort_by" to sort.serverKey, "sort_dir" to sort.serverDir))

    /** One page of a project's chats (pinned ones are listed under Pinned instead). */
    suspend fun folderChats(
        folderId: String,
        page: Int,
        sort: ChatSort,
    ): List<ChatListItem> =
        Api.get(
            "/api/v1/chats/folder/$folderId/list",
            mapOf("page" to page, "sort_by" to sort.serverKey, "sort_dir" to sort.serverDir),
        )

    suspend fun pinned(): List<ChatListItem> = ChatsApi.pinned()

    /** Search titles and messages (`tag:`, `folder:`, `pinned:`, `archived:` filters work too). [text] must not be blank. */
    suspend fun search(
        text: String,
        page: Int = 1,
    ): List<ChatListItem> = ChatsApi.search(text, page)

    /** Archived chats; [query] filters titles. Ordering is always given (the server leaves it undefined otherwise). */
    suspend fun archived(
        page: Int,
        query: String?,
        sort: ChatSort,
    ): List<ChatListItem> =
        Api.get(
            "/api/v1/chats/archived",
            mapOf(
                "page" to page,
                "query" to query?.takeIf { it.isNotBlank() },
                "order_by" to sort.archivedKey,
                "direction" to sort.serverDir,
            ),
        )

    suspend fun archivedCount(): Int = Api.get("/api/v1/chats/archived/count")

    suspend fun unarchiveAll(): Boolean = Api.post("/api/v1/chats/unarchive/all")

    suspend fun rename(
        id: String,
        title: String,
    ): Chat = ChatsApi.update(id, jsonObject("title" to title))

    /** Nest a project under [parentId] (null: top level). */
    suspend fun moveFolder(
        id: String,
        parentId: String?,
    ): Folder = Api.post("/api/v1/folders/$id/update/parent", jsonObject("parent_id" to parentId))
}

/** Display text for a failed sidebar call, in our words where the server's text is terse. */
fun friendlyError(e: ApiError): String {
    val d = e.detail
    return when {
        e.status == 0 -> d
        "already exists" in d -> "A project with that name already exists here."
        "into itself" in d -> "A project can't go inside itself or one of its subprojects."
        e.status == 403 -> "You don't have permission to do that."
        e.status == 404 || e.status == 401 -> "That item no longer exists."
        else -> d.removePrefix("[ERROR: ").removeSuffix("]")
    }
}

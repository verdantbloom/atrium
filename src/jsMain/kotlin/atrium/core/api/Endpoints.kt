package atrium.core.api

import atrium.core.js.FormData
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Typed calls for the cross-cutting endpoints (auth, config, models, chats, folders, files, tasks).
// Feature-specific endpoints (notes, knowledge, prompts, admin, ...) live in their feature package as a
// `<Name>Api` object built on [Api] (see CONVENTIONS.md, "Adding an API model").

object AuthApi {
    suspend fun signIn(form: SigninForm): SessionUser = Api.post("/api/v1/auths/signin", form)

    suspend fun signUp(form: SignupForm): SessionUser = Api.post("/api/v1/auths/signup", form)

    suspend fun signOut(): SignoutResponse = Api.post("/api/v1/auths/signout")

    /** The current user (refreshes the `token` cookie). */
    suspend fun session(): SessionUser = Api.get("/api/v1/auths/")

    suspend fun updateProfile(form: UpdateProfileForm): JsonElement = Api.post("/api/v1/auths/update/profile", form)

    suspend fun updatePassword(form: UpdatePasswordForm): Boolean = Api.post("/api/v1/auths/update/password", form)

    suspend fun updateTimezone(timezone: String): JsonElement = Api.post("/api/v1/auths/update/timezone", UpdateTimezoneForm(timezone))
}

object ConfigApi {
    suspend fun config(): AppConfig = Api.get("/api/config")

    suspend fun version(): VersionInfo = Api.get("/api/version")

    suspend fun banners(): List<Banner> = Api.get("/api/v1/configs/banners")
}

object UsersApi {
    /** The user's settings blob (`{ui: {...}}`), or null for a fresh user. */
    suspend fun settings(): JsonObject? = Api.get("/api/v1/users/user/settings")

    suspend fun updateSettings(settings: JsonObject): JsonObject = Api.post("/api/v1/users/user/settings/update", settings)

    /** Image URL for an `<img>` (the endpoint serves the image or a default). */
    fun profileImageUrl(userId: String): String = Api.url("/api/v1/users/$userId/profile/image")
}

object ModelsApi {
    /** Every model the user may use (`refresh` re-reads the connections). */
    suspend fun list(refresh: Boolean = false): List<Model> =
        Api.get<ModelList>("/api/models", if (refresh) mapOf("refresh" to true) else emptyMap()).data

    fun profileImageUrl(modelId: String): String = Api.url("/api/v1/models/model/profile/image", mapOf("id" to modelId))
}

object ChatsApi {
    /** One page (60 rows, newest first). Pinned and foldered chats are excluded unless asked for. */
    suspend fun list(
        page: Int = 1,
        includePinned: Boolean? = null,
        includeFolders: Boolean? = null,
    ): List<ChatListItem> =
        Api.get("/api/v1/chats/", mapOf("page" to page, "include_pinned" to includePinned, "include_folders" to includeFolders))

    suspend fun pinned(): List<ChatListItem> = Api.get("/api/v1/chats/pinned")

    suspend fun search(
        text: String,
        page: Int = 1,
    ): List<ChatListItem> = Api.get("/api/v1/chats/search", mapOf("text" to text, "page" to page))

    suspend fun inFolder(
        folderId: String,
        page: Int = 1,
    ): List<ChatListItem> = Api.get("/api/v1/chats/folder/$folderId/list", mapOf("page" to page))

    suspend fun get(id: String): Chat = Api.get("/api/v1/chats/$id")

    suspend fun create(form: NewChatForm): Chat = Api.post("/api/v1/chats/new", form)

    /** Merge [chat] into the stored chat blob (`{"title": ...}`, `{"params": ...}`, `{"history": ...}`). */
    suspend fun update(
        id: String,
        chat: JsonObject,
    ): Chat = Api.post("/api/v1/chats/$id", jsonObject("chat" to chat))

    suspend fun delete(id: String): Boolean = Api.delete("/api/v1/chats/$id")

    suspend fun togglePin(id: String): Chat = Api.post("/api/v1/chats/$id/pin")

    suspend fun toggleArchive(id: String): Chat = Api.post("/api/v1/chats/$id/archive")

    suspend fun moveToFolder(
        id: String,
        folderId: String?,
    ): Chat = Api.post("/api/v1/chats/$id/folder", ChatFolderForm(folderId))

    suspend fun tags(id: String): List<Tag> = Api.get("/api/v1/chats/$id/tags")

    suspend fun addTag(
        id: String,
        name: String,
    ): List<Tag> = Api.post("/api/v1/chats/$id/tags", TagForm(name))

    suspend fun removeTag(
        id: String,
        name: String,
    ): List<Tag> = Api.deleteWithBody("/api/v1/chats/$id/tags", TagForm(name))

    suspend fun allTags(): List<Tag> = Api.get("/api/v1/chats/all/tags")
}

object FoldersApi {
    suspend fun list(): List<FolderListItem> = Api.get("/api/v1/folders/")

    suspend fun get(id: String): Folder = Api.get("/api/v1/folders/$id")

    suspend fun create(form: FolderForm): Folder = Api.post("/api/v1/folders/", form)

    suspend fun rename(
        id: String,
        name: String,
    ): Folder = Api.post("/api/v1/folders/$id/update", jsonObject("name" to name))

    suspend fun setExpanded(
        id: String,
        expanded: Boolean,
    ): JsonElement = Api.post("/api/v1/folders/$id/update/expanded", jsonObject("is_expanded" to expanded))

    suspend fun delete(
        id: String,
        deleteContents: Boolean = false,
    ): JsonElement = Api.delete("/api/v1/folders/$id", mapOf("delete_contents" to deleteContents))
}

object FilesApi {
    /** Upload one file (a browser `File`/`Blob`). `process = false` stores it without extracting text. */
    suspend fun upload(
        file: dynamic,
        filename: String,
        process: Boolean = true,
    ): FileItem {
        val form = FormData()
        form.append("file", file, filename)
        return Api.post("/api/v1/files/", form, mapOf("process" to process))
    }

    suspend fun get(id: String): FileItem = Api.get("/api/v1/files/$id")

    fun contentUrl(id: String): String = Api.url("/api/v1/files/$id/content")

    suspend fun delete(id: String): JsonElement = Api.delete("/api/v1/files/$id")
}

object TasksApi {
    suspend fun forChat(chatId: String): ChatTasks = Api.get("/api/tasks/chat/$chatId")

    /** Stop every running completion of the chat (owner only). */
    suspend fun stopChat(chatId: String): JsonElement = Api.post("/api/tasks/chat/$chatId/stop")
}

object CompletionsApi {
    /**
     * Start a completion in socket mode (`session_id` + `chat_id` set): returns at once, the reply streams as socket
     * `events`. Build [body] with [atrium.core.streaming.CompletionRequest].
     */
    suspend fun start(body: JsonObject): CompletionStarted = Api.post("/api/chat/completions", body)
}

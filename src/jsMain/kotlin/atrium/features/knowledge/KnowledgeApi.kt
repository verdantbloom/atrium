package atrium.features.knowledge

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.jsonObject
import atrium.core.api.long
import atrium.core.api.obj
import atrium.core.api.path
import atrium.core.api.str
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Models and endpoints of the `knowledge`, `files` and `retrieval` modules that this feature uses, shaped from
// contract/fixtures/knowledge/*.json and contract/fixtures/files/*.json.

/** One row of `access_grants` (`resource_type` is always `knowledge` here). */
@Serializable
data class AccessGrant(
    val id: String? = null,
    @SerialName("principal_type") val principalType: String = "user",
    @SerialName("principal_id") val principalId: String = "",
    val permission: String = "read",
    @SerialName("created_at") val createdAt: Long? = null,
)

/** The owner (or uploader) summary the list endpoints embed as `user`. */
@Serializable
data class KbPerson(
    val id: String = "",
    val name: String = "",
    val role: String? = null,
    val email: String? = null,
)

/**
 * A knowledge base: `KnowledgeAccessResponse` rows of `GET /search` (with `user`, `file_count`, `write_access`) and
 * `KnowledgeFilesResponse` of `GET /{id}` (with `files`, `write_access`).
 */
@Serializable
data class KnowledgeBase(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val description: String? = null,
    val meta: JsonObject? = null,
    @SerialName("access_grants") val accessGrants: List<AccessGrant> = emptyList(),
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    val user: KbPerson? = null,
    @SerialName("file_count") val fileCount: Int? = null,
    @SerialName("write_access") val writeAccess: Boolean? = null,
) {
    /** `meta.source == "external"`: a read-only base backed by an external vector store. */
    val isExternal: Boolean get() = meta.path("source").str == "external"

    val external: ExternalSource? get() = meta?.get("external")?.obj?.let { ExternalSource.of(it) }
}

/** `meta.external` of an external knowledge base. */
data class ExternalSource(
    val connectionId: String?,
    val provider: String?,
    val collection: String?,
    val contentField: String?,
    val config: JsonObject?,
) {
    companion object {
        fun of(o: JsonObject): ExternalSource {
            val source = o["source"].obj
            return ExternalSource(
                connectionId = o["connection_id"].str,
                provider = o["provider"].str,
                collection = source?.get("name").str,
                contentField = source.path("config", "content_field").str,
                config = source?.get("config").obj,
            )
        }
    }
}

@Serializable
data class KnowledgeList(
    val items: List<KnowledgeBase> = emptyList(),
    val total: Int = 0,
)

/** A directory inside a knowledge base (`KnowledgeDirectoryModel`). */
@Serializable
data class KbDirectory(
    val id: String,
    @SerialName("knowledge_id") val knowledgeId: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    val name: String = "",
    @SerialName("user_id") val userId: String? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

/** A file row (`FileModelResponse` + `user`), from `GET /{id}/files`, `/files/pending` and `POST /api/v1/files/`. */
@Serializable
data class KbFile(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    val hash: String? = null,
    val filename: String = "",
    val data: JsonObject? = null,
    val meta: JsonObject? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    val user: KbPerson? = null,
) {
    val name: String get() = meta?.get("name").str ?: filename
    val size: Long? get() = meta?.get("size").long
    val contentType: String? get() = meta?.get("content_type").str

    /** `data.status` (`pending`, `processing`, `completed`, `failed`) when the row carries it. */
    val status: String? get() = data?.get("status").str
    val error: String? get() = data?.get("error").str
}

/** `GET /{id}/files`: one page of files, the directories at that level and the path to it. */
@Serializable
data class KbFilePage(
    val items: List<KbFile> = emptyList(),
    val directories: List<KbDirectory> = emptyList(),
    val breadcrumbs: List<KbDirectory> = emptyList(),
    val total: Int = 0,
)

/** One file of a folder being synced (`SyncManifestEntry`). */
@Serializable
data class SyncManifestEntry(
    val filename: String,
    val path: String,
    val checksum: String,
    val size: Long,
)

@Serializable
data class SyncAdded(
    val filename: String = "",
    val path: String = "",
)

@Serializable
data class SyncModified(
    val filename: String = "",
    val path: String = "",
    @SerialName("stale_file_id") val staleFileId: String = "",
)

@Serializable
data class SyncDeleted(
    @SerialName("file_id") val fileId: String = "",
    val filename: String = "",
)

/** `POST /{id}/sync/diff` response. */
@Serializable
data class SyncDiff(
    val added: List<SyncAdded> = emptyList(),
    val modified: List<SyncModified> = emptyList(),
    val deleted: List<SyncDeleted> = emptyList(),
    val mkdir: List<String> = emptyList(),
    val rmdir: List<String> = emptyList(),
    @SerialName("unmodified_count") val unmodifiedCount: Int = 0,
    @SerialName("directory_map") val directoryMap: Map<String, String> = emptyMap(),
)

/** A stored external connection (`GET /external/connections`, admins only). */
@Serializable
data class ExternalConnection(
    val id: String,
    val name: String = "",
    val provider: String = "",
    val endpoint: String = "",
    val enabled: Boolean = true,
    @SerialName("auth_configured") val authConfigured: Boolean = false,
)

@Serializable
data class ExternalConnectionList(
    val items: List<ExternalConnection> = emptyList(),
    val total: Int = 0,
)

/** `retrieve-test` / `source/test` result: parallel lists. */
@Serializable
data class RetrieveResult(
    val documents: List<String> = emptyList(),
    val metadatas: List<JsonObject?> = emptyList(),
    val distances: List<Double> = emptyList(),
)

/** A user found by `GET /api/v1/users/search` (and `GET /api/v1/users/{id}/info`). */
@Serializable
data class KbUser(
    val id: String,
    val name: String = "",
    val email: String = "",
    val role: String? = null,
)

@Serializable
data class KbUserList(
    val users: List<KbUser> = emptyList(),
    val total: Int = 0,
)

/** A group from `GET /api/v1/groups/`. */
@Serializable
data class KbGroup(
    val id: String,
    val name: String = "",
    val description: String? = null,
    @SerialName("member_count") val memberCount: Int? = null,
)

@Serializable
data class FileStatus(
    val status: String = "pending",
)

@Serializable
data class FileContent(
    val content: String? = null,
)

/** Sort orders the list and files endpoints accept (`order_by` + `direction`). */
enum class KbSort(
    val id: String,
    val label: String,
    val orderBy: String,
    val direction: String,
) {
    Updated("updated", "Recently updated", "updated_at", "desc"),
    Created("created", "Newest first", "created_at", "desc"),
    Name("name", "Name A–Z", "name", "asc"),
    ;

    companion object {
        fun parse(id: String?): KbSort = entries.firstOrNull { it.id == id } ?: Updated
    }
}

object KnowledgeApi {
    private const val BASE = "/api/v1/knowledge"

    /** Page size of the list and file endpoints (fixed on the server for non-admins). */
    const val PAGE_SIZE = 30

    suspend fun search(
        query: String,
        view: String?,
        source: String?,
        sort: KbSort,
        page: Int,
    ): KnowledgeList =
        Api.get(
            "$BASE/search",
            mapOf(
                "query" to query.trim().ifEmpty { null },
                "view_option" to view,
                "source" to source,
                "order_by" to sort.orderBy,
                "direction" to sort.direction,
                "page" to page,
            ),
        )

    suspend fun get(id: String): KnowledgeBase = Api.get("$BASE/$id")

    suspend fun create(
        name: String,
        description: String,
        grants: List<AccessGrant>,
    ): KnowledgeBase =
        Api.post(
            "$BASE/create",
            jsonObject(
                "name" to name,
                "description" to description,
                "access_grants" to grantsJson(grants),
            ),
        )

    /** Rename / describe; grants are kept (no `access_grants` key). */
    suspend fun update(
        id: String,
        name: String,
        description: String,
    ): KnowledgeBase = Api.post("$BASE/$id/update", jsonObject("name" to name, "description" to description))

    suspend fun updateAccess(
        id: String,
        grants: List<AccessGrant>,
    ): KnowledgeBase = Api.post("$BASE/$id/access/update", jsonObject("access_grants" to grantsJson(grants)))

    suspend fun delete(id: String): Boolean = Api.delete("$BASE/$id/delete")

    /**
     * Files of a base. [directoryId]: null = every file (search across the base), `""` = the root level, else that
     * directory.
     */
    suspend fun files(
        id: String,
        directoryId: String?,
        query: String,
        sort: KbSort,
        page: Int,
    ): KbFilePage =
        Api.get(
            "$BASE/$id/files",
            mapOf(
                "directory_id" to directoryId,
                "query" to query.trim().ifEmpty { null },
                "include_content" to (if (query.isBlank()) null else true),
                "order_by" to sort.orderBy,
                "direction" to sort.direction,
                "page" to page,
            ),
        )

    /** Uploads aimed at this base that are still being processed (not linked yet). */
    suspend fun pending(id: String): List<KbFile> = Api.get("$BASE/$id/files/pending")

    suspend fun removeFile(
        id: String,
        fileId: String,
    ): JsonElement = Api.post("$BASE/$id/file/remove", jsonObject("file_id" to fileId))

    suspend fun moveFile(
        id: String,
        fileId: String,
        directoryId: String?,
    ): JsonElement = Api.post("$BASE/$id/file/move", jsonObject("file_id" to fileId, "directory_id" to directoryId))

    suspend fun createDir(
        id: String,
        name: String,
        parentId: String?,
    ): KbDirectory = Api.post("$BASE/$id/dirs/create", jsonObject("name" to name, "parent_id" to parentId))

    suspend fun renameDir(
        id: String,
        dirId: String,
        name: String,
    ): KbDirectory = Api.post("$BASE/$id/dirs/$dirId/update", jsonObject("name" to name))

    /** Delete a directory; its files move up a level ([moveFiles]) or are removed with it. */
    suspend fun deleteDir(
        id: String,
        dirId: String,
        moveFiles: Boolean,
    ): JsonElement = Api.delete("$BASE/$id/dirs/$dirId/delete", mapOf("move_files" to moveFiles))

    suspend fun syncDiff(
        id: String,
        manifest: List<SyncManifestEntry>,
    ): SyncDiff =
        Api.post(
            "$BASE/$id/sync/diff",
            jsonObject("manifest" to ApiJson.encodeToJsonElement(ListSerializer(SyncManifestEntry.serializer()), manifest)),
        )

    suspend fun syncCleanup(
        id: String,
        fileIds: List<String>,
        dirIds: List<String>,
    ): JsonElement =
        Api.post(
            "$BASE/$id/sync/cleanup",
            jsonObject("file_ids" to JsonArray(fileIds.map(::JsonPrimitive)), "dir_ids" to JsonArray(dirIds.map(::JsonPrimitive))),
        )

    suspend fun fileStatus(fileId: String): FileStatus = Api.get("/api/v1/files/$fileId/process/status")

    suspend fun file(fileId: String): KbFile = Api.get("/api/v1/files/$fileId")

    suspend fun fileText(fileId: String): FileContent = Api.get("/api/v1/files/$fileId/data/content")

    fun downloadUrl(fileId: String): String = Api.url("/api/v1/files/$fileId/content", mapOf("attachment" to true))

    // ---- external sources (admins) ----

    suspend fun connections(): List<ExternalConnection> = Api.get<ExternalConnectionList>("$BASE/external/connections").items

    /** A base on a stored connection. */
    suspend fun createExternal(
        name: String,
        description: String,
        connectionId: String,
        source: JsonObject,
    ): KnowledgeBase =
        Api.post(
            "$BASE/external/knowledge/create",
            jsonObject("name" to name, "description" to description, "connection_id" to connectionId, "source" to source),
        )

    /** A base and a new connection in one go; the server runs [testQuery] first and refuses empty results. */
    suspend fun createExternalSource(
        name: String,
        description: String,
        connection: JsonObject,
        source: JsonObject,
        testQuery: String,
    ): KnowledgeBase =
        Api.post(
            "$BASE/external/source/create",
            jsonObject(
                "name" to name,
                "description" to description,
                "connection" to connection,
                "source" to source,
                "test_query" to testQuery,
            ),
        )

    suspend fun retrieveTest(
        connectionId: String,
        query: String,
        source: JsonObject?,
    ): RetrieveResult =
        Api.post(
            "$BASE/external/connections/$connectionId/retrieve-test",
            jsonObject(
                "query" to query,
                "count" to 5,
                "source" to (source ?: JsonNull),
            ),
        )

    // ---- people and groups for the access dialog ----

    suspend fun searchUsers(query: String): List<KbUser> = Api.get<KbUserList>("/api/v1/users/search", mapOf("query" to query.trim())).users

    suspend fun userInfo(id: String): KbUser = Api.get("/api/v1/users/$id/info")

    suspend fun groups(): List<KbGroup> = Api.get("/api/v1/groups/")

    private fun grantsJson(grants: List<AccessGrant>): JsonArray =
        JsonArray(
            grants.map {
                jsonObject("principal_type" to it.principalType, "principal_id" to it.principalId, "permission" to it.permission)
            },
        )

    /**
     * Upload one browser `File` with `metadata` `{knowledge_id, directory_id}`: the server processes it in the
     * background and links it to the base when done. XHR, because fetch can't report upload progress.
     */
    suspend fun upload(
        file: dynamic,
        filename: String,
        knowledgeId: String,
        directoryId: String?,
        onProgress: (Double) -> Unit,
    ): KbFile =
        suspendCancellableCoroutine { cont ->
            val xhr = KbXhr()
            val form = atrium.core.js.FormData()
            form.append("file", file, filename)
            val metadata = jsonObject("knowledge_id" to knowledgeId, "directory_id" to directoryId)
            form.append("metadata", metadata.toString())
            xhr.open("POST", Api.url("/api/v1/files/"))
            val bearer = Api.token()
            if (bearer != null) xhr.setRequestHeader("Authorization", "Bearer $bearer")
            xhr.setRequestHeader("Accept", "application/json")
            xhr.upload.onprogress = { e: dynamic ->
                if (e.lengthComputable ==
                    true
                ) {
                    onProgress((e.loaded.unsafeCast<Double>() / e.total.unsafeCast<Double>()).coerceIn(0.0, 1.0))
                }
            }
            xhr.onload = {
                val parsed = runCatching { ApiJson.parseToJsonElement(xhr.responseText) }.getOrNull()
                if (xhr.status in 200..299 && parsed != null) {
                    runCatching { ApiJson.decodeFromJsonElement(KbFile.serializer(), parsed) }.fold(
                        { cont.resume(it) },
                        { cont.resumeWithException(ApiError(xhr.status, "The server sent an unexpected response.")) },
                    )
                } else {
                    val error = ApiError(xhr.status, ApiError.detailOf(parsed, xhr.statusText.ifEmpty { "Upload failed" }), parsed)
                    if (xhr.status == 401 && bearer != null) Api.onUnauthorized(error)
                    cont.resumeWithException(error)
                }
            }
            xhr.onerror = { cont.resumeWithException(ApiError(0, "Can't reach the server. Check your connection and try again.")) }
            cont.invokeOnCancellation { xhr.abort() }
            xhr.send(form)
        }
}

/** The browser's `XMLHttpRequest` (upload progress). */
@JsName("XMLHttpRequest")
external class KbXhr {
    val status: Int
    val statusText: String
    val responseText: String
    val upload: dynamic
    var onload: ((dynamic) -> Unit)?
    var onerror: ((dynamic) -> Unit)?

    fun open(
        method: String,
        url: String,
    )

    fun setRequestHeader(
        name: String,
        value: String,
    )

    fun send(body: dynamic)

    fun abort()
}

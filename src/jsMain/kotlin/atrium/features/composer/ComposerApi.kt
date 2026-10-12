package atrium.features.composer

import atrium.core.api.Api
import atrium.core.api.ApiError
import atrium.core.api.ApiJson
import atrium.core.api.FileItem
import atrium.core.api.UsersApi
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.streaming.readSse
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// The endpoints the composer reads (prompts for `/`, knowledge and files for `#`, tools, file processing) and
// their models, shaped from contract/fixtures/{prompts,knowledge,files,tools-registry}.

/** A saved prompt (`PromptModel`, `GET /api/v1/prompts/`). [command] has no leading slash on current servers. */
@Serializable
data class PromptItem(
    val id: String = "",
    val command: String = "",
    val name: String = "",
    val content: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("is_active") val isActive: Boolean = true,
    val meta: JsonObject? = null,
) {
    /** The command without a leading `/`. */
    val slug: String get() = command.removePrefix("/")
}

/** A knowledge base row (`GET /api/v1/knowledge/search`). */
@Serializable
data class KnowledgeItem(
    val id: String,
    val name: String = "",
    val description: String? = null,
    @SerialName("file_count") val fileCount: Int? = null,
    val meta: JsonObject? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class KnowledgeList(
    val items: List<KnowledgeItem> = emptyList(),
    val total: Int = 0,
)

/** `GET /api/v1/files/` → `{items, total}`. */
@Serializable
data class FileList(
    val items: List<FileItem> = emptyList(),
    val total: Int = 0,
)

/** A tool the user may enable (`ToolUserResponse`, `GET /api/v1/tools/`). */
@Serializable
data class ToolItem(
    val id: String,
    val name: String = id,
    val meta: JsonObject? = null,
) {
    val description: String? get() = meta?.get("description").str
}

object ComposerApi {
    /** Every prompt the user can use (inactive ones are dropped). */
    suspend fun prompts(): List<PromptItem> = Api.get<List<PromptItem>>("/api/v1/prompts/").filter { it.isActive }

    /** Knowledge bases matching [query] (first page). */
    suspend fun knowledge(query: String): List<KnowledgeItem> =
        Api.get<KnowledgeList>("/api/v1/knowledge/search", mapOf("query" to query.ifBlank { null })).items

    /** The user's recent files, without their extracted text. */
    suspend fun files(): List<FileItem> = Api.get<FileList>("/api/v1/files/", mapOf("content" to false)).items

    suspend fun tools(): List<ToolItem> = Api.get("/api/v1/tools/")

    /**
     * Wait until the server has read an uploaded file: follows the `process/status` event stream and returns the last
     * status (`completed` or `failed`, with the server's error if any).
     */
    suspend fun processStatus(fileId: String): Pair<String, String?> {
        val response =
            Api.send("GET", "/api/v1/files/$fileId/process/status", query = mapOf("stream" to true), accept = "text/event-stream")
        var status = "pending"
        var error: String? = null
        readSse(response.body) { data ->
            val json = runCatching { ApiJson.parseToJsonElement(data) }.getOrNull().obj
            json?.get("status").str?.let { status = it }
            json?.get("error").str?.let { error = it }
        }
        return status to error
    }

    /** The user's settings blob (`{ui: {...}}`). */
    suspend fun settings(): JsonObject = UsersApi.settings() ?: JsonObject(emptyMap())

    /** Merge [ui] into the stored `ui` settings and save. */
    suspend fun saveUiSettings(ui: Map<String, JsonElement>): JsonObject {
        val current = settings()
        val merged = (current["ui"].obj ?: JsonObject(emptyMap())) + ui
        return UsersApi.updateSettings(JsonObject(current + ("ui" to JsonObject(merged))))
    }
}

/** The browser's `XMLHttpRequest` (fetch can't report upload progress). */
external class XMLHttpRequest {
    val upload: dynamic
    val status: Int
    val statusText: String
    val responseText: String
    var onload: ((dynamic) -> Unit)?
    var onerror: ((dynamic) -> Unit)?
    var onabort: ((dynamic) -> Unit)?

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

/**
 * Upload one file to `POST /api/v1/files/`, reporting progress (0..1). Cancelling the coroutine aborts the request.
 * [process] = false stores the file without extracting its text (images).
 */
suspend fun uploadFile(
    file: dynamic,
    process: Boolean,
    onProgress: (Double) -> Unit,
): FileItem =
    suspendCancellableCoroutine { cont ->
        val xhr = XMLHttpRequest()
        val form = atrium.core.js.FormData()
        form.append("file", file, file.name.unsafeCast<String>())
        xhr.open("POST", Api.url("/api/v1/files/", if (process) emptyMap() else mapOf("process" to false)))
        val bearer = Api.token()
        if (bearer != null) xhr.setRequestHeader("Authorization", "Bearer $bearer")
        xhr.setRequestHeader("Accept", "application/json")
        xhr.upload.onprogress = { e: dynamic ->
            if (e.lengthComputable == true) onProgress((e.loaded.unsafeCast<Double>() / e.total.unsafeCast<Double>()).coerceIn(0.0, 1.0))
        }
        xhr.onload = {
            val parsed = runCatching { ApiJson.parseToJsonElement(xhr.responseText) }.getOrNull()
            if (xhr.status in 200..299 && parsed != null) {
                val item = runCatching { ApiJson.decodeFromJsonElement(FileItem.serializer(), parsed) }
                item.fold(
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

package atrium.features.promptstools

import atrium.core.api.Api
import atrium.core.api.arr
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Endpoints and models of Workspace → Prompts, Skills and Tools, shaped from contract/fixtures/{prompts,skills,
// tools-registry,mcp}/ and contract/fixtures/configs/{tool_servers,tool_servers_verify}.json.

/** One access grant (`AccessGrantModel`). A wildcard user id (`*`) means everyone. */
@Serializable
data class Grant(
    val id: String? = null,
    @SerialName("principal_type") val principalType: String,
    @SerialName("principal_id") val principalId: String,
    val permission: String = "read",
)

/** The owner attached to list rows (`user`). */
@Serializable
data class OwnerInfo(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val role: String? = null,
)

/** `{items, total}` of the paged `/list` endpoints (30 per page). */
@Serializable
data class Paged<T>(
    val items: List<T> = emptyList(),
    val total: Int = 0,
)

/** A saved prompt (`PromptModel`; `PromptAccessResponse` adds [user] and [writeAccess]). */
@Serializable
data class Prompt(
    val id: String,
    val command: String = "",
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val content: String = "",
    val data: JsonObject? = null,
    val meta: JsonObject? = null,
    val tags: List<String>? = null,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("access_grants") val accessGrants: List<Grant> = emptyList(),
    val user: OwnerInfo? = null,
    @SerialName("write_access") val writeAccess: Boolean? = null,
)

/** The versioned part of a prompt stored in its history. */
@Serializable
data class PromptSnapshot(
    val name: String = "",
    val content: String = "",
    val command: String = "",
    val tags: List<String>? = null,
)

/** One entry of `GET /api/v1/prompts/id/{id}/history`, newest first. */
@Serializable
data class PromptVersion(
    val id: String,
    @SerialName("prompt_id") val promptId: String = "",
    @SerialName("parent_id") val parentId: String? = null,
    val snapshot: PromptSnapshot? = null,
    @SerialName("user_id") val userId: String = "",
    @SerialName("commit_message") val commitMessage: String? = null,
    @SerialName("created_at") val createdAt: Long = 0,
    val user: OwnerInfo? = null,
)

/** A skill (`SkillModel`, `SkillAccessResponse`): [content] only comes with reads that may see it. */
@Serializable
data class Skill(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val description: String? = null,
    val content: String? = null,
    val meta: JsonObject? = null,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("access_grants") val accessGrants: List<Grant> = emptyList(),
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("created_at") val createdAt: Long = 0,
    val user: OwnerInfo? = null,
    @SerialName("write_access") val writeAccess: Boolean? = null,
) {
    val tags: List<String> get() =
        meta
            ?.get("tags")
            .arr
            ?.mapNotNull { it.str }
            .orEmpty()
}

/**
 * A row of `GET /api/v1/tools/` (`ToolUserResponse`). On this server every row is a tool server: `server:<id>` for
 * OpenAPI, `server:mcp:<id>` for MCP. [authenticated] is set for MCP servers that sign in with OAuth.
 */
@Serializable
data class ToolEntry(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val meta: JsonObject? = null,
    val authenticated: Boolean? = null,
) {
    val description: String? get() = meta?.get("description").str?.takeIf { it.isNotBlank() }
    val isMcp: Boolean get() = id.startsWith("server:mcp:")
}

/** A stored Python tool (`GET /api/v1/tools/export`): kept in the database, never run by this server. */
@Serializable
data class StoredTool(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val meta: JsonObject? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
) {
    val description: String? get() = meta?.get("description").str?.takeIf { it.isNotBlank() }
}

/** A group someone can share with (`GET /api/v1/groups/?share=true`). */
@Serializable
data class ShareGroup(
    val id: String,
    val name: String = "",
    val description: String? = null,
    @SerialName("member_count") val memberCount: Int? = null,
)

@Serializable
data class PersonList(
    val users: List<OwnerInfo> = emptyList(),
    val total: Int = 0,
)

/** Which rows a list shows (`view_option`). */
enum class ViewOption(
    val key: String?,
    val label: String,
) {
    All(null, "All"),
    Mine("created", "Created by me"),
    Shared("shared", "Shared with me"),
}

/** Sort keys of the `/list` endpoints. */
enum class SortOption(
    val key: String,
    val direction: String,
    val label: String,
) {
    Updated("updated_at", "desc", "Last updated"),
    Created("created_at", "desc", "Newest first"),
    Name("name", "asc", "Name A–Z"),
}

private fun grantsJson(grants: List<Grant>): JsonArray =
    JsonArray(
        grants.map { jsonObject("principal_type" to it.principalType, "principal_id" to it.principalId, "permission" to it.permission) },
    )

/** What a prompt form sends to create or update (`PromptForm`). */
data class PromptDraft(
    val command: String,
    val name: String,
    val content: String,
    val tags: List<String>,
    val commitMessage: String? = null,
)

object PromptsApi {
    suspend fun list(
        query: String,
        view: ViewOption,
        tag: String?,
        sort: SortOption,
        page: Int,
    ): Paged<Prompt> =
        Api.get(
            "/api/v1/prompts/list",
            mapOf(
                "query" to query.trim().ifEmpty { null },
                "view_option" to view.key,
                "tag" to tag,
                "order_by" to sort.key,
                "direction" to sort.direction,
                "page" to page,
            ),
        )

    suspend fun tags(): List<String> = Api.get("/api/v1/prompts/tags")

    suspend fun get(id: String): Prompt = Api.get("/api/v1/prompts/id/$id")

    suspend fun create(
        draft: PromptDraft,
        grants: List<Grant>,
    ): Prompt =
        Api.post(
            "/api/v1/prompts/create",
            jsonObject(
                "command" to draft.command,
                "name" to draft.name,
                "content" to draft.content,
                "tags" to draft.tags,
                "access_grants" to grantsJson(grants),
            ),
        )

    /** Saves the content as a new live version (grants untouched: they go through [updateAccess]). */
    suspend fun update(
        id: String,
        draft: PromptDraft,
    ): Prompt =
        Api.post(
            "/api/v1/prompts/id/$id/update",
            jsonObject(
                "command" to draft.command,
                "name" to draft.name,
                "content" to draft.content,
                "tags" to draft.tags,
                "commit_message" to draft.commitMessage?.trim()?.ifEmpty { null },
            ),
        )

    suspend fun updateAccess(
        id: String,
        grants: List<Grant>,
    ): Prompt = Api.post("/api/v1/prompts/id/$id/access/update", jsonObject("access_grants" to grantsJson(grants)))

    suspend fun toggle(id: String): Prompt = Api.post("/api/v1/prompts/id/$id/toggle")

    suspend fun delete(id: String): Boolean = Api.delete("/api/v1/prompts/id/$id/delete")

    suspend fun history(id: String): List<PromptVersion> = Api.get("/api/v1/prompts/id/$id/history")

    /** Make an earlier version the live one. */
    suspend fun setVersion(
        id: String,
        versionId: String,
    ): Prompt = Api.post("/api/v1/prompts/id/$id/update/version", jsonObject("version_id" to versionId))

    suspend fun deleteVersion(
        id: String,
        versionId: String,
    ): Boolean = Api.delete("/api/v1/prompts/id/$id/history/$versionId")
}

/** What a skill form sends (`SkillForm`). [meta] keeps the stored keys we don't edit (`i18n`). */
data class SkillDraft(
    val id: String,
    val name: String,
    val description: String,
    val content: String,
    val tags: List<String>,
    val isActive: Boolean,
    val meta: JsonObject? = null,
)

object SkillsApi {
    suspend fun list(
        query: String,
        view: ViewOption,
        sort: SortOption,
        page: Int,
    ): Paged<Skill> =
        Api.get(
            "/api/v1/skills/list",
            mapOf(
                "query" to query.trim().ifEmpty { null },
                "view_option" to view.key,
                "order_by" to sort.key,
                "direction" to sort.direction,
                "page" to page,
            ),
        )

    suspend fun get(id: String): Skill = Api.get("/api/v1/skills/id/${encode(id)}")

    private fun body(
        d: SkillDraft,
        grants: List<Grant>?,
    ): JsonObject {
        val meta = LinkedHashMap(d.meta ?: JsonObject(emptyMap()))
        meta["tags"] = JsonArray(d.tags.map { kotlinx.serialization.json.JsonPrimitive(it) })
        val pairs =
            mutableListOf<Pair<String, Any?>>(
                "id" to d.id,
                "name" to d.name,
                "description" to d.description.trim().ifEmpty { null },
                "content" to d.content,
                "meta" to JsonObject(meta),
                "is_active" to d.isActive,
            )
        if (grants != null) pairs += "access_grants" to grantsJson(grants)
        return jsonObject(*pairs.toTypedArray())
    }

    suspend fun create(
        draft: SkillDraft,
        grants: List<Grant>,
    ): Skill = Api.post("/api/v1/skills/create", body(draft, grants))

    /** Without grants the server keeps the current ones. */
    suspend fun update(draft: SkillDraft): Skill = Api.post("/api/v1/skills/id/${encode(draft.id)}/update", body(draft, null))

    suspend fun updateAccess(
        id: String,
        grants: List<Grant>,
    ): Skill = Api.post("/api/v1/skills/id/${encode(id)}/access/update", jsonObject("access_grants" to grantsJson(grants)))

    suspend fun toggle(id: String): Skill = Api.post("/api/v1/skills/id/${encode(id)}/toggle")

    suspend fun delete(id: String): Boolean = Api.delete("/api/v1/skills/id/${encode(id)}/delete")
}

object ToolsApi {
    /** Tool servers this user may use. */
    suspend fun available(): List<ToolEntry> = Api.get("/api/v1/tools/")

    /** Stored Python tools (needs `workspace.tools_export`; admins always). */
    suspend fun stored(): List<StoredTool> = Api.get("/api/v1/tools/export")

    suspend fun deleteStored(id: String): Boolean = Api.delete("/api/v1/tools/id/${encode(id)}/delete")

    /** The configured connections (admins). Kept as JSON so keys we don't edit survive a save. */
    suspend fun connections(): List<JsonObject> =
        Api
            .json("GET", "/api/v1/configs/tool_servers")
            .obj
            ?.get("TOOL_SERVER_CONNECTIONS")
            .arr
            ?.mapNotNull { it.obj }
            .orEmpty()

    suspend fun saveConnections(list: List<JsonObject>): List<JsonObject> =
        Api
            .json("POST", "/api/v1/configs/tool_servers", jsonObject("TOOL_SERVER_CONNECTIONS" to JsonArray(list)))
            .obj
            ?.get("TOOL_SERVER_CONNECTIONS")
            .arr
            ?.mapNotNull { it.obj }
            .orEmpty()

    /** Connect to a server with these settings: an OpenAPI spec, or `{status, specs}` for MCP. */
    suspend fun verify(connection: JsonObject): JsonElement = Api.json("POST", "/api/v1/configs/tool_servers/verify", connection)
}

object PeopleApi {
    suspend fun groups(): List<ShareGroup> = Api.get("/api/v1/groups/", mapOf("share" to true))

    suspend fun search(query: String): List<OwnerInfo> =
        Api.get<PersonList>("/api/v1/users/search", mapOf("query" to query.trim(), "order_by" to "name", "direction" to "asc")).users

    suspend fun info(id: String): OwnerInfo = Api.get("/api/v1/users/$id/info")
}

private external fun encodeURIComponent(s: String): String

private fun encode(id: String): String = encodeURIComponent(id)

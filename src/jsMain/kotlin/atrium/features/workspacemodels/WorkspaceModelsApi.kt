package atrium.features.workspacemodels

import atrium.core.server.ApiProblem
import atrium.core.server.AudioVoiceList
import atrium.core.server.DirectoryEntry
import atrium.core.server.Http
import atrium.core.server.KnowledgeBase
import atrium.core.server.Model
import atrium.core.server.ModelKind
import atrium.core.server.ModelPage
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.server.SkillSummary
import atrium.core.server.ToolServer
import kotlinx.serialization.json.JsonObject

// Atrium API v1 calls of the models screens (features/models.md; openapi paths/models.yaml) and the lookups the
// editor needs (knowledge bases, tool servers, skills, voices, people and groups).

/** The list's ownership filter (`ownership`). */
enum class ModelOwnership(
    val query: String,
    val label: String,
) {
    All("all", "All models"),
    Mine("mine", "Created by me"),
    Shared("shared", "Shared with me"),
}

/** The list's order (`sort`). */
enum class ModelSort(
    val query: String,
    val label: String,
) {
    Updated("-updatedAt", "Last updated"),
    Created("-createdAt", "Newest first"),
    Name("name", "Name A–Z"),
    Position("position", "Model order"),
}

/** The list's filters. `q` is sent only from 2 characters on (shorter is a 400). */
data class ModelFilters(
    val q: String = "",
    val ownership: ModelOwnership = ModelOwnership.All,
    val sort: ModelSort = ModelSort.Updated,
    val tag: String? = null,
) {
    val query: String? get() = q.trim().takeIf { it.length >= 2 }?.take(200)
    val filtered: Boolean get() = query != null || tag != null || ownership != ModelOwnership.All
}

object WorkspaceModelsApi {
    const val PAGE_SIZE = 24

    /**
     * One page of the custom models the caller can read, hidden, turned off and unavailable ones included (the
     * server lists those only to people who can write them, rule 23).
     */
    suspend fun page(
        f: ModelFilters,
        cursor: String?,
        limit: Int = PAGE_SIZE,
    ): ModelPage =
        Server.models.listModels(
            cursor = cursor,
            limit = limit,
            q = f.query,
            ownership = f.ownership.query.takeIf { f.ownership != ModelOwnership.All },
            kind = listOf(ModelKind.Custom),
            tag = f.tag?.let { listOf(it) },
            includeHidden = true,
            includeDisabled = true,
            includeUnavailable = true,
            sort = f.sort.query,
        )

    /** Base models a custom model can be built on: admin connections' models the caller can use (rule 27). */
    suspend fun baseModels(): List<Model> =
        Paging
            .all { Server.models.listModels(cursor = it, limit = 1000, kind = listOf(ModelKind.Base), includeHidden = true) }
            .filter { it.connection?.personal != true && it.enabled && it.available }

    /**
     * `PATCH /models/{id}` with a hand-built merge patch (see [ModelDraft.toUpdate]: the generated `ModelUpdate`
     * cannot send the nested nulls that clear a parameter). [version] is sent as `If-Match` (412 when stale).
     */
    suspend fun update(
        id: String,
        body: JsonObject,
        version: Int?,
    ): Model =
        Http.json(
            serializer = Model.serializer(),
            method = "PATCH",
            path = "/api/v1/models/${Http.seg(id)}",
            headers = listOf("If-Match" to version?.let { "\"$it\"" }),
            body = Http.RequestBody.JsonBody(body),
        )

    suspend fun knowledgeBases(): List<KnowledgeBase> =
        Paging.all(maxPages = 10) {
            Server.knowledge.listKnowledgeBases(cursor = it, limit = 200)
        }

    suspend fun toolServers(): List<ToolServer> = Paging.all(maxPages = 10) { Server.tools.listToolServers(cursor = it, limit = 200) }

    suspend fun skills(): List<SkillSummary> = Paging.all(maxPages = 10) { Server.skills.listSkills(cursor = it, limit = 200) }

    suspend fun voices(): AudioVoiceList = Server.audio.listAudioVoices()

    /** People or groups to share with (`kind` `user` or `group`); `q` from 2 characters, else the first ones by name. */
    suspend fun directory(
        kind: String,
        q: String,
    ): List<DirectoryEntry> = Server.usersGroups.searchDirectory(kind, q.trim().takeIf { it.length >= 2 }, limit = 10).items
}

/** The editor's field key for a problem's `field` (`params.temperature`, `knowledgeIds[2]` → `knowledgeIds`, ...). */
fun fieldKey(apiField: String): String {
    val f = apiField.trim()
    return when {
        f.startsWith("params.extra") -> "extra"
        f.startsWith("params.") -> "params." + f.removePrefix("params.").substringBefore('.').substringBefore('[')
        f.startsWith("voice.speed") -> "speed"
        f.startsWith("voice") -> "voice"
        Regex("^suggestions\\[\\d+\\]\\.(title|prompt)$").matches(f) -> f
        else -> f.substringBefore('.').substringBefore('[')
    }
}

/** Field problems of a 422 by editor field key (the first message per field wins). */
fun fieldErrors(e: ApiProblem): Map<String, String> {
    val out = linkedMapOf<String, String>()
    for (fe in e.errors) {
        val key = fieldKey(fe.field)
        if (key !in out) out[key] = fe.message
    }
    if (e.code == "models.id_taken") out.getOrPut("id") { "This ID is taken. Choose another one." }
    return out
}

/** A clear sentence for a failed models call. */
fun problemText(e: ApiProblem): String =
    when {
        e.isNetwork -> {
            e.text
        }

        e.code == ApiProblem.PERMISSION_DENIED -> {
            e.permission?.let { "You don't have the permission for this (“$it”). Ask an admin." }
                ?: "You don't have the permission for this."
        }

        e.code == ApiProblem.FEATURE_DISABLED -> {
            "This is turned off on this server."
        }

        e.status == 403 -> {
            "You can't change this model."
        }

        e.status == 404 -> {
            "This model doesn't exist any more, or it isn't shared with you."
        }

        e.code == "models.id_taken" -> {
            "This ID is taken. Choose another one."
        }

        e.code == ApiProblem.VERSION_MISMATCH || e.status == 412 -> {
            "Someone else changed this model while you were editing. Reload to see the current version."
        }

        e.status == 413 -> {
            "That file is too large. Icons can be up to 2 MB."
        }

        e.status == 415 -> {
            "That file type can't be used. Choose a PNG, JPEG, WebP or GIF image."
        }

        e.status == 422 && e.errors.isNotEmpty() -> {
            "Check the highlighted fields."
        }

        else -> {
            e.text
        }
    }

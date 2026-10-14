package atrium.features.adminconnectionsmodels

import atrium.core.server.Connection
import atrium.core.server.Http
import atrium.core.server.Model
import atrium.core.server.ModelKind
import atrium.core.server.Paging
import atrium.core.server.Server
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

// The calls of Admin → Connections and Admin → Models (Atrium API v1, `models` area). Almost everything goes
// through the generated client (`Server.models.*`). The two `PATCH` operations whose merge patches need a `null`
// inside an object (`timeouts.connectTimeoutMs`, `params.temperature`: "null clears one") are sent as JSON merge
// patches built from the form, because the generated request classes can only clear top-level fields.

object AdminApi {
    /** Every base model (admin view: also turned off, hidden and unavailable ones), in the effective order. */
    suspend fun baseModels(): List<Model> =
        Paging
            .all { c ->
                Server.models.listModels(
                    cursor = c,
                    limit = 1000,
                    kind = listOf(ModelKind.Base),
                    includeHidden = true,
                    includeDisabled = true,
                    includeUnavailable = true,
                    sort = "position",
                )
            }.filter { it.connection?.personal != true }

    /** Arena models (the built-in one while none is stored), also while the `arena` feature is off. */
    suspend fun arenaModels(): List<Model> =
        Paging.all { c ->
            Server.models.listModels(
                cursor = c,
                limit = 1000,
                kind = listOf(ModelKind.Arena),
                includeHidden = true,
                includeDisabled = true,
                includeUnavailable = true,
                sort = "position",
            )
        }

    /** `PATCH /connections/{id}` with a JSON merge patch and `If-Match`. */
    suspend fun patchConnection(
        id: String,
        patch: JsonObject,
        version: Int?,
    ): Connection =
        Http.json(
            Connection.serializer(),
            "PATCH",
            "/api/v1/connections/${Http.seg(id)}",
            headers = listOf("If-Match" to version?.let { "\"$it\"" }),
            body = Http.RequestBody.JsonBody(patch),
        )

    /** `PATCH /models/{id}` (override of a base model, or an arena model) with a JSON merge patch and `If-Match`. */
    suspend fun patchModel(
        id: String,
        patch: JsonObject,
        version: Int?,
    ): Model =
        Http.json(
            Model.serializer(),
            "PATCH",
            "/api/v1/models/${Http.seg(id)}",
            headers = listOf("If-Match" to version?.let { "\"$it\"" }),
            body = Http.RequestBody.JsonBody(patch),
        )
}

/**
 * The JSON merge patch (RFC 7396) that turns [original] into [edited]: changed values, `null` for keys [edited]
 * sets to null or leaves out, nested objects as patches of their own; arrays are replaced whole.
 */
fun mergePatch(
    original: JsonObject,
    edited: JsonObject,
): JsonObject {
    val out = LinkedHashMap<String, JsonElement>()
    for (key in original.keys + edited.keys) {
        val before = original[key] ?: JsonNull
        val after = edited[key] ?: JsonNull
        when {
            before is JsonObject && after is JsonObject -> {
                mergePatch(before, after).takeIf { it.isNotEmpty() }?.let { out[key] = it }
            }

            before != after -> {
                out[key] = after
            }
        }
    }
    return JsonObject(out)
}

/** [mergePatch], except that the objects under [whole] are sent whole when they changed (the server replaces them). */
fun patchReplacingWhole(
    original: JsonObject,
    edited: JsonObject,
    whole: Set<String>,
): JsonObject {
    val out = LinkedHashMap(mergePatch(JsonObject(original.filterKeys { it !in whole }), JsonObject(edited.filterKeys { it !in whole })))
    for (key in whole) {
        val after = edited[key] ?: JsonNull
        if ((original[key] ?: JsonNull) != after) out[key] = after
    }
    return JsonObject(out)
}

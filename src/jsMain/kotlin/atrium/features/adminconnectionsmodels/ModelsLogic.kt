package atrium.features.adminconnectionsmodels

import atrium.core.api.EmptyBody
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Where a model comes from. */
sealed interface ModelSource {
    /** An OpenAI-compatible connection (index into the connection list). */
    data class OpenAI(
        val index: Int?,
    ) : ModelSource

    /** One or more Ollama connections. */
    data class Ollama(
        val indexes: List<Int>,
    ) : ModelSource

    /** A changed model whose connection no longer lists it (or is off). */
    data object Missing : ModelSource
}

/** A row of Admin → Models: a connection model and the admin's changes to it ([record], when there are any). */
data class AdminModel(
    val id: String,
    val providerName: String,
    val source: ModelSource,
    val record: ModelRecord?,
    val tags: List<String> = emptyList(),
) {
    val name: String get() = record?.name?.takeIf { it.isNotBlank() } ?: providerName
    val isActive: Boolean get() = record?.isActive ?: true
    val hidden: Boolean get() = record?.meta?.get("hidden").bool == true
    val description: String? get() =
        record
            ?.meta
            ?.get("description")
            .str
            ?.takeIf { it.isNotBlank() }
    val grants: List<Grant> get() = record?.accessGrants.orEmpty()
    val isPublic: Boolean get() = grants.any { it.principalType == "user" && it.principalId == "*" && it.permission == "read" }
    val renamed: Boolean get() = record != null && name != providerName
    val changed: Boolean get() = record != null

    /** Who can use it, in a few words. */
    val accessSummary: String
        get() {
            if (isPublic) return "Everyone"
            val readers = grants.filter { it.permission == "read" }.distinctBy { it.principalType to it.principalId }
            return when {
                readers.isEmpty() -> "Admins only"
                readers.size == 1 -> "Admins and 1 more"
                else -> "Admins and ${readers.size} more"
            }
        }

    fun sourceLabel(): String =
        when (val s = source) {
            is ModelSource.OpenAI -> {
                "OpenAI-compatible" + (s.index?.let { " #${it + 1}" } ?: "")
            }

            is ModelSource.Ollama -> {
                "Ollama" +
                    if (s.indexes.isNotEmpty()) " #" + s.indexes.joinToString(", #") { (it + 1).toString() } else ""
            }

            ModelSource.Missing -> {
                "Not offered by any connection"
            }
        }
}

/** Status filter of the model list. */
enum class ModelFilter(
    val label: String,
) {
    All("All models"),
    On("Turned on"),
    Off("Turned off"),
    Hidden("Hidden from the picker"),
    Changed("Changed by an admin"),
}

object ModelsLogic {
    /** Merge what the connections offer with the stored rows; rows nobody offers any more come last. */
    fun merge(
        provider: List<ProviderModel>,
        records: List<ModelRecord>,
    ): List<AdminModel> {
        val byId = records.filter { it.baseModelId == null }.associateBy { it.id }
        val used = mutableSetOf<String>()
        val rows =
            provider.distinctBy { it.id }.map { p ->
                val isOllama = p.ownedBy == "ollama"
                // The server also applies a row named after an Ollama model without its `:tag`.
                val record =
                    byId[p.id] ?: if (isOllama) byId[p.id.substringBefore(':')]?.takeIf { p.id.substringBefore(':') !in used } else null
                record?.let { used += it.id }
                val source =
                    if (isOllama) {
                        ModelSource.Ollama(
                            p.ollama
                                ?.get("urls")
                                .arr
                                ?.mapNotNull { (it as? JsonPrimitive)?.content?.toIntOrNull() }
                                .orEmpty(),
                        )
                    } else {
                        ModelSource.OpenAI(p.urlIdx)
                    }
                AdminModel(p.id, p.name?.takeIf { it.isNotBlank() } ?: p.id, source, record, p.tags.map { it.name })
            }
        val missing = byId.values.filter { it.id !in used }.map { AdminModel(it.id, it.name, ModelSource.Missing, it) }
        return rows + missing.sortedBy { it.name.lowercase() }
    }

    /** The server's order for the picker: listed ids first (in list order), then the rest by name. */
    fun <T> applyOrder(
        items: List<T>,
        order: List<String>,
        id: (T) -> String,
        name: (T) -> String,
    ): List<T> {
        if (order.isEmpty()) return items
        val idx = order.withIndex().associate { it.value to it.index }
        return items.sortedWith(compareBy<T>({ idx[id(it)] ?: Int.MAX_VALUE }, { name(it) }))
    }

    fun filter(
        rows: List<AdminModel>,
        query: String,
        filter: ModelFilter,
    ): List<AdminModel> {
        val q = query.trim()
        return rows.filter { m ->
            val matches =
                q.isEmpty() || m.name.contains(q, ignoreCase = true) || m.id.contains(q, ignoreCase = true) ||
                    m.tags.any { it.contains(q, ignoreCase = true) }
            matches &&
                when (filter) {
                    ModelFilter.All -> true
                    ModelFilter.On -> m.isActive
                    ModelFilter.Off -> !m.isActive
                    ModelFilter.Hidden -> m.hidden
                    ModelFilter.Changed -> m.changed
                }
        }
    }

    /** `DEFAULT_MODELS` is one comma-separated string. */
    fun parseDefaults(value: String?): List<String> =
        value
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

    fun joinDefaults(ids: List<String>): String = ids.distinct().joinToString(",")

    fun orderOf(config: JsonObject): List<String> = config["MODEL_ORDER_LIST"].arr?.mapNotNull { it.str }.orEmpty()

    /**
     * The `POST /api/v1/configs/models` body: the loaded config with [defaults] and/or [order] replaced. Everything
     * else is sent back as loaded (the server writes omitted optional fields as null).
     */
    fun modelsConfigBody(
        loaded: JsonObject,
        defaults: List<String>? = null,
        order: List<String>? = null,
    ): JsonObject {
        val out = loaded.toMutableMap()
        if (defaults != null) out["DEFAULT_MODELS"] = JsonPrimitive(joinDefaults(defaults))
        if (order != null) out["MODEL_ORDER_LIST"] = JsonArray(order.map(::JsonPrimitive))
        for (k in listOf("DEFAULT_MODELS", "DEFAULT_PINNED_MODELS")) if (k !in out) out[k] = JsonNull
        if ("MODEL_ORDER_LIST" !in out) out["MODEL_ORDER_LIST"] = JsonArray(emptyList())
        return JsonObject(out)
    }

    /**
     * A new order list: the [visible] ids in their new order, followed by ids of the old list that aren't shown now
     * (turned-off models keep their place for when they come back).
     */
    fun mergeOrder(
        visible: List<String>,
        old: List<String>,
    ): List<String> = visible + old.filter { it !in visible }

    fun move(
        ids: List<String>,
        index: Int,
        by: Int,
    ): List<String> {
        val to = index + by
        if (index !in ids.indices || to !in ids.indices) return ids
        val out = ids.toMutableList()
        val item = out.removeAt(index)
        out.add(to, item)
        return out
    }

    /** Read grants for everyone (`user:*`) and for the listed principals. */
    fun grantsFor(
        everyone: Boolean,
        principals: List<Principal>,
    ): List<Grant> =
        buildList {
            if (everyone) add(Grant("user", "*", "read"))
            for (p in principals) add(Grant(p.type, p.id, "read"))
        }.distinct()

    fun principalsOf(grants: List<Grant>): List<Principal> =
        grants
            .filter { it.permission == "read" && !(it.principalType == "user" && it.principalId == "*") }
            .map { Principal(it.principalType, it.principalId) }
            .distinct()

    /**
     * The body that stores the admin's settings for [model]: `update` when it has a row, else `create` (with
     * `base_model_id: null`, the server's marker for a connection model). Unknown `meta` and `params` keys are kept.
     */
    fun settingsBody(
        model: AdminModel,
        draft: ModelDraft,
    ): JsonObject {
        val meta = (model.record?.meta ?: EmptyBody).toMutableMap()
        meta["description"] = draft.description
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let(::JsonPrimitive) ?: JsonNull
        if (draft.hidden) meta["hidden"] = JsonPrimitive(true) else meta.remove("hidden")
        return jsonObject(
            "id" to model.id,
            "base_model_id" to null,
            "name" to draft.name.trim().ifEmpty { model.providerName },
            "meta" to JsonObject(meta),
            "params" to (model.record?.params ?: EmptyBody),
            "is_active" to draft.active,
            "access_grants" to grantsFor(draft.everyone, draft.principals).toJson(),
        )
    }

    /** First change to a model that has no row yet: create it with [active] and nothing else changed. */
    fun createBody(
        model: AdminModel,
        active: Boolean,
    ): JsonObject =
        jsonObject(
            "id" to model.id,
            "base_model_id" to null,
            "name" to model.providerName,
            "meta" to EmptyBody,
            "params" to EmptyBody,
            "is_active" to active,
            "access_grants" to JsonArray(emptyList()),
        )
}

/** A group or person on an access list. */
data class Principal(
    val type: String,
    val id: String,
)

/** The model settings form. */
data class ModelDraft(
    val name: String,
    val description: String,
    val hidden: Boolean,
    val active: Boolean,
    val everyone: Boolean,
    val principals: List<Principal>,
) {
    companion object {
        fun of(m: AdminModel) =
            ModelDraft(
                name = m.name,
                description = m.description ?: "",
                hidden = m.hidden,
                active = m.isActive,
                everyone = m.isPublic,
                principals = ModelsLogic.principalsOf(m.grants),
            )
    }
}

/** An arena model as the arena config stores it (`{id, name, meta: {description, model_ids, access_grants, ...}}`). */
data class ArenaModel(
    val id: String,
    val name: String,
    val description: String,
    val modelIds: List<String>,
    val everyone: Boolean,
    val raw: JsonObject = EmptyBody,
) {
    fun toJson(): JsonObject {
        val meta = (raw["meta"].obj ?: EmptyBody).toMutableMap()
        meta["description"] = JsonPrimitive(description.trim())
        meta["model_ids"] = if (modelIds.isEmpty()) JsonNull else JsonArray(modelIds.map(::JsonPrimitive))
        meta["access_grants"] =
            if (everyone) {
                JsonArray(
                    listOf(Grant("user", "*", "read")).map {
                        jsonObject(
                            "principal_type" to it.principalType,
                            "principal_id" to it.principalId,
                            "permission" to it.permission,
                        )
                    },
                )
            } else {
                JsonArray(emptyList())
            }
        return JsonObject(raw + mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(name.trim()), "meta" to JsonObject(meta)))
    }

    companion object {
        fun of(o: JsonObject): ArenaModel {
            val meta = o["meta"].obj
            val grants = meta?.get("access_grants").arr.orEmpty()
            return ArenaModel(
                id = o["id"].str ?: "",
                name = o["name"].str ?: o["id"].str ?: "",
                description = meta?.get("description").str ?: "",
                modelIds =
                    meta
                        ?.get("model_ids")
                        .arr
                        ?.mapNotNull { it.str }
                        .orEmpty(),
                everyone =
                    grants.any { g ->
                        g.obj?.get("principal_type").str == "user" && g.obj?.get("principal_id").str == "*" &&
                            g.obj?.get("permission").str == "read"
                    },
                raw = o,
            )
        }
    }
}

object ArenaLogic {
    /** `Blind test` → `blind-test`; empty when nothing usable is left. */
    fun slug(name: String): String =
        name
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')

    fun errors(
        draft: ArenaModel,
        others: List<ArenaModel>,
        takenIds: Set<String>,
    ): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (draft.name.isBlank()) out["name"] = "Give it a name."
        when {
            draft.id.isBlank() -> out["id"] = "Give it an id."
            draft.id.any { it.isWhitespace() } -> out["id"] = "No spaces."
            others.any { it.id == draft.id } || draft.id in takenIds -> out["id"] = "Another model already uses this id."
        }
        return out
    }

    /** The `POST /api/v1/evaluations/config` body that replaces the arena list. */
    fun body(models: List<ArenaModel>): JsonObject = JsonObject(mapOf("EVALUATION_ARENA_MODELS" to JsonArray(models.map { it.toJson() })))

    fun enabledBody(on: Boolean): JsonObject = JsonObject(mapOf("ENABLE_EVALUATION_ARENA_MODELS" to JsonPrimitive(on)))
}

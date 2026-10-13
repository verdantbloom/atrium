package atrium.features.workspacemodels

import atrium.core.api.ApiJson
import atrium.core.api.arr
import atrium.core.api.bool
import atrium.core.api.jsonObject
import atrium.core.api.obj
import atrium.core.api.str
import atrium.core.api.strOrNumber
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The model editor's state and its mapping to and from the server's `ModelForm`. Pure: unit-tested in
// ModelDraftTest.

/** A switch under "Capabilities" (`meta.capabilities.<key>`). */
data class CapabilityDef(
    val key: String,
    val label: String,
    val hint: String,
    val onByDefault: Boolean = true,
)

val CAPABILITIES =
    listOf(
        CapabilityDef("vision", "Vision", "Reads images you attach."),
        CapabilityDef("file_upload", "File upload", "Accepts attached files."),
        CapabilityDef("file_context", "File context", "Puts the text of attached files into the prompt."),
        CapabilityDef("web_search", "Web search", "Can search the web for answers."),
        CapabilityDef("image_generation", "Image generation", "Can create images."),
        CapabilityDef("code_interpreter", "Code interpreter", "Can write and run code."),
        CapabilityDef("citations", "Citations", "Lists its sources under answers."),
        CapabilityDef("status_updates", "Status updates", "Shows what it is doing while it works."),
        CapabilityDef("builtin_tools", "Built-in tools", "Can use the server's built-in tools."),
        CapabilityDef("usage", "Usage", "Reports token usage after each answer.", onByDefault = false),
    )

/** A feature a new chat with this model starts with (`meta.defaultFeatureIds`); it needs the same capability. */
data class FeatureDef(
    val key: String,
    val label: String,
)

val DEFAULT_FEATURES =
    listOf(
        FeatureDef("web_search", "Web search"),
        FeatureDef("image_generation", "Image generation"),
        FeatureDef("code_interpreter", "Code interpreter"),
    )

enum class ParamKind { Decimal, Integer, Words, Text }

/** A generation parameter (`params.<key>`); empty = the base model's default. */
data class ParamDef(
    val key: String,
    val label: String,
    val kind: ParamKind,
    val min: Double? = null,
    val max: Double? = null,
    val hint: String? = null,
    /** For a [ParamKind.Text] parameter that takes one of a few words: those words (anything else is an error). */
    val choices: List<String>? = null,
)

val PARAMS =
    listOf(
        ParamDef("temperature", "Temperature", ParamKind.Decimal, 0.0, 2.0, "0–2. Higher is more varied."),
        ParamDef("max_tokens", "Max tokens", ParamKind.Integer, 1.0, null, "Longest answer, in tokens."),
        ParamDef("top_p", "Top P", ParamKind.Decimal, 0.0, 1.0, "0–1."),
        ParamDef("top_k", "Top K", ParamKind.Integer, 0.0, null),
        ParamDef("frequency_penalty", "Frequency penalty", ParamKind.Decimal, -2.0, 2.0, "-2 to 2."),
        ParamDef("presence_penalty", "Presence penalty", ParamKind.Decimal, -2.0, 2.0, "-2 to 2."),
        ParamDef("seed", "Seed", ParamKind.Integer, null, null, "Same seed, same answer (where supported)."),
        ParamDef("stop", "Stop sequences", ParamKind.Words, hint = "Separate with commas."),
        ParamDef("reasoning_effort", "Reasoning effort", ParamKind.Text, hint = "For reasoning models: low, medium or high."),
        ParamDef(
            "function_calling",
            "Function calling",
            ParamKind.Text,
            hint = "native (default): it searches knowledge with tools. legacy: knowledge is searched before each answer.",
            choices = listOf("native", "legacy"),
        ),
    )

/** Meta keys the server derives on reads; never sent back. */
private val DERIVED_META = setOf("chat_variables_schema")

/** Meta and params keys the editor owns (everything else is kept as it was). */
private val EDITED_META =
    setOf(
        "profile_image_url",
        "description",
        "tags",
        "capabilities",
        "suggestion_prompts",
        "knowledge",
        "toolIds",
        "defaultFeatureIds",
        "hidden",
    )
private val EDITED_PARAMS = PARAMS.map { it.key }.toSet() + "system"

/** Read grant for everyone. */
const val WILDCARD = "*"

/** One person or group on a model's access list. */
data class Principal(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val canEdit: Boolean = false,
)

data class ModelDraft(
    val id: String = "",
    /** The user typed the id; until then it follows the name. */
    val idEdited: Boolean = false,
    val name: String = "",
    val baseModelId: String = "",
    val description: String = "",
    /** `null` = no picture. */
    val profileImageUrl: String? = null,
    val tags: List<String> = emptyList(),
    val system: String = "",
    /** Text of each [PARAMS] field, by key. */
    val params: Map<String, String> = emptyMap(),
    val suggestions: List<String> = emptyList(),
    /** `meta.knowledge` items as stored (`{id, name, type, ...}`). */
    val knowledge: List<JsonObject> = emptyList(),
    val toolIds: List<String> = emptyList(),
    val capabilities: Map<String, Boolean> = CAPABILITIES.associate { it.key to it.onByDefault },
    val defaultFeatures: List<String> = emptyList(),
    val hidden: Boolean = false,
    val isActive: Boolean = true,
    val isPublic: Boolean = false,
    val principals: List<Principal> = emptyList(),
    val extraMeta: JsonObject = JsonObject(emptyMap()),
    val extraParams: JsonObject = JsonObject(emptyMap()),
) {
    /** Rename; the id follows the name until the user edits it. */
    fun withName(value: String): ModelDraft = copy(name = value, id = if (idEdited) id else slugId(value))

    fun withId(value: String): ModelDraft = copy(id = value, idEdited = true)

    fun withTag(value: String): ModelDraft = copy(tags = addTag(tags, value))

    fun withCapability(
        key: String,
        on: Boolean,
    ): ModelDraft = copy(capabilities = capabilities + (key to on), defaultFeatures = if (on) defaultFeatures else defaultFeatures - key)

    fun withDefaultFeature(
        key: String,
        on: Boolean,
    ): ModelDraft = copy(defaultFeatures = if (on) (defaultFeatures - key) + key else defaultFeatures - key)

    /** The access grants this draft stands for: everyone may use it when public; "can edit" adds read and write. */
    val grants: List<AccessGrant>
        get() =
            buildList {
                if (isPublic) add(AccessGrant(principalType = "user", principalId = WILDCARD, permission = "read"))
                for (p in principals) {
                    add(AccessGrant(principalType = p.type, principalId = p.id, permission = "read"))
                    if (p.canEdit) add(AccessGrant(principalType = p.type, principalId = p.id, permission = "write"))
                }
            }

    fun withPrincipal(p: Principal): ModelDraft = copy(principals = principals.filterNot { it.type == p.type && it.id == p.id } + p)

    fun withoutPrincipal(
        type: String,
        id: String,
    ): ModelDraft = copy(principals = principals.filterNot { it.type == type && it.id == id })

    /** The `ModelForm` body for create and update. */
    fun toForm(): JsonObject {
        val meta = LinkedHashMap<String, JsonElement>(extraMeta.filterKeys { it !in DERIVED_META && it !in EDITED_META })
        meta["profile_image_url"] = profileImageUrl?.let { JsonPrimitive(it) } ?: JsonNull
        meta["description"] = description.trim().ifEmpty { null }?.let { JsonPrimitive(it) } ?: JsonNull
        meta["tags"] = JsonArray(tags.map { jsonObject("name" to it) })
        meta["capabilities"] = JsonObject(capabilities.mapValues { JsonPrimitive(it.value) })
        meta["suggestion_prompts"] =
            JsonArray(suggestions.map { it.trim() }.filter { it.isNotEmpty() }.map { jsonObject("content" to it) })
        meta["knowledge"] = JsonArray(knowledge)
        meta["toolIds"] = JsonArray(toolIds.map { JsonPrimitive(it) })
        meta["defaultFeatureIds"] = JsonArray(defaultFeatures.filter { capabilities[it] == true }.map { JsonPrimitive(it) })
        meta["hidden"] = JsonPrimitive(hidden)

        val p = LinkedHashMap<String, JsonElement>(extraParams.filterKeys { it !in EDITED_PARAMS })
        if (system.isNotBlank()) p["system"] = JsonPrimitive(system)
        for (def in PARAMS) {
            val value = parseParam(def, params[def.key].orEmpty())
            if (value is ParamValue.Ok && value.json != null) p[def.key] = value.json
        }
        return jsonObject(
            "id" to id.trim(),
            "base_model_id" to baseModelId.ifEmpty { null },
            "name" to name.trim(),
            "meta" to JsonObject(meta),
            "params" to JsonObject(p),
            "access_grants" to grantsJson(grants),
            "is_active" to isActive,
        )
    }

    /** Field errors by field name (`name`, `id`, `base`, `param.<key>`); empty when the draft can be saved. */
    fun errors(creating: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (name.isBlank()) out["name"] = "Give the model a name."
        val trimmed = id.trim()
        when {
            !creating -> {}

            trimmed.isEmpty() -> {
                out["id"] = "Choose an ID."
            }

            trimmed.any { it.isWhitespace() } -> {
                out["id"] = "IDs can't contain spaces."
            }

            trimmed.length > MAX_ID_LENGTH -> {
                out["id"] = "Keep the ID under $MAX_ID_LENGTH characters."
            }
        }
        if (baseModelId.isEmpty()) out["base"] = "Choose the model it builds on."
        for (def in PARAMS) {
            val value = parseParam(def, params[def.key].orEmpty())
            if (value is ParamValue.Invalid) out["param.${def.key}"] = value.message
        }
        return out
    }

    companion object {
        const val MAX_ID_LENGTH = 256

        /** A draft for editing [m] (a full record from `GET /model`). */
        fun fromModel(m: WorkspaceModel): ModelDraft {
            val meta = m.meta ?: JsonObject(emptyMap())
            val params = m.params ?: JsonObject(emptyMap())
            val caps = meta["capabilities"].obj
            val grants = m.accessGrants
            return ModelDraft(
                id = m.id,
                idEdited = true,
                name = m.name,
                baseModelId = m.baseModelId.orEmpty(),
                description = meta["description"].str.orEmpty(),
                profileImageUrl = meta["profile_image_url"].str?.takeIf { it.isNotBlank() },
                tags = tagNames(meta["tags"]),
                system = params["system"].str.orEmpty(),
                params = PARAMS.mapNotNull { def -> paramText(params[def.key])?.let { def.key to it } }.toMap(),
                suggestions = meta["suggestion_prompts"].arr?.mapNotNull { it.obj?.get("content").str ?: it.str }.orEmpty(),
                knowledge = meta["knowledge"].arr?.mapNotNull { it.obj }.orEmpty(),
                toolIds = meta["toolIds"].arr?.mapNotNull { it.str }.orEmpty(),
                capabilities =
                    if (caps == null) {
                        ModelDraft().capabilities
                    } else {
                        CAPABILITIES.associate { it.key to (caps[it.key].bool ?: false) }
                    },
                defaultFeatures = meta["defaultFeatureIds"].arr?.mapNotNull { it.str }.orEmpty(),
                hidden = meta["hidden"].bool == true,
                isActive = m.isActive,
                isPublic = isPublic(grants),
                principals = principalsOf(grants),
                extraMeta = meta,
                extraParams = params,
            )
        }

        /** A new draft that copies [m]: a fresh id and name, private, switched on. */
        fun cloneOf(m: WorkspaceModel): ModelDraft =
            fromModel(m).copy(
                id = "${m.id}-copy",
                name = "${m.name} (copy)",
                isPublic = false,
                principals = emptyList(),
                isActive = true,
            )

        /** A model id from a name: lower case, dashes for anything but letters, digits, `.`, `_` and `-`. */
        fun slugId(name: String): String =
            name
                .trim()
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}._-]+"), "-")
                .trim('-')
                .take(64)
                .trimEnd('-')
    }
}

/**
 * An update body that changes only `meta.hidden` of [m] (a full record): access grants are left out, so the server
 * keeps them; the derived meta keys are dropped.
 */
fun hiddenForm(
    m: WorkspaceModel,
    hidden: Boolean,
): JsonObject {
    val meta = (m.meta ?: JsonObject(emptyMap())).filterKeys { it !in DERIVED_META } + ("hidden" to JsonPrimitive(hidden))
    return jsonObject(
        "id" to m.id,
        "base_model_id" to m.baseModelId,
        "name" to m.name,
        "meta" to JsonObject(meta),
        "params" to (m.params ?: JsonObject(emptyMap())),
        "is_active" to m.isActive,
    )
}

/** Whether a model may be used by everyone (a public read grant). */
fun isPublic(grants: List<AccessGrant>): Boolean =
    grants.any {
        it.principalType == "user" && it.principalId == WILDCARD &&
            it.permission == "read"
    }

/** The people and groups on a grant list (the public read grant is separate). */
fun principalsOf(grants: List<AccessGrant>): List<Principal> {
    val out = LinkedHashMap<Pair<String, String>, Principal>()
    for (g in grants) {
        if (g.principalType == "user" && g.principalId == WILDCARD) continue
        val key = g.principalType to g.principalId
        val prev = out[key]
        out[key] = Principal(g.principalType, g.principalId, canEdit = (prev?.canEdit == true) || g.permission == "write")
    }
    return out.values.toList()
}

/** Tag names from `meta.tags` (`[{name}]`, tolerating plain strings). */
fun tagNames(tags: JsonElement?): List<String> =
    tags.arr?.mapNotNull { (it.obj?.get("name") ?: it).str?.trim()?.ifEmpty { null } }.orEmpty()

/** Add a tag: trimmed, no duplicates (case-insensitive), no empties. */
fun addTag(
    tags: List<String>,
    value: String,
): List<String> {
    val t = value.trim()
    if (t.isEmpty() || tags.any { it.equals(t, ignoreCase = true) }) return tags
    return tags + t
}

sealed interface ParamValue {
    /** `json == null`: empty, use the default. */
    data class Ok(
        val json: JsonElement?,
    ) : ParamValue

    data class Invalid(
        val message: String,
    ) : ParamValue
}

fun parseParam(
    def: ParamDef,
    text: String,
): ParamValue {
    val t = text.trim()
    if (t.isEmpty()) return ParamValue.Ok(null)
    return when (def.kind) {
        ParamKind.Text -> {
            val choices = def.choices
            when {
                choices == null -> ParamValue.Ok(JsonPrimitive(t))
                t.lowercase() in choices -> ParamValue.Ok(JsonPrimitive(t.lowercase()))
                else -> ParamValue.Invalid("Use ${choices.joinToString(" or ")}.")
            }
        }

        ParamKind.Words -> {
            val words = t.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            ParamValue.Ok(if (words.isEmpty()) null else JsonArray(words.map { JsonPrimitive(it) }))
        }

        ParamKind.Decimal, ParamKind.Integer -> {
            val n = t.toDoubleOrNull()
            when {
                n == null || n.isNaN() || n.isInfinite() -> {
                    ParamValue.Invalid("Enter a number.")
                }

                def.kind == ParamKind.Integer && n != kotlin.math.floor(n) -> {
                    ParamValue.Invalid("Enter a whole number.")
                }

                def.min != null && n < def.min -> {
                    ParamValue.Invalid("Use ${num(def.min)} or more.")
                }

                def.max != null && n > def.max -> {
                    ParamValue.Invalid("Use ${num(def.max)} or less.")
                }

                def.kind == ParamKind.Integer -> {
                    ParamValue.Ok(JsonPrimitive(n.toLong()))
                }

                else -> {
                    ParamValue.Ok(JsonPrimitive(n))
                }
            }
        }
    }
}

private fun num(d: Double): String = if (d == kotlin.math.floor(d)) d.toLong().toString() else d.toString()

/** A stored parameter as editable text (lists joined with commas). */
private fun paramText(v: JsonElement?): String? =
    when (v) {
        null, is JsonNull -> null
        is JsonArray -> v.mapNotNull { it.strOrNumber }.joinToString(", ")
        is JsonPrimitive -> v.content
        else -> null
    }

/** An import file could not be read (the message is shown to the user). */
class ImportProblem(
    message: String,
) : Exception(message)

/**
 * The models in an import file: a list of model objects (our export format), `{"models": [...]}` or one model.
 * Each needs an `id` and a `name`.
 */
fun parseImport(text: String): List<JsonObject> {
    val root =
        try {
            ApiJson.parseToJsonElement(text)
        } catch (_: Throwable) {
            throw ImportProblem("This file isn't valid JSON.")
        }
    val items =
        when {
            root is JsonArray -> root
            root is JsonObject && root["models"] is JsonArray -> root["models"] as JsonArray
            root is JsonObject && "id" in root -> JsonArray(listOf(root))
            else -> throw ImportProblem("Expected a list of models.")
        }
    if (items.isEmpty()) throw ImportProblem("There are no models in this file.")
    return items.mapIndexed { i, item ->
        val obj = item as? JsonObject ?: throw ImportProblem("Item ${i + 1} is not a model.")
        val id = obj["id"].str?.trim()
        if (id.isNullOrEmpty()) throw ImportProblem("Model ${i + 1} has no ID.")
        if (obj["name"].str.isNullOrBlank()) throw ImportProblem("Model “$id” has no name.")
        // The server fills in what's missing; meta and params must be objects.
        JsonObject(
            obj +
                mapOf(
                    "meta" to (obj["meta"] as? JsonObject ?: JsonObject(emptyMap())),
                    "params" to (obj["params"] as? JsonObject ?: JsonObject(emptyMap())),
                ),
        )
    }
}

/** `atrium-models-2026-10-12.json` (local date). */
fun exportFileName(
    year: Int,
    month: Int,
    day: Int,
): String = "atrium-models-$year-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}.json"

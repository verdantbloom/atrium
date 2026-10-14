package atrium.features.adminconnectionsmodels

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.EveryoneAccess
import atrium.core.server.Model
import atrium.core.server.ModelArenaInput
import atrium.core.server.ModelCapabilities
import atrium.core.server.ModelCreate
import atrium.core.server.ModelReasoningEffort
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Status filter of the model list. */
enum class ModelFilter(
    val label: String,
) {
    All("All models"),
    On("Turned on"),
    Off("Turned off"),
    Hidden("Hidden from the picker"),
    Changed("Changed by an admin"),
    Unavailable("Not offered any more"),
}

/** One person or group on an access list, with what to show for it. */
data class GrantRow(
    val type: String,
    val id: String,
    val name: String,
    val sub: String = "",
)

/**
 * "Who can use it" as edited: the default access (`inherit`, base models only), or everyone signed in, or admins
 * plus the listed people and groups. Base and arena models take read grants only (rule 22).
 */
data class AccessDraft(
    val inherit: Boolean,
    val everyone: Boolean,
    val grants: List<GrantRow>,
) {
    fun toAccess(): AccessControl =
        AccessControl(
            everyone = if (everyone) EveryoneAccess.Read else EveryoneAccess.None,
            grants = if (everyone) emptyList() else grants.map { AccessGrant(it.type, it.id, AccessLevel.Read) },
        )

    /** The `access` field of a merge patch: null returns a base model to the default access. */
    fun toJson(): JsonElement = if (inherit) JsonNull else accessJson(toAccess())

    companion object {
        fun of(
            access: AccessControl?,
            inherited: Boolean,
        ) = AccessDraft(
            inherit = inherited,
            everyone = access?.everyone == EveryoneAccess.Read,
            grants = access?.grants.orEmpty().map { g -> grantRow(g) },
        )

        /** A stored grant with the principal's name (the server adds it for display). */
        fun grantRow(g: AccessGrant): GrantRow {
            val p = g.principal
            val name = p?.get("name")?.jsonPrimitive?.contentOrNull ?: g.principalId
            val sub =
                if (g.principalType == "group") {
                    p
                        ?.get("memberCount")
                        ?.jsonPrimitive
                        ?.contentOrNull
                        ?.let { if (it == "1") "1 member" else "$it members" } ?: "Group"
                } else {
                    p?.get("email")?.jsonPrimitive?.contentOrNull ?: "Person"
                }
            return GrantRow(g.principalType, g.principalId, name, sub)
        }

        fun accessJson(a: AccessControl): JsonObject =
            JsonObject(
                linkedMapOf(
                    "everyone" to JsonPrimitive(a.everyone.value),
                    "grants" to
                        JsonArray(
                            a.grants.map {
                                JsonObject(
                                    linkedMapOf(
                                        "principalType" to JsonPrimitive(it.principalType),
                                        "principalId" to JsonPrimitive(it.principalId),
                                        "level" to JsonPrimitive(it.level.value),
                                    ),
                                )
                            },
                        ),
                ),
            )
    }
}

/** The capabilities an admin can switch on a base model (rule 24), with their labels. */
val CAPABILITIES: List<Pair<String, String>> =
    listOf(
        "vision" to "Images (vision)",
        "fileUpload" to "File uploads",
        "fileContext" to "File text in the prompt",
        "webSearch" to "Web search",
        "imageGeneration" to "Image generation",
        "codeInterpreter" to "Code interpreter",
        "citations" to "Citations",
        "statusUpdates" to "Status updates",
        "builtinTools" to "Built-in tools",
        "usage" to "Token usage",
        "reasoning" to "Reasoning",
        "toolCalling" to "Native tool calling",
    )

fun ModelCapabilities.asMap(): Map<String, Boolean> =
    mapOf(
        "vision" to vision,
        "fileUpload" to fileUpload,
        "fileContext" to fileContext,
        "webSearch" to webSearch,
        "imageGeneration" to imageGeneration,
        "codeInterpreter" to codeInterpreter,
        "citations" to citations,
        "statusUpdates" to statusUpdates,
        "builtinTools" to builtinTools,
        "usage" to usage,
        "reasoning" to reasoning,
        "toolCalling" to toolCalling,
    )

/** Reserved model ids (rule 8). */
val RESERVED_IDS = setOf("arena", "order", "tags", "export", "import", "reset-all")

object ModelsLogic {
    /** Where a model comes from, in a few words. */
    fun sourceLabel(m: Model): String =
        when {
            m.connection != null -> m.connection.name
            m.kind.value == "arena" -> "Arena"
            else -> "Not offered by any connection"
        }

    /** Who can use it, in a few words ([defaultAccess]: `admins` or `everyone`, for inherited access). */
    fun accessSummary(
        m: Model,
        defaultAccess: String,
    ): String {
        if (m.accessInherited) return if (defaultAccess == "everyone") "Everyone (default)" else "Admins only (default)"
        val a = m.access ?: return "Admins only"
        if (a.everyone == EveryoneAccess.Read || a.everyone == EveryoneAccess.Write) return "Everyone"
        val n = a.grants.distinctBy { it.principalType to it.principalId }.size
        return when (n) {
            0 -> "Admins only"
            1 -> "Admins and 1 more"
            else -> "Admins and $n more"
        }
    }

    fun filter(
        rows: List<Model>,
        query: String,
        filter: ModelFilter,
        connectionId: String? = null,
    ): List<Model> {
        val q = query.trim()
        return rows.filter { m ->
            val matches =
                q.isEmpty() || m.name.contains(q, ignoreCase = true) || m.id.contains(q, ignoreCase = true) ||
                    m.tags.any { it.contains(q, ignoreCase = true) }
            val fromConnection = connectionId == null || m.connection?.id == connectionId
            matches && fromConnection &&
                when (filter) {
                    ModelFilter.All -> true
                    ModelFilter.On -> m.enabled
                    ModelFilter.Off -> !m.enabled
                    ModelFilter.Hidden -> m.hidden
                    ModelFilter.Changed -> m.overridden
                    ModelFilter.Unavailable -> !m.available
                }
        }
    }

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

    /**
     * A new stored order: the [shown] ids in their new order, followed by ids of the old order that aren't shown
     * now (a model no connection offers today keeps its place for when it comes back).
     */
    fun mergeOrder(
        shown: List<String>,
        old: List<String>,
    ): List<String> = shown + old.filter { it !in shown }
}

/** Number text to a JSON value: blank = null (not set), else the number, or null when it isn't one. */
private fun numberJson(
    text: String,
    integer: Boolean,
): JsonElement {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) return JsonNull
    return if (integer) t.toIntOrNull()?.let(::JsonPrimitive) ?: JsonNull else t.toDoubleOrNull()?.let(::JsonPrimitive) ?: JsonNull
}

private fun numberText(v: Number?): String =
    when (v) {
        null -> ""
        is Double -> if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()
        else -> v.toString()
    }

/** The settings form of a base model (its override). */
data class ModelDraft(
    val name: String,
    val description: String,
    val enabled: Boolean,
    val hidden: Boolean,
    val tags: String,
    val access: AccessDraft,
    val systemPrompt: String,
    val temperature: String,
    val maxTokens: String,
    val topP: String,
    val topK: String,
    val reasoningEffort: String,
    val contextWindow: String,
    val keepAlive: String,
    val capabilities: Map<String, Boolean>,
) {
    fun errors(): Map<String, String> =
        buildMap {
            if (name.isBlank()) put("name", "Give it a name.")

            fun num(
                field: String,
                text: String,
                integer: Boolean,
                range: ClosedFloatingPointRange<Double>,
            ) {
                val t = text.trim().replace(',', '.')
                if (t.isEmpty()) return
                val v = if (integer) t.toIntOrNull()?.toDouble() else t.toDoubleOrNull()
                if (v == null ||
                    v !in range
                ) {
                    put(field, if (integer) "A whole number." else "A number from ${range.start} to ${range.endInclusive}.")
                }
            }
            num("temperature", temperature, false, 0.0..2.0)
            num("maxTokens", maxTokens, true, 1.0..10_000_000.0)
            num("topP", topP, false, 0.0..1.0)
            num("topK", topK, true, 0.0..100_000.0)
            num("contextWindow", contextWindow, true, 1.0..100_000_000.0)
        }

    fun editable(): JsonObject =
        editableJson(
            name.trim(),
            description.trim().ifEmpty { null },
            enabled,
            hidden,
            ConnectionsLogic.splitList(tags),
            access.toJson(),
            systemPrompt.takeIf { it.isNotBlank() },
            JsonObject(
                linkedMapOf(
                    "temperature" to numberJson(temperature, false),
                    "maxTokens" to numberJson(maxTokens, true),
                    "topP" to numberJson(topP, false),
                    "topK" to numberJson(topK, true),
                    "reasoningEffort" to (reasoningEffort.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull),
                    "contextWindow" to numberJson(contextWindow, true),
                    "keepAlive" to (keepAlive.trim().takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull),
                ),
            ),
            capabilities,
        )

    /**
     * The `PATCH /models/{id}` merge patch from [m] to this draft (empty = nothing changed). `access` is sent whole
     * (or null: back to the default access); `params` and `capabilities` key by key (null clears a parameter).
     */
    fun patch(m: Model): JsonObject = patchReplacingWhole(editableOf(m), editable(), setOf("access"))

    companion object {
        fun of(m: Model): ModelDraft {
            val p = m.params
            return ModelDraft(
                name = m.name,
                description = m.description ?: "",
                enabled = m.enabled,
                hidden = m.hidden,
                tags = m.tags.joinToString(", "),
                access = AccessDraft.of(m.access, m.accessInherited),
                systemPrompt = m.systemPrompt ?: "",
                temperature = numberText(p?.temperature),
                maxTokens = numberText(p?.maxTokens),
                topP = numberText(p?.topP),
                topK = numberText(p?.topK),
                reasoningEffort = p?.reasoningEffort?.value ?: "",
                contextWindow = numberText(p?.contextWindow),
                keepAlive = p?.keepAlive ?: "",
                capabilities = m.capabilities.asMap(),
            )
        }

        fun editableOf(m: Model): JsonObject {
            val p = m.params

            fun num(v: Number?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull
            return editableJson(
                m.name,
                m.description,
                m.enabled,
                m.hidden,
                m.tags,
                if (m.accessInherited) JsonNull else m.access?.let { AccessDraft.accessJson(it) } ?: JsonNull,
                m.systemPrompt,
                JsonObject(
                    linkedMapOf(
                        "temperature" to num(p?.temperature),
                        "maxTokens" to num(p?.maxTokens),
                        "topP" to num(p?.topP),
                        "topK" to num(p?.topK),
                        "reasoningEffort" to (p?.reasoningEffort?.value?.let(::JsonPrimitive) ?: JsonNull),
                        "contextWindow" to num(p?.contextWindow),
                        "keepAlive" to (p?.keepAlive?.let(::JsonPrimitive) ?: JsonNull),
                    ),
                ),
                m.capabilities.asMap(),
            )
        }

        private fun editableJson(
            name: String,
            description: String?,
            enabled: Boolean,
            hidden: Boolean,
            tags: List<String>,
            access: JsonElement,
            systemPrompt: String?,
            params: JsonObject,
            capabilities: Map<String, Boolean>,
        ): JsonObject =
            JsonObject(
                linkedMapOf(
                    "name" to JsonPrimitive(name),
                    "description" to (description?.let(::JsonPrimitive) ?: JsonNull),
                    "enabled" to JsonPrimitive(enabled),
                    "hidden" to JsonPrimitive(hidden),
                    "tags" to JsonArray(tags.map(::JsonPrimitive)),
                    "access" to access,
                    "systemPrompt" to (systemPrompt?.let(::JsonPrimitive) ?: JsonNull),
                    "params" to params,
                    "capabilities" to JsonObject(capabilities.mapValues { JsonPrimitive(it.value) }),
                ),
            )
    }
}

/** Reasoning effort choices (`ModelReasoningEffort`); "" = not set. */
val REASONING_EFFORTS: List<Pair<String, String>> =
    listOf("" to "Not set") + ModelReasoningEffort.entries.map { it.value to it.value.replaceFirstChar { c -> c.uppercase() } }

/** The arena model form. */
data class ArenaDraft(
    val id: String,
    val name: String,
    val description: String,
    val candidates: List<String>,
    val access: AccessDraft,
    val enabled: Boolean = true,
    val hidden: Boolean = false,
) {
    fun toCreate(): ModelCreate =
        ModelCreate(
            kind = "arena",
            id = id.trim(),
            name = name.trim(),
            description = description.trim().ifEmpty { null },
            enabled = enabled,
            hidden = hidden,
            arena = ModelArenaInput(candidates),
            access = access.toAccess(),
        )

    fun editable(): JsonObject =
        editableJson(
            name.trim(),
            description.trim().ifEmpty {
                null
            },
            enabled,
            hidden,
            candidates,
            AccessDraft.accessJson(access.toAccess()),
        )

    /** The `PATCH /models/{id}` merge patch of an arena model (`access` and the candidate list sent whole). */
    fun patch(m: Model): JsonObject = patchReplacingWhole(editableOf(m), editable(), setOf("access"))

    companion object {
        fun empty() = ArenaDraft("", "", "", emptyList(), AccessDraft(inherit = false, everyone = true, grants = emptyList()))

        fun of(m: Model) =
            ArenaDraft(
                id = m.id,
                name = m.name,
                description = m.description ?: "",
                candidates = m.arena?.candidateModelIds.orEmpty(),
                access = AccessDraft.of(m.access, inherited = false),
                enabled = m.enabled,
                hidden = m.hidden,
            )

        fun editableOf(m: Model): JsonObject =
            editableJson(
                m.name,
                m.description,
                m.enabled,
                m.hidden,
                m.arena?.candidateModelIds.orEmpty(),
                m.access?.let { AccessDraft.accessJson(it) } ?: JsonNull,
            )

        private fun editableJson(
            name: String,
            description: String?,
            enabled: Boolean,
            hidden: Boolean,
            candidates: List<String>,
            access: JsonElement,
        ) = JsonObject(
            linkedMapOf(
                "name" to JsonPrimitive(name),
                "description" to (description?.let(::JsonPrimitive) ?: JsonNull),
                "enabled" to JsonPrimitive(enabled),
                "hidden" to JsonPrimitive(hidden),
                "arena" to JsonObject(mapOf("candidateModelIds" to JsonArray(candidates.map(::JsonPrimitive)))),
                "access" to access,
            ),
        )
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

    /** Field errors of an arena form; [takenIds] are the ids already in the catalog (only checked for a new one). */
    fun errors(
        draft: ArenaDraft,
        takenIds: Set<String>,
        isNew: Boolean,
    ): Map<String, String> {
        val out = mutableMapOf<String, String>()
        if (draft.name.isBlank()) out["name"] = "Give it a name."
        if (isNew) {
            val id = draft.id.trim()
            when {
                id.isEmpty() -> out["id"] = "Give it an id."
                id.any { it.isWhitespace() || it == '/' } -> out["id"] = "No spaces or slashes."
                id.length > 200 -> out["id"] = "At most 200 characters."
                id.startsWith("my.") || id in RESERVED_IDS -> out["id"] = "This id is reserved."
                id in takenIds -> out["id"] = "Another model already uses this id."
            }
        }
        return out
    }
}

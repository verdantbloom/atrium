package atrium.features.workspacemodels

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.ContextWindowSource
import atrium.core.server.EveryoneAccess
import atrium.core.server.Model
import atrium.core.server.ModelBuiltinTool
import atrium.core.server.ModelCapabilities
import atrium.core.server.ModelCapabilitiesInput
import atrium.core.server.ModelCreate
import atrium.core.server.ModelDefaultFeatures
import atrium.core.server.ModelDefaultFeaturesInput
import atrium.core.server.ModelKind
import atrium.core.server.ModelParams
import atrium.core.server.ModelParamsInput
import atrium.core.server.ModelReasoningEffort
import atrium.core.server.ModelSuggestion
import atrium.core.server.ModelVoice
import atrium.core.server.ModelVoiceInput
import atrium.core.server.ServerJsonOut
import atrium.core.server.VoiceBlendItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs

// The model editor's state and its mapping to and from Atrium API v1 (`Model`, `ModelCreate`, the `PATCH` body).
// Pure: unit-tested in ModelDraftTest.

/** A switch under "Capabilities" (features/models.md rule 24). [key] is the API field name. */
data class CapabilityDef(
    val key: String,
    val label: String,
    val hint: String,
    val onByDefault: Boolean = true,
)

val CAPABILITIES =
    listOf(
        CapabilityDef("vision", "Vision", "Images people attach are sent to the model."),
        CapabilityDef("fileUpload", "File upload", "People may attach files."),
        CapabilityDef("fileContext", "File context", "The text of attached files goes into the prompt."),
        CapabilityDef("webSearch", "Web search", "Web search may be switched on."),
        CapabilityDef("imageGeneration", "Image generation", "Image generation may be switched on."),
        CapabilityDef("codeInterpreter", "Code interpreter", "Running code may be switched on."),
        CapabilityDef("citations", "Citations", "Sources are numbered and listed under answers."),
        CapabilityDef("statusUpdates", "Status updates", "Shows what it is doing while it works."),
        CapabilityDef("builtinTools", "Built-in tools", "The server's built-in tools are offered."),
        CapabilityDef("usage", "Usage", "Token usage is requested and shown.", onByDefault = false),
        CapabilityDef("reasoning", "Reasoning", "Reasoning parameters are sent."),
        CapabilityDef("toolCalling", "Native tool calling", "Off: tools are described in the prompt instead."),
    )

/** A feature a new chat with this model starts with; it needs the capability of the same name. */
data class FeatureDef(
    val key: String,
    val label: String,
)

val DEFAULT_FEATURES =
    listOf(
        FeatureDef("webSearch", "Web search"),
        FeatureDef("imageGeneration", "Image generation"),
        FeatureDef("codeInterpreter", "Code interpreter"),
    )

/** Built-in tool families (`ModelBuiltinTool`). */
data class BuiltinDef(
    val key: String,
    val label: String,
)

val BUILTIN_TOOLS =
    listOf(
        BuiltinDef("web_search", "Web search"),
        BuiltinDef("fetch_url", "Read web pages"),
        BuiltinDef("knowledge_search", "Knowledge search"),
        BuiltinDef("memory", "Memories"),
        BuiltinDef("notes", "Notes"),
        BuiltinDef("image_generate", "Image generation"),
        BuiltinDef("image_edit", "Image editing"),
        BuiltinDef("code_run", "Run code"),
        BuiltinDef("calendar", "Calendar"),
        BuiltinDef("skills", "Skills"),
    )

enum class ParamKind { Decimal, Integer, Words, Choice, Text }

/** A generation parameter (`params.<key>`); empty = the base model's default. */
data class ParamDef(
    val key: String,
    val label: String,
    val kind: ParamKind,
    val min: Double? = null,
    val max: Double? = null,
    val hint: String? = null,
    val choices: List<String> = emptyList(),
)

val PARAMS =
    listOf(
        ParamDef("temperature", "Temperature", ParamKind.Decimal, 0.0, 2.0, "0–2. Higher is more varied."),
        ParamDef("maxTokens", "Max tokens", ParamKind.Integer, 1.0, 1_000_000.0, "Longest answer, in tokens."),
        ParamDef("topP", "Top P", ParamKind.Decimal, 0.0, 1.0, "0–1."),
        ParamDef("topK", "Top K", ParamKind.Integer, 0.0, null),
        ParamDef("minP", "Min P", ParamKind.Decimal, 0.0, 1.0, "0–1."),
        ParamDef("frequencyPenalty", "Frequency penalty", ParamKind.Decimal, -2.0, 2.0, "-2 to 2."),
        ParamDef("presencePenalty", "Presence penalty", ParamKind.Decimal, -2.0, 2.0, "-2 to 2."),
        ParamDef("seed", "Seed", ParamKind.Integer, null, null, "Same seed, same answer (where supported)."),
        ParamDef("stop", "Stop sequences", ParamKind.Words, hint = "Up to 4, separated by commas."),
        ParamDef(
            "reasoningEffort",
            "Reasoning effort",
            ParamKind.Choice,
            choices = ModelReasoningEffort.entries.map { it.value },
            hint = "For reasoning models.",
        ),
        ParamDef("reasoningBudgetTokens", "Reasoning budget", ParamKind.Integer, 1024.0, 1_000_000.0, "Thinking tokens (Anthropic)."),
        ParamDef(
            "functionCalling",
            "Function calling",
            ParamKind.Choice,
            choices = listOf("native", "prompt"),
            hint = "prompt: tools are described in the prompt.",
        ),
        ParamDef(
            "contextWindow",
            "Context window",
            ParamKind.Integer,
            256.0,
            10_000_000.0,
            "Tokens. Long chats are summarised to fit it; Ollama also gets it as num_ctx.",
        ),
        ParamDef("keepAlive", "Keep alive", ParamKind.Text, hint = "Ollama only: 5m, 1h, 0 or -1."),
    )

/** Where a model's context window comes from (features/context-usage.md rule 14), in our words. */
fun windowSourceLabel(source: ContextWindowSource): String =
    when (source) {
        ContextWindowSource.Admin -> "set on the model"
        ContextWindowSource.Provider -> "reported by the provider"
        ContextWindowSource.Builtin -> "from the known model families"
        else -> "unknown"
    }

/**
 * The context window field's hint: the window in use now ([current]: the model being edited, else its [base]) and
 * where it comes from, and what leaving the field empty means.
 */
fun contextWindowHint(
    current: Model?,
    base: Model?,
): String {
    val m = current ?: base ?: return "Tokens. Empty: the base model's window."
    val w = m.contextWindow
    val now =
        if (w == null) {
            "Now unknown: long chats are neither summarised nor shortened. Set it to the window the provider serves."
        } else {
            "Now ${w.asDynamic().toLocaleString("en-US")} tokens, ${windowSourceLabel(m.contextWindowSource)}."
        }
    return "$now Empty: the base model's window."
}

/** Keys `params.extra` cannot set (features/models.md rule 33). */
val EXTRA_FORBIDDEN = setOf("model", "messages", "input", "system", "instructions", "stream", "tools")

/** Ids that cannot be chosen (features/models.md rule 8). */
val RESERVED_IDS = setOf("arena", "order", "tags", "export", "import", "reset-all")

private val ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._:@+-]{0,199}$")
private val KEEP_ALIVE = Regex("^(-1|0|[0-9]{1,6}(ms|s|m|h)?)$")
private val VOICE_ID = Regex("^[a-z]{2}_[a-z0-9]{1,30}$")

const val MAX_TAGS = 30
const val MAX_SUGGESTIONS = 8
const val MAX_BLEND_VOICES = 3

data class SuggestionDraft(
    val title: String = "",
    val prompt: String = "",
    val subtitle: String = "",
)

/** One person or group on the access list. [name] and [sub] are for display (from the grant's `principal`). */
data class GrantDraft(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    /** `read` or `write`. */
    val level: String = "read",
    val name: String? = null,
    val sub: String? = null,
)

/** How the model's replies are read aloud (features/audio.md rule 18). */
enum class VoiceMode { Default, Single, Blend }

data class BlendPart(
    val voiceId: String = "",
    val weight: String = "",
)

data class ModelDraft(
    val id: String = "",
    /** The user typed the id; until then it follows the name. */
    val idEdited: Boolean = false,
    val name: String = "",
    val baseModelId: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    val systemPrompt: String = "",
    /** Text of each [PARAMS] field, by key. */
    val params: Map<String, String> = emptyMap(),
    /** `params.extra` as JSON text ("" = none). */
    val extra: String = "",
    val suggestions: List<SuggestionDraft> = emptyList(),
    val knowledgeIds: List<String> = emptyList(),
    val toolServerIds: List<String> = emptyList(),
    val skillIds: List<String> = emptyList(),
    /** `builtinTools: null`: every built-in tool is allowed. */
    val allBuiltins: Boolean = true,
    val builtinTools: List<String> = emptyList(),
    val capabilities: Map<String, Boolean> = CAPABILITIES.associate { it.key to it.onByDefault },
    val defaultFeatures: Set<String> = emptySet(),
    val voiceMode: VoiceMode = VoiceMode.Default,
    val voiceId: String = "",
    val blend: List<BlendPart> = emptyList(),
    /** "" = the reader's own speed. */
    val speed: String = "",
    val enabled: Boolean = true,
    val hidden: Boolean = false,
    /** `none`, `read` or `write`. */
    val everyone: String = "none",
    val grants: List<GrantDraft> = emptyList(),
) {
    /** Rename; the id follows the name until the user edits it. */
    fun withName(value: String): ModelDraft = copy(name = value, id = if (idEdited) id else slugId(value))

    fun withId(value: String): ModelDraft = copy(id = value.trim(), idEdited = true)

    fun withTag(value: String): ModelDraft = copy(tags = addTag(tags, value))

    /** Turning a capability off also turns its default feature off (rule 24). */
    fun withCapability(
        key: String,
        on: Boolean,
    ): ModelDraft = copy(capabilities = capabilities + (key to on), defaultFeatures = if (on) defaultFeatures else defaultFeatures - key)

    fun withDefaultFeature(
        key: String,
        on: Boolean,
    ): ModelDraft =
        if (on &&
            capabilities[key] != true
        ) {
            this
        } else {
            copy(defaultFeatures = if (on) defaultFeatures + key else defaultFeatures - key)
        }

    fun withBuiltin(
        key: String,
        on: Boolean,
    ): ModelDraft = copy(builtinTools = if (on) (builtinTools - key) + key else builtinTools - key)

    fun withGrant(grant: GrantDraft): ModelDraft {
        val i = grants.indexOfFirst { it.type == grant.type && it.id == grant.id }
        return copy(grants = if (i < 0) grants + grant else grants.mapIndexed { j, g -> if (j == i) grant else g })
    }

    fun withoutGrant(
        type: String,
        id: String,
    ): ModelDraft = copy(grants = grants.filterNot { it.type == type && it.id == id })

    /** Problems the server would refuse, by field key (`id`, `name`, `baseModelId`, `params.<key>`, `extra`, `voice`, ...). */
    fun errors(creating: Boolean): Map<String, String> {
        val out = linkedMapOf<String, String>()
        if (creating) idProblem(id)?.let { out["id"] = it }
        if (name.isBlank()) out["name"] = "Give the model a name."
        if (name.trim().length > 200) out["name"] = "At most 200 characters."
        if (baseModelId.isBlank()) out["baseModelId"] = "Choose the model it builds on."
        if (description.length > 2000) out["description"] = "At most 2000 characters."
        for (p in PARAMS) paramProblem(p, params[p.key].orEmpty())?.let { out["params.${p.key}"] = it }
        extraProblem(extra)?.let { out["extra"] = it }
        if (suggestions.size > MAX_SUGGESTIONS) out["suggestions"] = "At most $MAX_SUGGESTIONS suggested prompts."
        suggestions.forEachIndexed { i, s ->
            when {
                s.title.isBlank() && s.prompt.isBlank() -> {}

                s.title.isBlank() -> {
                    out["suggestions[$i].title"] = "Give the prompt a title."
                }

                s.prompt.isBlank() -> {
                    out["suggestions[$i].prompt"] = "Write the prompt."
                }

                s.title.trim().length > 100 -> {
                    out["suggestions[$i].title"] = "At most 100 characters."
                }

                s.prompt.length > 4000 -> {
                    out["suggestions[$i].prompt"] = "At most 4000 characters."
                }
            }
        }
        voiceProblem()?.let { out["voice"] = it }
        speedProblem(speed)?.let { out["speed"] = it }
        return out
    }

    private fun voiceProblem(): String? =
        when (voiceMode) {
            VoiceMode.Default -> null
            VoiceMode.Single -> if (voiceId.isBlank()) "Choose a voice." else null
            VoiceMode.Blend -> blendProblem(blend)
        }

    /** The body of `POST /models` (call only when [errors] is empty). */
    fun toCreate(): ModelCreate =
        ModelCreate(
            kind = ModelKind.Custom.value,
            id = id.trim(),
            name = name.trim(),
            description = description.trim().ifEmpty { null },
            baseModelId = baseModelId,
            tags = tags,
            enabled = enabled,
            hidden = hidden,
            capabilities = capabilitiesInput(),
            defaultFeatures = defaultFeaturesInput(),
            params = paramsInput(),
            systemPrompt = systemPrompt.ifBlank { null },
            suggestions = suggestionList(),
            knowledgeIds = knowledgeIds,
            toolServerIds = toolServerIds,
            builtinTools = if (allBuiltins) null else builtinTools.map { ModelBuiltinTool(it) },
            skillIds = skillIds,
            access = accessControl(),
            voice = voiceInput(),
        )

    /**
     * The `PATCH /models/{id}` body: every field the editor shows, with explicit nulls for cleared values (the
     * generated `ModelUpdate` leaves nulls out, and `params` is a merge patch that needs `"temperature": null` to clear
     * one). [withAccess]: only the owner (or an admin) may send `access` (permissions.md §4.3).
     */
    fun toUpdate(withAccess: Boolean): JsonObject =
        buildJsonObject {
            put("name", name.trim())
            put("description", description.trim().ifEmpty { null })
            put("baseModelId", baseModelId)
            put("tags", JsonArray(tags.map { JsonPrimitive(it) }))
            put("enabled", enabled)
            put("hidden", hidden)
            put("capabilities", ServerJsonOut.encodeToJsonElement(ModelCapabilitiesInput.serializer(), capabilitiesInput()))
            put("defaultFeatures", ServerJsonOut.encodeToJsonElement(ModelDefaultFeaturesInput.serializer(), defaultFeaturesInput()))
            put("params", paramsPatch())
            put("systemPrompt", systemPrompt.ifBlank { null })
            put("suggestions", JsonArray(suggestionList().map { ServerJsonOut.encodeToJsonElement(ModelSuggestion.serializer(), it) }))
            put("knowledgeIds", JsonArray(knowledgeIds.map { JsonPrimitive(it) }))
            put("toolServerIds", JsonArray(toolServerIds.map { JsonPrimitive(it) }))
            put("skillIds", JsonArray(skillIds.map { JsonPrimitive(it) }))
            put("builtinTools", if (allBuiltins) JsonNull else JsonArray(builtinTools.map { JsonPrimitive(it) }))
            put("voice", voicePatch())
            if (withAccess) put("access", ServerJsonOut.encodeToJsonElement(AccessControl.serializer(), accessControl()))
        }

    fun capabilitiesInput(): ModelCapabilitiesInput {
        fun c(key: String) = capabilities[key] ?: CAPABILITIES.first { it.key == key }.onByDefault
        return ModelCapabilitiesInput(
            vision = c("vision"),
            fileUpload = c("fileUpload"),
            fileContext = c("fileContext"),
            webSearch = c("webSearch"),
            imageGeneration = c("imageGeneration"),
            codeInterpreter = c("codeInterpreter"),
            citations = c("citations"),
            statusUpdates = c("statusUpdates"),
            builtinTools = c("builtinTools"),
            usage = c("usage"),
            reasoning = c("reasoning"),
            toolCalling = c("toolCalling"),
        )
    }

    /** Default features, never on while their capability is off (`capability_off`). */
    fun defaultFeaturesInput(): ModelDefaultFeaturesInput {
        fun f(key: String) = key in defaultFeatures && capabilities[key] == true
        return ModelDefaultFeaturesInput(
            webSearch = f("webSearch"),
            imageGeneration = f("imageGeneration"),
            codeInterpreter = f("codeInterpreter"),
        )
    }

    /** The parameters that are set (for create; the server's defaults apply to the rest). */
    fun paramsInput(): ModelParamsInput =
        ServerJson.decodeFromJsonElement(ModelParamsInput.serializer(), JsonObject(paramsPatch().filterValues { it != JsonNull }))

    /** Every parameter, null where empty: a merge patch that clears what the user emptied. */
    fun paramsPatch(): JsonObject =
        buildJsonObject {
            for (p in PARAMS) put(p.key, paramValue(p, params[p.key].orEmpty()) ?: JsonNull)
            put("extra", parseExtra(extra) ?: JsonNull)
        }

    fun suggestionList(): List<ModelSuggestion> =
        suggestions
            .filter { it.title.isNotBlank() && it.prompt.isNotBlank() }
            .map { ModelSuggestion(title = it.title.trim(), subtitle = it.subtitle.trim().ifEmpty { null }, prompt = it.prompt) }

    /** The model's voice, or null when it uses the reader's own voice and speed. */
    fun voiceInput(): ModelVoiceInput? {
        val sp = speed.trim().toDoubleOrNull()
        return when (voiceMode) {
            VoiceMode.Default -> sp?.let { ModelVoiceInput(speed = it) }
            VoiceMode.Single -> ModelVoiceInput(voiceId = voiceId, speed = sp)
            VoiceMode.Blend -> ModelVoiceInput(blend = blend.map { VoiceBlendItem(it.voiceId, it.weight.trim().toDouble()) }, speed = sp)
        }
    }

    /**
     * The voice as a merge patch: every key named, so switching from a mix to one voice (or back) clears the other
     * (the server refuses both at once); null when the model uses the reader's own voice and speed.
     */
    fun voicePatch(): JsonElement {
        val v = voiceInput() ?: return JsonNull
        return buildJsonObject {
            put("voiceId", v.voiceId?.let { JsonPrimitive(it) } ?: JsonNull)
            put(
                "blend",
                v.blend?.let { JsonArray(it.map { b -> ServerJsonOut.encodeToJsonElement(VoiceBlendItem.serializer(), b) }) } ?: JsonNull,
            )
            put("speed", v.speed?.let { JsonPrimitive(it) } ?: JsonNull)
        }
    }

    fun accessControl(): AccessControl =
        AccessControl(
            everyone = EveryoneAccess(everyone),
            grants = grants.map { AccessGrant(principalType = it.type, principalId = it.id, level = AccessLevel(it.level)) },
        )

    companion object {
        /** Up to 64 characters of the name that make a valid id (`Code Reviewer` → `code-reviewer`). */
        fun slugId(name: String): String {
            val plain = stripAccents(name).lowercase()
            val dashed = plain.replace(Regex("[^a-z0-9._:@+-]+"), "-").replace(Regex("-{2,}"), "-")
            return dashed
                .trimStart { !it.isLetterOrDigit() }
                .take(64)
                .trimEnd('-', '.')
        }

        /** Why [id] can't be a custom model id, or null. */
        fun idProblem(id: String): String? =
            when {
                id.isBlank() -> "Give the model an ID."
                id.length > 200 -> "At most 200 characters."
                !ID_PATTERN.matches(id) -> "Letters, digits and . _ : @ + - only, starting with a letter or digit."
                id.lowercase().startsWith("my.") -> "IDs starting with “my.” are reserved for personal connections."
                id in RESERVED_IDS -> "“$id” is a reserved word."
                else -> null
            }

        fun fromModel(m: Model): ModelDraft =
            ModelDraft(
                id = m.id,
                idEdited = true,
                name = m.name,
                baseModelId = m.baseModelId.orEmpty(),
                description = m.description.orEmpty(),
                tags = m.tags,
                systemPrompt = m.systemPrompt.orEmpty(),
                params = m.params?.let(::paramTexts).orEmpty(),
                extra =
                    m.params
                        ?.extra
                        ?.takeIf { it.isNotEmpty() }
                        ?.let {
                            PrettyJson.encodeToString(
                                JsonObject.serializer(),
                                it,
                            )
                        }.orEmpty(),
                suggestions = m.suggestions.map { SuggestionDraft(it.title, it.prompt, it.subtitle.orEmpty()) },
                knowledgeIds = m.knowledgeIds,
                toolServerIds = m.toolServerIds,
                skillIds = m.skillIds,
                allBuiltins = m.builtinTools == null,
                builtinTools = m.builtinTools.orEmpty().map { it.value },
                capabilities = capabilityMap(m.capabilities),
                defaultFeatures = featureSet(m.defaultFeatures),
                voiceMode =
                    when {
                        m.voice?.blend?.isNotEmpty() == true -> VoiceMode.Blend
                        m.voice?.voiceId != null -> VoiceMode.Single
                        else -> VoiceMode.Default
                    },
                voiceId = m.voice?.voiceId.orEmpty(),
                blend =
                    m.voice
                        ?.blend
                        .orEmpty()
                        .map { BlendPart(it.voiceId, formatNumber(it.weight)) },
                speed =
                    m.voice
                        ?.speed
                        ?.let(::formatNumber)
                        .orEmpty(),
                enabled = m.enabled,
                hidden = m.hidden,
                everyone = m.access?.everyone?.value ?: "none",
                grants =
                    m.access
                        ?.grants
                        .orEmpty()
                        .map(::grantDraft),
            )

        fun grantDraft(g: AccessGrant): GrantDraft {
            val p = g.principal
            val name = (p?.get("name") as? JsonPrimitive)?.contentOrNull
            val sub =
                if (g.principalType == "group") {
                    (p?.get("memberCount") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.let {
                        if (it ==
                            1
                        ) {
                            "1 member"
                        } else {
                            "$it members"
                        }
                    }
                } else {
                    (p?.get("email") as? JsonPrimitive)?.contentOrNull
                }
            return GrantDraft(g.principalType, g.principalId, g.level.value, name, sub)
        }

        fun capabilityMap(c: ModelCapabilities): Map<String, Boolean> =
            mapOf(
                "vision" to c.vision,
                "fileUpload" to c.fileUpload,
                "fileContext" to c.fileContext,
                "webSearch" to c.webSearch,
                "imageGeneration" to c.imageGeneration,
                "codeInterpreter" to c.codeInterpreter,
                "citations" to c.citations,
                "statusUpdates" to c.statusUpdates,
                "builtinTools" to c.builtinTools,
                "usage" to c.usage,
                "reasoning" to c.reasoning,
                "toolCalling" to c.toolCalling,
            )

        fun featureSet(f: ModelDefaultFeatures): Set<String> =
            buildSet {
                if (f.webSearch) add("webSearch")
                if (f.imageGeneration) add("imageGeneration")
                if (f.codeInterpreter) add("codeInterpreter")
            }

        /** The stored parameters as the editor's texts. */
        fun paramTexts(p: ModelParams): Map<String, String> =
            buildMap {
                p.temperature?.let { put("temperature", formatNumber(it)) }
                p.maxTokens?.let { put("maxTokens", it.toString()) }
                p.topP?.let { put("topP", formatNumber(it)) }
                p.topK?.let { put("topK", it.toString()) }
                p.minP?.let { put("minP", formatNumber(it)) }
                p.frequencyPenalty?.let { put("frequencyPenalty", formatNumber(it)) }
                p.presencePenalty?.let { put("presencePenalty", formatNumber(it)) }
                p.seed?.let { put("seed", it.toString()) }
                p.stop?.takeIf { it.isNotEmpty() }?.let { put("stop", it.joinToString(", ")) }
                p.reasoningEffort?.let { put("reasoningEffort", it.value) }
                p.reasoningBudgetTokens?.let { put("reasoningBudgetTokens", it.toString()) }
                p.functionCalling?.let { put("functionCalling", it) }
                p.contextWindow?.let { put("contextWindow", it.toString()) }
                p.keepAlive?.let { put("keepAlive", it) }
            }

        /** The voice for display ("Heart", "Heart 60 % + George 40 %"), or null when the model has none. */
        fun voiceSummary(
            v: ModelVoice?,
            names: Map<String, String> = emptyMap(),
        ): String? {
            if (v == null) return null
            val who =
                when {
                    v.blend?.isNotEmpty() == true -> {
                        v.blend.joinToString(
                            " + ",
                        ) { "${names[it.voiceId] ?: it.voiceId} ${(it.weight * 100).toInt()} %" }
                    }

                    v.voiceId != null -> {
                        names[v.voiceId] ?: v.voiceId
                    }

                    else -> {
                        null
                    }
                }
            val sp = v.speed?.let { "${formatNumber(it)}×" }
            return listOfNotNull(who, sp).joinToString(", ").ifEmpty { null }
        }
    }
}

private val PrettyJson = Json { prettyPrint = true }
private val ServerJson = atrium.core.server.ServerJson

/** Add a tag unless it is blank or already there (case-insensitive); trimmed, at most 50 characters, 30 tags. */
fun addTag(
    tags: List<String>,
    value: String,
): List<String> {
    val tag =
        value
            .trim()
            .trimEnd(',')
            .trim()
            .take(50)
    if (tag.isEmpty() || tags.size >= MAX_TAGS || tags.any { it.equals(tag, ignoreCase = true) }) return tags
    return tags + tag
}

/** A number without a trailing `.0` (`1.0` → `1`, `0.25` → `0.25`). */
fun formatNumber(d: Double): String = if (d == kotlin.math.floor(d) && abs(d) < 1e15) d.toLong().toString() else d.toString()

/** The stop sequences of the editor's text (comma or line separated). */
fun stopWords(text: String): List<String> = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

/** Why the text of parameter [p] is not acceptable, or null (empty is fine: the default applies). */
fun paramProblem(
    p: ParamDef,
    text: String,
): String? {
    val v = text.trim()
    if (v.isEmpty()) return null
    return when (p.kind) {
        ParamKind.Decimal, ParamKind.Integer -> {
            val n = v.toDoubleOrNull()
            when {
                n == null || n.isNaN() || n.isInfinite() -> "Enter a number."
                p.kind == ParamKind.Integer && n != kotlin.math.floor(n) -> "Enter a whole number."
                p.kind == ParamKind.Integer && abs(n) > Int.MAX_VALUE -> "That number is too large."
                p.min != null && n < p.min -> rangeText(p)
                p.max != null && n > p.max -> rangeText(p)
                else -> null
            }
        }

        ParamKind.Words -> {
            val words = stopWords(v)
            when {
                words.size > 4 -> "At most 4 stop sequences."
                words.any { it.length > 100 } -> "Each at most 100 characters."
                else -> null
            }
        }

        ParamKind.Choice -> {
            if (v in p.choices) null else "One of: ${p.choices.joinToString(", ")}."
        }

        ParamKind.Text -> {
            if (p.key == "keepAlive" && !KEEP_ALIVE.matches(v)) "Like 5m, 1h, 30s, 0 or -1." else null
        }
    }
}

private fun rangeText(p: ParamDef): String =
    when {
        p.min != null && p.max != null -> "Between ${formatNumber(p.min)} and ${formatNumber(p.max)}."
        p.min != null -> "At least ${formatNumber(p.min)}."
        else -> "At most ${formatNumber(p.max!!)}."
    }

/** The JSON value of parameter [p] from its text, or null when empty (call after [paramProblem]). */
fun paramValue(
    p: ParamDef,
    text: String,
): JsonElement? {
    val v = text.trim()
    if (v.isEmpty()) return null
    return when (p.kind) {
        ParamKind.Decimal -> JsonPrimitive(v.toDouble())
        ParamKind.Integer -> JsonPrimitive(v.toDouble().toInt())
        ParamKind.Words -> JsonArray(stopWords(v).map { JsonPrimitive(it) }).takeIf { it.isNotEmpty() }
        ParamKind.Choice, ParamKind.Text -> JsonPrimitive(v)
    }
}

/** `params.extra` from its JSON text: null when empty; throws on anything that is not a JSON object. */
fun parseExtra(text: String): JsonObject? {
    if (text.isBlank()) return null
    val el = Json.parseToJsonElement(text)
    return (el as? JsonObject ?: throw IllegalArgumentException("not an object")).takeIf { it.isNotEmpty() }
}

/** Why the `extra` text is not acceptable, or null. */
fun extraProblem(text: String): String? {
    if (text.isBlank()) return null
    val obj =
        try {
            Json.parseToJsonElement(text) as? JsonObject ?: return "Write a JSON object, like {\"repeat_penalty\": 1.1}."
        } catch (_: Exception) {
            return "This is not valid JSON."
        }
    val bad = obj.keys.filter { it in EXTRA_FORBIDDEN }
    return if (bad.isEmpty()) null else "These fields can't be set here: ${bad.joinToString(", ")}."
}

/** Why the speed text is not acceptable (0.5–2, empty = the reader's own), or null. */
fun speedProblem(text: String): String? {
    val v = text.trim()
    if (v.isEmpty()) return null
    val n = v.toDoubleOrNull() ?: return "Enter a number between 0.5 and 2."
    return if (n < 0.5 || n > 2.0) "Between 0.5 and 2." else null
}

/** Why a blend is not acceptable (features/audio.md rule 12: 2–3 distinct voices, weights > 0 summing to 1), or null. */
fun blendProblem(parts: List<BlendPart>): String? {
    if (parts.size < 2) return "Mix at least two voices."
    if (parts.size > MAX_BLEND_VOICES) return "Mix at most $MAX_BLEND_VOICES voices."
    if (parts.any { it.voiceId.isBlank() }) return "Choose a voice for every part of the mix."
    if (parts.any { !VOICE_ID.matches(it.voiceId) }) return "Only built-in voices can be mixed."
    if (parts.map { it.voiceId }.toSet().size != parts.size) return "Choose different voices."
    val weights = parts.map { it.weight.trim().toDoubleOrNull() }
    if (weights.any { it == null || it <= 0.0 || it > 1.0 }) return "Each weight is a number above 0 and at most 1."
    val sum = weights.sumOf { it!! }
    return if (abs(sum - 1.0) > 0.001) "The weights must add up to 1 (now ${formatNumber(kotlin.math.round(sum * 1000) / 1000)})." else null
}

/** Remove accents (`café` → `cafe`). */
private fun stripAccents(s: String): String {
    val nfd = s.asDynamic().normalize("NFD") as String
    return nfd.replace(Regex("[\\u0300-\\u036f]"), "")
}

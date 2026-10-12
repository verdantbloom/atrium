package atrium.core.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The one [Json] configuration for API models.
 *
 * - Unknown keys are ignored (the server adds fields over time).
 * - `explicitNulls = false`: a missing nullable field decodes as `null`, and `null` properties are **left out** when
 *   encoding. When the server needs an explicit `null` (e.g. `parent_id: null` for a new chat), build a [JsonObject].
 * - Defaults are encoded, so a request model sends every field it declares.
 */
val ApiJson: Json =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

// Small helpers for the free-form parts of responses (settings, meta, params).

val JsonElement?.obj: JsonObject? get() = this as? JsonObject
val JsonElement?.arr: JsonArray? get() = this as? JsonArray
val JsonElement?.str: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
val JsonElement?.strOrNumber: String? get() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
val JsonElement?.bool: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull
val JsonElement?.long: Long? get() = (this as? JsonPrimitive)?.longOrNull
val JsonElement?.double: Double? get() = (this as? JsonPrimitive)?.doubleOrNull

/** `a.b.c` lookup in nested objects. */
fun JsonElement?.path(vararg keys: String): JsonElement? {
    var cur: JsonElement? = this
    for (k in keys) cur = (cur as? JsonObject)?.get(k) ?: return null
    return cur
}

/** A copy of this object with [key] set (or removed when [value] is null). */
fun JsonObject.with(
    key: String,
    value: JsonElement?,
): JsonObject = JsonObject(if (value == null) this - key else this + (key to value))

/** Kotlin value to [JsonElement] for building request bodies by hand. */
fun jsonOf(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to jsonOf(v) })
        is Iterable<*> -> JsonArray(value.map { jsonOf(it) })
        is Array<*> -> JsonArray(value.map { jsonOf(it) })
        else -> JsonPrimitive(value.toString())
    }

/** `jsonObject("a" to 1, "b" to null)`: keeps explicit nulls. */
fun jsonObject(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to jsonOf(v) })

/** A JSON value from a plain JS object (socket.io payloads, JS libraries). */
fun dynamicToJson(value: dynamic): JsonElement {
    if (value == null || value == undefined) return JsonNull
    val text: String = js("JSON.stringify(value)") ?: return JsonNull
    return ApiJson.parseToJsonElement(text)
}

/** A plain JS object from a JSON value (to hand to JS libraries / socket.io emits). */
fun JsonElement.toDynamic(): dynamic {
    val text = toString()
    return js("JSON.parse(text)")
}

package atrium.features.adminsettings

import atrium.core.server.ApiProblem
import atrium.core.server.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

// Settings sections on Atrium API v1 (admin-settings.md §Settings mechanics): every section is
// `GET`/`PATCH /api/v1/admin/settings/<section-in-kebab-case>`, answers with its values plus `version`, `updatedAt`,
// `updatedBy` and `lockedFields`, and takes a JSON merge patch with `If-Match`. The forms edit a section as JSON, so
// one form works for every section; these are the pure helpers (unit tested) and the two calls.

/** Response-only keys of every section (rule S1): never edited, never sent. */
val SECTION_META = setOf("version", "updatedAt", "updatedBy", "lockedFields")

/** What secret fields show instead of the stored value (rule S6); sending it back keeps the stored value. */
const val SECRET_MASK = "********"

/** The section's `version` (0 for a section never saved). */
fun JsonObject.sectionVersion(): Int = (this["version"] as? JsonPrimitive)?.intOrNull ?: 0

/** Field paths the server environment pins (rule S3): `["channelsEnabled", "embedding.apiKey"]`. */
fun JsonObject.lockedFields(): Set<String> =
    (this["lockedFields"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        ?.toSet()
        .orEmpty()

/** True when [p] (or an object above it) is pinned by the environment. */
fun Set<String>.locks(p: Path): Boolean {
    val key = pathKey(p)
    return any { key == it || key.startsWith("$it.") }
}

/**
 * The JSON merge patch (RFC 7396) that turns [original] into [edited]: changed values, `null` for removed keys,
 * nested objects as patches of their own; arrays are replaced whole. [SECTION_META] keys are left out at the top.
 */
fun mergePatch(
    original: JsonObject,
    edited: JsonObject,
    skip: Set<String> = SECTION_META,
): JsonObject {
    val out = LinkedHashMap<String, JsonElement>()
    for (key in (original.keys + edited.keys)) {
        if (key in skip) continue
        val before = original[key]
        val after = edited[key]
        when {
            after == null -> {
                if (before != null && before !is JsonNull) out[key] = JsonNull
            }

            before is JsonObject && after is JsonObject -> {
                mergePatch(before, after, emptySet()).takeIf { it.isNotEmpty() }?.let {
                    out[key] =
                        it
                }
            }

            before != after -> {
                out[key] = after
            }
        }
    }
    return JsonObject(out)
}

/**
 * The server's field problems by field path (`embedding.apiKey`), first message per field. List indexes are written
 * as path segments (`promptSuggestions[2].title` → `promptSuggestions.2.title`) so they match [pathKey].
 */
fun ApiProblem.fieldErrors(): FieldErrors =
    buildMap {
        for (e in errors) {
            val key = fieldPathKey(e.field)
            if (key !in this) put(key, e.message)
        }
    }

/** A server field path in [pathKey] form: `a[0].b` → `a.0.b`. */
fun fieldPathKey(field: String): String = field.replace(Regex("""\[(\d+)\]"""), ".$1").removePrefix(".")

/** Who saved the section last and when (null for a section never saved). */
fun JsonObject.sectionUpdatedAt(): String? = (this["updatedAt"] as? JsonPrimitive)?.takeIf { it.isString }?.content

fun JsonObject.sectionUpdatedBy(): String? =
    ((this["updatedBy"] as? JsonObject)?.get("name") as? JsonPrimitive)
        ?.takeIf {
            it.isString
        }?.content

/** Section calls on the shared client (a section is addressed by its kebab-case name: `web-search`). */
object SettingsApi {
    fun path(section: String): String = "/api/v1/admin/settings/$section"

    suspend fun get(section: String): JsonObject = Http.json(JsonObject.serializer(), "GET", path(section))

    /** A merge patch with `If-Match: "<version>"`: `412 version_mismatch` when someone saved in between. */
    suspend fun patch(
        section: String,
        patch: JsonObject,
        version: Int?,
    ): JsonObject =
        Http.json(
            JsonObject.serializer(),
            "PATCH",
            path(section),
            headers = listOf("If-Match" to version?.let { "\"$it\"" }),
            body = Http.RequestBody.JsonBody(patch, "application/json"),
        )
}

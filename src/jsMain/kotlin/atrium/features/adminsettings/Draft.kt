package atrium.features.adminsettings

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** A string value (null for anything else). */
val JsonElement?.str: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A string or number value as text (null for null, objects and arrays). */
val JsonElement?.strOrNumber: String? get() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

// The admin settings screens edit the server's config objects as JSON: every key the server sends goes back on save
// (several endpoints replace a whole block), and only the fields a screen shows are changed. Pure helpers, unit tested.

/** A key inside a config object: `listOf("web", "WEB_SEARCH_ENGINE")`. */
typealias Path = List<String>

fun path(vararg keys: String): Path = keys.toList()

/** The value at [p] (null when a parent is missing). */
fun JsonObject.at(p: Path): JsonElement? {
    var cur: JsonElement? = this
    for (k in p) cur = (cur as? JsonObject)?.get(k) ?: return null
    return cur
}

/** A copy with [p] set to [value] (missing parents are created). */
fun JsonObject.put(
    p: Path,
    value: JsonElement,
): JsonObject {
    require(p.isNotEmpty())
    val head = p.first()
    if (p.size == 1) return JsonObject(this + (head to value))
    val child = this[head] as? JsonObject ?: JsonObject(emptyMap())
    return JsonObject(this + (head to child.put(p.drop(1), value)))
}

/** Text of a string or number field (`""` for null / missing). */
fun JsonObject.text(p: Path): String = at(p)?.strOrNumber ?: ""

/** A boolean field (`"true"` strings too, as the server coerces them). */
fun JsonObject.flag(p: Path): Boolean {
    val v = at(p) as? JsonPrimitive ?: return false
    if (v is JsonNull) return false
    return v.booleanOrNull ?: (v.content == "true")
}

/** A list of strings as one comma-separated line. */
fun JsonObject.listText(p: Path): String =
    (at(p) as? JsonArray)
        ?.mapNotNull { it.strOrNumber }
        ?.joinToString(", ")
        ?: at(p).str.orEmpty()

/** `"pdf, .TXT ,, md"` → `["pdf", "txt", "md"]` (file extensions: no dots, lower case, no repeats). */
fun parseExtensions(text: String): List<String> =
    text
        .split(',', ' ', '\n')
        .map { it.trim().removePrefix(".").lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()

/** `"a, b ,,c"` → `["a", "b", "c"]`. */
fun parseList(text: String): List<String> =
    text
        .split(',', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

/** A JSON array of strings. */
fun stringArray(items: List<String>): JsonArray = JsonArray(items.map { JsonPrimitive(it) })

/** The top-level keys whose values differ between [a] and [b]. */
fun changedKeys(
    a: JsonObject,
    b: JsonObject,
): Set<String> = (a.keys + b.keys).filterTo(LinkedHashSet()) { a[it] != b[it] }

/**
 * How a number field is checked and sent. Fields hold the typed text while editing; [normalize] turns it into a JSON
 * number (or null / `""` when the field may be empty) before saving.
 */
data class NumberRule(
    val path: Path,
    val label: String,
    val min: Double? = null,
    val max: Double? = null,
    val integer: Boolean = true,
    /** What an empty field is sent as; `null` = the field is required. */
    val empty: JsonElement? = null,
    /** Strictly greater than [min] (`> 0` instead of `>= 0`). */
    val exclusiveMin: Boolean = false,
)

/** The field's error message, or null when [text] is acceptable. */
fun checkNumber(
    text: String,
    rule: NumberRule,
): String? {
    val t = text.trim()
    if (t.isEmpty()) return if (rule.empty != null) null else "${rule.label} is required."
    val n = t.toDoubleOrNull() ?: return if (rule.integer) "Enter a whole number." else "Enter a number."
    if (rule.integer && (n % 1.0 != 0.0)) return "Enter a whole number."
    val min = rule.min
    if (min != null) {
        if (rule.exclusiveMin && n <= min) return "Must be more than ${fmt(min)}."
        if (!rule.exclusiveMin && n < min) return "Must be ${fmt(min)} or more."
    }
    val max = rule.max
    if (max != null && n > max) return "Must be ${fmt(max)} or less."
    return null
}

private fun fmt(n: Double): String = if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()

/** The JSON value to send for [text] (call [checkNumber] first). */
fun numberJson(
    text: String,
    rule: NumberRule,
): JsonElement {
    val t = text.trim()
    if (t.isEmpty()) return rule.empty ?: JsonNull
    val n = t.toDouble()
    return if (rule.integer) JsonPrimitive(n.toLong()) else JsonPrimitive(n)
}

/** Field errors keyed by [pathKey]. */
typealias FieldErrors = Map<String, String>

fun pathKey(p: Path): String = p.joinToString(".")

/** List fields typed as one line, by path, with the parser that turns the line into items. */
typealias ListRules = Map<Path, (String) -> List<String>>

/** The draft with every number and list field converted, plus the errors of fields that can't be. */
fun normalize(
    draft: JsonObject,
    rules: List<NumberRule>,
    lists: ListRules = emptyMap(),
): Pair<JsonObject, FieldErrors> {
    var out = draft
    val errors = LinkedHashMap<String, String>()
    for (r in rules) {
        val v = draft.at(r.path)
        // Untouched values (numbers or nulls from the server) stay as they are.
        if (v !is JsonPrimitive || !v.isString) continue
        val err = checkNumber(v.content, r)
        if (err != null) errors[pathKey(r.path)] = err else out = out.put(r.path, numberJson(v.content, r))
    }
    for ((p, parse) in lists) {
        val v = draft.at(p)
        if (v is JsonPrimitive && v.isString) out = out.put(p, stringArray(parse(v.content)))
    }
    return out to errors
}

/** True when saving [draft] would change something compared with [original]. */
fun isDirty(
    original: JsonObject?,
    draft: JsonObject?,
    rules: List<NumberRule>,
    lists: ListRules = emptyMap(),
): Boolean {
    if (original == null || draft == null) return false
    val (n, errors) = normalize(draft, rules, lists)
    return errors.isNotEmpty() || n != original
}

// ---- field checks (messages are shown under the field) ----------------------------------------------------------

/** The server's `JWT_EXPIRES_IN` pattern: `-1`, `0` or a number with a unit (`ms`, `s`, `m`, `h`, `d`, `w`). */
private val JWT_EXPIRY = Regex("""^(-1|0|-?\d+(\.\d+)?(ms|s|m|h|d|w))$""")

/** The server ignores (doesn't store) an expiry in any other shape, so it is checked here. */
fun checkJwtExpiry(text: String): String? =
    if (JWT_EXPIRY.matches(text.trim())) null else "Use a number and a unit, like 4w, 12h or 30m. -1 or 0 means no expiry."

/** A short human reading of a valid expiry (`4w` → "4 weeks"). */
fun describeJwtExpiry(text: String): String? {
    val t = text.trim()
    if (t == "-1" || t == "0") return "Sign-ins never expire."
    val m = Regex("""^(\d+(\.\d+)?)(ms|s|m|h|d|w)$""").find(t) ?: return null
    val n = m.groupValues[1]
    val unit =
        when (m.groupValues[3]) {
            "ms" -> "millisecond"
            "s" -> "second"
            "m" -> "minute"
            "h" -> "hour"
            "d" -> "day"
            else -> "week"
        }
    return "Sign-ins last $n $unit${if (n == "1") "" else "s"}."
}

/** An `http://` or `https://` URL; [optional] allows an empty field. */
fun checkUrl(
    text: String,
    optional: Boolean = true,
): String? {
    val t = text.trim()
    if (t.isEmpty()) return if (optional) null else "Enter a URL."
    val ok = Regex("""^https?://[^\s/?#]+[^\s]*$""").matches(t)
    return if (ok) null else "Enter a full URL starting with http:// or https://."
}

/** Image size as the server accepts it: `WIDTHxHEIGHT`, or `auto` for gpt-image models only. */
fun checkImageSize(
    size: String,
    model: String,
): String? {
    val s = size.trim()
    if (s.isEmpty()) return null
    if (s == "auto") return if (model.startsWith("gpt-image")) null else "\"auto\" only works with gpt-image models."
    return if (Regex("""^\d+x\d+$""").matches(s)) null else "Use width x height without spaces, like 512x512."
}

/** Chunk overlap must stay below the chunk size (both already valid numbers). */
fun checkOverlap(
    size: String,
    overlap: String,
): String? {
    val s = size.trim().toDoubleOrNull() ?: return null
    val o = overlap.trim().toDoubleOrNull() ?: return null
    return if (o >= s) "Overlap must be smaller than the chunk size." else null
}

/** Accepted values for the default role of new accounts. */
val USER_ROLES = listOf("pending", "user", "admin")

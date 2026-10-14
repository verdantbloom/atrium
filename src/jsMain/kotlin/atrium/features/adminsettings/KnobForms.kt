package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Http
import atrium.core.server.Problem
import atrium.core.server.ServerJson
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.cx
import atrium.core.ui.role
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

// Helpers shared by the service sections (documents, files, web search, audio, images, code, tools, telemetry). They
// sit on top of the section form contract (SectionForm.kt, Forms.kt) and add what these sections need: secrets that
// travel with their address (rule S6), nullable text fields, JSON-in-a-text-area fields and check results. The pure
// functions are unit tested (KnobFormsTest).

/**
 * A secret and the fields that decide where it is sent (rule S6). When one of [addresses] changes, the secret is sent
 * with the patch even if it still shows the mask, so the server can refuse to send a stored key to a new address
 * (`422 secret_required` on the secret field) instead of silently keeping it.
 */
data class SecretRule(
    val secret: Path,
    val addresses: List<Path>,
)

/**
 * The server lists locked fields with the section in front (`audio.tts.kokoro.modelDir`); the form addresses fields
 * inside the section (`tts.kokoro.modelDir`). Both forms are accepted; the section prefix is dropped.
 */
fun withSectionLocks(
    section: String,
    value: JsonObject,
): JsonObject {
    val locked = value["lockedFields"] as? JsonArray ?: return value
    val prefix = sectionCamel(section) + "."
    val fixed = locked.map { e -> e.str?.let { JsonPrimitive(it.removePrefix(prefix)) } ?: e }
    return JsonObject(value + ("lockedFields" to JsonArray(fixed)))
}

/** Every string leaf that is blank becomes null (nullable text fields: an emptied field clears the value). */
fun blankToNull(o: JsonObject): JsonObject =
    JsonObject(
        o.mapValues { (_, v) ->
            when {
                v is JsonObject -> blankToNull(v)
                v is JsonPrimitive && v.isString && v.content.isBlank() -> JsonNull
                else -> v
            }
        },
    )

/**
 * The merge patch to save [edited] over [original]: [mergePatch] of the two after blank text became null, plus
 * every masked secret whose address changed (see [SecretRule]). [keepBlank] lists fields where an empty string is a
 * real value (not "clear").
 */
fun knobPatch(
    original: JsonObject,
    edited: JsonObject,
    secrets: List<SecretRule> = emptyList(),
    keepBlank: List<Path> = emptyList(),
): JsonObject {
    var cleaned = blankToNull(edited)
    for (p in keepBlank) edited.at(p)?.let { cleaned = cleaned.put(p, it) }
    var patch = mergePatch(original, cleaned)
    for (rule in secrets) {
        val moved = rule.addresses.any { original.at(it) != cleaned.at(it) }
        val value = cleaned.at(rule.secret)
        if (moved && value.str == SECRET_MASK && patch.at(rule.secret) == null) patch = patch.put(rule.secret, value!!)
    }
    return patch
}

/** Load a service section: like [useSectionForm], with locked fields addressed inside the section. */
fun useKnobForm(
    id: String,
    section: String,
    rules: List<NumberRule> = emptyList(),
    lists: ListRules = emptyMap(),
): ConfigForm = useSectionForm(id, section, rules, lists) { withSectionLocks(section, it) }

/**
 * Save a service section: validate (number rules, [check]), turn the draft into the sendable values with [finish]
 * (JSON text fields, price rows; it may report field errors), send [knobPatch] with `If-Match`, and show the server's
 * answer. [after] returns a note to show under the form (warnings the server sent back).
 */
fun ConfigForm.saveKnob(
    secrets: List<SecretRule> = emptyList(),
    keepBlank: List<Path> = emptyList(),
    check: (JsonObject) -> FieldErrors = { emptyMap() },
    finish: (JsonObject) -> Pair<JsonObject, FieldErrors> = { it to emptyMap() },
    after: (sent: JsonObject, saved: JsonObject) -> String? = { _, _ -> null },
) {
    val name = section ?: error("saveKnob needs a section")
    save(
        check = { d -> finish(d).second + check(d) },
        after = after,
    ) { normalized, original ->
        val patch = knobPatch(original, finish(normalized).first, secrets, keepBlank)
        if (patch.isEmpty()) original else withSectionLocks(name, SettingsApi.patch(name, patch, original.sectionVersion()))
    }
}

/** The unsaved values of a form as a merge patch (for check and test endpoints that take unsaved settings). */
fun ConfigForm.unsavedPatch(
    secrets: List<SecretRule> = emptyList(),
    finish: (JsonObject) -> JsonObject = { it },
): JsonObject {
    val original = state.original ?: return JsonObject(emptyMap())
    val draft = state.draft ?: return JsonObject(emptyMap())
    val (normalized, _) = normalize(draft, rules, lists)
    return knobPatch(original, finish(normalized), secrets)
}

/** POST [body] (a JSON object, or nothing) to [path] and read the answer with [serializer]. */
suspend fun <T> postJson(
    serializer: KSerializer<T>,
    path: String,
    body: JsonObject?,
): T =
    Http.json(
        serializer,
        "POST",
        path,
        body = body?.let { Http.RequestBody.JsonBody(it, "application/json") },
    )

// ---- JSON edited as text (ComfyUI workflow, nodes, headers) -------------------------------------------------------

/** A JSON value as indented text for a text area (empty for null). */
fun jsonText(v: JsonElement?): String =
    when {
        v == null || v is JsonNull -> ""
        v is JsonPrimitive && v.isString -> v.content
        else -> prettyJson(v)
    }

private val PrettyJson = Json { prettyPrint = true }

private fun prettyJson(v: JsonElement): String = PrettyJson.encodeToString(JsonElement.serializer(), v)

/**
 * Text typed into a JSON field back to JSON: empty is [empty]; otherwise it must parse and be an object
 * ([wantObject]) or an array. Returns the value or the error message.
 */
fun parseJsonField(
    text: String,
    wantObject: Boolean,
    empty: JsonElement = JsonNull,
): Pair<JsonElement?, String?> {
    if (text.isBlank()) return empty to null
    val parsed =
        try {
            ServerJson.parseToJsonElement(text)
        } catch (_: Throwable) {
            return null to "This isn't valid JSON."
        }
    return when {
        wantObject && parsed !is JsonObject -> null to "Enter a JSON object ({ ... })."
        !wantObject && parsed !is JsonArray -> null to "Enter a JSON list ([ ... ])."
        else -> parsed to null
    }
}

/**
 * Convert JSON text fields of a draft (strings while edited) back to JSON. Untouched fields (still JSON) stay;
 * errors are keyed by the field path.
 */
fun finishJsonFields(
    d: JsonObject,
    fields: List<Pair<Path, Boolean>>,
): Pair<JsonObject, FieldErrors> {
    var out = d
    val errors = LinkedHashMap<String, String>()
    for ((p, wantObject) in fields) {
        val v = d.at(p)
        if (v !is JsonPrimitive || !v.isString) continue
        val (value, error) = parseJsonField(v.content, wantObject, if (wantObject) JsonNull else JsonArray(emptyList()))
        if (error != null) errors[pathKey(p)] = error else out = out.put(p, value!!)
    }
    return out to errors
}

/** A text area bound to a JSON field (the draft keeps the text while it is edited). */
fun ChildrenBuilder.jsonInput(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
    rows: Int = 6,
) {
    val current = form.draft?.at(p)
    atrium.core.ui.TextArea {
        this.label = label
        value = if (current is JsonPrimitive && current.isString) current.content else jsonText(current)
        inputId = form.fieldId(p)
        this.hint = form.lockedHint(p) ?: hint
        this.rows = rows
        disabled = form.locked(p)
        error = form.error(p)
        onChange = { form.setText(p, it) }
    }
}

/** A secret field (API key, password): [secretInput], which says when a saved one is kept. */
fun ChildrenBuilder.knobSecret(
    form: ConfigForm,
    p: Path,
    label: String,
    hint: String? = null,
) = secretInput(form, p, label, hint)

// ---- check results --------------------------------------------------------------------------------------------------

/** One line of a check result: what was tested, whether it worked, how long it took and why it failed. */
data class CheckLine(
    val label: String,
    val ok: Boolean?,
    val detail: String?,
)

/** The text of a problem inside a check result. */
fun Problem.message(): String = detail?.takeIf { it.isNotBlank() } ?: title

/** "Working, 12 ms" / "Failed: …" / "Not set up". */
fun checkText(
    ok: Boolean?,
    latencyMs: Int?,
    error: String?,
): String =
    when (ok) {
        null -> "Not set up"
        true -> "Working" + (latencyMs?.let { ", $it ms" } ?: "")
        false -> "Failed" + (error?.let { ": $it" } ?: "")
    }

external interface CheckResultProps : Props {
    var lines: List<CheckLine>
    var testId: String
}

/** The outcome of a check or test button, one line per part. */
val CheckResult =
    FC<CheckResultProps>("AdminSettingsCheckResult") { props ->
        // the live region wraps the list: a role on the <ul> itself would hide its items from assistive tech
        div {
            role = role("status")
            asDynamic()["data-testid"] = props.testId
            ul {
                className = cx("admin-settings-status", "admin-settings-check")
                for (line in props.lines) {
                    li {
                        className = cx("admin-settings-status-row")
                        span {
                            className = cx("admin-settings-status-text")
                            +line.label
                        }
                        span {
                            className = cx("admin-settings-check-value")
                            Tag {
                                tone =
                                    when (line.ok) {
                                        true -> TagTone.Ok
                                        false -> TagTone.Danger
                                        null -> TagTone.Muted
                                    }
                                +when (line.ok) {
                                    true -> t("admin-settings.check-ok", "OK")
                                    false -> t("admin-settings.check-failed", "Failed")
                                    null -> t("admin-settings.check-none", "Off")
                                }
                            }
                            line.detail?.let {
                                span {
                                    className = cx("admin-settings-check-detail")
                                    +it
                                }
                            }
                        }
                    }
                }
            }
        }
    }

/** A problem from a check or test request (not a field problem) as a notice. */
fun ChildrenBuilder.problemNotice(
    e: ApiProblem?,
    testId: String,
) {
    if (e == null) return
    div {
        asDynamic()["data-testid"] = testId
        Notice {
            kind = NoticeKind.Error
            +(e.errors.firstOrNull()?.let { "${it.field}: ${it.message}" } ?: e.text)
        }
    }
}

/** Server warnings (`[{code, message}]`) of a section as one note, or null. */
fun warningsText(saved: JsonObject): String? =
    (saved["warnings"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.get("message").str }
        ?.filter { it.isNotBlank() }
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString(" ")

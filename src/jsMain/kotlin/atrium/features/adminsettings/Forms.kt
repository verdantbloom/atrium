package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.ui.ToastKind
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.StateSetter
import react.useEffect
import react.useState

/** The state of one settings form: what the server has, what the admin is editing, and how saving went. */
data class FormState(
    val original: JsonObject? = null,
    val draft: JsonObject? = null,
    val loadError: ApiError? = null,
    val saving: Boolean = false,
    val errors: FieldErrors = emptyMap(),
    val formError: String? = null,
    /** A note shown after the last save (e.g. a setting the server turned back off). */
    val savedNote: String? = null,
)

/** Forms with unsaved changes, by form id (the page asks before leaving a section with changes). */
object UnsavedForms : Store<Set<String>>(emptySet()) {
    fun mark(
        id: String,
        dirty: Boolean,
    ) = update { if (dirty) it + id else it - id }
}

/**
 * One config form bound to a draft [JsonObject]. Field components read and write the draft by [Path]; [save]
 * validates (number rules plus the screen's own checks), sends, and replaces the draft with the server's answer.
 */
class ConfigForm(
    val id: String,
    val state: FormState,
    private val setState: StateSetter<FormState>,
    val rules: List<NumberRule>,
    val lists: ListRules,
    val reload: () -> Unit,
) {
    val draft: JsonObject? get() = state.draft
    val loaded: Boolean get() = state.draft != null
    val dirty: Boolean get() = isDirty(state.original, state.draft, rules, lists)

    fun text(p: Path): String = state.draft?.text(p).orEmpty()

    fun flag(p: Path): Boolean = state.draft?.flag(p) == true

    fun error(p: Path): String? = state.errors[pathKey(p)]

    /** A stable DOM id for the field at [p] (`as-general-jwt_expires_in`). */
    fun fieldId(p: Path): String = "as-$id-" + pathKey(p).lowercase().replace('.', '-')

    fun set(
        p: Path,
        value: JsonElement,
    ) = setState { s -> s.copy(draft = s.draft?.put(p, value), errors = s.errors - pathKey(p), formError = null, savedNote = null) }

    fun setText(
        p: Path,
        value: String,
    ) = set(p, JsonPrimitive(value))

    fun setFlag(
        p: Path,
        value: Boolean,
    ) = set(p, JsonPrimitive(value))

    /** Throw away the edits. */
    fun discard() = setState { s -> s.copy(draft = s.original, errors = emptyMap(), formError = null) }

    /** Show [errors] without saving (checks a screen does outside [save]). */
    fun fail(
        errors: FieldErrors,
        message: String? = null,
    ) = setState { s -> s.copy(errors = errors, formError = message ?: FIX_FIELDS) }

    /**
     * Validate and save. [check] adds the screen's own field checks on the normalized draft; [send] posts it and
     * returns the new state of the config (what the form shows next); [after] runs on success with the old and new
     * values (to warn about settings the server changed).
     */
    fun save(
        check: (JsonObject) -> FieldErrors = { emptyMap() },
        after: (sent: JsonObject, saved: JsonObject) -> String? = { _, _ -> null },
        send: suspend (normalized: JsonObject, original: JsonObject) -> JsonObject,
    ) {
        val draft = state.draft ?: return
        val original = state.original ?: return
        val (normalized, numberErrors) = normalize(draft, rules, lists)
        val errors = numberErrors + check(normalized).filterKeys { it !in numberErrors }
        if (errors.isNotEmpty()) {
            fail(errors)
            return
        }
        setState { s -> s.copy(saving = true, errors = emptyMap(), formError = null, savedNote = null) }
        AppScope.launch {
            try {
                val saved = send(normalized, original)
                val note = after(normalized, saved)
                setState { FormState(original = saved, draft = saved, savedNote = note) }
                toast(t("admin-settings.saved", "Settings saved"), ToastKind.Ok)
            } catch (e: ApiError) {
                setState { s -> s.copy(saving = false, formError = e.detail) }
            }
        }
    }

    companion object {
        val FIX_FIELDS = t("admin-settings.fix-fields", "Some fields need attention before saving.")
    }
}

/**
 * Load a config object with [load] and edit it as a [ConfigForm]. [prepare] cleans what the server sends (e.g.
 * drops response-only keys) so an untouched form is never "dirty".
 */
fun useConfigForm(
    id: String,
    rules: List<NumberRule> = emptyList(),
    lists: ListRules = emptyMap(),
    prepare: (JsonObject) -> JsonObject = { it },
    load: suspend () -> JsonObject,
): ConfigForm {
    val (state, setState) = useState(FormState())
    val (reloadKey, setReloadKey) = useState(0)
    useEffect(reloadKey) {
        setState { s -> s.copy(loadError = null) }
        try {
            val value = prepare(load())
            setState { FormState(original = value, draft = value) }
        } catch (e: ApiError) {
            setState { s -> s.copy(loadError = e) }
        }
    }
    val form = ConfigForm(id, state, setState, rules, lists) { setReloadKey { it + 1 } }
    useUnsavedMark(id, form.dirty)
    return form
}

/** Keep [UnsavedForms] in step with a form's [dirty] flag (and clear it when the form goes away). */
fun useUnsavedMark(
    id: String,
    dirty: Boolean,
) {
    useEffect(dirty) { UnsavedForms.mark(id, dirty) }
    useEffect(id) {
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            UnsavedForms.mark(id, false)
        }
    }
}

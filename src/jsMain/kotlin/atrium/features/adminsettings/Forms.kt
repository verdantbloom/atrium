package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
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
    val loadError: ApiProblem? = null,
    val saving: Boolean = false,
    val errors: FieldErrors = emptyMap(),
    val formError: String? = null,
    /** A note shown after the last save (e.g. a setting the server turned back off). */
    val savedNote: String? = null,
    /** Someone saved this section elsewhere while it had unsaved edits here (`settings.changed`, or a `412`). */
    val stale: Boolean = false,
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
    /** The settings section this form edits (`general`, `web-search`), or null for other config objects. */
    val section: String? = null,
) {
    val draft: JsonObject? get() = state.draft
    val loaded: Boolean get() = state.draft != null
    val dirty: Boolean get() = isDirty(state.original, state.draft, rules, lists)

    fun text(p: Path): String = state.draft?.text(p).orEmpty()

    fun flag(p: Path): Boolean = state.draft?.flag(p) == true

    fun error(p: Path): String? = state.errors[pathKey(p)]

    /** Fields the server environment pins (rule S3): shown, not editable. */
    val lockedFields: Set<String>
        get() {
            // the server may name them with the section in front (`general.channelsEnabled`)
            val prefix = section?.let { sectionCamel(it) + "." }
            return state.original
                ?.lockedFields()
                .orEmpty()
                .mapTo(LinkedHashSet()) { if (prefix != null) it.removePrefix(prefix) else it }
        }

    fun locked(p: Path): Boolean = lockedFields.locks(p)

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
            } catch (e: ApiProblem) {
                setState { s ->
                    s.copy(
                        saving = false,
                        errors = e.fieldErrors(),
                        formError = saveProblemText(e),
                        stale =
                            s.stale || e.code == ApiProblem.VERSION_MISMATCH,
                    )
                }
            }
        }
    }

    /**
     * Save a settings section ([section]): the merge patch from the stored values to the normalized draft, with the
     * stored `version` as `If-Match`. Nothing changed: nothing is sent.
     */
    fun saveSection(
        check: (JsonObject) -> FieldErrors = { emptyMap() },
        after: (sent: JsonObject, saved: JsonObject) -> String? = { _, _ -> null },
    ) {
        val name = section ?: error("saveSection needs a section")
        save(check, after) { normalized, original ->
            val patch = mergePatch(original, normalized)
            if (patch.isEmpty()) original else SettingsApi.patch(name, patch, original.sectionVersion())
        }
    }

    companion object {
        val FIX_FIELDS = t("admin-settings.fix-fields", "Some fields need attention before saving.")
    }
}

/** What a failed save says above the save bar. */
fun saveProblemText(e: ApiProblem): String =
    when {
        e.code == ApiProblem.VERSION_MISMATCH -> {
            t("admin-settings.stale", "Someone else changed these settings since you opened them. Reload to see their changes.")
        }

        e.code == "settings.locked" -> {
            t("admin-settings.locked-save", "Some of these settings are set by the server's environment and can't be changed here.")
        }

        e.code == ApiProblem.VALIDATION_FAILED && e.errors.isNotEmpty() -> {
            ConfigForm.FIX_FIELDS
        }

        else -> {
            e.text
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
        } catch (e: ApiProblem) {
            setState { s -> s.copy(loadError = e) }
        }
    }
    val form = ConfigForm(id, state, setState, rules, lists, { setReloadKey { it + 1 } })
    useUnsavedMark(id, form.dirty)
    return form
}

/**
 * Edit the settings section [section] (kebab-case, `web-search`) as a [ConfigForm]; save with
 * [ConfigForm.saveSection]. When the section changes elsewhere (`settings.changed` on topic `admin`) the form
 * reloads, unless it has unsaved edits: then it says so and the admin decides.
 */
fun useSectionForm(
    id: String,
    section: String,
    rules: List<NumberRule> = emptyList(),
    lists: ListRules = emptyMap(),
    prepare: (JsonObject) -> JsonObject = { it },
): ConfigForm {
    val (state, setState) = useState(FormState())
    val (reloadKey, setReloadKey) = useState(0)
    useEffect(reloadKey) {
        setState { s -> s.copy(loadError = null) }
        try {
            val value = prepare(SettingsApi.get(section))
            setState { FormState(original = value, draft = value) }
        } catch (e: ApiProblem) {
            setState { s -> s.copy(loadError = e) }
        }
    }
    val form = ConfigForm(id, state, setState, rules, lists, { setReloadKey { it + 1 } }, section)
    val dirty = form.dirty
    useEffect(section, dirty, state.original?.sectionVersion()) {
        val camel = sectionCamel(section)
        val off =
            Realtime.on(RealtimeEvents.SettingsChanged) { data, _ ->
                val mine = state.original?.sectionVersion() ?: 0
                if (data.section == camel && data.version > mine) {
                    if (dirty) setState { s -> s.copy(stale = true) } else setReloadKey { it + 1 }
                }
            }
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            off()
        }
    }
    useUnsavedMark(id, dirty)
    return form
}

/** `web-search` → `webSearch` (realtime events name sections in camelCase). */
fun sectionCamel(kebab: String): String =
    kebab.split('-').mapIndexed { i, w -> if (i == 0) w else w.replaceFirstChar { it.uppercase() } }.joinToString("")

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

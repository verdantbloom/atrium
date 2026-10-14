package atrium.features.adminsettings

import atrium.core.i18n.t
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul

private val SUGGESTIONS = path("promptSuggestions")
private val DEFAULTS = path("defaultUserSettings")

/** Limits of rule G4. */
const val MAX_SUGGESTIONS = 20
const val SUGGESTION_TITLE_MAX = 80
const val SUGGESTION_SUBTITLE_MAX = 120
const val SUGGESTION_PROMPT_MAX = 4000

/** One prompt suggestion of the `interface` section. */
data class PromptSuggestion(
    val title: String = "",
    val subtitle: String? = null,
    val prompt: String = "",
)

/** The suggestions in a section value (anything unexpected is skipped). */
fun suggestionsOf(value: JsonElement?): List<PromptSuggestion> =
    (value as? JsonArray).orEmpty().mapNotNull { item ->
        val o = item as? JsonObject ?: return@mapNotNull null
        PromptSuggestion(o["title"].str.orEmpty(), o["subtitle"].str, o["prompt"].str.orEmpty())
    }

/** The suggestions as the section stores them (an empty subtitle is null). */
fun suggestionsJson(items: List<PromptSuggestion>): JsonArray =
    JsonArray(
        items.map { s ->
            buildJsonObject {
                put("title", s.title)
                put("subtitle", s.subtitle?.takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull)
                put("prompt", s.prompt)
            }
        },
    )

/** Rule G4 on the list being saved, keyed like the server's field paths (`promptSuggestions.2.title`). */
fun checkSuggestions(items: List<PromptSuggestion>): FieldErrors =
    buildMap {
        if (items.size > MAX_SUGGESTIONS) put(pathKey(SUGGESTIONS), "At most $MAX_SUGGESTIONS suggestions.")
        items.forEachIndexed { i, s ->
            val at = "promptSuggestions.$i"
            checkLength(s.title, "The title", SUGGESTION_TITLE_MAX, min = 1)?.let { put("$at.title", it) }
            checkLength(s.subtitle.orEmpty(), "The second line", SUGGESTION_SUBTITLE_MAX)?.let { put("$at.subtitle", it) }
            when {
                s.prompt.isBlank() -> {
                    put("$at.prompt", "Write the prompt.")
                }

                s.prompt.length > SUGGESTION_PROMPT_MAX -> {
                    put(
                        "$at.prompt",
                        "At most $SUGGESTION_PROMPT_MAX characters (now ${s.prompt.length}).",
                    )
                }
            }
        }
    }

fun checkInterface(d: JsonObject): FieldErrors = checkSuggestions(suggestionsOf(d.at(SUGGESTIONS)))

/** A default of `/me/settings` the page offers a control for (rule G5). */
data class UserDefault(
    val key: String,
    val label: String,
    val kind: String,
    val options: List<SelectOption> = emptyList(),
)

private val ON_OFF = listOf(SelectOption("true", "On"), SelectOption("false", "Off"))

val USER_DEFAULTS =
    listOf(
        UserDefault("sendWithEnter", "Enter sends the message", "bool", ON_OFF),
        UserDefault("memoriesEnabled", "Use memories in replies", "bool", ON_OFF),
        UserDefault("notificationSound", "Sound for notifications", "bool", ON_OFF),
        UserDefault(
            "chatSort",
            "Order of the chat list",
            "enum",
            listOf(SelectOption("updated", "Last updated"), SelectOption("created", "Created"), SelectOption("title", "Title")),
        ),
        UserDefault("systemPrompt", "Personal system prompt", "text"),
    )

/** The select value of a default (`""` = not set). */
fun defaultChoice(
    defaults: JsonObject,
    key: String,
): String {
    val v = defaults[key] as? JsonPrimitive ?: return ""
    if (v is JsonNull) return ""
    return v.booleanOrNull?.toString() ?: v.content
}

/** [defaults] with [key] set from a select value (`""` removes it, which the patch sends as `null`). */
fun withDefault(
    defaults: JsonObject,
    def: UserDefault,
    choice: String,
): JsonObject {
    val value: JsonElement? =
        when {
            choice.isEmpty() -> null
            def.kind == "bool" -> JsonPrimitive(choice == "true")
            else -> JsonPrimitive(choice)
        }
    return JsonObject(if (value == null) defaults - def.key else defaults + (def.key to value))
}

/** Admin › Settings › Interface: the suggestions of a new chat and the defaults of people's own settings. */
val InterfaceSection =
    FC<Props>("AdminSettingsInterface") {
        val form = useSectionForm("interface", "interface")
        FormFrame {
            this.form = form
            testId = "as-interface-form"
            onSave = { form.saveSection(::checkInterface) }
            SuggestionsEditor { this.form = form }
            UserDefaults { this.form = form }
        }
    }

private external interface InterfaceProps : Props {
    var form: ConfigForm
}

private val SuggestionsEditor =
    FC<InterfaceProps>("AdminSettingsSuggestions") { props ->
        val form = props.form
        val items = suggestionsOf(form.draft?.at(SUGGESTIONS))
        val locked = form.locked(SUGGESTIONS)

        fun write(next: List<PromptSuggestion>) = form.set(SUGGESTIONS, suggestionsJson(next))

        fun edit(
            i: Int,
            f: (PromptSuggestion) -> PromptSuggestion,
        ) = write(items.mapIndexed { j, s -> if (j == i) f(s) else s })
        Section {
            title = t("admin-settings.suggestions", "Prompt suggestions")
            description =
                t(
                    "admin-settings.suggestions-desc",
                    "Starters shown under the composer of a new chat, for everyone, in this order. A model's own suggestions replace them.",
                )
            testId = "as-suggestions"
            form.lockedHint(SUGGESTIONS)?.let { note(it) }
            if (items.isEmpty()) note(t("admin-settings.suggestions-empty", "No suggestions: a new chat shows only the composer."))
            form.error(SUGGESTIONS)?.let { fieldProblem(it) }
            ol {
                className = cx("admin-settings-cards")
                items.forEachIndexed { i, s ->
                    li {
                        key = react.Key("s$i")
                        className = cx("admin-settings-card")
                        asDynamic()["data-testid"] = "as-suggestion-$i"
                        div {
                            className = cx("admin-settings-card-head")
                            span {
                                className = cx("admin-settings-card-title")
                                +"Suggestion ${i + 1}"
                            }
                            IconButton {
                                icon = IconName.Up
                                label = "Move suggestion ${i + 1} up"
                                disabled = i == 0 || locked
                                onClick = { write(items.moved(i, -1)) }
                            }
                            IconButton {
                                icon = IconName.Down
                                label = "Move suggestion ${i + 1} down"
                                disabled = i == items.lastIndex || locked
                                onClick = { write(items.moved(i, 1)) }
                            }
                            IconButton {
                                icon = IconName.Trash
                                label = "Remove suggestion ${i + 1}"
                                disabled = locked
                                testId = "as-suggestion-$i-remove"
                                onClick = { write(items.filterIndexed { j, _ -> j != i }) }
                            }
                        }
                        div {
                            className = cx("admin-settings-grid")
                            TextField {
                                label = "Title"
                                value = s.title
                                inputId = "as-suggestion-$i-title"
                                disabled = locked
                                hint = "${s.title.trim().length}/$SUGGESTION_TITLE_MAX"
                                error = form.error(path("promptSuggestions", "$i", "title"))
                                onChange = { v -> edit(i) { it.copy(title = v) } }
                            }
                            TextField {
                                label = "Second line"
                                value = s.subtitle.orEmpty()
                                inputId = "as-suggestion-$i-subtitle"
                                disabled = locked
                                hint = "Optional."
                                error = form.error(path("promptSuggestions", "$i", "subtitle"))
                                onChange = { v -> edit(i) { it.copy(subtitle = v.ifEmpty { null }) } }
                            }
                        }
                        TextArea {
                            label = "Prompt"
                            value = s.prompt
                            inputId = "as-suggestion-$i-prompt"
                            rows = 2
                            disabled = locked
                            hint = "Put in the composer when chosen. ${s.prompt.length}/$SUGGESTION_PROMPT_MAX"
                            error = form.error(path("promptSuggestions", "$i", "prompt"))
                            onChange = { v -> edit(i) { it.copy(prompt = v) } }
                        }
                    }
                }
            }
            div {
                className = cx("admin-settings-actions")
                if (items.size >= MAX_SUGGESTIONS) {
                    span {
                        className = cx("admin-settings-text")
                        +"$MAX_SUGGESTIONS suggestions is the most a new chat shows."
                    }
                }
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Plus
                    testId = "as-suggestion-add"
                    disabled = locked || items.size >= MAX_SUGGESTIONS
                    onClick = { write(items + PromptSuggestion()) }
                    +"Add suggestion"
                }
            }
        }
    }

private val UserDefaults =
    FC<InterfaceProps>("AdminSettingsUserDefaults") { props ->
        val form = props.form
        val defaults = form.draft?.at(DEFAULTS) as? JsonObject ?: JsonObject(emptyMap())
        val locked = form.locked(DEFAULTS)
        val known = USER_DEFAULTS.map { it.key }.toSet()
        Section {
            title = t("admin-settings.defaults", "Defaults for everyone")
            description =
                t(
                    "admin-settings.defaults-desc",
                    "What people's own settings start as. Someone who chose a value keeps theirs; a change here applies at once to everyone else.",
                )
            testId = "as-user-defaults"
            form.lockedHint(DEFAULTS)?.let { note(it) }
            FieldGrid {
                for (def in USER_DEFAULTS.filter { it.kind != "text" }) {
                    SelectField {
                        key = react.Key(def.key)
                        label = def.label
                        value = defaultChoice(defaults, def.key)
                        options = listOf(SelectOption("", "Not set (built-in default)")) + def.options
                        inputId = "as-default-${def.key}"
                        disabled = locked
                        error = form.error(path("defaultUserSettings", def.key))
                        onChange = { v -> form.set(DEFAULTS, withDefault(defaults, def, v)) }
                    }
                }
            }
            TextArea {
                label = "Personal system prompt"
                value = defaults["systemPrompt"].str.orEmpty()
                inputId = "as-default-systemPrompt"
                rows = 3
                disabled = locked
                hint = "Added to every chat of people who wrote none. Empty means none."
                error = form.error(path("defaultUserSettings", "systemPrompt"))
                onChange = { v -> form.set(DEFAULTS, withDefault(defaults, USER_DEFAULTS.last(), v)) }
            }
            val others = defaults.keys.filter { it !in known }
            if (others.isNotEmpty()) {
                note("Also set through the API: ${others.joinToString(", ")}.")
            }
            val otherErrors =
                form.state.errors.filterKeys {
                    it.startsWith("defaultUserSettings.") &&
                        it.removePrefix("defaultUserSettings.") !in known
                }
            if (otherErrors.isNotEmpty()) {
                ul {
                    className = cx("admin-settings-problems")
                    for ((k, msg) in otherErrors) {
                        li {
                            key = react.Key(k)
                            +"${k.removePrefix("defaultUserSettings.")}: $msg"
                        }
                    }
                }
            }
        }
    }

/** A problem with a whole list (not one field). */
internal fun ChildrenBuilder.fieldProblem(text: String) {
    div {
        className = cx("ui-field-error")
        +text
    }
}

/** Move item [i] by [delta] places. */
fun <T> List<T>.moved(
    i: Int,
    delta: Int,
): List<T> {
    val j = i + delta
    if (i !in indices || j !in indices) return this
    val m = toMutableList()
    val x = m.removeAt(i)
    m.add(j, x)
    return m
}

package atrium.features.automations

import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationCreate
import atrium.core.server.AutomationFeatures
import atrium.core.server.AutomationNotify
import atrium.core.server.AutomationSchedule
import atrium.core.server.AutomationScheduleOnce
import atrium.core.server.AutomationScheduleRrule
import atrium.core.server.AutomationTargetInput
import atrium.core.server.AutomationTargetMode
import atrium.core.server.AutomationUpdate
import kotlin.js.Date

/** A one-time or a repeating schedule. */
enum class ScheduleKind { Repeat, Once }

/** Limits of features/automations.md rule 2. */
object AutomationLimits {
    const val NAME = 200
    const val PROMPT = 20_000
    const val TOOLS = 20
    const val KNOWLEDGE = 20
    const val PREVIEW = 5
}

/**
 * The editor's state. [ruleText] is what is sent as `schedule.rrule`; the controls ([rule]) rewrite it when used,
 * so an untouched custom rule is saved as it was. [onceAt] and [start] are local date-times in [timezone].
 */
data class AutomationForm(
    val name: String = "",
    val prompt: String = "",
    val modelId: String = "",
    val webSearch: Boolean = false,
    val imageGeneration: Boolean = false,
    val codeInterpreter: Boolean = false,
    val toolIds: List<String> = emptyList(),
    val knowledgeIds: List<String> = emptyList(),
    val kind: ScheduleKind = ScheduleKind.Repeat,
    val onceAt: String = "",
    val start: String = "",
    val custom: Boolean = false,
    val rule: RepeatRule = RepeatRule(),
    val ruleText: String = Rrule.build(RepeatRule()),
    val timezone: String = "UTC",
    val targetMode: AutomationTargetMode = AutomationTargetMode.NewChatEachRun,
    val projectId: String = "",
    val notifySuccess: Boolean = false,
    val notifyFailure: Boolean = true,
    val enabled: Boolean = true,
    /** The stored schedule when editing: kept as it is while its fields are untouched. */
    val original: AutomationSchedule? = null,
) {
    /** The controls changed: the rule text follows them. */
    fun withRule(r: RepeatRule): AutomationForm = copy(rule = r, ruleText = Rrule.build(r), custom = false)

    /** A preset was picked ("Weekly", "Custom rule"). */
    fun withPreset(preset: RulePreset): AutomationForm {
        if (preset == RulePreset.Custom) return copy(custom = true)
        // Leaving a custom rule for the preset that shows it keeps the rule (FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1 → Monthly).
        if (custom) Rrule.parse(ruleText, start)?.takeIf { Rrule.presetOf(it) == preset }?.let { return withRule(it) }
        return withRule(Rrule.forPreset(preset, start, rule) ?: rule)
    }

    /** The custom rule text was edited; the controls follow when they can show it. */
    fun withRuleText(text: String): AutomationForm = copy(ruleText = text, custom = true, rule = Rrule.parse(text, start) ?: rule)

    /** The preset the "Repeats" select shows. */
    val preset: RulePreset get() = if (custom) RulePreset.Custom else Rrule.presetOf(rule)

    /** The schedule to send, or null while it is incomplete. */
    fun schedule(): AutomationSchedule? =
        when (kind) {
            ScheduleKind.Once -> {
                val o = original
                if (o is AutomationScheduleOnce && Zones.localOf(o.at, timezone) == onceAt) {
                    o
                } else {
                    Zones.toInstant(onceAt, timezone)?.let { AutomationScheduleOnce(at = it) }
                }
            }

            ScheduleKind.Repeat -> {
                val text = Rrule.normalize(ruleText)
                if (text.isEmpty() || !LOCAL.matches(start)) {
                    null
                } else {
                    val o = original
                    if (o is AutomationScheduleRrule && Rrule.normalize(o.rrule) == text && o.start == start) {
                        o
                    } else {
                        AutomationScheduleRrule(rrule = text, start = start)
                    }
                }
            }
        }

    /** Problems found before asking the server, by field (`name`, `prompt`, `modelId`, `at`, `start`, `rule`, ...). */
    fun validate(nowMs: Double = Date.now()): Map<String, String> {
        val e = LinkedHashMap<String, String>()
        val n = name.trim()
        if (n.isEmpty()) e["name"] = "Give it a name."
        if (n.length > AutomationLimits.NAME) e["name"] = "At most ${AutomationLimits.NAME} characters."
        if (prompt.isBlank()) e["prompt"] = "Write the prompt to send."
        if (prompt.length > AutomationLimits.PROMPT) e["prompt"] = "At most 20,000 characters."
        if (modelId.isEmpty()) e["modelId"] = "Choose a model."
        if (toolIds.size > AutomationLimits.TOOLS) e["tools"] = "At most ${AutomationLimits.TOOLS} tool servers."
        if (knowledgeIds.size > AutomationLimits.KNOWLEDGE) e["knowledge"] = "At most ${AutomationLimits.KNOWLEDGE} knowledge bases."
        if (!Zones.isKnown(timezone)) e["timezone"] = "Choose a time zone."
        when (kind) {
            ScheduleKind.Once -> {
                val at = if (e.containsKey("timezone")) null else Zones.toEpochMs(onceAt, timezone)
                when {
                    !LOCAL.matches(onceAt) -> e["at"] = "Choose a date and time."
                    at != null && at < nowMs + 60_000 && schedule() != original -> e["at"] = "Choose a time at least one minute from now."
                }
            }

            ScheduleKind.Repeat -> {
                if (!LOCAL.matches(start)) e["start"] = "Choose the date and time of the first run."
                if (custom) {
                    if (Rrule.normalize(ruleText).isEmpty()) e["rule"] = "Write a rule, e.g. FREQ=WEEKLY;BYDAY=MO."
                } else {
                    if (rule.interval !in 1..1000) e["interval"] = "A number from 1 to 1000."
                    if (rule.freq == Freq.Weekly && rule.days.isEmpty()) e["days"] = "Pick at least one day."
                    if (rule.end == RuleEnd.Count && rule.count !in 1..1000) e["count"] = "A number from 1 to 1000."
                    if (rule.end == RuleEnd.Until) {
                        when {
                            !DATE.matches(rule.until) -> e["until"] = "Choose the last day."
                            LOCAL.matches(start) && rule.until < start.take(10) -> e["until"] = "The last day is before the first run."
                        }
                    }
                }
            }
        }
        return e
    }

    /** The body of `POST /automations`; null while the schedule is incomplete. */
    fun toCreate(): AutomationCreate? {
        val s = schedule() ?: return null
        return AutomationCreate(
            name = name.trim(),
            prompt = prompt,
            modelId = modelId,
            features = features(),
            toolIds = toolIds,
            knowledgeIds = knowledgeIds,
            schedule = s,
            timezone = timezone,
            target = AutomationTargetInput(mode = targetMode, projectId = projectId.ifEmpty { null }),
            notify = AutomationNotify(onSuccess = notifySuccess, onFailure = notifyFailure),
            enabled = enabled,
        )
    }

    /** What changed against [a] as a `PATCH` body and the fields to clear; null when nothing changed or the schedule is incomplete. */
    fun toUpdate(a: Automation): Pair<AutomationUpdate, Set<String>>? {
        val s = schedule() ?: return null
        val feats = features()
        val stored =
            AutomationFeatures(a.features.webSearch == true, a.features.imageGeneration == true, a.features.codeInterpreter == true)
        val targetChanged = targetMode != a.target.mode || projectId.ifEmpty { null } != a.target.projectId
        val clear = if (targetChanged && projectId.isEmpty() && a.target.projectId != null) setOf("target.projectId") else emptySet()
        val notifyChanged = notifySuccess != (a.notify.onSuccess == true) || notifyFailure != (a.notify.onFailure != false)
        val body =
            AutomationUpdate(
                name = name.trim().takeIf { it != a.name },
                prompt = prompt.takeIf { it != a.prompt },
                modelId = modelId.takeIf { it != a.modelId },
                features = feats.takeIf { it != stored },
                toolIds = toolIds.takeIf { it.toSet() != a.toolIds.toSet() },
                knowledgeIds = knowledgeIds.takeIf { it.toSet() != a.knowledgeIds.toSet() },
                schedule = s.takeIf { it != a.schedule },
                timezone = timezone.takeIf { it != a.timezone },
                target = if (targetChanged) AutomationTargetInput(mode = targetMode, projectId = projectId.ifEmpty { null }) else null,
                notify = if (notifyChanged) AutomationNotify(onSuccess = notifySuccess, onFailure = notifyFailure) else null,
            )
        return if (body == AutomationUpdate()) null else body to clear
    }

    private fun features() = AutomationFeatures(webSearch = webSearch, imageGeneration = imageGeneration, codeInterpreter = codeInterpreter)

    companion object {
        val LOCAL = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$""")
        val DATE = Regex("""^\d{4}-\d{2}-\d{2}$""")

        /** A new automation: daily at 09:00 from today in [timezone], replies in a new chat, failures notified. */
        fun blank(
            timezone: String,
            modelId: String,
            nowMs: Double = Date.now(),
        ): AutomationForm {
            val start = Zones.todayAt(timezone, "09:00", nowMs = nowMs)
            val rule = RepeatRule(freq = Freq.Daily)
            return AutomationForm(
                modelId = modelId,
                timezone = timezone,
                start = start,
                onceAt = Zones.todayAt(timezone, "09:00", days = 1, nowMs = nowMs),
                rule = rule,
                ruleText = Rrule.build(rule),
            )
        }

        /** The form of a stored automation. */
        fun of(
            a: Automation,
            nowMs: Double = Date.now(),
        ): AutomationForm {
            val base =
                AutomationForm(
                    name = a.name,
                    prompt = a.prompt,
                    modelId = a.modelId,
                    webSearch = a.features.webSearch == true,
                    imageGeneration = a.features.imageGeneration == true,
                    codeInterpreter = a.features.codeInterpreter == true,
                    toolIds = a.toolIds,
                    knowledgeIds = a.knowledgeIds,
                    timezone = a.timezone,
                    targetMode = a.target.mode,
                    projectId = a.target.projectId ?: "",
                    notifySuccess = a.notify.onSuccess == true,
                    notifyFailure = a.notify.onFailure != false,
                    enabled = a.enabled,
                    original = a.schedule,
                )
            return when (val s = a.schedule) {
                is AutomationScheduleOnce -> {
                    base.copy(
                        kind = ScheduleKind.Once,
                        onceAt = Zones.localOf(s.at, a.timezone),
                        start = Zones.todayAt(a.timezone, "09:00", nowMs = nowMs),
                    )
                }

                is AutomationScheduleRrule -> {
                    val parsed = Rrule.parse(s.rrule, s.start)
                    base.copy(
                        kind = ScheduleKind.Repeat,
                        start = s.start,
                        onceAt = Zones.todayAt(a.timezone, "09:00", days = 1, nowMs = nowMs),
                        custom = parsed == null,
                        rule = parsed ?: RepeatRule(),
                        ruleText = Rrule.normalize(s.rrule),
                    )
                }

                else -> {
                    base.copy(
                        start = Zones.todayAt(a.timezone, "09:00", nowMs = nowMs),
                        onceAt = Zones.todayAt(a.timezone, "09:00", days = 1, nowMs = nowMs),
                    )
                }
            }
        }

        /**
         * The server's field problems as editor fields: `schedule.rrule` → `rule`, `toolIds[2]` → `tools`,
         * `features.webSearch` → `features`, `target.projectId` → `projectId`; messages in our words where we know the code.
         */
        fun serverErrors(e: ApiProblem): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for (err in e.errors) {
                val field =
                    when {
                        err.field == "schedule.rrule" -> "rule"
                        err.field == "schedule.at" -> "at"
                        err.field == "schedule.start" -> "start"
                        err.field.startsWith("schedule") -> "rule"
                        err.field.startsWith("toolIds") -> "tools"
                        err.field.startsWith("knowledgeIds") -> "knowledge"
                        err.field.startsWith("features") -> "features"
                        err.field.startsWith("target.projectId") -> "projectId"
                        err.field.startsWith("target") -> "target"
                        err.field.startsWith("notify") -> "notify"
                        else -> err.field
                    }
                if (field !in out) out[field] = fieldMessage(field, err.code, err.message)
            }
            return out
        }

        /** Our text for a known field problem, else the server's message with a capital letter. */
        fun fieldMessage(
            field: String,
            code: String,
            message: String,
        ): String =
            when {
                code == "in_past" -> "Choose a time at least one minute from now."
                code == "no_occurrences" -> "This rule has no run after now. Move the start or the end."
                code == "rrule_invalid" -> "This isn't a valid rule. Check the parts and their values."
                field == "modelId" && code == "not_found" -> "You can't use this model. Choose another one."
                field == "tools" && code == "not_found" -> "A tool server isn't available to you anymore. Remove it."
                field == "knowledge" && code == "not_found" -> "A knowledge base isn't available to you anymore. Remove it."
                field == "projectId" && code == "not_found" -> "Choose one of your own projects."
                field == "timezone" -> "The server doesn't know this time zone."
                field == "features" && code == "not_allowed" -> "A capability you chose is turned off or not allowed for you."
                else -> message.trim().replaceFirstChar { it.uppercase() }.let { if (it.endsWith(".")) it else "$it." }
            }
    }
}

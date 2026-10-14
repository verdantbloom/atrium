package atrium.features.automations

import atrium.core.format.Format
import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationPausedReason
import atrium.core.server.AutomationRun
import atrium.core.server.AutomationRunProblem
import atrium.core.server.AutomationRunStatus
import atrium.core.server.AutomationSchedule
import atrium.core.server.AutomationScheduleOnce
import atrium.core.server.AutomationScheduleRrule
import atrium.core.server.Me
import atrium.core.server.UserRole
import atrium.core.ui.TagTone
import kotlin.js.Date

/** Who may do what (features/automations.md rule 1, rule 3; permissions.md §3). */
object Rights {
    private fun can(
        me: Me?,
        key: String,
    ): Boolean = me?.role == UserRole.Admin || me?.permissions?.get(key) == true

    private fun feature(
        me: Me?,
        name: String,
    ): Boolean = me?.features?.get(name) == true

    /** The automations pages at all: the feature `automations` and `features.automations`. */
    fun use(me: Me?): Boolean = feature(me, "automations") && can(me, "features.automations")

    /** A run may use web search, image generation or the code interpreter: the feature flag and the permission. */
    fun webSearch(me: Me?): Boolean = feature(me, "web_search") && can(me, "features.web_search")

    fun imageGeneration(me: Me?): Boolean = feature(me, "image_generation") && can(me, "features.image_generation")

    fun codeInterpreter(me: Me?): Boolean = feature(me, "code_interpreter") && can(me, "features.code_interpreter")

    /** New chats may go into a project: the feature `projects` and `features.projects`. */
    fun projects(me: Me?): Boolean = feature(me, "projects") && can(me, "features.projects")
}

/** How an automation's state reads in the list and on its page. */
data class AutomationState(
    val label: String,
    val tone: TagTone,
    val detail: String? = null,
)

object AutomationLogic {
    fun state(a: Automation): AutomationState =
        when {
            a.pausedReason == AutomationPausedReason.ConsecutiveFailures -> {
                AutomationState(
                    "Paused",
                    TagTone.Danger,
                    "Paused after ${a.consecutiveFailures
                        .takeIf {
                            it > 0
                        }?.let { "$it failed runs" } ?: "failed runs"} in a row. Fix the cause, then turn it on again.",
                )
            }

            a.pausedReason == AutomationPausedReason.AccessLost -> {
                AutomationState(
                    "Paused",
                    TagTone.Danger,
                    "Paused because your account lost access to automations or to running them. Turn it on again once access is back.",
                )
            }

            a.pausedReason != null -> {
                AutomationState("Paused", TagTone.Danger, "Paused by the server (${a.pausedReason}).")
            }

            !a.enabled -> {
                AutomationState("Off", TagTone.Muted)
            }

            a.nextRunAt == null -> {
                AutomationState("Finished", TagTone.Muted, "The schedule has no further run. Change it to run again.")
            }

            else -> {
                AutomationState("On", TagTone.Ok)
            }
        }

    /** "Every weekday at 08:30" / "Once, Thu Oct 15, 2026 · 16:00". */
    fun scheduleText(
        s: AutomationSchedule,
        timezone: String,
    ): String =
        when (s) {
            is AutomationScheduleOnce -> "Once, ${Zones.describe(s.at, timezone)}"
            is AutomationScheduleRrule -> Rrule.describeText(s.rrule, s.start)
            else -> "A schedule this app can't show (${s.kind})"
        }

    /** "Next run Thu Oct 15, 2026 · 08:30" in the automation's zone, or why there is none. */
    fun nextRunText(a: Automation): String =
        when {
            a.nextRunAt != null -> "Next run ${Zones.describe(a.nextRunAt, a.timezone)}"
            a.pausedReason != null -> "No next run while paused"
            !a.enabled -> "No next run while off"
            else -> "No further run"
        }

    /** "in 14 h", "in 3 days", "in 5 min", "now" from [nowMs] to [iso]. */
    fun until(
        iso: String,
        nowMs: Double = Date.now(),
    ): String {
        val ms = Date.parse(iso)
        if (ms.isNaN()) return ""
        val s = ((ms - nowMs) / 1000).toLong()
        return when {
            s < 60 -> "now"
            s < 3600 -> "in ${s / 60} min"
            s < 48 * 3600 -> "in ${s / 3600} h"
            else -> "in ${s / 86_400} days"
        }
    }

    fun runStatusLabel(s: AutomationRunStatus): String =
        when (s) {
            AutomationRunStatus.Queued -> "Queued"
            AutomationRunStatus.Running -> "Running"
            AutomationRunStatus.Succeeded -> "Succeeded"
            AutomationRunStatus.Failed -> "Failed"
            AutomationRunStatus.Skipped -> "Skipped"
            AutomationRunStatus.Cancelled -> "Cancelled"
            else -> s.value.replaceFirstChar { it.uppercase() }
        }

    fun runStatusTone(s: AutomationRunStatus): TagTone =
        when (s) {
            AutomationRunStatus.Succeeded -> TagTone.Ok
            AutomationRunStatus.Failed -> TagTone.Danger
            AutomationRunStatus.Queued, AutomationRunStatus.Running -> TagTone.Accent
            AutomationRunStatus.Skipped -> TagTone.Warn
            else -> TagTone.Muted
        }

    fun isActive(s: AutomationRunStatus?): Boolean = s == AutomationRunStatus.Queued || s == AutomationRunStatus.Running

    fun triggerLabel(trigger: String): String =
        when (trigger) {
            "manual" -> "Manual"
            "schedule" -> "Scheduled"
            "catch_up" -> "Caught up late"
            else -> trigger
        }

    /** When a run happened, for its row: start, else its occurrence, else when it was queued. */
    fun runTime(r: AutomationRun): String = r.startedAt ?: r.scheduledFor ?: r.createdAt

    /** "3.1 s", "2 min 5 s" between start and finish; null while it hasn't both. */
    fun duration(r: AutomationRun): String? {
        val a = Date.parse(r.startedAt ?: return null)
        val b = Date.parse(r.finishedAt ?: return null)
        if (a.isNaN() || b.isNaN() || b < a) return null
        val ms = b - a
        return when {
            ms < 10_000 -> "${(ms / 100).toLong() / 10.0} s"
            ms < 60_000 -> "${(ms / 1000).toLong()} s"
            else -> "${(ms / 60_000).toLong()} min ${((ms % 60_000) / 1000).toLong()} s"
        }
    }

    /** "114 in · 200 out" (plus reasoning and cached tokens when there are any). */
    fun usage(r: AutomationRun): String? {
        val u = r.usage ?: return null
        return listOfNotNull(
            "${Format.count(u.inputTokens.toLong())} in",
            "${Format.count(u.outputTokens.toLong())} out",
            u.reasoningTokens.takeIf { it > 0 }?.let { "${Format.count(it.toLong())} reasoning" },
            u.cachedInputTokens.takeIf { it > 0 }?.let { "${Format.count(it.toLong())} cached" },
        ).joinToString(" · ") + " tokens"
    }

    /** A run problem in plain words, with its code kept for support. */
    fun problemText(p: AutomationRunProblem): String {
        val ours =
            when (p.code) {
                "automations.model_unavailable" -> "The model isn't available to you anymore."
                "automations.access_lost" -> "Your account lost access to automations."
                "automations.timeout" -> "The run took too long and was stopped."
                "automations.missed" -> null
                "automations.previous_run_active" -> "The previous run was still going."
                "automations.interrupted" -> "The server stopped during the run."
                "automations.tool_unavailable" -> "A tool server that is no longer available to you was left out."
                "automations.knowledge_unavailable" -> "A knowledge base that is no longer available to you was left out."
                "feature_disabled" -> "A capability that is turned off or no longer allowed for you was left out."
                else -> null
            }
        return ours ?: p.message.ifBlank { p.code }
    }

    /** A message for problems the page doesn't handle on its own. */
    fun problemText(
        e: ApiProblem,
        action: String,
    ): String =
        when {
            e.isNetwork -> {
                e.text
            }

            e.code == ApiProblem.PERMISSION_DENIED -> {
                "You don't have permission to $action${e.permission?.let { " ($it)" } ?: ""}."
            }

            e.code == ApiProblem.FEATURE_DISABLED -> {
                "Automations are turned off on this server."
            }

            e.isNotFound -> {
                "This automation is gone. It was deleted, maybe in another tab."
            }

            e.code == "automations.run_in_progress" -> {
                "It is already running. Wait for that run to finish, or cancel it."
            }

            e.code == "automations.run_finished" -> {
                "That run has already finished."
            }

            e.code == "automations.limit_reached" -> {
                e.detail?.takeIf { it.isNotBlank() }
                    ?: "You have as many automations as allowed. Delete one first."
            }

            e.code == ApiProblem.RATE_LIMITED -> {
                "Too many runs started. Try again ${e.retryAfterSeconds?.let { "in $it s" } ?: "in a moment"}."
            }

            else -> {
                e.text
            }
        }

    /** The variables the server fills in at run time (rule 6), with what they become. */
    val variables =
        listOf(
            "{{CURRENT_DATE}}" to "the date, 2026-10-13",
            "{{CURRENT_TIME}}" to "the time, 08:30",
            "{{CURRENT_DATETIME}}" to "date and time",
            "{{CURRENT_WEEKDAY}}" to "the weekday, Tuesday",
            "{{CURRENT_TIMEZONE}}" to "the time zone",
            "{{USER_NAME}}" to "your name",
            "{{LAST_RUN_AT}}" to "start of the last successful run, or never",
        )
}

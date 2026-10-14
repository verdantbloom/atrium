package atrium.features.automations

import atrium.core.server.ApiProblem
import atrium.core.server.Automation
import atrium.core.server.AutomationNotify
import atrium.core.server.AutomationPausedReason
import atrium.core.server.AutomationRun
import atrium.core.server.AutomationRunPage
import atrium.core.server.AutomationRunProblem
import atrium.core.server.AutomationRunStatus
import atrium.core.server.AutomationScheduleOnce
import atrium.core.server.AutomationScheduleRrule
import atrium.core.server.AutomationTargetInput
import atrium.core.server.AutomationTargetMode
import atrium.core.server.AutomationUpdate
import atrium.core.server.FieldError
import atrium.core.server.ServerJson
import atrium.core.ui.TagTone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlin.js.Date
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Answers recorded from atrium-server (`POST /automations`, `GET …/runs`). */
private const val AUTOMATION_JSON =
    """{"id":"01a13ba1-09cf-7019-a419-bfe900533f1e","name":"Morning","prompt":"Today is {{CURRENT_DATE}}. Last {{LAST_RUN_AT}}","modelId":"mock","features":{"webSearch":false,"imageGeneration":false,"codeInterpreter":false},"toolIds":[],"knowledgeIds":[],"schedule":{"kind":"rrule","rrule":"FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR","start":"2026-10-14T08:30"},"timezone":"Europe/Berlin","target":{"mode":"same_chat","chatId":null,"projectId":null},"notify":{"onSuccess":false,"onFailure":true},"enabled":true,"pausedReason":null,"nextRunAt":"2026-10-15T06:30:00.000Z","lastRunAt":null,"lastRunStatus":null,"consecutiveFailures":0,"owner":{"id":"01a13ba0-d29a-71ca-8814-8fabfceb5603","name":"Admin","avatarUrl":null},"version":1,"createdAt":"2026-10-14T18:16:11.943Z","updatedAt":"2026-10-14T18:16:11.943Z"}"""

private const val RUNS_JSON =
    """{"items":[{"id":"01a13ba1-0a15-7126-8469-0d2b0a667ec0","automationId":"01a13ba1-09cf-7019-a419-bfe900533f1e","trigger":"manual","status":"succeeded","scheduledFor":null,"chatId":"01a13ba1-0a25-7233-b7c9-0d9f1fc9c0f2","messageId":"01a13ba1-0a31-71c3-bfe5-073b779dfa53","chatRunId":"01a13ba1-0a30-727b-ac89-1db748226ec2","startedAt":"2026-10-14T18:16:12.061Z","finishedAt":"2026-10-14T18:16:15.196Z","error":null,"warnings":[],"usage":{"inputTokens":114,"outputTokens":200,"reasoningTokens":0,"cachedInputTokens":0},"createdAt":"2026-10-14T18:16:12.053Z","updatedAt":"2026-10-14T18:16:15.196Z"}],"nextCursor":null}"""

class AutomationFormTest {
    private val stored = ServerJson.decodeFromString(Automation.serializer(), AUTOMATION_JSON)
    private val now = Date.parse("2026-10-14T12:00:00Z")

    @Test
    fun decodesRecordedAnswers() {
        assertEquals(AutomationScheduleRrule(rrule = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", start = "2026-10-14T08:30"), stored.schedule)
        assertEquals(AutomationTargetMode.SameChat, stored.target.mode)
        val runs = ServerJson.decodeFromString(AutomationRunPage.serializer(), RUNS_JSON)
        assertEquals(AutomationRunStatus.Succeeded, runs.items.single().status)
        assertEquals(
            200,
            runs.items
                .single()
                .usage
                ?.outputTokens,
        )
    }

    @Test
    fun aStoredAutomationOpensUnchanged() {
        val f = AutomationForm.of(stored, now)
        assertEquals(ScheduleKind.Repeat, f.kind)
        assertEquals(RulePreset.Weekdays, f.preset)
        assertFalse(f.custom)
        assertEquals(stored.schedule, f.schedule())
        assertTrue(f.validate(now).isEmpty())
        assertNull(f.toUpdate(stored), "nothing changed: nothing to send")
    }

    @Test
    fun onlyChangedFieldsAreSent() {
        val f = AutomationForm.of(stored, now).copy(name = "  Evening  ", notifySuccess = true)
        val (body, clear) = f.toUpdate(stored)!!
        assertEquals(AutomationUpdate(name = "Evening", notify = AutomationNotify(onSuccess = true, onFailure = true)), body)
        assertTrue(clear.isEmpty())
    }

    @Test
    fun aScheduleChangeReplacesTheWholeSchedule() {
        val f = AutomationForm.of(stored, now).withPreset(RulePreset.Daily)
        val (body, _) = f.toUpdate(stored)!!
        assertEquals(AutomationScheduleRrule(rrule = "FREQ=DAILY", start = "2026-10-14T08:30"), body.schedule)
        assertNull(body.timezone)
    }

    @Test
    fun anUntouchedCustomRuleIsKeptAsWritten() {
        val custom = stored.copy(schedule = AutomationScheduleRrule(rrule = "RRULE:FREQ=DAILY;BYHOUR=8,18;BYMINUTE=0", start = "2026-10-14T08:00"))
        val f = AutomationForm.of(custom, now)
        assertTrue(f.custom)
        assertEquals(RulePreset.Custom, f.preset)
        assertEquals(custom.schedule, f.schedule())
        assertNull(f.copy().toUpdate(custom))
        val edited = f.withRuleText("FREQ=DAILY;BYHOUR=9;BYMINUTE=0")
        assertEquals(AutomationScheduleRrule(rrule = "FREQ=DAILY;BYHOUR=9;BYMINUTE=0", start = "2026-10-14T08:00"), edited.schedule())
        // Text the controls can show moves them along; picking its preset keeps the rule.
        val monthly = f.withRuleText("FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1")
        assertEquals(Freq.Monthly, monthly.rule.freq)
        assertTrue(monthly.custom)
        val shown = monthly.withPreset(RulePreset.Monthly)
        assertFalse(shown.custom)
        assertEquals(MonthlyBy.Weekday, shown.rule.monthlyBy)
        assertEquals("FREQ=MONTHLY;BYDAY=MO;BYSETPOS=1", shown.ruleText)
        // Another preset starts that preset afresh.
        assertEquals("FREQ=DAILY", monthly.withPreset(RulePreset.Daily).ruleText)
    }

    @Test
    fun movingAProjectOutClearsIt() {
        val inProject = stored.copy(target = stored.target.copy(mode = AutomationTargetMode.NewChatEachRun, projectId = "p1"))
        val f = AutomationForm.of(inProject, now).copy(projectId = "")
        val (body, clear) = f.toUpdate(inProject)!!
        assertEquals(AutomationTargetInput(mode = AutomationTargetMode.NewChatEachRun, projectId = null), body.target)
        assertEquals(setOf("target.projectId"), clear)
    }

    @Test
    fun oneTimeSchedulesUseTheZone() {
        val f =
            AutomationForm.blank("Europe/Berlin", "mock", nowMs = now).copy(
                name = "Reminder",
                prompt = "Remind me",
                kind = ScheduleKind.Once,
                onceAt = "2026-10-16T16:00",
            )
        assertTrue(f.validate(now).isEmpty())
        val body = f.toCreate()!!
        assertEquals(AutomationScheduleOnce(at = "2026-10-16T14:00:00.000Z"), body.schedule)
        assertEquals("Europe/Berlin", body.timezone)
        assertEquals(AutomationTargetInput(mode = AutomationTargetMode.NewChatEachRun, projectId = null), body.target)
        assertEquals(AutomationNotify(onSuccess = false, onFailure = true), body.notify)
        // In the past (or less than a minute ahead): refused before asking the server.
        assertEquals(
            "at",
            f
                .copy(onceAt = "2026-10-14T14:00")
                .validate(now)
                .keys
                .single(),
        )
        // A stored one-time schedule left alone is kept, even once it is in the past.
        val once = stored.copy(schedule = AutomationScheduleOnce(at = "2026-10-01T10:00:00.000Z"), timezone = "UTC")
        val opened = AutomationForm.of(once, now)
        assertEquals("2026-10-01T10:00", opened.onceAt)
        assertEquals(once.schedule, opened.schedule())
        assertTrue(opened.validate(now).isEmpty())
    }

    @Test
    fun checksFieldsBeforeSaving() {
        val blank = AutomationForm.blank("UTC", "", nowMs = now)
        assertEquals(setOf("name", "prompt", "modelId"), blank.validate(now).keys)
        val weekly = blank.copy(name = "n", prompt = "p", modelId = "mock").withRule(RepeatRule(freq = Freq.Weekly))
        assertEquals(setOf("days"), weekly.validate(now).keys)
        val until = weekly.withRule(RepeatRule(end = RuleEnd.Until, until = "2026-10-01"))
        assertEquals(setOf("until"), until.validate(now).keys)
        assertEquals(setOf("rule"), weekly.copy(custom = true, ruleText = " ").validate(now).keys)
        assertEquals(
            setOf("timezone"),
            weekly
                .withRule(RepeatRule())
                .copy(timezone = "Mars/Base")
                .validate(now)
                .keys,
        )
        assertEquals(
            setOf("name"),
            weekly
                .withRule(RepeatRule())
                .copy(name = "x".repeat(201))
                .validate(now)
                .keys,
        )
    }

    @Test
    fun serverFieldProblemsLandOnTheFields() {
        val e =
            ApiProblem(
                422,
                ApiProblem.VALIDATION_FAILED,
                "Some fields are not valid.",
                errors =
                    listOf(
                        FieldError("schedule.rrule", "interval_too_short", "runs closer together than the minimum of 15 minutes."),
                        FieldError("toolIds[0]", "not_found", "is not a tool server you can use."),
                        FieldError("features.webSearch", "not_allowed", "is turned off on this server or not allowed for you."),
                        FieldError("schedule.at", "in_past", "must be at least one minute in the future."),
                        FieldError("target.projectId", "not_found", "is not your project."),
                    ),
            )
        val fields = AutomationForm.serverErrors(e)
        assertEquals("Runs closer together than the minimum of 15 minutes.", fields["rule"])
        assertNotNull(fields["tools"])
        assertNotNull(fields["features"])
        assertEquals("Choose a time at least one minute from now.", fields["at"])
        assertEquals("Choose one of your own projects.", fields["projectId"])
    }
}

class AutomationLogicTest {
    private val stored = ServerJson.decodeFromString(Automation.serializer(), AUTOMATION_JSON)
    private val run = ServerJson.decodeFromString(AutomationRunPage.serializer(), RUNS_JSON).items.single()

    @Test
    fun statesReadPlainly() {
        assertEquals("On", AutomationLogic.state(stored).label)
        assertEquals(TagTone.Ok, AutomationLogic.state(stored).tone)
        assertEquals("Off", AutomationLogic.state(stored.copy(enabled = false, nextRunAt = null)).label)
        val paused = AutomationLogic.state(stored.copy(enabled = false, nextRunAt = null, pausedReason = AutomationPausedReason.ConsecutiveFailures, consecutiveFailures = 3))
        assertEquals("Paused", paused.label)
        assertTrue(paused.detail!!.contains("3 failed runs in a row"))
        assertEquals("Paused", AutomationLogic.state(stored.copy(enabled = false, pausedReason = AutomationPausedReason.AccessLost)).label)
        assertEquals("Finished", AutomationLogic.state(stored.copy(nextRunAt = null)).label)
    }

    @Test
    fun schedulesAndNextRunsInTheirZone() {
        assertEquals("Every weekday at 08:30", AutomationLogic.scheduleText(stored.schedule, stored.timezone))
        assertEquals(
            "Once, Fri Oct 16, 2026 · 16:00",
            AutomationLogic.scheduleText(AutomationScheduleOnce(at = "2026-10-16T14:00:00.000Z"), "Europe/Berlin"),
        )
        assertEquals("Next run Thu Oct 15, 2026 · 08:30", AutomationLogic.nextRunText(stored))
        assertEquals("No next run while off", AutomationLogic.nextRunText(stored.copy(enabled = false, nextRunAt = null)))
        val now = Date.parse("2026-10-14T18:30:00Z")
        assertEquals("in 12 h", AutomationLogic.until("2026-10-15T06:30:00.000Z", now))
        assertEquals("in 5 min", AutomationLogic.until("2026-10-14T18:35:00.000Z", now))
        assertEquals("in 3 days", AutomationLogic.until("2026-10-17T18:30:00.000Z", now))
    }

    @Test
    fun runsReadPlainly() {
        assertEquals("3.1 s", AutomationLogic.duration(run))
        assertEquals("114 in · 200 out tokens", AutomationLogic.usage(run))
        assertEquals("Manual", AutomationLogic.triggerLabel(run.trigger))
        assertEquals("Caught up late", AutomationLogic.triggerLabel("catch_up"))
        assertEquals(run.startedAt, AutomationLogic.runTime(run))
        val queued: AutomationRun = run.copy(status = AutomationRunStatus.Queued, startedAt = null, finishedAt = null, usage = null)
        assertNull(AutomationLogic.duration(queued))
        assertNull(AutomationLogic.usage(queued))
        assertEquals(run.createdAt, AutomationLogic.runTime(queued))
        assertTrue(AutomationLogic.isActive(queued.status))
        assertFalse(AutomationLogic.isActive(run.status))
        assertEquals(TagTone.Danger, AutomationLogic.runStatusTone(AutomationRunStatus.Failed))
        assertEquals("Odd", AutomationLogic.runStatusLabel(AutomationRunStatus("odd")))
        assertEquals(
            "The model isn't available to you anymore.",
            AutomationLogic.problemText(AutomationRunProblem("automations.model_unavailable", "Model mock is not available.")),
        )
        assertEquals("Missed 3 runs.", AutomationLogic.problemText(AutomationRunProblem("automations.missed", "Missed 3 runs.")))
        assertEquals(
            "A tool server that is no longer available to you was left out.",
            AutomationLogic.problemText(AutomationRunProblem("automations.tool_unavailable", "A tool server of this automation (0192…) is no longer available.")),
        )
    }

    @Test
    fun apiProblemsReadPlainly() {
        assertTrue(AutomationLogic.problemText(ApiProblem(409, "automations.run_in_progress", "This automation is already running."), "run").contains("already running"))
        assertEquals(
            "You may have 2 automations.",
            AutomationLogic.problemText(ApiProblem(409, "automations.limit_reached", "Limit", detail = "You may have 2 automations."), "create"),
        )
        // The decoder keeps unknown fields out of the way (recorded JSON plus an extra field).
        val extra =
            Json
                .parseToJsonElement(AUTOMATION_JSON)
                .jsonObject
                .toMutableMap()
                .apply { put("future", JsonNull) }
        assertEquals(stored, ServerJson.decodeFromJsonElement(Automation.serializer(), kotlinx.serialization.json.JsonObject(extra)))
    }
}

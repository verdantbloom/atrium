package atrium.features.calendar

import atrium.core.server.AccessControl
import atrium.core.server.AccessGrant
import atrium.core.server.AccessLevel
import atrium.core.server.Calendar
import atrium.core.server.CalendarEventSource
import atrium.core.server.CalendarEventUpdate
import atrium.core.server.CalendarFeed
import atrium.core.server.CalendarOccurrence
import atrium.core.server.CalendarOccurrenceList
import atrium.core.server.EveryoneAccess
import atrium.core.server.MyAccess
import atrium.core.server.ServerJson
import atrium.core.server.UserRef
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun occ(
    title: String,
    start: String? = null,
    end: String? = null,
    startDate: String? = null,
    endDate: String? = null,
    id: String = title,
) = CalendarOccurrence(
    eventId = id,
    calendarId = "c1",
    occurrenceStart = start ?: startDate!!,
    title = title,
    location = "",
    allDay = startDate != null,
    start = start,
    end = end,
    startDate = startDate,
    endDate = endDate,
    timezone = "Europe/Berlin",
    recurring = false,
    modified = false,
    reminders = emptyList(),
    source = CalendarEventSource.Manual,
    color = "#3b82f6",
    myAccess = MyAccess.Owner,
)

private fun cal(
    id: String,
    name: String,
    access: MyAccess = MyAccess.Owner,
    isDefault: Boolean = false,
) = Calendar(
    id = id,
    name = name,
    description = "",
    color = "#3b82f6",
    timezone = "UTC",
    isDefault = isDefault,
    owner = UserRef("u", if (access == MyAccess.Owner) "Me" else "Ann", null),
    access = AccessControl(EveryoneAccess.None, emptyList()),
    myAccess = access,
    feed = CalendarFeed(false, null),
    subscriptionUrl = null,
    subscription = null,
    version = 1,
    createdAt = "2026-10-01T00:00:00.000Z",
    updatedAt = "2026-10-01T00:00:00.000Z",
)

class CalendarLogicTest {
    private val zone = "Europe/Berlin"

    @Test
    fun rangesAndTitles() {
        val d = LocalDate(2026, 10, 14)
        assertEquals(DayRange(LocalDate(2026, 9, 28), 42), CalendarLogic.range(CalView.MONTH, d))
        assertEquals(DayRange(LocalDate(2026, 10, 12), 7), CalendarLogic.range(CalView.WEEK, d))
        assertEquals(DayRange(d, 1), CalendarLogic.range(CalView.DAY, d))
        assertEquals(DayRange(d, 30), CalendarLogic.range(CalView.AGENDA, d))
        assertEquals("October 2026", CalendarLogic.title(CalView.MONTH, d))
        assertEquals("12 – 18 Oct 2026", CalendarLogic.title(CalView.WEEK, d))
        assertEquals("28 Dec 2026 – 3 Jan 2027", CalendarLogic.title(CalView.WEEK, LocalDate(2026, 12, 31)))
        assertEquals("Wed 14 Oct 2026", CalendarLogic.title(CalView.DAY, d))
        assertEquals(LocalDate(2026, 11, 14), CalendarLogic.step(CalView.MONTH, d, 1))
        assertEquals(LocalDate(2026, 10, 7), CalendarLogic.step(CalView.WEEK, d, -1))
        // Windows are local midnights in the display zone.
        assertEquals("2026-10-13T22:00:00.000Z" to "2026-10-14T22:00:00.000Z", CalendarLogic.window(DayRange(d, 1), zone))
    }

    @Test
    fun placesOccurrencesOnLocalDays() {
        val timed = CalendarLogic.place(occ("a", "2026-10-19T07:00:00.000Z", "2026-10-19T07:30:00.000Z"), zone)!!
        assertEquals(LocalDate(2026, 10, 19), timed.firstDay)
        assertEquals("09:00 – 09:30", CalendarLogic.timeLabel(timed))
        assertFalse(timed.spanning)
        // An event ending at midnight stays on its day.
        val toMidnight = CalendarLogic.place(occ("b", "2026-10-19T20:00:00.000Z", "2026-10-19T22:00:00.000Z"), zone)!!
        assertEquals(toMidnight.firstDay, toMidnight.lastDay)
        val overnight = CalendarLogic.place(occ("c", "2026-10-19T20:00:00.000Z", "2026-10-20T06:00:00.000Z"), zone)!!
        assertTrue(overnight.spanning)
        assertEquals("From 22:00", CalendarLogic.timeLabel(overnight, LocalDate(2026, 10, 19)))
        assertEquals("Until 08:00", CalendarLogic.timeLabel(overnight, LocalDate(2026, 10, 20)))
        // All-day dates are exclusive at the end.
        val allDay = CalendarLogic.place(occ("d", startDate = "2026-11-05", endDate = "2026-11-07"), zone)!!
        assertEquals(LocalDate(2026, 11, 6), allDay.lastDay)
        assertEquals("Thu 5 Nov 2026 – Fri 6 Nov 2026", CalendarLogic.whenText(allDay, zone))
        val items = listOf(timed, allDay, overnight)
        assertEquals(listOf("c", "a"), CalendarLogic.onDay(items, LocalDate(2026, 10, 19)).map { it.occ.title })
    }

    @Test
    fun overlappingEventsShareTheDayColumn() {
        val p = { t: String, s: String, e: String -> CalendarLogic.place(occ(t, s, e), "UTC")!! }
        val items =
            listOf(
                p("a", "2026-10-19T09:00:00.000Z", "2026-10-19T10:00:00.000Z"),
                p("b", "2026-10-19T09:30:00.000Z", "2026-10-19T11:00:00.000Z"),
                p("c", "2026-10-19T10:00:00.000Z", "2026-10-19T10:30:00.000Z"),
                p("d", "2026-10-19T12:00:00.000Z", "2026-10-19T12:05:00.000Z"),
            )
        val slots = CalendarLogic.slots(items, LocalDate(2026, 10, 19)).associateBy { it.item.occ.title }
        assertEquals(0, slots.getValue("a").column)
        assertEquals(1, slots.getValue("b").column)
        assertEquals(0, slots.getValue("c").column)
        assertEquals(2, slots.getValue("a").columns)
        assertEquals(1, slots.getValue("d").columns)
        // Short events keep a clickable height.
        assertEquals(12 * 60 + 15, slots.getValue("d").bottom)
    }

    @Test
    fun calendarsAndVisibility() {
        val list = listOf(cal("b", "Work"), cal("s", "On-call", MyAccess.Write), cal("a", "Personal", isDefault = true), cal("c", "Alpha"))
        val (mine, shared) = CalendarLogic.groups(list)
        assertEquals(listOf("a", "c", "b"), mine.map { it.id })
        assertEquals(listOf("s"), shared.map { it.id })
        assertNull(CalendarLogic.visibleIds(list, emptySet()))
        assertEquals(listOf("b", "a", "c"), CalendarLogic.visibleIds(list, setOf("s")))
        assertEquals(emptyList(), CalendarLogic.visibleIds(list, list.map { it.id }.toSet()))
        assertTrue(CalendarLogic.canWrite(MyAccess.Write))
        assertFalse(CalendarLogic.canWrite(MyAccess.Read))
        // The hidden set round-trips through the settings' client object.
        val patch = CalendarStore.hiddenPatch(setOf("b", "a"))
        assertEquals(JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))), (patch["calendar"] as JsonObject)["hidden"])
        assertEquals(setOf("a", "b"), CalendarStore.hiddenOf(patch))
        assertEquals(emptySet(), CalendarStore.hiddenOf(null))
    }

    @Test
    fun sharing() {
        val a = CalendarLogic.privateAccess()
        val g = AccessGrant("group", "g1", AccessLevel.Read, JsonObject(mapOf("name" to JsonPrimitive("Ops"))))
        val withG = CalendarLogic.withGrant(a, g)
        assertEquals("Ops", CalendarLogic.principalName(withG.grants[0]))
        val upgraded = CalendarLogic.withGrant(withG, g.copy(level = AccessLevel.Write))
        assertEquals(1, upgraded.grants.size)
        assertEquals(AccessLevel.Write, upgraded.grants[0].level)
        assertNull(CalendarLogic.accessToSend(upgraded).grants[0].principal)
        assertEquals(0, CalendarLogic.withoutGrant(upgraded, "group", "g1").grants.size)
    }

    @Test
    fun reminders() {
        assertEquals("At the start", CalendarLogic.reminderLabel(0))
        assertEquals("10 minutes before", CalendarLogic.reminderLabel(10))
        assertEquals("1 hour before", CalendarLogic.reminderLabel(60))
        assertEquals("2 days before", CalendarLogic.reminderLabel(2880))
        assertEquals("1 week before", CalendarLogic.reminderLabel(10080))
        // CAL-23
        assertTrue(CalendarLogic.reminderError(listOf(1, 2, 3, 4, 5, 6)) != null)
        assertTrue(CalendarLogic.reminderError(listOf(10, 10)) != null)
        assertTrue(CalendarLogic.reminderError(listOf(40_321)) != null)
        assertNull(CalendarLogic.reminderError(listOf(0, 40_320)))
    }

    @Test
    fun decodesARealOccurrenceList() {
        val json =
            """{"items":[{"eventId":"e1","calendarId":"c1","occurrenceStart":"2026-10-26T08:00:00.000Z","title":"Weekly",
            |"location":"","allDay":false,"start":"2026-10-26T08:00:00.000Z","end":"2026-10-26T08:30:00.000Z","startDate":null,
            |"endDate":null,"timezone":"Europe/Berlin","recurring":true,"modified":false,"reminders":[10],"source":"manual",
            |"color":"#3b82f6","myAccess":"owner"}],"truncated":false}
            """.trimMargin()
        val list = ServerJson.decodeFromString(CalendarOccurrenceList.serializer(), json)
        val placed = CalendarLogic.place(list.items[0], zone)!!
        assertEquals("09:00 – 09:30", CalendarLogic.timeLabel(placed))
    }
}

class EventFormTest {
    private val zone = "Europe/Berlin"
    private val base =
        EventForm(
            title = "Sync",
            calendarId = "c1",
            startDate = LocalDate(2026, 10, 19),
            startTime = "09:00",
            endDate = LocalDate(2026, 10, 19),
            endTime = "09:30",
            timezone = zone,
        )

    @Test
    fun sendsTimesWithTheZonesOffset() {
        assertEquals("2026-10-19T09:00:00+02:00", base.startIso())
        assertEquals("2026-10-26T09:00:00+01:00", base.copy(startDate = LocalDate(2026, 10, 26)).startIso())
        assertEquals(LocalDate(2026, 11, 7), base.copy(allDay = true, endDate = LocalDate(2026, 11, 6)).endDateExclusive())
    }

    @Test
    fun checksTheFormLikeTheServer() {
        assertTrue(base.problems().isEmpty())
        assertEquals(setOf("title"), base.copy(title = " ").problems().keys)
        assertEquals(setOf("end"), base.copy(endTime = "08:00").problems().keys)
        assertEquals(setOf("start"), base.copy(startTime = "25:00").problems().keys)
        assertEquals(setOf("reminders"), base.copy(reminders = listOf(5, 5)).problems().keys)
        assertEquals(setOf("recurrence"), base.copy(repeat = RecurrenceDraft(RepeatKind.CUSTOM, custom = "FREQ=HOURLY")).problems().keys)
        assertTrue(base.copy(allDay = true, endDate = base.startDate).problems().isEmpty())
    }

    @Test
    fun aChangeSendsOnlyWhatChanged() {
        val same = EventChange.diff(base, base)
        assertTrue(same.isEmpty)
        val title = EventChange.diff(base, base.copy(title = "Sync 2", reminders = listOf(10)))
        assertEquals(CalendarEventUpdate(title = "Sync 2", reminders = listOf(10)), title.body)
        assertFalse(title.touchesTiming)
        val moved = EventChange.diff(base, base.copy(startTime = "10:00", endTime = "10:30"))
        assertEquals("2026-10-19T10:00:00+02:00", moved.body.start)
        assertEquals("2026-10-19T10:30:00+02:00", moved.body.end)
        assertTrue(moved.touchesTiming)
        val weekly = base.copy(repeat = RecurrenceDraft(RepeatKind.WEEKLY, weekdays = setOf(Weekday.MO)))
        assertEquals("FREQ=WEEKLY", EventChange.diff(base, weekly).body.recurrence)
        assertEquals(setOf("recurrence"), EventChange.diff(weekly, base).clear)
        // "This event" never sends the rule; moving to another calendar only applies to the whole series.
        assertNull(EventChange.diff(base, weekly, Scope.THIS).body.recurrence)
        assertNull(EventChange.diff(base, base.copy(calendarId = "c2"), Scope.THIS).body.calendarId)
        assertEquals("c2", EventChange.diff(base, base.copy(calendarId = "c2")).body.calendarId)
    }

    @Test
    fun allEventsFromALaterOccurrenceMovesTheSeriesStartByTheSameAmount() {
        val series = base
        val fourth = base.copy(startDate = LocalDate(2026, 11, 9), endDate = LocalDate(2026, 11, 9))
        val later = fourth.copy(startTime = "11:00", endTime = "12:00")
        val change = EventChange.diff(fourth, later, Scope.ALL, seriesStart = series)
        assertEquals("2026-10-19T11:00:00+02:00", change.body.start)
        assertEquals("2026-10-19T12:00:00+02:00", change.body.end)
        // "This and following" starts the new series at the edited occurrence.
        val following = EventChange.diff(fourth, later, Scope.FOLLOWING, seriesStart = series)
        assertEquals("2026-11-09T11:00:00+01:00", following.body.start)
    }

    @Test
    fun switchingToAllDaySendsDates() {
        val change = EventChange.diff(base, base.copy(allDay = true))
        assertEquals(true, change.body.allDay)
        assertEquals("2026-10-19", change.body.startDate)
        assertEquals("2026-10-20", change.body.endDate)
        assertNull(change.body.start)
    }
}

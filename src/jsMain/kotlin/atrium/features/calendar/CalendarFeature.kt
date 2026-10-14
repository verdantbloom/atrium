package atrium.features.calendar

import atrium.app.Feature

/**
 * Feature `calendar`: calendars and events (spec `features/calendar.md`): the calendar page, events, recurrence,
 * reminders, sharing, iCalendar import, export and feeds.
 * Registered, not built yet: the feature task fills this object (CONVENTIONS.md §3).
 */
object CalendarFeature : Feature {
    override val id = "calendar"
    override val usesServerApi = false
}

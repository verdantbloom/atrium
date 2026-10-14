package atrium.features.calendar

import atrium.app.Command
import atrium.app.Feature
import atrium.app.RouteDef
import atrium.app.Shortcut
import atrium.app.SidebarEntry
import atrium.app.SidebarSection
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.server.Me
import atrium.core.ui.IconName

/**
 * Feature `calendar` (spec `features/calendar.md`): the calendar page (`/calendar`) with month, week, day and agenda
 * views; calendars (mine and shared with me) with colours and visibility; events with all-day dates, time zones,
 * recurrence (repeat editor, "this", "this and following" or "all"), reminders; sharing, iCalendar import and export,
 * the private feed URL; keyboard navigation. Reminder notifications link here (`?calendar=&event=&occurrence=`).
 */
object CalendarFeature : Feature {
    override val id = "calendar"
    override val usesServerApi = true

    override val routes =
        listOf(
            // Without `features.calendar` the page itself says so (the shell's permission guard says "Admins only").
            RouteDef("/calendar", "Calendar", CalendarPage, fill = true, feature = "calendar"),
        )

    override val sidebarEntries =
        listOf(
            SidebarEntry(
                "calendar",
                "Calendar",
                IconName.Calendar,
                "/calendar",
                SidebarSection.Main,
                order = 40,
                feature = "calendar",
                permission = "features.calendar",
            ),
        )

    override val commands =
        listOf(
            Command(
                "calendar.new-event",
                "New event",
                { Nav.go("/calendar?new=1") },
                IconName.Calendar,
                listOf("calendar", "meeting", "appointment", "schedule"),
                feature = "calendar",
                permission = "features.calendar",
            ),
        )

    /** Keys of the calendar page; they only act while it is open and no dialog is. */
    override val shortcuts =
        listOf(
            Shortcut("calendar.today", "T", "Calendar: go to today", active = ::pageKeys) { CalendarKeys.run("today") },
            Shortcut("calendar.next", "N", "Calendar: next period", active = ::pageKeys) { CalendarKeys.run("next") },
            Shortcut("calendar.prev", "P", "Calendar: previous period", active = ::pageKeys) { CalendarKeys.run("prev") },
            Shortcut("calendar.new", "C", "Calendar: new event", active = ::pageKeys) { CalendarKeys.run("new") },
        ) +
            CalView.entries.map { v ->
                Shortcut(
                    "calendar.view-${v.id}",
                    v.key,
                    "Calendar: ${v.label.lowercase()} view",
                    active = ::pageKeys,
                ) { CalendarKeys.run(v.id) }
            }

    private fun pageKeys(): Boolean = CalendarKeys.handler != null && browser.document.querySelector("[role=dialog]") == null

    override fun onSignedIn(me: Me) {
        CalendarStore.clear()
    }

    override fun onSignedOut() {
        CalendarStore.clear()
    }
}

/** The open calendar page's key handler (`today`, `next`, `prev`, `new`, a view id), set while it is mounted. */
object CalendarKeys {
    var handler: ((String) -> Unit)? = null

    fun run(action: String) {
        handler?.invoke(action)
    }
}

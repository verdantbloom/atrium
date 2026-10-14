package atrium.features.calendar

import atrium.core.server.ApiProblem
import atrium.core.server.Calendar
import atrium.core.server.CalendarOccurrence
import atrium.core.server.Server
import atrium.core.server.UserSettingsUpdate
import atrium.core.session.MySettings
import atrium.core.state.AppScope
import atrium.core.state.Store
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The window the page shows: `[from, to)` and the calendars asked for (null: all). */
data class WindowQuery(
    val from: String,
    val to: String,
    val ids: List<String>?,
)

data class CalState(
    /** Every calendar the user can read (`GET /calendars`), null until loaded. */
    val calendars: List<Calendar>? = null,
    val calendarsTruncated: Boolean = false,
    val calendarsError: ApiProblem? = null,
    /** Calendars switched off in the list (kept in the user's settings, `client.calendar.hidden`). */
    val hidden: Set<String> = emptySet(),
    val query: WindowQuery? = null,
    /** Occurrences of [query], as the server ordered them. */
    val occurrences: List<CalendarOccurrence> = emptyList(),
    /** True when the window held more than the 2000 occurrences returned. */
    val truncated: Boolean = false,
    val loading: Boolean = false,
    val error: ApiProblem? = null,
    /** Bumped after each load of the window (tests and views wait on it). */
    val loads: Int = 0,
)

/**
 * The calendar page's data: the calendar list, which calendars show, and the occurrences of the visible window.
 * HTTP is the source of truth; realtime events (`calendar:<id>`) and reconnects only trigger refetches.
 */
object CalendarStore : Store<CalState>(CalState()) {
    private var windowJob: Job? = null
    private var refreshJob: Job? = null

    /** Load the calendar list (creates the default calendar on first use, rule 2). */
    suspend fun loadCalendars() {
        try {
            val list = Server.calendar.listCalendars()
            // The hidden set lives in the settings; on a fresh page load they may still be on their way.
            if (value.calendars == null && MySettings.value == null) MySettings.load()
            update { st ->
                // The hidden set comes from the settings on the first load; later the page's own toggles lead.
                val hidden = if (st.calendars == null) hiddenFromSettings() else st.hidden
                st.copy(calendars = list.items, calendarsTruncated = list.truncated, calendarsError = null, hidden = hidden)
            }
        } catch (e: ApiProblem) {
            update { it.copy(calendarsError = e) }
        }
    }

    fun reloadCalendars() {
        AppScope.launch { loadCalendars() }
    }

    fun calendar(id: String?): Calendar? = value.calendars?.firstOrNull { it.id == id }

    /** Show [range] of local days in [zone]: fetch its occurrences unless that window is already shown. */
    fun show(
        range: DayRange,
        zone: String,
    ) {
        val cals = value.calendars ?: return
        val (from, to) = CalendarLogic.window(range, zone)
        val q = WindowQuery(from, to, CalendarLogic.visibleIds(cals, value.hidden))
        if (q == value.query && value.error == null) return
        fetch(q)
    }

    /** Fetch the current window again (after a change here or a realtime event). */
    fun refresh() {
        value.query?.let { q ->
            val cals = value.calendars
            fetch(if (cals == null) q else q.copy(ids = CalendarLogic.visibleIds(cals, value.hidden)))
        }
    }

    /** [refresh] once a burst of events has settled (an import sends one event per changed event). */
    fun refreshSoon() {
        refreshJob?.cancel()
        refreshJob =
            AppScope.launch {
                delay(150)
                refresh()
            }
    }

    private fun fetch(q: WindowQuery) {
        windowJob?.cancel()
        update { it.copy(query = q, loading = true) }
        if (q.ids != null && q.ids.isEmpty()) {
            update { it.copy(occurrences = emptyList(), truncated = false, loading = false, error = null, loads = it.loads + 1) }
            return
        }
        windowJob =
            AppScope.launch {
                try {
                    val list = Server.calendar.listCalendarOccurrences(q.from, q.to, calendarId = q.ids?.take(100))
                    if (value.query == q) {
                        update {
                            it.copy(
                                occurrences = list.items,
                                truncated = list.truncated,
                                loading = false,
                                error = null,
                                loads =
                                    it.loads + 1,
                            )
                        }
                    }
                } catch (e: ApiProblem) {
                    if (value.query == q) update { it.copy(loading = false, error = e, loads = it.loads + 1) }
                }
            }
    }

    /** Put a calendar into the list (after a create or an edit here) without waiting for the next load. */
    fun upsert(c: Calendar) {
        update { st ->
            val list = st.calendars.orEmpty()
            st.copy(calendars = if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c)
        }
    }

    fun remove(id: String) {
        update { st -> st.copy(calendars = st.calendars?.filterNot { it.id == id }, hidden = st.hidden - id) }
    }

    /** Switch a calendar on or off in the views. */
    fun toggle(id: String) = setHidden(if (id in value.hidden) value.hidden - id else value.hidden + id)

    /** Show only [id]. */
    fun only(id: String) =
        setHidden(
            value.calendars
                .orEmpty()
                .map { it.id }
                .toSet() - id,
        )

    /** Show [id] (a link to one of its events or to the calendar). */
    fun reveal(id: String) {
        if (id in value.hidden) setHidden(value.hidden - id)
    }

    private fun setHidden(next: Set<String>) {
        update { it.copy(hidden = next) }
        refresh()
        AppScope.launch {
            try {
                MySettings.patch(UserSettingsUpdate(client = hiddenPatch(next)))
            } catch (_: ApiProblem) {
                // The choice still applies on this page; it just isn't remembered.
            }
        }
    }

    fun clear() {
        windowJob?.cancel()
        refreshJob?.cancel()
        set(CalState())
    }

    /** `client.calendar.hidden` of the user's settings. */
    fun hiddenFromSettings(): Set<String> = hiddenOf(MySettings.value?.client)

    fun hiddenOf(client: JsonObject?): Set<String> {
        val cal = client?.get("calendar") as? JsonObject ?: return emptySet()
        val arr = cal["hidden"] as? JsonArray ?: return emptySet()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    }

    /** The merge patch of `client` that stores [hidden] (other keys of `client` are left alone). */
    fun hiddenPatch(hidden: Set<String>): JsonObject =
        buildJsonObject {
            putJsonObject("calendar") {
                putJsonArray("hidden") { hidden.sorted().forEach { add(JsonPrimitive(it)) } }
            }
        }

    /** The view last used (`client.calendar.view`). */
    fun savedView(): CalView? =
        CalView.of(((MySettings.value?.client?.get("calendar") as? JsonObject)?.get("view") as? JsonPrimitive)?.contentOrNull)

    fun saveView(view: CalView) {
        if (savedView() == view) return
        AppScope.launch {
            try {
                MySettings.patch(UserSettingsUpdate(client = buildJsonObject { putJsonObject("calendar") { put("view", view.id) } }))
            } catch (_: ApiProblem) {
            }
        }
    }
}

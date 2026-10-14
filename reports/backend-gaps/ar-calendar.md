# Backend gaps found by ar-calendar

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection. Each
gap has a step in `e2e/calendar/1-calendar.mjs` marked `// BACKEND-GAP <id>` and skipped (a constant
`BACKEND_GAP_AR_CALENDAR_<n> = true`; set it to false to run the step).

## ar-calendar-1: a series that starts in the second pass of a repeated hour loses its start as an occurrence

- **Endpoint:** `POST /api/v1/calendars/{calendarId}/events`, then `GET /api/v1/calendar/events` and
  `GET /api/v1/calendars/{calendarId}/events/{eventId}?occurrenceStart=…`.
- **Request:** `{"title":"amb","start":"2025-10-26T01:30:00Z","end":"2025-10-26T02:00:00Z","timezone":"Europe/London","recurrence":"FREQ=WEEKLY;COUNT=3"}`
  (01:30Z is the second 01:30 of that night in London: 01:30 GMT, after the clocks went back at 01:00Z).
- **Expected:** `spec/features/calendar.md` rule 6: "the event's start is always the first occurrence and counts
  towards `COUNT`"; rule 7: an occurrence is identified by its original start. So the window query lists
  `2025-10-26T01:30:00.000Z` first, and `GET …?occurrenceStart=2025-10-26T01:30:00.000Z` returns the occurrence.
- **Actual:** the event is stored with `start: 2025-10-26T01:30:00.000Z`, but the window query (from
  `2025-10-25T00:00:00Z` to `2025-11-20T00:00:00Z`) lists the occurrences
  `2025-10-26T00:30:00.000Z`, `2025-11-02T01:30:00.000Z`, `2025-11-09T01:30:00.000Z`: the first one is at the
  *earlier* 01:30 (00:30Z), an hour before the stored start, and `GET …?occurrenceStart=2025-10-26T01:30:00.000Z`
  answers `404 not_found`. The expander turns the stored start into a local time and back with the
  "ambiguous → earlier" rule, which is right for later occurrences but not for the start itself. (The same happens
  for every series whose start is the later of two equal local times.)
- **Test:** `e2e/calendar/1-calendar.mjs`, step "rule 6: a series' start is always its first occurrence (also in an
  hour that happens twice)", skipped. The unit fixture `RecordedOccurrences.kt` (case "01:30 London on the last
  Sundays of October and March") records today's server answer; Atrium's own expansion (`Expand`, used for the
  editor's preview) matches the server, so the fixture needs recording again
  (`node e2e/calendar/support/record-occurrences.mjs <base>`) when this is fixed.

## ar-calendar-2: events have no attendees

- **Endpoint:** `POST /api/v1/calendars/{calendarId}/events` (`CalendarEventCreate`), `CalendarEvent`.
- **Request:** `{"title":"Review","start":"2026-10-20T09:00:00Z","end":"2026-10-20T10:00:00Z","attendees":[{"userId":"<me>"}]}`.
- **Expected:** the Atrium calendar task lists "events with … reminders, attendees". Neither `openapi.yaml` nor
  `features/calendar.md` has attendees (people invited to one event, with their answers), so this is a gap in the
  spec as much as in the server; sharing a calendar (rule 3) is the only way to involve other people today.
- **Actual:** `422 validation_failed`, `errors: [{"field":"attendees","code":"unknown_field","message":"is not a known field."}]`.
- **Test:** `e2e/calendar/1-calendar.mjs`, step "attendees: an event keeps the people invited to it", skipped.
  Atrium shows no attendee field (nothing to send it to).

## ar-calendar-3: no subscribed calendars (following an iCalendar URL)

- **Endpoint:** `POST /api/v1/calendars` (`CalendarCreate`).
- **Request:** `{"name":"Holidays","subscriptionUrl":"https://example.com/holidays.ics"}`.
- **Expected:** the Atrium calendar task lists "calendars (own, shared, subscribed)". The spec covers own and shared
  calendars and the opposite direction (other apps subscribing to an Atrium calendar through the feed URL, rule 14),
  but has no calendar that follows an external `.ics` URL (read-only, refreshed by the server). One-off import
  (rule 12) is the closest thing.
- **Actual:** `422 validation_failed`, `errors: [{"field":"subscriptionUrl","code":"unknown_field","message":"is not a known field."}]`.
- **Test:** `e2e/calendar/1-calendar.mjs`, step "subscribed calendars: a calendar that follows an iCalendar URL",
  skipped. Atrium lists "My calendars" and "Shared with me" (calendars shared with you, by person, group or
  everyone); there is no "Subscribe by URL".

# ar-calendar
Status: done

The calendar is built new on Atrium API v1. Before this task the package was only an empty stub; now it has a full
calendar page. `CalendarFeature.usesServerApi = true`. The registry was not touched.

## Implemented

- **Page `/calendar`** (sidebar entry under Chats, order 40; command "New event"). It has four views:
  - **Month**: a 6-week grid. Up to 3 events per day, then "+N more".
  - **Week** and **Day**: an all-day row, then 24 hours. Events that overlap sit side by side, and a line marks the
    current time. Clicking an empty slot starts an event at that time.
  - **Agenda**: 30 days, one section per day.

  View and date live in the URL (`?view=&date=`), so reloads and links keep them. The last view used is remembered in
  `client.calendar.view`. Times show in the browser's time zone. Occurrences come from `GET /calendar/events` for
  the visible window, filtered by `calendarId` when some calendars are hidden.
- **Calendars list** (a side panel; on phones and tablets it opens as a sheet). It has two groups, "My calendars"
  (the default first) and "Shared with me" (owner name, and "view only" or "can edit").
  - Each row has a checkbox in the calendar's colour that shows or hides it. Hidden calendars are stored in the user
    settings (`client.calendar.hidden`), so they stay hidden after a reload.
  - Each row has a menu. Which items it shows depends on access:
    - Show only this.
    - Edit (writers): name, colour (swatches or a custom colour), time zone, description.
    - Share (owner): everyone / people / groups, with "Can view" or "Can edit". Each part needs its `sharing.*` key.
      Saved with `If-Match`.
    - Import .ics (writers).
    - Export .ics.
    - Subscription link (owner, only when the feature `calendar_feeds` is on). It can be created, replaced or turned
      off, and the link is shown once. Without `sharing.calendars_public` the dialog explains why Create is disabled.
    - Delete (owner, not on the default calendar).
- **Event form**:
  - Title, calendar (only calendars you can write), all day, start and end (date and time).
  - Time zone, defaulting to the browser's. Times are sent as RFC 3339 with that zone's offset.
  - **Repeat editor**: daily, weekly on chosen days, monthly by day number or by weekday ("the third Monday", "the
    last Friday"), yearly, or a custom RRULE. Interval. Ends never, on a date, or after N times. It shows the rule in
    words plus the next 5 dates.
  - Reminders (up to 5, from "at the start" to "1 week before"), location, description (Markdown).
  - The form runs the server's own checks before sending (rule 6 RRULE grammar, end after start, reminder limits).
    Server field errors are shown on the matching fields.
  - Edits send only the fields that changed (a merge patch with `If-Match`). On a repeating event opened from one
    occurrence it asks **This event / This and following / All events**. "This" isn't offered after a rule change,
    and only "All" is offered when moving to another calendar. For "All" from a later occurrence, the time shift is
    applied to the series start, not to that occurrence.
  - Delete asks the same scope question for repeating events.
- **Event details**:
  - The time in your zone, plus in the event's own zone when they differ.
  - The repeat rule in words, and "changed on its own" for exceptions.
  - Location, calendar (and owner), reminders, the source (model or import), and the description (Markdown,
    sanitised).
  - Edit and Delete only for writers. A 404 shows "isn't there anymore".
- **Links from notifications**: `?calendar=&event=&occurrence=` (the server's `calendar_reminder` link) opens the
  occurrence and moves the view to its date. `?calendar=` (share notifications) shows that calendar.
- **Live updates**: every listed calendar's `calendar:<id>` topic. `calendar.event_changed` refetches the window
  (debounced, since an import sends bursts). `calendar.changed` reloads the list. After a reconnect, or when a topic
  ends (`access_revoked`), the page refetches; a calendar whose grant was removed leaves the list.
- **Gates**: the route has `feature = "calendar"` (404 when the feature is off). The page itself checks
  `features.calendar` and says "isn't available on your account". I did it this way because the shell's permission
  guard would say "Admins only". The sidebar entry and the command are hidden without the key.
- **Keyboard**:
  - Page keys (in the shortcuts dialog): T today, N/P next/previous, M/W/D/A views, C new event.
  - Month grid: one day button in the tab order; arrows, Home/End, Page Up/Down move it; Enter opens the day.
  - View tabs follow the kit's tab pattern.
  - Event buttons get accessible names from their visible text plus screen-reader-only details (time, place,
    "repeats", "changed occurrence").
- **Logic, unit-tested**:
  - `CalTime`: civil dates, plus IANA zones through `Intl`, using the server's gap and overlap rules.
  - `Rrule`: parse, validate and format by rule 6, plus a description in words.
  - `RecurrenceDraft`: the editor's model, which round-trips rules.
  - `Expand`: RFC 5545 expansion that mirrors the server.
  - `CalendarLogic`: ranges, placement, overlap columns, labels, visibility, sharing.
  - `EventForm` / `EventChange`: form checks, and diffs per scope.

## Screens and flows (screenshot paths)

All in `reports/ar-calendar/`, at 1440×900 (`-1440`) and 390×844 (`-390`):

- `month`, `week`, `day`, `agenda`, `editor`, `details`, `calendars` (390: the list sheet), `shared-week`
- 1440 only (the phone shot reloads the page, which closes dialogs): `scope`, `import`, `feed`, `feed-not-allowed`,
  `share`, `unavailable`

I looked at all of them. They use the design tokens, JetBrains Mono and the teal accent. Calendar colours appear only
as dots, edges and tinted fills, and text stays `--ink`, so contrast holds for any colour.

`noSidewaysScroll` passes from 320 to 1440 px on month, week and agenda. axe shows no serious or critical violations
on: month, editor, details, week, day, agenda, calendar form, calendars list, import, feed, share, shared week,
unavailable.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green. Kotlin warnings are errors, ktlint passes, unit tests run in Chrome headless, and the
  production bundle builds; webpack says "compiled successfully". Its per-module "warnings" counts also appear for
  stdlib and coroutines, so they come from the shared setup.
- **Unit tests**: 27 new, 459 in total, 0 failures.
  - `RecurrenceAgainstServerTest` (7) checks `Expand` against 22 series recorded from the real server by
    `e2e/calendar/support/record-occurrences.mjs` into `RecordedOccurrences.kt`. The series cover:
    - Berlin and London clock changes, a time in a gap, a time in an overlap
    - BYMONTHDAY=31 and -1; -1FR; 2TU every 2 months
    - WKST=SU vs MO; daily with BYDAY or BYMONTH; a leap day yearly
    - yearly BYMONTHDAY across months; 20MO; Friday the 13th
    - a start that the rule wouldn't pick; UNTIL as an instant and as a date; all-day series
  - `RruleTest` (3), `RecurrenceDraftTest` (3), `CalTimeTest` (2), `CalendarLogicTest` (7), `EventFormTest` (5).
- **E2E SQLite** (`scripts/e2e.sh 22550 calendar 3`): **3/3 runs passed**, then one more after the last CSS change.
  Every file had 0 problems.
  - `1-calendar.mjs`: 18/18 steps. CAL-1, 7, 8, 9, 11, 12, 15, 16, 17, 18, 23, 4, 14, 3, 27, 24, 25, 26, 28, 20
    (a real reminder notification and its link), keys, views, the command. Plus 3 skipped BACKEND-GAP steps.
  - `2-sharing.mjs`: 10/10 steps. CAL-5, 31, 30, 6, 14, the topic refused to another user's socket, 39, 29, 36, 2.
  - About 4 minutes per run. CAL-20 waits about 1.5 minutes for the server's reminder tick.
- **E2E Postgres** (`scripts/pg-fresh.sh 22558`, `ATRIUM_DB_RESET`): **1/1 passed**, same counts, 0 problems.
- **Foundation suite**: 1-shell, 2-session and 4-runs passed. `3-realtime.mjs` failed once on "the server restarts…"
  (timeout waiting for the event after the restart), then passed **3/3** when run alone. That is the flaky step
  ar-scaffold already reported, which also fails on the base commit; this task changes no shell or realtime code.
- **Not covered by these e2e tests** (server-side): CAL-10, 13, 19, 21, 22, 32, 33, 34, 35, 37, 38. The client
  checks for CAL-10/23 are unit-tested.
- **Retired API**: this grep finds nothing in anything I own:
  `grep -rnE "/api/v1/auths|/api/chat|/ws/socket|socket\.io|/api/config|profile_image_url|user-join|events:channel|ydoc:|chat:completion|WEBUI_|owui|FRONTEND_BUILD_DIR|open.?webui"`.
  There are no imports from the legacy `atrium.core.{api,auth,config,settings,socket,streaming,chat,seams}` packages.

## Shared-file edits

None. Everything is in `features/calendar/`, `features/calendar.css`, `src/jsTest/.../calendar/`, `e2e/calendar/`
and the reports.

## Backend gaps (see reports/backend-gaps/)

- **ar-calendar-1**: if a series starts at the second 01:30 of a night the clocks go back, its first occurrence is
  listed at the first 01:30, and `GET …?occurrenceStart=<its start>` returns 404. This breaks rule 6, "the start is
  always the first occurrence".
- **ar-calendar-2**: events have no attendees. Neither the API nor the spec has them, but the task asks for them.
- **ar-calendar-3**: you can't subscribe to an external iCalendar URL ("subscribed" calendars); only one-off import
  exists.

Each has a skipped step in `e2e/calendar/1-calendar.mjs`, marked `// BACKEND-GAP ar-calendar-<n>`.

## Follow-ups

- **Shell (not mine)**:
  - Toasts sit bottom-right over dialogs' footer buttons, and a click lands on the toast. The e2e suites close
    toasts before pressing dialog buttons.
  - The shell's route `permission` guard shows "Admins only" for any missing permission key.
- **When the gaps are fixed**:
  - Add an attendee picker (ar-calendar-2) and "Subscribe by URL" (ar-calendar-3).
  - Re-record `RecordedOccurrences.kt` after ar-calendar-1.
- **Possible additions**:
  - Drag to move or resize events in the week and day views. Today it is done in the form.
  - A display time zone setting other than the browser's.
  - Week start from the locale; today it is always Monday.
  - Search across events (`q` on `GET /calendar/events`).
  - An admin tab for `calendar` settings (`feedsEnabled`, `defaultTimezone`, `reminderMaxLateMinutes`). That
    belongs to admin-settings.
- **Test cost**: the e2e suites keep full page loads low (in-app navigation) to stay under the server's default
  600/min rate limit, which the browser and the admin seeding share.

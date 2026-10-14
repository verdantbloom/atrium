# e2e/calendar

End-to-end tests of the `calendar` feature against atrium-server (`scripts/e2e.sh <port> calendar 3`). The browser
runs in `Europe/Berlin`; dates are fixed in October–December 2026. Steps are named by the acceptance criteria of the
server's `spec/features/calendar.md` (`CAL-n`).

- `1-calendar.mjs` — one person: the default calendar, month/week/day/agenda and their keys, a weekly meeting made in
  the form (recurrence, zone, reminder), changing and deleting one / following / all occurrences, all-day events, the
  form's checks, a second calendar (colour, zone, hiding it), deleting calendars, export, import, the subscription
  link, a reminder notification's link (waits about two minutes for the server's reminder tick), and the steps of the
  backend gaps (`reports/backend-gaps/ar-calendar.md`, skipped).
- `2-sharing.mjs` — several people: sharing with a group from the dialog, readers and writers, live changes on
  `calendar:<id>`, moving events between calendars, an admin without a grant, a refused topic, a revoked grant, the
  subscription link's permission and feature, and the calendar feature and permission gates.
- `support/helpers.mjs` — shared helpers (opening the page, filling the event form, menus, downloads, files).
- `support/record-occurrences.mjs` — records how the server expands recurrence rules into
  `src/jsTest/kotlin/atrium/features/calendar/RecordedOccurrences.kt` (the unit test checks Atrium's own expansion
  against it): `node e2e/calendar/support/record-occurrences.mjs http://127.0.0.1:<port>` on a running backend.

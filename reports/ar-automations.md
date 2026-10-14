# ar-automations
Status: done

## Implemented

Feature `automations` (`src/jsMain/kotlin/atrium/features/automations/`) is on Atrium API v1 (`usesServerApi = true`).
It uses only the new core: the generated client (`Server.automations`, `.tools`, `.knowledge`, `.projects`),
`Auth`/`ModelCatalog`, `Realtime` (`automation.changed`, `automation.run_changed`, reconnect), the kit. The stub had no
old-client code to remove.

- **Registration** (`AutomationsFeature`): routes `/automations`, `/automations/new`, `/automations/:id`,
  `/automations/:id/edit`, all guarded by the instance feature `automations` (off → 404) and the permission
  `features.automations`; a sidebar row "Automations" (Chats tab, `order = 50`, same guards); the palette command
  "New automation"; the admin tab Admin › Automations (`/admin/automations`, hidden while the feature is off).
- **List** (`AutomationsListPage`): search (`q`, from 2 characters), On/Off filter (`enabled`), sort (next to run,
  name, newest), paging; per row the state (On, Off, Paused, Finished), the schedule in words, the next run in the
  automation's time zone, the last run; turn on/off (`PATCH enabled` with `If-Match`), run now (409 "already running"
  explained), edit, delete (confirm). Live through `automation.changed` and reconnects.
- **Editor** (`AutomationEditorPage`, `ScheduleEditor`): name, prompt with clickable variables (rule 6), model
  (catalogue; a stored model that is gone shows as "not available"), web search / image generation / code
  interpreter only when the instance flag and the permission allow them (or already on), tool servers and knowledge
  bases (checkbox lists; stored ones the owner can no longer read stay listed as unavailable), the schedule:
  - **once** at a local date-time in the chosen zone (converted with the server's DST rules: a skipped time moves
    forward, a repeated time takes the first);
  - **repeating**: presets (every few hours, daily, weekdays, weekly with day toggles, monthly by day or by "first /
    … / last <weekday>", yearly), interval, end (never, after N runs, on a date), first run (DTSTART), or a
    **custom RRULE** typed as text (an untouched custom rule is saved exactly as stored; a typed rule the controls
    can show is taken over when its preset is picked);
  - **time zone** (every IANA zone the browser knows; hint when it differs from the browser's);
  - **live preview**: `POST /automations/schedule-preview` a moment after the schedule stops changing (never cut
    off; stale answers dropped), the next 5 runs in the zone with its abbreviation (EDT/EST), the viewer's own time
    when it differs, the server's minimum interval, and the server's refusals (`rrule_not_allowed`,
    `rrule_invalid`, `interval_too_short`, `no_occurrences`, `in_past`) in plain words;
  - **delivery**: a new chat each run or the same chat, project (own projects, when projects are on), notify on
    failure / on success, "turn it on now".
  Local checks before saving; the server's field problems land on the fields (`schedule.rrule` → rule,
  `toolIds[i]` → tool servers, …); `409 automations.limit_reached` explained; `412` offers the latest version.
  Updates send only what changed (the schedule replaced whole; `target.projectId` cleared when removed).
- **Automation page** (`AutomationDetailPage`): state with the pause reason (consecutive failures, access lost),
  schedule, next run, on/off, Run now (disabled while a run is queued or running), Edit, Delete, facts (model,
  delivery with a link to the same-chat chat, project, notifications, capabilities), the prompt, and the **run
  history**: status, trigger (Manual / Scheduled / Caught up late), time, duration, tokens, "Open chat" /
  "Watch in chat", the error in plain words with its code, warnings ("Left out …"), Cancel for queued/running runs,
  filter by status, paging. Live through `automation.run_changed` / `automation.changed` (deleted elsewhere → says so).
  A foreign or deleted id shows "Automation not found" (404, no second request).
- **Admin › Automations** (`AutomationsAdminTab`): the `automations` settings section (per-person limit, minimum
  interval, pause after failures, run time limit, history retention, late one-time grace, concurrent runs) with range
  checks, `If-Match` (412 → reloads and says so), `settings.locked`, values pinned by the environment shown read-only
  (see gap ar-automations-1).
- **Logic with unit tests**: `Rrule` (build, parse back into controls, presets, words), `Zones` (IANA zones, offsets,
  local ↔ instant with DST gaps/overlaps, formatting), `AutomationForm` (defaults, validation, create/update diff,
  server field-error mapping), `AutomationLogic` (states, run labels, durations, usage, problem texts),
  `AutomationsAdmin` (patch of changed unlocked values, ranges).

## Screens and flows (screenshot paths)

All in `reports/ar-automations/`, each at 1440×900 (`-1440`) and 390×844 (`-390`):

- `automations-empty`: the list before the first automation (explains what automations are)
- `automations-list`: three automations (on, hourly, off), sorted by name
- `automations-editor`: the editor filled in (prompt with a variable, weekdays at 08:30 Berlin, preview)
- `automations-editor-rule-error`: a custom rule `FREQ=MINUTELY` refused in the preview
- `automations-limit`: the per-person limit reached on save
- `automations-detail-new`: a saved automation, no runs yet
- `automations-detail-running`: a run in progress (Running…, Watch in chat, Cancel)
- `automations-detail-history`: cancelled and succeeded runs with durations and tokens
- `automations-paused`: paused after 3 failed runs (model unavailable), with the errors
- `automations-detail-finished`: a one-time automation after its scheduled run
- `automations-not-found-and-empty`: another user's view (empty list after the not-found page)
- `automations-admin`: Admin › Automations

I looked at them: design tokens, JetBrains Mono, dark teal; status tags in the kit's tones; nothing overflows
(`noSidewaysScroll` at 320/390/768/1024/1440 on the list, editor, page, history, paused page and admin tab).

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- **Unit**: 26 tests in `src/jsTest/kotlin/atrium/features/automations/` (`RruleTest` 6, `ZonesTest` 5,
  `AutomationFormTest` 9, `AutomationLogicTest` 4, `AutomationsAdminTest` 2), with answers recorded from the server.
  `./gradlew build` clean (no warnings, ktlint, all unit tests green in Chrome headless, production bundle).
- **E2E** `e2e/automations/` (5 files, 44 steps) against the real atrium-server with `owc mock-llm`:
  - `1-editor.mjs`: list, editor, AUTO-1, AUTO-3, AUTO-4, AUTO-5, AUTO-7, AUTO-9, AUTO-12, AUTO-13 (schedule
    replaced, 412), local checks (keyboard on the day buttons), realtime list, delete;
  - `2-runs.mjs` (slow mock): AUTO-14, AUTO-15, AUTO-16 (same chat), AUTO-17, AUTO-25, AUTO-27, AUTO-28, AUTO-29,
    AUTO-30;
  - `3-people.mjs`: AUTO-6 (tool server refused on the field), AUTO-8, AUTO-10, AUTO-11, AUTO-21, AUTO-23, AUTO-24,
    the permission `features.automations`;
  - `4-scheduled.mjs`: AUTO-16 (new chat in a project, title), AUTO-18 (scheduler within 30 s, page live), AUTO-31;
  - `5-admin.mjs`: Admin › Automations, AUTO-4 with a raised minimum, AUTO-8; one step skipped (BACKEND-GAP
    ar-automations-1).
  - Every page checked with axe (no serious/critical) and for sideways scrolling.
- **Runs** (`scripts/e2e.sh 22560 automations`, each file on a fresh backend):
  - SQLite, 3 runs in a row: **3/3 passed** (5/5 files each; ~300 s per run), 0 problems.
  - Postgres (`scripts/pg-fresh.sh 22568`), 1 run: **1/1 passed** (5/5 files), 0 problems.
  - The only skipped step is the one marked BACKEND-GAP ar-automations-1.
  - `scripts/e2e.sh 22560 foundation`: 1/1 passed (4/4 files) with this branch's build.

Not covered end to end (server-side behaviour without a UI of its own, or needing hours or two instances): AUTO-2
(the editor refuses past times before asking the server; a server `in_past` maps to the same message, unit-tested), AUTO-19,
AUTO-20, AUTO-22 (the paused-for-access-lost state is unit-tested), AUTO-26, AUTO-32, AUTO-33.

## Shared-file edits

None.

## Backend gaps (see reports/backend-gaps/)

- `ar-automations-1`: `lockedFields` lists pinned fields with the section in front (`automations.maxConcurrentRuns`)
  instead of the field name (`maxConcurrentRuns`, admin-settings.md edge cases). Test step skipped in
  `e2e/automations/5-admin.mjs`.

## Follow-ups

- The shell shows "Admins only" for any route whose permission is missing (`ForbiddenPage`); for
  `features.automations` a text like "Not allowed" would fit better (shell/core change, not made here).
- Notifications (`automation_completed` / `automation_failed`) link to the chat and to `/automations/<id>`; their
  display belongs to the notifications feature.
- Several times of day with the controls (`BYHOUR=8,18`) would need a "times" control; today it is a custom rule.
- Usage of automation runs (`source: automation`, AUTO-32) belongs to the telemetry pages.

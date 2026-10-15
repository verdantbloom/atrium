# Backend gaps found by ar-integrate

Server: the prebuilt atrium-server at `_server/build/install/atrium-server`, built from atrium-server `main` at
`5779854` (2026-10-14, includes `as-fix-gaps-1`, `as-fix-gaps-2` and `as-security`).

## Re-checked: gaps of earlier tasks

Every e2e step marked `// BACKEND-GAP` was turned back on and run against that server.

| Gap | Test | Result |
|---|---|---|
| ar-core-1 (tool confirmation) | `e2e/foundation/4-runs.mjs` | **fixed**, step on (it clicked the "Allow for the rest of this reply" switch instead of Allow; the test now clicks `tool-allow`) |
| ar-chat-1 (new version of the first question) | `e2e/chat-thread/1-thread.mjs` | **fixed**, step on (it now returns to the original branch, which the next steps use) |
| ar-chat-2 (knowledge-base name on attachments) | `e2e/composer/composer.mjs` | **fixed**, check on |
| ar-sidebar-share-1 (link titles) | `e2e/share/1-dialog.mjs` | **fixed**, step on |
| ar-sidebar-share-2 (continue a shared chat) | `e2e/share/2-page.mjs` | **fixed**, step on |
| ar-admin-1 (SCIM-managed fields) | `e2e/admin-users-groups/3-scim.mjs` | **fixed**, step on |
| ar-admin-2 (public URL change) | `e2e/admin-settings/1-general.mjs` | **fixed**, step on |
| ar-account-voice-1 (SSO sessions) | `e2e/auth-screens/4-oidc.mjs` | **fixed**, step on (Atrium now goes straight to the provider's logout instead of showing the sign-in card first) |
| ar-evaluations-1 | `e2e/evaluations/2-arena.mjs` | **still open**, see below |
| ar-calendar-1 | `e2e/calendar/1-calendar.mjs` | **still open**, see below |
| ar-calendar-2 | `e2e/calendar/1-calendar.mjs` | **still open** (no attendees in the API), see below |
| ar-calendar-3 | `e2e/calendar/1-calendar.mjs` | **still open** (no subscribed calendars in the API), see below |
| ar-automations-1 | `e2e/automations/5-admin.mjs` | **still open**, see below |

### ar-evaluations-1 (still open): regenerating an arena reply reuses the sibling's model

Unchanged from `reports/backend-gaps/ar-evaluations.md`. Re-run on 2026-10-14 against `5779854`: the step failed with
"the regenerated answer reused mock-reasoner". Expected: `features/models.md` rule 41, ARENA-5. Test:
`e2e/evaluations/2-arena.mjs`, "ARENA-5/EVAL-10: regenerate an arena reply, rate both versions", still marked
`// BACKEND-GAP ar-evaluations-1` and skipped.

### ar-calendar-1 (still open): a series starting at the repeated 01:30 lists its first occurrence an hour early

Unchanged from `reports/backend-gaps/ar-calendar.md`. Re-run: "first occurrence 2025-10-26T00:30:00.000Z, start
2025-10-26T01:30:00.000Z". Expected: `features/calendar.md` rule 6 (a series' start is always its first
occurrence). Test: `e2e/calendar/1-calendar.mjs`, "rule 6: a series' start is always its first occurrence", still
marked and skipped.

### ar-calendar-2 and ar-calendar-3 (still open): attendees, subscribed calendars

Neither exists in `spec/openapi.yaml` or `spec/features/calendar.md` at `5779854` (no `attendees` field, no
calendar that follows an iCalendar URL). Unchanged from `reports/backend-gaps/ar-calendar.md`; the two steps of
`e2e/calendar/1-calendar.mjs` stay marked and skipped.

### ar-automations-1 (still open): `lockedFields` of the automations section carry the section name

Unchanged from `reports/backend-gaps/ar-automations.md`. Re-run: the field set by `ATRIUM_AUTOMATIONS_MAX_CONCURRENT_RUNS`
is still listed as `automations.maxConcurrentRuns`, so the tab does not lock it ("not locked"). Expected:
`features/admin-settings.md` (fields listed by name inside the section, as for `channelsEnabled`). Test:
`e2e/automations/5-admin.mjs`, "a value the environment sets is read-only", still marked and skipped.

## New

### ar-integrate-1: no admin default for "ask before running the model's code"

Security finding 4 of `reports/as-security.md` asks Atrium to ask before model-written code runs in the browser
(Run / Always for this chat / Don't run), "as a setting with an admin default".

- **What Atrium does now.** The question is asked by default. A user can turn it off in Settings › General ("Ask
  before running the model's code"); the choice and the chats allowed with "Always for this chat" are kept in
  `/me/settings` `client.codeRuns` (`{policy: "ask" | "always", chats: [...]}`), the free-form client part.
- **Gap.** An admin cannot set the default for everyone. `PATCH /admin/settings/interface` with
  `{"defaultUserSettings": {"client": {"codeRuns": {"policy": "always"}}}}` answers `422` on
  `defaultUserSettings.client` (the server's `UserSettingsService.validateDefaults` leaves `client` out: "client is
  per device"), and there is no field for it in `code` settings (`features/code.md` §Settings).
- **Expected (proposal).** A typed user setting, e.g. `UserSettings.browserCodeConfirm: "ask" | "always" | null`
  (default `ask`), so that rule G5 of `features/admin-settings.md` gives the admin default for free
  (`interface.defaultUserSettings.browserCodeConfirm`) and Atrium's admin Interface tab can offer it; Atrium would then
  move the user's choice from `client.codeRuns.policy` to that field (the per-chat list stays client state).
- **Test.** `e2e/message-render/live.mjs` covers the user's side (the card, Always for this chat, Don't run, the
  setting). The admin default has no test until the field exists.

### ar-integrate-2: the server's default CSP is not Atrium's policy any more

Python now runs in a sandboxed iframe (opaque origin) whose worker is started from a `blob:` URL and compiles
WebAssembly. Both inherit the page's policy, so Atrium's CSP gained `'wasm-unsafe-eval'` in `script-src` and `blob:` in
`worker-src` (`src/jsMain/resources/index.html`, `scripts/security-headers.env`; no `'unsafe-eval'`, no `blob:`
scripts).

- **Endpoint:** every HTML response (`platform.md` rule 10).
- **Expected:** `spec/config.md`: `ATRIUM_CSP` defaults to "Atrium's policy + `frame-ancestors 'none'`".
- **Actual:** the built-in default (`AppConfig.DEFAULT_CSP`) is Atrium's previous policy (`script-src 'self'`,
  `worker-src 'self'`). A deployment that does not set `ATRIUM_CSP` gets "Python could not start" on the first run.
  `scripts/backend.sh` (so every e2e suite) and the documented deployment set `ATRIUM_CSP` from
  `scripts/security-headers.env`, where it works.
- **Fix:** take Atrium's policy from `scripts/security-headers.env` as the default. `ATRIUM_WORKER_CSP` is no longer
  needed by Atrium (no worker is started from a served script any more) but does no harm.
- **Test:** `e2e/message-render/sandbox.mjs` and `live.mjs` pass with Atrium's policy; nothing to skip.

### ar-integrate-3: deactivating someone can close their socket before it says why

- **Endpoint:** `PATCH /users/{id}` `{active: false}` (and SCIM deactivation) → realtime `session.revoked`, close 4401.
- **Expected:** `spec/realtime.md` §6: `session.revoked` `{reason: "deactivated"}` reaches the sockets of the ended
  sessions, which are then closed with 4401 (`Gateway.closeConn` drains queued frames for exactly this).
- **Actual:** the user change also re-checks that person's sockets (`Gateway.recheckUserLocal` → `revalidate`); when
  that runs before the after-commit `session.revoked` is published, the socket closes with 4401 and nothing else.
  The page confirms with `GET /me` (401) and can only say "Your session has ended" instead of "This account has
  been deactivated" (seen once in a dozen runs of `e2e/foundation/2-session.mjs`). Signing in again does say the
  account is deactivated, so nobody is left guessing for long.
- **Fix:** publish `session.revoked` before re-checking the sockets (or let `revalidate` skip sockets whose session
  was just revoked and leave them to the event).

### ar-integrate-4: an image job's "queued" event can follow its "running" event

- **Endpoint:** `POST /image-jobs` → realtime `image_job.changed` on `user:<id>`.
- **Expected:** `spec/features/images.md` rule 5 (`queued` → `running` → finished, every change sends
  `image_job.changed`) with `spec/realtime.md` §7 (in order per topic): the owner sees `queued` before `running`.
- **Actual:** `ImageService` publishes `queued` in an after-commit callback (`ImageService.kt:218`); the job queue can
  pick the committed job up and publish `running` before that callback runs. Seen once in `e2e/images/1-page.mjs`
  (frames `running`, `queued` for the same job). Atrium now never moves a job back to an earlier state, so nothing
  shows; other clients would show a running job as waiting.
- **Fix:** publish `queued` before the job can be picked up (enqueue the platform job after the event), or let the
  worker's `running` wait for it.

### Note (no gap): why the sandbox is a `srcdoc` iframe, not a served page

The security report suggests a sandboxed iframe "or a separate origin". A page served by atrium-server cannot be
framed (`X-Frame-Options: DENY` and `frame-ancestors 'none'` on every response), so the sandbox document is a
`srcdoc` (it inherits Atrium's CSP; Chrome applies it to `data:` and `blob:` documents too). Pyodide's loader never
calls `eval` at run time (checked by instrumenting it), so the only additions are the two above. If the server ever
serves a framable sandbox page with its own CSP, Atrium could drop them again.

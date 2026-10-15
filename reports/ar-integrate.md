# ar-integrate
Status: done

Atrium is whole on atrium-server: the legacy layer is gone, every feature runs on Atrium API v1, the gaps the server
fixed are re-enabled, five cross-feature journeys and a screen sweep run against the real server, Python runs in a
sandboxed iframe and asks before model-written code runs, and every build hashes its bundle and writes the licence
notices.

## Implemented

### 1. Legacy layer deleted
- Removed `core/api` (old client and models), `core/auth`, `core/chat`, `core/config`, `core/seams`, `core/settings`,
  `core/socket`, `core/streaming`, `app/Legacy.kt`, the shell's stand-in pages (`app/pages/ChatPage.kt`,
  `SignInPage.kt`) and their fallback routes, and the legacy tests (`ApiClientTest`, `ApiModelsTest`,
  `StreamingTest`, the old `MessageTree`/`ComposerController` tests).
- `Feature` lost `usesServerApi`, `composerExtensions`, `messageActions`, `messageRenderer`, `messageImages`,
  `composer`, `chatStore`, `shellBanner`, `onSessionStart`, `onSessionEnd`, and the `visible: (SessionUser)` members of
  `SidebarEntry`, `SettingsTab` and `Command`. The registry mounts every feature.
- The still-used model-free types moved: `ComposerPlacement`, `ComposerSlot`, `MessageImage` to
  `core.conversation`; `SidebarSlots` (and its default chats panel) to `app/SidebarSlots.kt`.
- The old e2e journeys and security suite (written for the retired API) were replaced (see 4 and Tests).
- **Proof**: `scripts/check-retired.sh` (run by `scripts/check.sh`, so by `e2e.sh` and `release.sh`) greps `src`,
  `scripts`, `e2e`, the webpack and Karma config and the build file for 28 retired paths (`/api/v1/auths`,
  `/api/chat/completions`, `/api/config`, `/api/v1/chats/new`, `/api/v1/configs`, `/api/v1/folders`, `/openai/config`,
  `/ollama/`, `/ws/socket.io`, …), 22 retired snake_case fields (`profile_image_url`, `chat_id`, `current_message_id`,
  `folder_id`, `share_id`, `task_id`, `created_at`, `updated_at`, …) and 18 retired transport/event names
  (`socket.io`, `chat:completion`, `chat:message`, `ydoc:document`, `execute:python`, `join-note`, …):
  `check-retired.sh: ok (28 paths, 22 fields, 18 event names)`. `scripts/check-retired.sh --list` prints them. Also 0
  hits for `usesServerApi`, `SessionUser`, `onSessionStart`, `atrium.core.api`, `atrium.core.seams` in code, tests,
  scripts and docs. The generated client's own guard test (`ServerClientTest`) asserts no generated path is retired.
- Docs follow: `CONVENTIONS.md` (no legacy section), `docs/ADMIN.md` rewritten for atrium-server (it described the
  retired backend's packaging and variables), `docs/DEVELOPING.md`, `RUNNING.md`, `README.md`, `docs/USER-GUIDE.md`
  (channels, calendar, automations, notifications, ratings, running code).

### 2. Backend gaps re-enabled
Against the prebuilt server (`5779854`): 8 gap steps fixed by the server are on again (ar-core-1, ar-chat-1,
ar-chat-2, ar-sidebar-share-1, ar-sidebar-share-2, ar-admin-1, ar-admin-2, ar-account-voice-1), 5 are still open
(ar-evaluations-1, ar-calendar-1, -2, -3, ar-automations-1) and stay marked. Details and four new gaps in
`reports/backend-gaps/ar-integrate.md`. Two re-enabled steps needed test fixes (foundation clicked the "Allow for the
rest of this reply" switch instead of Allow; chat-thread left the chat on the new branch for the next steps), and
ar-account-voice-1 showed an app issue, fixed: on single sign-on sign-out Atrium now goes straight to the provider's
logout instead of flashing the sign-in card first.

### 3. Every suite, 3× SQLite + 1× Postgres
See Tests. Flakes and failures found on the way were fixed at the root, in the app where the app was wrong:
- `/me` is refetched on `instance.changed`: a feature switched off now leaves open sidebars and route guards at once
  (before: only after a reload).
- Signing out reaches the other tabs of the browser at once (`storage` event), and every `session.revoked` reason
  has its own notice (`sign_out`, `revoked`, `provider_logout` were shown as a generic text).
- A realtime socket still connecting is closed once it opens (Chrome logged "closed before the connection is
  established" as an error when sign-out met a reconnect).
- A question the server refuses leaves the thread at once (it stayed until the chat reloaded; seen on Postgres).
- The thread re-follows a streaming reply only when the reader is at the very bottom: the first events of a smooth
  scroll up were still within 80 px and pinned the view again, so it jumped back down (seen on Postgres).
- A `browser_code` request is answered once even when two streams follow the same run (a send and the page that
  attached the run while the send's stream had no events yet): defensive, a second answer would get
  `409 runs.input_closed` (`BrowserCodeClaimTest`). The Postgres 409 that led here turned out to be the test's: its
  click on "Run" missed the card, the setting was then switched off and the pending question was answered "Don't
  run" automatically. `live.mjs` now clicks the card's own button and waits for the card to close.
- A change to a group made elsewhere no longer wipes unsaved edits in its Details or Permissions panel: the realtime
  `group.changed` reloaded the group and remounted the panel, so the edit was silently gone and the stale-save check
  (GROUP-5, 412 "Someone else changed this group") never got to run. The panel now keeps the version the edits were
  made on until they are saved, discarded or refused; a refused save shows the latest.
- `telemetry/1-dashboard` compared the records page with an API read made after the page loaded; a background task's
  record could land in between (Postgres). It now requires the server's count to be the same before and after the
  load, and then the page to show exactly that.
- Test races: `render.mjs` scrolled to an element the reloaded page (phone screenshots reload it) had not drawn yet;
  `prompts-tools/3-tools` matched any error text instead of waiting for the refused `PATCH` (422) and its message.
- The code settings (Run button, where code runs) reloaded on every `user.changed`, anyone's; deactivating the
  signed-in person then raced a second read against the sign-out (a stray 401). They now reload when the person's
  own `/me` changes.
- An image job's status only moves forward on the images page: the server can publish a job's `queued` after its
  `running` (gap ar-integrate-4), which put a running job back to "waiting" (`images/1-page`, one job at a time).
- `foundation/2-session`: deactivating someone can close their socket before `session.revoked` says why (server
  ordering, gap ar-integrate-3); the page then says the session ended. The test accepts either notice and still
  requires the sign-in attempt to say the account is deactivated.
- Tests that followed old markup or names: `render.mjs` (generated images are in the images feature's viewer),
  `share/2-page.mjs` (hashed entry script), the auth-screens sign-out wait (provider round trip).
- `backend.sh` allows 6000 requests a minute per address in e2e (`ATRIUM_RATE_DEFAULT`, overridable): a test's
  browser and its own API seeding share 127.0.0.1 and `workspace-models/1-models` sat at the 600 default. Measured
  with the new `E2E_REQUESTS=1` histogram (643 requests in that test, no storm).
- `e2e.sh` takes single files (`share/2-page.mjs`); `lib.mjs` gained `s.expectFailure`, the request histogram, and
  the failed resource's URL in console problems.

### 4. Journeys (`e2e/journeys/`)
- `1-team.mjs`, a new team: first admin setup on an empty server, a connection to the model server (check, save),
  model access for everyone, an account added by the admin, sign-up with approval (Bob waits, the admin approves,
  his open page moves on by itself), a group "Research" with a permission the defaults don't give; Ann and Bob chat.
- `2-day.mjs`, a user's day: a question about an attached file (cited, sources panel), web search (a SearXNG-like
  service on a local port; the model searches and cites), a knowledge base question with `#` (cited), a tool that
  needs confirmation (note tool chosen in the composer, Allow, the note is in Notes), Python written by the model
  (asked first, run in the sandbox), read aloud (Kokoro, real model files), dictation (fake speech-to-text, humming
  microphone), sharing with Bob, and Bob continuing the shared chat in his own copy.
- `3-collab.mjs`, collaboration: a note shared with Bea (bell → notification → the note), both typing at once with
  the merge stored, a channel with Bea added and mentioned (live badge and bell), a model asked in the channel replies
  in a thread that Bea sees, Bea reads and clears her notifications.
- `4-planning.mjs`, planning: an event made in the calendar form with a reminder at its start, an automation written
  in the editor with "notify on success" and run now (live run, notification opens its chat), the reminder
  notification opens the event on its day.
- `5-admin-day.mjs`, the admin's day: the leaderboard from blind comparisons, a banner and a feature switch reaching
  another browser live, the audit log, deactivating Dan ends his open session at once, the usage dashboards after the
  first rollup.
- `6-screens.mjs`, the screen sweep (item 5).

### 5. Consistency pass
- The sweep visits 71 screens (every route and tab for an admin, a user's view, and signed out: sign-in, licences,
  a shared chat, 404, "Admins only"): screenshots at 1440×900 and 390×844, axe (serious or critical fails), no
  sideways scroll at 320/390/768/1024/1440, and Tab focus that shows a ring. Found and fixed: low-contrast text
  (`--faint` used for information in voice settings, savebar, edited labels, calendar hours and days, channel times;
  now `--muted`), duplicate landmark names (the settings/admin frame body is now "Settings: Chats"), and the
  calendar's hour grid could not be reached with the keyboard (axe serious; now a labelled, focusable region).
- I looked at every screenshot as contact sheets: one look throughout (tokens, JetBrains Mono, dark teal, page
  heads, cards, empty states, toasts, frames), phones consistent, nothing overflows.

### 6. Licences page
Every build writes the notices into the bundle (`scripts/dist.mjs` → `scripts/licences.mjs`):
`licences/third-party.txt` (texts) and `licences/third-party.json`, which `/licences` now renders (grouped: 44 npm
packages incl. KaTeX, highlight.js, CodeMirror, Yjs, markdown-it, DOMPurify, JetBrains Mono OFL-1.1; 17 Kotlin
libraries; loaded at run time: Pyodide 314.0.7 MPL-2.0 with the MPL text, and the CPython it contains, PSF-2.0). The
Kotlin list comes from the Gradle task `atriumKotlinLicences` (moved into the build from an init script that ran
Gradle inside Gradle). The checked-in copy and `--check` are gone (nothing to drift).

### 7. Bundle
`jsBrowserDistribution` ends with `scripts/dist.mjs`: the entry script becomes `atrium-<hash>.js` (map and licence
comments renamed with it), the 29 stylesheets one `css/atrium-<hash>.css`, `index.html` points at both (the server
caches hashed names for a year and revalidates `index.html`). Lazy chunks: highlight.js, KaTeX (+ its CSS), Yjs,
CodeMirror and its languages (15 chunks, already hashed). Sizes (`build/reports/bundle-sizes.txt`, raw / gzip -9):

| What | Raw | Gzip |
|---|---|---|
| Entry script (every page) | 5086 KiB | 1219 KiB |
| Stylesheet (every page) | 303 KiB | 46 KiB |
| 15 lazy chunks | 1208 KiB | 377 KiB (largest 75 KiB) |
| Fonts and KaTeX assets (132 files; browsers fetch only the subsets they use) | 1655 KiB | 1456 KiB |
| Python sandbox scripts | 8 KiB | 3.5 KiB |
| Total without source maps and Pyodide | 8381 KiB | 3123 KiB |

`release.sh` follows the hashed names; its budgets are now 1.25 MiB gzip for the entry script and 9 MiB for the site
without Pyodide (both met). About a third of the entry script is kotlinx.serialization code for the generated API
models (follow-up).

### 8. Browser code isolation (security finding 4)
- Python runs in a hidden `<iframe sandbox="allow-scripts" srcdoc=…>` (opaque origin: no cookies, no storage, no
  access to the page) that starts a worker from a `blob:`; the worker loads Pyodide as classic scripts from Atrium's
  origin (`scripts/pyodide.sh` derives `pyodide.asm.js` from the ES module, strictly checked) and gets Pyodide's
  binary files through a `MessageChannel` from the page, which fetches only URLs under the Pyodide base, without
  credentials (`Pyodide.assetUrl` refuses `..`, escaped dots and slashes, other origins; unit-tested). Timeouts remove
  the iframe (ends the worker). The same-origin module worker is gone.
- Why not a served sandbox page: atrium-server sends `X-Frame-Options: DENY` on every response, and Chrome applies the
  page's CSP to `srcdoc`, `data:` and `blob:` frames and their workers. Pyodide 314 never calls `eval` at run time
  (verified by instrumenting it), so Atrium's CSP only gained `'wasm-unsafe-eval'` and `worker-src blob:` (no
  `'unsafe-eval'`, no `blob:` scripts; `2-csp.mjs` checks both refusals).
- Before model-written code runs (`browser_code` input requests), the reply shows the code with "Run", "Always for
  this chat", "Don't run" (the model is told the user declined). `core/runs/CodeConsent` holds the questions (the
  chat-thread card answers them; a question the run stops waiting for is dropped). Settings › General "Ask before
  running the model's code" (default on) and the list of "always" chats live in `/me/settings` `client.codeRuns`.
  The admin default needs a server setting (backend gap ar-integrate-1).
- **Proof** (`e2e/message-render/sandbox.mjs`): Python run in the sandbox reports origin `null`; `fetch(/api/v1/me,
  credentials: include)` is blocked; a `no-cors` read is opaque; a `no-cors` `POST /api/v1/notes` reaches nothing
  (no note exists afterwards); `/pyodide/../api/v1/me` through the asset proxy is refused; IndexedDB is unavailable;
  the only iframe is `sandbox="allow-scripts"` without `src`. A harness check also showed the sandbox's requests carry
  no cookie. `live.mjs` covers the question (Run, Always for this chat with no further card, Don't run, the setting).

## Screens and flows (screenshot paths)
- `reports/ar-integrate/screens/` — the sweep: 71 screens × 1440 and 390 (e.g. `chat-thread-*`, `notes-*`,
  `channel-*`, `calendar-*`, `admin-settings-*`, `settings-*`, `workspace-*`, `licences-*`, `auth-*`,
  `shared-chat-*`, `not-found-*`, `user-*`).
- `reports/ar-integrate/journeys/` — `team-*`, `day-*` (incl. `day-code-confirmation-1440.png`,
  `day-tool-confirmation-1440.png`), `collab-*`, `planning-*`, `admin-day-*`.
- `reports/ar-integrate/security/` — `remote-image-*`, `shared-payloads-*`, `forbidden-*`.
- `reports/ar-chat/code-confirmation-1440.png` (message-render's suite writes there).

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- Unit: 517 tests, 0 failures (`./gradlew build`: compile with warnings as errors, ktlint, Karma in Chrome headless,
  production bundle; no webpack warnings). New: `CodeConsentTest` (6), `SandboxAssetTest`, `BrowserCodeClaimTest`, `LicencesTest`, `aJobNeverMovesBackToQueued`,
  `theChatAndSignInPagesAreServedByFeatures`.
- e2e, final build (HEAD `9564b1c`, bundle `atrium-32594ed4.js`, `css/atrium-a4e76e13.css`): every suite, each file on
  a fresh server (`scripts/e2e.sh`, `SKIP_BUILD=1` against a snapshot of that build): 26 suites, 93 files (incl.
  `journeys/` 1–6 and `security/` 1–5), 885 steps, 5 steps skipped as open backend gaps (ar-evaluations-1,
  ar-calendar-1/2/3, ar-automations-1).

  | Pass | Database | Result |
  |---|---|---|
  | 1 | SQLite | 93/93 files, 885/885 steps, 0 problems (64.5 min) |
  | 2 | SQLite | 93/93 files, 885/885 steps, 0 problems (65.2 min) |
  | 3 | SQLite | 93/93 files, 885/885 steps, 0 problems (65.9 min) |
  | 4 | Postgres 17.11 (`scripts/pg-fresh.sh`, an empty database per file) | 93/93 files, 885/885 steps, 0 problems (68.3 min) |

  The Postgres pass ran with `ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22618)"` and
  `ATRIUM_DB_RESET="scripts/pg-fresh.sh 22618"`; a server started the same way reports `features.database_export:
  false`, which atrium-server reports only on Postgres. The item 8 admin default is the only part not done; it waits
  on the server (ar-integrate-1).

  Earlier full passes on the builds before (three of the app fixes above came out of them, each a rare race):
  `atrium-439d4054.js` SQLite 93/93 and Postgres 92/93 (`render.mjs` scroll race, test); a second SQLite pass found
  GROUP-5 (unsaved group edits wiped), `live.mjs` (a missed click) and `3-tools.mjs` (loose wait); `atrium-7fadd4a6.js`
  found the code-settings reload racing a deactivation; `atrium-f7513f8c.js` SQLite 93/93 and 92/93 (`images/1-page`,
  out-of-order job events). Each fix was then repeated on its own (3–5 runs) before the final passes.

## Shared-file edits
Everything in the repo is this task's; the notable shared changes: `app/` (Feature, Registry, Seams, Boot, Palette,
App, Builtins, Frames, LicencesPage, SidebarSlots), `core/conversation/Views.kt`, `core/session/Auth.kt`,
`core/realtime/Realtime.kt`, `core/runs/` (`CodeConsent.kt`, `RunStream.kt`), `core/js/Fetch.kt`, `index.html` and
`scripts/security-headers.env` (CSP), `css/seams.css`, `css/pages.css`, `build.gradle.kts` (two Gradle tasks),
`scripts/` (`backend.sh`, `e2e.sh`, `check.sh`, `check-retired.sh`, `dist.mjs`, `licences.mjs`, `pyodide.sh`,
`release.sh`; `licences.init.gradle.kts` removed), `e2e/lib.mjs`, and feature files: messagerender (Pyodide, CodeRuns,
the sandbox scripts, CSS, the code settings' reload), chatthread (code card, refused send, scroll), settingsaccount
(General, About), adminusersgroups (`GroupDetail.kt`: unsaved edits kept), images (`ImagesLogic.kt`: status order),
authscreens test util, calendar (hour grid), memories-voice/admin-settings/chat-thread/channels/calendar CSS
(contrast), several feature e2e files (re-enabled gaps, follow-ups above).

## Backend gaps (see reports/backend-gaps/)
`reports/backend-gaps/ar-integrate.md`: re-check of every earlier gap (8 fixed, 5 open: ar-evaluations-1,
ar-calendar-1/2/3, ar-automations-1) and four new ones: ar-integrate-1 (no admin default for "ask before running the
model's code": `client` is not defaultable; proposal: a typed `UserSettings.browserCodeConfirm`), ar-integrate-2 (the
server's built-in `DEFAULT_CSP` is Atrium's previous policy; Python fails without `ATRIUM_CSP` from
`security-headers.env`), ar-integrate-3 (deactivation can close the socket with 4401 before `session.revoked`
`{reason: deactivated}` is sent, so the page can't say why), ar-integrate-4 (an image job's `queued` event can follow
its `running` event).

## Follow-ups
- Entry script 1.22 MiB gzip: about a third is kotlinx.serialization for the generated models; trimming unused models
  from the generator or splitting admin screens into lazy modules would help.
- When the server gets the code-run setting (ar-integrate-1), move `client.codeRuns.policy` to it and offer the admin
  default in Settings › Interface.
- Not covered end to end: a model's reply carrying a live XSS payload (the mock LLM has no echo model; stored payloads
  in every rendering path are covered); personal webhooks' test delivery (no local receiver allowed).
- `automations/3-people` once timed out after Save during the run the crash interrupted (23:44, two passes in
  parallel, empty server log). It passed in all 12 full or partial passes since; the step now prints the editor's errors if it
  happens again.

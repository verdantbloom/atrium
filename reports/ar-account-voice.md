# ar-account-voice
Status: done

The sign-in screens, account settings, memories and voice now run on **Atrium API v1** only (the generated client,
`Auth`, `MySettings`, `ModelCatalog`, `Realtime`, the conversation seams). All three features declare
`usesServerApi = true`, so the shell mounts them instead of its stand-ins. Every flow is tested end to end against
the real atrium-server, including real Kokoro speech, a fake LDAP directory, a fake OpenID Connect provider and a fake
transcription service. One server gap is written down; its one step is skipped.

## Implemented

**auth-screens** (`features/authscreens`, features/auth.md)
- `/auth` built from `GET /auth/methods` (`AuthOptions`, pure):
  - first-run setup of the admin (name, email, password asked twice);
  - email and password sign-in;
  - sign-up when the admin opens it (`/auth?mode=signup`, the password asked twice when `signupPasswordConfirmation`);
  - LDAP under the admin's label, as keyboard tabs "Email | <label>"; the choice is remembered, and LDAP alone shows
    only its form;
  - single sign-on buttons sorted by label, with `returnTo` kept;
  - "Continue" behind an authenticating proxy, waiting after a sign-out (rule 11);
  - auto-redirect to the only provider, except right after a sign-out or an error;
  - "Sign-in is turned off" when nothing is on.
- Every problem code in words: invalid credentials, lockout (`Retry-After` shown as seconds or minutes), deactivated,
  taken email, sign-ups closed, LDAP without email or taken, trusted header missing, field errors. All
  `/auth?error=oauth.*` codes are explained.
- The waiting screen (`pendingScreen` seam): the admin's `pendingTitle` and `pendingMessage` (line breaks kept), the
  admin contact, a check every 15 s plus "Check now", and sign-out. Approval opens Atrium by itself.
- Removed: the old banner strip (the shell draws banners now), the token-cookie OAuth landing, and the old tab-sync
  (the cookie session plus `session.revoked` handle it).

**settings-account** (`features/settingsaccount`)
- Account tab:
  - Profile: name (trimmed; read-only for SCIM-managed accounts), picture (cropped to a square in the browser, then
    `PUT /me/avatar`; remove with `DELETE`), language (`locale` on `/me`), and the email, role, account source and
    groups.
  - Password (only with `canChangePassword`): field-level errors for `auth.wrong_password` and `same_as_current`.
  - Sessions: device, address, sign-in method and provider, last active, signed in. This device is listed first;
    scripts are tagged. End one session, or "Sign out other sessions" with the count. The list follows
    `session.revoked`.
  - API keys: the list shows name, `atk_…` hint, created, last used, expiry and allowed paths. Create takes a name,
    an expiry (7, 30, 90 or 365 days, or never) and allowed paths, checked before sending. The secret is shown once,
    with Copy, and survives the dialog turning into the `/settings` page on narrow windows. Replace (rotate) and
    delete are there. When the feature or `features.api_keys` is off, a notice explains it.
- General: default model (`defaultModelIds`; an empty new chat switches at once), Send with Enter, notification sound
  (a chime on `run.finished` while the tab is hidden). Read-only with a notice without `settings.interface`.
- System prompt (needs `chat.controls` and `chat.system_prompt`): save, and clear back to null.
- Chats:
  - export (`GET /chats/export` → the server's `.jsonl` file);
  - import (Atrium, history-map or ChatGPT files; the server detects the format; created and failed counts, or "in
    the background" for a 202);
  - archive all and delete all, with counts from `/chats/stats`;
  - each action disabled with the reason when its permission is missing.
- About: Atrium, server and API versions from `/instance` (and the instance name when it isn't "Atrium"), plus the
  licences.

**memories-voice** (`features/memoriesvoice`, features/memories.md, features/audio.md)
- Personalisation:
  - "Use memories in chats" (`memoriesEnabled`).
  - The list, filtered on the server: search `q` (two letters at least, debounced), kind, saved by, group (with the
    parent groups and their counts), newest or recently edited. It pages and shows counts per kind.
  - Add and edit (content up to 2000 characters, kind, group; tidied and checked like the server), delete, and delete
    all with the count.
  - Memories saved by a model show the model and a link to the chat. Index status is shown while pending or failed.
  - "Try a message" (`POST /memories/query`) shows each memory and how it was matched.
  - Live: `memory.changed`, `memories.cleared`, and a reload after reconnect. 403s turn into notices.
- Read aloud (reply-action seam):
  - The reply's text parts are cleaned of Markdown and cut by the server's `splitOn` and `maxCharsPerPiece`.
  - With streaming playback (default) each piece is `POST /audio/speech` as WAV, parsed as it arrives and played
    through Web Audio. The next request starts as soon as the previous piece has arrived. Volume uses a gain node,
    the output device `AudioContext.setSinkId`.
  - Without streaming, whole pieces play in an `<audio>` element (with `setSinkId`) while the next one is prefetched.
  - With `mode: browser` (or a `409 audio.engine_is_browser`) the browser's own speech synthesis reads, with the
    user's voice, speed and volume.
  - Pause, resume and stop. A custom model's voice and speed are used unless `useModelVoices` is off. The fast start
    flag is sent. Sound cues (soft, bright or minimal, synthesised, with their own volume) play at start and stop.
  - Every speech problem code is explained (daily limit, rate limit, voice unavailable, engine unavailable, busy).
- A "Reading aloud" control in the top bar while anything is being read: pause, resume, stop.
- Read the selection (default Alt+Shift+R) and stop (Alt+Shift+S). Both are the user's own keys, matched by physical
  key so macOS Alt works. "Read new replies aloud" reads each reply in the open chat as it finishes.
- Reading history on this device only: localStorage per user, within `history.limit` and `retention`; "Read again",
  remove, clear.
- Settings › Voice:
  - voices grouped by language (unavailable languages marked), each with a preview;
  - the server default; pronunciation language;
  - speed presets from `/audio/config` and a 0.05-step slider;
  - volume; output device (where supported); fast start; play while it arrives; auto-read; model voices; sound cues
    (theme, volume, "Hear it");
  - shortcut recorders (Backspace restores the default);
  - history limit and retention;
  - a voice blend editor (up to `maxBlendVoices`, weights normalised to exactly 1, preview, use, drop);
  - dictation settings: toggle or push-to-talk, language, model when more than one is offered, words to expect,
    send after dictation.
  - The browser's own voices are listed in browser mode.
- Dictation (draft-extension seam, Trailing slot):
  - Toggle mode: level meter, clock, Escape or Cancel, "Done, transcribe". Push-to-talk works with pointer, Space or
    Enter; a short tap is ignored.
  - Records in a type the server accepts (`stt.mediaTypes`) and stops at `maxRecordingSeconds`. The size is checked
    against `maxFileBytes`.
  - Sends language, model and prompt. The text joins the draft; with "send after dictation" it is sent through the
    new `send` hook (falling back to the form for composers without it).
  - Problems are explained: too long, unreadable, upstream failure, model not allowed.

## Screens and flows (screenshot paths)

All in `reports/ar-account-voice/`, each at `-1440.png` and `-390.png`:
- Sign-in: `sign-in`, `sign-in-error`, `sign-up`, `pending`, `setup`, `sign-in-ldap`, `sign-in-sso`,
  `sign-in-sso-error`, `sign-in-proxy`, `sign-in-off`.
- Settings: `settings-account`, `settings-sessions`, `settings-api-key-secret`, `settings-general`, `settings-prompt`,
  `settings-chats`, `settings-about`, `settings-restricted`.
- Memories and voice: `memories`, `memories-denied`, `voice-settings`, `voice-blend`, `voice-dictation`,
  `read-aloud-playing`, `now-reading`, `dictation-recording`.

I looked at them: design tokens, JetBrains Mono, dark teal accent; dialogs become the `/settings` page at 390 px; no
sideways overflow. `noSidewaysScroll` (320–1440 px) runs on sign-in, sign-up, pending, setup, LDAP, SSO, proxy,
account, general, memories, voice and the composer while dictating. Axe runs on every screen above with no serious
or critical violations. Everything works by keyboard: the method tabs use arrow keys, voices are native radios, the
shortcut fields record keys, push-to-talk works with Space.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, 464 unit tests in Chrome headless, production bundle).
- Unit tests in my packages: **36**.
  - `AuthOptionsTest` 10: methods → options (setup, sign-up needs password, providers sorted, auto-redirect, LDAP
    tabs, "turned off"), error texts, OAuth codes, safe redirects, password rules (code points).
  - `AccountRulesTest` 7: password rules and server field errors, allowed paths, expiry, sessions order and labels,
    square crop, nested `clear` encoding.
  - `VoiceLogicTest` 14: settings defaults from a recorded `/me/settings`, speeds, model-voice precedence, blend
    normalisation and validation (AUDIO-22), grouping by language, key combos, history prune and retention,
    Markdown cleaning, `sentences` / `paragraphs` / `none` splitting, the streaming WAV header (`0xFFFFFFFF` sizes,
    extra chunks), PCM decoding, recording types, cue shapes.
  - `MemoriesTest` 5: filters, group tidy and checks, content length, group options with parents, model source.
- E2E: 12 files against the real atrium-server; each file starts on a fresh database (`scripts/e2e.sh`).
  - `auth-screens` (5 files, 36 steps): 1-password, 2-setup (an empty server on the same port), 3-ldap (fake directory
    on port+3), 4-oidc (fake provider on port+2, server restarted to read its discovery; one step skipped as
    BACKEND-GAP ar-account-voice-1), 5-trusted-header.
  - `settings-account` (3 files, 28 steps): 1-account, 2-preferences, 3-restricted.
  - `memories-voice` (4 files, 41 steps): 1-memories (including a memory saved by `mock-tools` through
    `builtin:memory_save`), 2-read-aloud and 3-voice-settings (real Kokoro fp32 model files), 4-dictation (fake STT
    service on port+2, a humming microphone in the page, the browser's real MediaRecorder).
  - Criteria covered by name: AUTH-1, 3, 4, 6, 8, 10, 15, 16, 19, 21, 22, 25, 26, 28, 29, 30, 31, 34, 35, 36, 38/39,
    42, 47, 48, 50; USER-7, 17; MEM-1, 2, 4, 7, 9, 10, 11, 12, 13, 15, 19, 20, 23; AUDIO-2 (client), 5, 8, 15, 18,
    19, 21, 22, 23.
  - SQLite, `scripts/e2e.sh 22450 auth-screens settings-account memories-voice 3` on the final build: **3/3 runs
    passed**. Every file had 0 problems (36 of 36 file runs); the only skip is the BACKEND-GAP step. After that,
    `1-memories.mjs` got a test-only change (it waits for the editor to close between saves) and passed 3/3 again on
    SQLite.
  - Postgres 17 (`ATRIUM_DATABASE_URL` from `scripts/pg-fresh.sh 22459`, `ATRIUM_DB_RESET` per file; the setup test
    empties it too), with the final files: **1/1 run passed**, all 12 files, 0 problems. `1-memories.mjs` also passed
    3/3 there.
  - Foundation suite on SQLite (`scripts/e2e.sh 22450 foundation`), final build, with my features mounted: passed
    (1-shell 15/15, 2-session 6/6, 3-realtime 6/6, 4-runs 6/6).
  - What earlier runs found, and what fixed it:
    - Postgres `jsonb` returns the blend items' keys in another order; the test compared JSON text and now compares
      the values (the app was right).
    - On the slower Postgres path a click came while the memory editor was still saving; test timing, now waited
      for.
    - A real, intermittent page error, "Cannot resume a closed AudioContext" when Stop raced a resume. Fixed: every
      context suspend, resume and close, and `<audio>.play()`, is state-guarded and swallows the rejection.

## Shared-file edits

- `core/conversation/Views.kt`:
  - **Bug fix:** `DefaultComposerView.renderSlot` was a local function, so every extension rendered into the
    component's outer builder, outside the `<form>` and before the composer. It is now an extension of the builder it
    is called in.
  - New optional `DraftExtensionProps.send` ("send the draft now"), filled by the default composer. The composer
    feature should pass it too.
- `core/session/MySettings.kt`: `load()` keeps a newer version. A refetch triggered by `user.settings_changed` could
  answer after a newer `PATCH` and put old settings back.
- `core/server/Http.kt`: `clear` accepts dotted paths (`voice.blend` → `{"voice":{"blend":null}}`), needed to reset
  nested settings in a merge patch. Top-level names work as before.
- `core/server/Responses.kt`: `BinaryResponse.body` (the `ReadableStream`) and `close()`, for audio played while it
  streams.
- `app/pages/ChatPage.kt` and `css/seams.css`: the stand-in chat page renders `Seams.replyActions` under finished
  replies (the seam's contract; chat-thread replaces the page).
- `e2e/lib.mjs`: `s.expectAbort(pathRe, method)` declares requests the app cuts off on purpose (a streamed
  `POST /audio/speech` that Stop ends; AUDIO-33 wants the server to see the disconnect).
- `CONVENTIONS.md` §8: two lines on `DraftExtensionProps.send`, and on rendering extensions inside the form.
- `e2e/foundation/1-shell.mjs`: one assertion accepts `/settings/<tab>` after sign-in. The shell's settings frame
  opens its first tab as soon as any feature registers one. To keep the rest of foundation green without edits,
  `/auth` keeps the stand-in's heading "Sign in to Atrium" and the hooks `#email`, `#password`, `auth-submit`, and
  the waiting screen carries `data-testid="pending"`.

## Backend gaps (see reports/backend-gaps/)

- **ar-account-voice-1:** sessions made by single sign-on (and LDAP) are stored as password sessions
  (`method: password`, `provider: null`, `tokenDelivery: body`), so `/me` says `authMethod: password` and sign-out
  returns no `idpLogoutUrl` (AUTH-45). Cause: auth-federation's `StubSessionBridge`. `e2e/auth-screens/4-oidc.mjs`
  step "AUTH-45 …" is marked `// BACKEND-GAP ar-account-voice-1` and skipped.

## Follow-ups

- The read-aloud and voice-settings e2e use the Kokoro fp32 model and voices files from
  `/mnt/nebula/excal/hf-up/kokoro` (their hashes match the server's pins). Set `ATRIUM_KOKORO_DIR` elsewhere; without
  them those two files fail (`503 audio.engine_unavailable`). An int8 copy in the server image would be faster.
- Under load, page GETs (`/me/settings`, `/chats`) sometimes waited about 15 s without an answer right after an API
  change of the same user's settings or a run. They recovered and the steps passed. It looks like server-side
  contention (SQLite `busy_timeout` 10 s); worth a look in the server.
- `chatSort` and the free-form `client` settings belong to the sidebar and the shell; not exposed here.
- The interface language offers English only (Atrium has no translations yet); `locale` is stored.
- Choosing an output device can't be exercised headless (only "System default" exists). Changing a custom model's own
  voice belongs to workspace-models; this feature only reads `Model.voice`.
- The pending screen relies on polling plus `user.changed`; the core may not open the socket for pending accounts.
- ~~The composer feature should pass `DraftExtensionProps.send`~~: done in the merge with main (see below).

## Merge resolution

`git merge main` at `e32e36d` (ar-chat, ar-sidebar-share, ar-workspace, ar-notes and ar-admin merged since this branch
started). An earlier attempt had merged `ece5b34` and was left uncommitted; it was redone against the current `main`
with the same resolutions.

### Conflicted files
- `e2e/foundation/1-shell.mjs`: both sides changed the assertion after sign-in (this branch: `/settings/account`;
  main: `/settings/shared`). Kept one assertion that accepts either, `/^\/settings(\/[\w-]+)?$/`, and a comment naming
  both. The shell opens the first settings tab any feature registers.
- `reports/ar-core/*.png` (12 binary conflicts: banners, chat, chat-after-restart, devkit, pending, settings,
  shell-collapsed, sign-in-error): took main's, since this is ar-core's report folder. Also removed three
  `reports/ar-core/FAIL-*.png` failure captures this branch had committed there by mistake.

### Changes without a textual conflict
- `features/composer/Composer.kt` (ar-chat's composer, shared-file edit): passes `DraftExtensionProps.send` to the
  extensions, as this branch's default composer does. `sendNow()` reads the draft when called and applies the
  Send button's checks (not streaming, not disabled, sendable, no attachment still being read). This makes
  "Send after dictation" use the real composer instead of the form fallback. Dictation e2e passes on it.
- `e2e/memories-voice/2-read-aloud.mjs`: reads the reply text through main's `message-render` hook. The stand-in
  page's `message-text` no longer exists, because chat-thread's `MessageRow` replaces it. It renders
  `Seams.replyActions`, so read aloud sits in the real reply action row.
- `e2e/auth-screens/4-oidc.env`: the discovery URL is now `$((PORT + 2))`. It was hard-coded to `22452` from an earlier
  port range, so the test failed on any other port. This bug was already on the branch; the new port range exposed it.
- `e2e/lib.mjs` (shared): a write that has already been answered **204** and that Chrome then reports as cancelled is no
  longer a failure. Main's composer e2e passed 2/2 on main's own build but failed in 4 of 5 runs after the merge,
  with `request failed (net::ERR_ABORTED): POST /api/v1/chats/{id}/read`. Findings:
  - Bisecting by feature isolated the cause to this branch's dictation button in the composer. Without it, 3/3 pass.
    Without the read-aloud action, it still fails.
  - CDP shows the failing request is SidebarStore's `markOpenChatRead`, which runs at the same moment as
    ThreadStore's. It got its 204 and was then reported `canceled: true`.
  - No JavaScript `AbortController.abort()` ran for it (checked by wrapping `fetch` and `abort`).
  - Chrome's own net log shows every `/read` completed without a network error.
  - So the server applied the write and nothing was lost. The extra component only shifts timing.
  - Every other aborted write is still a problem.
  - With this rule, composer passed 3/3, and so did every suite below.
- Duplicate helpers: none. Main did not touch `Http.kt`, `Responses.kt`, `MySettings.kt` or the `e2e/lib.mjs` helpers
  this branch added, and it added no helper doing the same thing.
- `CONVENTIONS.md`, `core/conversation/Views.kt`, `app/pages/ChatPage.kt`, `css/seams.css`: merged cleanly.
  `ChatPage.kt` is now only the stand-in for builds without chat-thread.

### Checks after the merge
- `./gradlew build`: clean (ktlint, no Kotlin warnings), **412 unit tests** green, production bundle built.
- E2E on SQLite, every file on a fresh backend (`scripts/e2e.sh 22500 …`, Pyodide fetched into `.tools/` by
  `scripts/pyodide.sh fetch` for message-render/live): **51/51 files passed**. Suites: foundation, auth-screens,
  memories-voice, settings-account, chat-thread, composer, message-render, sidebar, share, notes, admin-users-groups,
  admin-connections-models, admin-settings.
- E2E on Postgres (same suites, `scripts/pg-fresh.sh 22508`, an emptied database per file): **50/51 files passed**.
  `sidebar/1-chats.mjs` failed once (clicking "Archived" did not reach `/archived` in time). Re-run on Postgres it
  passed **3/3**, and it passed in both SQLite passes. This branch does not touch the sidebar.
- Not counted: `skills`, `prompts-tools` and `knowledge` also fail on `main` itself. Their e2e still calls the retired
  API (`/api/v1/auths/…`, `/api/v1/users/search`). `skills/1-skills.mjs` imports `./helpers.js`, which stayed in
  `prompts-tools/`. Those features have not been re-pointed by any task yet.
- Screenshots of other tasks' folders that the runs overwrote were restored to the merged versions. This report's
  own screenshots were re-shot on the merged build (read aloud in chat-thread's action row, dictation inside the real
  composer) and checked at 1440 and 390.
- Follow-up for the server: atrium-server crashed twice with SIGSEGV in `libonnxruntime.so` under
  `KokoroModel.synthesize` (thread `kokoro-worker-1`). Once was in the interrupted earlier attempt. The other was in
  this session's first pass, 75.6 s into the server's life, which is the very end of the 77 s
  `memories-voice/2-read-aloud` file. That file had just failed (since fixed) while an auto-read synthesis was running,
  so the server was stopped mid-synthesis. This points to a shutdown race: the ONNX session is closed under a
  running worker. No test result depends on it (later runs of that file passed), so it is not filed as a backend
  gap. The `hs_err` logs are kept outside the repo.

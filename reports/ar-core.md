# ar-core
Status: done

Atrium's core and shell now run on **Atrium API v1** (atrium-server). The old client stays in the tree, untouched
except where the task required it (socket.io removed), so every feature still compiles; the shell mounts only
features that declare `usesServerApi = true` and stands in for the rest with its own sign-in and chat pages.

## Implemented

**API client (`atrium.core.server`)**
- `scripts/gen-api.mjs` generates the client from `scripts/api/openapi.yaml` (the vendored copy of atrium-server's
  `spec/openapi.yaml`; `--update` re-copies, `--check` fails when stale): **431 operations** (one function each,
  named by `operationId`, grouped as `Server.<tag>`), **759 types** (data classes, value-class enums that keep unknown
  values, sealed interfaces with an `…Unknown` variant for discriminated `oneOf`s), 53 typealiases. `CursorPage<T>` /
  `ItemList<T>` on list schemas. Generated code is excluded from ktlint (`.editorconfig`) but compiled with warnings
  as errors. The unit test `OperationCoverageTest` checks every spec operation has a function with the same method
  and path (the index of function references lives in the tests, so production dead-code elimination keeps only what
  is used).
- Hand-written runtime: `Http` (fetch, cookie session, `Origin` for CSRF, abort on coroutine cancellation; uploads
  with progress through XHR), `ApiProblem` (RFC 9457 problems with `code`, field errors, extensions, `Retry-After`;
  network / unreadable-response codes), request encoding (unset optional fields omitted, required nulls sent, `clear`
  for merge-patch nulls, discriminators always sent), `Idempotency-Key` by default on every operation that takes it,
  `If-Match` as `ifMatch: Int?`, `Paging.all` and the `Pager` store, `SseParser` / `SseResponse`, `BinaryResponse`
  plus `…Url()` builders, `OkOrAccepted` for 200/202 operations, `Ids.uuid7()`.

**Session (`atrium.core.session`)**: `Auth` (boot: `GET /instance`, `/auth/methods`, `/me`; sign-in by password,
LDAP, trusted header, sign-up, first-run setup, sign-out (current / everywhere, provider sign-out URL); `can(key)`,
`feature(name)`; ends the session with a notice on 401 `session_expired`/`unauthenticated`, `account_deactivated`,
`session.revoked` for this session, realtime close 4401; refreshes on `user.changed`, `instance.changed`),
`MySettings` (`/me/settings`, live), `ModelCatalog` (all model pages, live on `models.changed`).

**Realtime (`atrium.core.realtime`)**: one browser WebSocket (`atrium.v1`), `ready` handling, reference-counted
topic subscriptions re-sent after reconnects, typed event catalogue (`RealtimeEvents`, every event of realtime.md §6
with lenient payloads), `runEvents(chatId)` (RunEvents relayed on `chat:`), `publish`, ping heartbeat with dead
connection detection, close-code handling (4401 → session check, 4403/4400/1009 stop, others reconnect),
backoff 1 s → 30 s ±30 %, reset after 60 s, status `Connecting` / `Connected` / `Offline` (after 3 failures),
`onReconnect`, `onTopicEnded`, bfcache handling. `socket.io-client` is removed from the build; the old `Socket` object
is an inert shim so unmigrated features compile.

**Run stream (`atrium.core.runs`)**: `RunReducer` (pure; streaming.md §3.3 part rules, `message.completed` /
`run.snapshot` replace state, seq de-duplication, tool-call argument drafts, inputs, warnings, title/tags),
`RunStream` (SSE over fetch; resume with `Last-Event-ID` with backoff; stop; input answers; automatic `browser_code`
answers through `Runs.browserCodeRunner`), `Runs.send / regenerate / continueReply / temporary / attach` (late join
from `GET /runs/{id}` then resume), `Runs.active`. Unit-tested against streams recorded from the real server
(`scripts/capture-streams.mjs`: plain, reasoning, tool call, two models, regenerate, stop, resume after seq 5,
run snapshot) and recorded realtime frames and JSON answers.

**Conversation seams (`atrium.core.conversation`)**, so the chat tasks can work in parallel on the new models:
`ConversationStore` + `DefaultConversationStore` (thread, send with a client-chosen UUIDv7 user message, stop,
regenerate, edit and resend, version switching, runs from other tabs via `run.started` and `chat:<id>`, temporary
chats, reload on reconnect), `DraftController` (text, uploads with progress, attachments, `ChatFeatures`, tools),
`MessageView`, `ComposerView`, `DraftExtension`, `ReplyAction`, `ReplyImagesView`, with working defaults.

**Shell (`atrium.app`)**: boot on `Auth`; router guards (`Access`, plus route `feature` → 404 and `permission` →
"Not allowed"); `Feature.usesServerApi` (the shell mounts only migrated features) and new members (`onSignedIn(me)`,
`onSignedOut`, the conversation seams, `feature` / `permission` / `show` on entries, tabs and commands; legacy members
kept and documented); stand-in routes `/auth` (sign-in, setup, LDAP, SSO buttons, trusted header) and `/`, `/c/:id`
(chat on the seams); banners from `GET /banners`, live on `banners.changed`, dismissals per edit; user menu and
command palette on `Me`; status bar from the realtime state and the server/API versions; pending screen with the
admin's notice, `/me` polling and `user.changed`; default chats list on `GET /chats`, live on `chat.*` events.

**Scripts**: `backend.sh <port> [run|start|restart|stop|status]` (atrium-server + `owc mock-llm` on port+1; fresh
SQLite or `ATRIUM_DATABASE_URL` reset by `ATRIUM_DB_RESET`; admin through `POST /auth/setup`; connection "Mock LLM"
through `POST /connections`; admin token for scripts; test rate limits), `e2e.sh <port> [suite...] [runs]` (fresh
server per file, per-file `.env`), `pg-fresh.sh <port> [stop]` (the server's `pg-local.sh`, homed in this repo,
binaries from the Gradle cache), `gen-api.mjs`, `capture-streams.mjs`; `check.sh`, `release.sh` and
`security-headers.env` moved to atrium-server (`ATRIUM_CSP`, `ATRIUM_FRONTEND_DIR`).

**E2E library (`e2e/lib.mjs`)**: problem guards for the new transports (event streams don't block `idle`; realtime
frames recorded in `s.frames`, `error` frames are problems unless `s.expectRealtimeError`; reconnect noise only with
`s.expectReconnects`), `seeder()` (users, groups, model access, settings, banners, chats with finished replies, runs,
projects, knowledge bases, prompts, notes, memories, files; everything through the API, with token refresh),
`apiToken` / `api` on `/api/v1`, `retype`, `s.newPage()` (second tab), `restartServer`.

**Docs**: `CONVENTIONS.md` (rewritten for the new core: client, errors, pagination, session, realtime, runs, seams,
testing, what not to touch, legacy), `RUNNING.md`, `README.md`.

## Screens and flows (screenshot paths)

All in `reports/ar-core/`, at 1440×900 (`-1440`) and 390×844 (`-390`):
`sign-in`, `licences`, `shell-empty`, `not-found`, `banners`, `devkit`, `settings`, `admin`, `session-ended`,
`pending`, `chat-after-restart`, `chat`; also `sign-in-error-1440.png`, `shell-collapsed-1440.png`,
`drawer-390.png`. Looked at: design tokens, JetBrains Mono, dark teal accent; no sideways overflow from 320 to 1440 px
(`noSidewaysScroll` on sign-in, shell, dev kit, chat).

Flows covered by `e2e/foundation/`:
1. `1-shell.mjs`: signed-out boot → `/auth`; public licences page; deep link kept through sign-in; wrong password
   problem; sign-in lands on the deep link with the realtime connection up; empty chat page; user without the admin
   item; `/admin` refused for users, 404 page; non-existent chat ("Chat unavailable", topic refused); banners (shown,
   a new one arrives live, closing sticks across reloads, deletion live); command palette; sidebar rail; phone
   drawer; dev kit with every bundled library; sign-out (server session gone); admin frames.
2. `2-session.mjs`: "sign out everywhere" from another device ends the page within ~0.4 s (`session.revoked`); a 401
   on a request returns to sign-in; deactivation signs out and blocks sign-in; a pending account waits and gets in
   live when approved; sign-out in one tab signs out the other.
3. `3-realtime.mjs`: `ready` with `user:`/`instance` (no `admin` for users); a rename on another device updates the
   sidebar (~1 s); opening a chat subscribes `chat:<id>`; a run started on another device streams into the open chat
   and ends equal to the stored reply; another user's chat topic refused with `not_found`; **server restart** (1012):
   status leaves Connected, one new `ready`, `chat:` subscribed again, events flow, no duplicates.
4. `4-runs.mjs` (slower mock): send streams over SSE in the send response (text grows, then equals the stored reply);
   generated title reaches the sidebar; stop → `cancelled` with the partial text kept; reload mid-stream → late join
   (`GET /runs/{id}`) + resume (`GET /runs/{id}/events`) to completion; a second tab follows the reply live.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (compile with warnings as errors, ktlint, unit tests, production bundle).
- Unit tests: **491** in total, all passing; new for this task: `core.server` 23 (operation coverage, query and path
  encoding, body encoding rules, problems, decoding of real server answers, unknown enums and variants, UUIDv7, SSE
  parsing, paging, drafts), `core.runs` 14 (recorded streams), `core.realtime` 5 (recorded frames), `core.session` 7
  (auth store, conversation merge, banners), `app` 16 (route guards, fallbacks, registry contract, existing tests).
- `node scripts/gen-api.mjs --check`, `node scripts/licences.mjs --check`, `scripts/check.sh`: ok.
- E2E SQLite (`scripts/e2e.sh 22410 foundation 3`): **3/3 runs passed**, every file 0 problems (per run: 1-shell 15/15 steps, 2-session 6/6, 3-realtime 6/6, 4-runs 6/6 with the confirmation step skipped as ar-core-1; ~2 min per run).
- E2E Postgres (`ATRIUM_DATABASE_URL=… ATRIUM_DB_RESET="scripts/pg-fresh.sh 22412" scripts/e2e.sh 22410 foundation`):
  **1/1 run passed** (Postgres 17 via `pg-fresh.sh`, an emptied database per file), same counts, 0 problems.
- Axe: no serious or critical violations on any checked screen.
- Retired API: `grep -rnE "/api/v1/auths|/api/chat|/ws/socket|socket\.io|/api/config|profile_image_url|user-join|events:channel|ydoc:|chat:completion|WEBUI_|owui|FRONTEND_BUILD_DIR"`
  over `app/`, `core/{server,session,realtime,runs,conversation}`, `core/js/Net.kt`, `scripts/`, `e2e/lib.mjs`,
  `e2e/foundation/`, the build files and the three docs finds nothing. The legacy packages (`core/api`, `auth`,
  `config`, `settings`, `socket`, `streaming`, `chat`, `seams` models) still contain the old client by design (task
  step 5); the integration task deletes them.

## Shared-file edits

- `src/jsMain/resources/css/shell.css`: banner styles (`shell-banner*`; the banners moved from auth-screens to the shell).
- `src/jsMain/resources/css/seams.css`: default conversation view styles (`seam-msg-user`, `seam-msg-meta`, `seam-input`).
- `kotlin-js-store/yarn.lock`: regenerated after removing `socket.io-client`.
- `src/jsMain/resources/licences/third-party.txt`: regenerated (socket.io packages gone).
- `webpack.config.d/atrium.js`: dev-server proxy paths for API v1 (`/api` with WebSocket, `/health`, `/.well-known`).
- `.editorconfig`: ktlint off for `core/server/generated/` and the generated test list; `.gitignore`: `.tools/`.
- `e2e/package.json` / `package-lock.json`: `yaml` 2.9.1 (for the generator).
- Old client, minimal: `core/socket/Socket.kt` is an inert shim (socket.io removed); `core/js/SocketIo.kt` deleted;
  `core/seams/Sidebar.kt` default chats panel on API v1; `core/format/Format.kt` `epochSeconds(iso)`;
  `core/js/Yjs.kt` `yjsRoundTrip`.
- `app/pages/LicencesPage.kt`: the server entry is atrium-server; the old server's origin notice is gone and
  `scripts/check.sh` now allows that name nowhere.

## Backend gaps (see reports/backend-gaps/)

- **ar-core-1**: tools that need confirmation (`builtin:note_create`) run without `input.requested` /
  `pending_approval` (streaming.md §6.3, §6.4, §7; RUN-22). The e2e step "a tool that needs confirmation waits for
  Allow" in `e2e/foundation/4-runs.mjs` is marked `// BACKEND-GAP ar-core-1` and skipped.

## Follow-ups

- Feature tasks: move each feature onto the new core and set `usesServerApi = true`; the shell's stand-ins then step
  aside. `auth-screens` should keep the `#email` / `#password` / `auth-submit` hooks `e2e/lib.mjs` uses.
- Integration: delete the legacy packages and the legacy members of `Feature` / `Registry` / `Seams`, `Legacy.kt`,
  the `SessionStatus` overload of `decideScreen` (still used by `security/SecurityTest.kt`), and `usesServerApi`;
  update `docs/` (ADMIN, DEVELOPING, USER-GUIDE still describe the old server).
- The bundle grew from 2.73 to 3.37 MiB (837 KiB gzip, under the 1 MiB budget) while both clients ship; it shrinks
  when the old client goes.
- A shared access editor on `AccessControl` would save the workspace tasks duplicate work (each has a local one).
- atrium-server sends no `Permissions-Policy` / `Cross-Origin-Opener-Policy`: documented for the proxy (RUNNING.md).

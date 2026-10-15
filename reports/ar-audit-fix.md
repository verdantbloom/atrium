# ar-audit-fix
Status: done

Fixes for the "Atrium findings" (A1–A12) of atrium-server's clean-room audit
(`atrium-server/reports/as-cleanroom-audit.md`), on top of `ar-integrate`.

## Implemented

### Finding by finding

| # | Finding | Fix |
|---|---|---|
| A1 | `docs/ADMIN.md` described the old derived server (`owui`, `WEBUI_*`, `FRONTEND_BUILD_DIR`, `kotlin/packaging`, upstream env names) | Already rewritten by `ar-integrate`. Checked: every server variable in `docs/` is in atrium-server's `spec/config.md` or `RUNNING.md` (the other `ATRIUM_*` names, `ATRIUM_PROXY`, `ATRIUM_DB_RESET`, `ATRIUM_SHOTS`, `ATRIUM_SERVER`, are Atrium's own script variables), no `kotlin/` packaging, no old names. `docs/` is now scanned by the widened check (A10), so this stays fixed. |
| A2 | `docs/DEVELOPING.md` pointed at `kotlin/build/install/owui-server` and `FRONTEND_BUILD_DIR` | Same: already rewritten (`ATRIUM_FRONTEND_DIR`, `_server/build/install/atrium-server`), now under the check. |
| A3 | `design/chat-shell.html` demo data: nav "Functions", project `openwebui-rust`, chat "Port open-webui …", `WEBUI_SECRET_KEY`, `/api/chat/completions`, socket.io | Neutral content of our own: nav "Skills"; project `trail-guide` with chats about a trail-notes site (photos, offline maps, GPX profile); the canned reply is about structuring that site. The only API path left is Atrium API v1's `GET /api/v1/chats/{id}`. |
| A4 | `design/shot-*.png` showed the old demo text | Re-shot **from the real app** against atrium-server (not the mock-up) by the new `scripts/screenshots.mjs`: `shot-empty.png` (new chat), `shot-chat.png` (a chat), `shot-collapsed.png` (sidebar collapsed to the rail), all 1440×900, and `shot-mobile.png` (390×844). `design/README.md` says what they are and how to re-take them. `e2e/workspace-models` uploads `shot-empty.png` as a model picture; it still passes. |
| A5 | `docs/screenshots/*` showed the test LLM's "webui" and "server 0.11.4" | Re-shot against atrium-server (footer: "server 0.1.0 · API 1.0") by `scripts/screenshots.mjs`. Every reply in the scenes is a fixed text from a small OpenAI-compatible model server the script starts (ephemeral port, added as a connection; the test LLM's models are hidden), so nothing can come from `owc mock-llm`'s word list. Seeded through the API: a user, two projects, seven chats (one pinned), a Markdown file cited by an answer, a note, a custom model. I read all ten images: only our text, design tokens, JetBrains Mono, dark teal. |
| A6 | `core/auth/Session.kt` comment named an upstream setting | Gone with the legacy layer (`ar-integrate`); no hit anywhere. |
| A7 | The legacy `core/api` client with upstream (incl. post-v0.6.5) API shapes | Gone (`ar-integrate` deleted `core/api`, `core/auth`, `core/socket`, `core/streaming`, `core/config`, `core/settings`, `core/seams`, `app/Legacy.kt`). Confirmed: `scripts/check-retired.sh` ok (28 paths, 22 fields, 18 event names), and it now also scans `design/`, `docs/`, `NOTICES.md`, `CLEAN-ROOM.md`. |
| A8 | Tests and fixtures in the old contract | The old unit tests and e2e suites were replaced by `ar-integrate` (API v1 security suite, journeys). Left over and fixed here: the upstream i18n wording "Searched {{count}} sites" in the step fixtures of `e2e/message-render/render.mjs` and `e2e/security/1-xss.mjs` (now our own "Looked through {{count}} pages"; the rendered line is Atrium's own text, so the assertions stand). The recorded unit-test fixtures (`RecordedStreams.kt`, `RecordedResponses.kt`, `RecordedFrames.kt`) carried the test LLM's word: re-recorded from the current server with `scripts/capture-streams.mjs`, which now replaces that word with one of the same length and case (offsets and the deltas' sum stay as sent). The re-recording also picked up the renamed permission key. |
| A9 | Permission key `chat.web_upload` renamed `chat.web_pages` on the server | `node scripts/gen-api.mjs --update` from the server's current `spec/openapi.yaml`; `features/composer/Attachments.kt` uses `Auth.can("chat.web_pages")`. E2E (`e2e/composer/composer.mjs`): a page attached with `#` goes out in `SendMessageRequest.attachments` as `web_page`; an address the server may not read (loopback) is refused without a connection and the reply says "Could not read …" (stored `page_fetch` step with `error: true`); a user without `chat.web_pages` (Robin: defaults off, Ann's group on) is not offered "Attach this web page". The step "read with the server's page loader" found a server gap (below) and is skipped as `BACKEND-GAP ar-audit-fix-1`. |
| A10 | `scripts/check.sh` looked only for the full product name and skipped `design/` | Widened: case-insensitive `open[ _-]?web[ _-]?ui`, `webui` (covers `WEBUI_`), `owui`, `open[ _-]?terminal`, `\bvalves?\b`; the plugin nouns `Functions`/`Pipes` as names, and "filter/pipe/action functions/plugins". It scans the whole repo, `design/` and `docs/` included; it skips only build output, `node_modules`, lockfiles (`kotlin-js-store`), `.tools` and `reports/` (development history, not shipped, which quotes the audit). It runs `check-retired.sh` (retired paths such as `/api/v1/auths`, `/api/config`, `/profile/image`, `socket.io`), now also over `design/`, `docs/` and the notices. **Part of the build**: new Gradle task `cleanRoomCheck` (Exec `scripts/check.sh`), `check` depends on it, so `./gradlew build` runs it. Tested with probe files in `design/` and `docs/`: `WEBUI_SECRET_KEY`, `owui-kotlin`, `Open Terminal`, `Valves`, `<span>Functions</span>`, `Pipes`, `filter functions`, `/api/v1/auths/signin`, `socket.io` were each caught (probes removed). |
| A11 | `core/ui/Icons.kt` said "drawn for this project", but many paths follow Feather's geometry | Credited, not redrawn. The comment now names Feather (MIT, Cole Bemis) and examples; `licences/feather-MIT.txt` holds the MIT text; `scripts/licences.mjs` adds an "adapted in Atrium's code" list (Feather) to `third-party.txt` (with the licence text) and `third-party.json`; the licences page shows the new section "Adapted in Atrium's code". The copyright line is the one I know from Feather's licence ("2013-2023 Cole Bemis"); check it against the Feather release if exactness matters. |
| A12 | No `NOTICES.md` / `CLEAN-ROOM.md` | `NOTICES.md`: bundled libraries (pointing at the generated `licences/third-party.txt|json` and `/licences`), fonts (JetBrains Mono, OFL-1.1), run-time components (Pyodide MPL-2.0, CPython PSF-2.0), adapted work (Feather), allowed references consulted without copying, the server's own notices. Shipped in the release tarball as `licences/NOTICES.md` (`release.sh`). `CLEAN-ROOM.md`: Atrium's sources, the rules (no code, text, design or names of the origin project, which it names only by reference to the server's `CLEAN-ROOM.md`; only API v1; how to record adaptations; test data must not show forbidden names) and the check. |

### Regenerating the client brought in the server's other changes
The server's current spec (main `0d9c5a0`, the prebuilt server's source) also has `as-followups`: share-link tokens
are stored hashed and returned only by `createChatShareLink` and the new `replaceShareLinkToken`
(`sharing.md` Rule 2, SHARE-24); every other `ShareLink` has `token: null, url: null`. The share dialog used `link.url`
on every read, so against the current server it showed an empty address. Smallest fix in `features/share`:
- The dialog keeps the address from the answer that made it while it is open (`ShareLogic.urlAfter`, unit-tested).
  Reopened, it says the address is shown only once and offers **New address** (`POST /share-links/{id}/token`):
  the old address stops working and who can open it stays the same. "Copy link" shows only with an address.
- Settings → Shared links: rows have no address, so the title opens the chat. The row action opens the chat with
  its share dialog. The copy action is gone.
- `e2e/share/1-dialog.mjs` follows (token from the create answer, reads carry none, new SHARE-24 step with axe and
  shots, rows found by chat); `e2e/journeys/2-day.mjs` accepts the hidden address after the phone shot's reload.
- Other generated changes (`CodeJupyterAuth.user_token`, `maxKernelsPerUser`) need nothing in the UI now.

### Also
- `e2e/message-render/live.mjs` creates its screenshot folder before writing (it failed when it ran first).
- `RUNNING.md` documents `scripts/screenshots.mjs`, `cleanRoomCheck`, and that captures want a fresh backend.

## Screens and flows (screenshot paths)
- README: `docs/screenshots/{chat-1440,chat-390,sources-1440,notes-1440,admin-1440,workspace-1440}.webp`.
- Design: `design/shot-{empty,chat,collapsed}.png` (1440×900), `design/shot-mobile.png` (390×844).
- This task: `reports/ar-audit-fix/share-dialog-new-address-390.png` (address not shown, "New address"),
  `shared-links-{1440,390}.png`, `licences-{1440,390}.png`, `composer-knowledge-{1440,390}.png` (the `#` list).
  The other e2e screenshots stay out of the repo: those of chats show `owc mock-llm`'s replies, whose word list
  has the forbidden word (S18).
- Looked at: all the above. Tokens, JetBrains Mono, dark teal; nothing overflows (the suites' `noSidewaysScroll`
  covers 320–1440). Axe: the suites' checks pass, including the new hidden-address state of the share dialog.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- `./gradlew build`: clean (ktlint, `cleanRoomCheck`, Karma/Chrome headless, production bundle). Unit tests: 518 in
  101 classes, 0 failures (new: `ShareTest.theAddressIsKeptOnlyForTheSameLink`).
- E2E, affected suites, each file on a fresh backend serving this build (snapshot), `owc mock-llm`:
  `composer`, `share` (2 files), `message-render` (3), `security` (5), `workspace-models` (2), `foundation/1-shell`,
  `journeys/2-day`, `journeys/6-screens` (screen sweep: 71 screens, axe, sideways scroll, focus).
  - SQLite pass 1 and 2 (in parallel on 22630 and 22634): all green except `message-render/live`, `sandbox` and
    `journeys/2-day`, which stopped at once because this worktree had no Pyodide copy. Fetched with
    `scripts/pyodide.sh fetch` (npm registry, pinned sha512 checked), then run twice more: `sandbox` and `2-day`
    green both times; `live` failed once (test bug: its screenshot folder did not exist yet; fixed) and passed once.
  - SQLite pass 3: every file green.
  - So each file has 3 green SQLite runs: pass 1, 2, 3, or for the three Pyodide files the two reruns plus pass 3.
    `live.mjs` also passed once more after its fix (a fourth green run).
  - Postgres (one pass, `scripts/pg-fresh.sh` on 22638): every file green (15 files, 1051 s). Checked that this setup
    really runs on Postgres: the same backend start reports `features.database_export: false` (true on SQLite).
  - No console errors, failed requests or unexpected HTTP >= 400 in any green run (lib.mjs counts them as problems).
  - Skipped: one step, `BACKEND-GAP ar-audit-fix-1` (below).

## Shared-file edits
- `build.gradle.kts`: `cleanRoomCheck` task, `check` depends on it.
- `scripts/check.sh` (widened, rewritten), `scripts/check-retired.sh` (also scans design, docs, notices),
  `scripts/licences.mjs` (adapted-work list), `scripts/release.sh` (ships `NOTICES.md`),
  `scripts/capture-streams.mjs` (same-length scrub of the forbidden word); new `scripts/screenshots.mjs`.
- `app/pages/LicencesPage.kt` (optional `adapted` list and its section), `core/ui/Icons.kt` (comment only).
- Generated client and `scripts/api/openapi.yaml` (from the server's current spec); recorded test fixtures.
- `features/share/*` and `resources/features/share.css` (one-time token), `features/composer/Attachments.kt`.
- E2E: `composer`, `share/1-dialog`, `journeys/2-day`, `message-render/render`, `message-render/live`, `security/1-xss`.
- Docs: `RUNNING.md`, `design/README.md`; new `NOTICES.md`, `CLEAN-ROOM.md`, `licences/feather-MIT.txt`.

## Backend gaps (see reports/backend-gaps/)
- **ar-audit-fix-1**: a `web_page` attachment on a message is fetched by the run with its own direct `GET`
  (`runs/engine/ContextBuilder.webPage`) instead of the configured page loader (`web-search.md` Rules 7, 8), so
  `webLoader.engine` (here a local Firecrawl-style service) is ignored and the server connects to the page itself.
  `POST /web-pages/fetch` uses the loader correctly. Step skipped in `e2e/composer/composer.mjs`. While I was finding
  this, one debug run sent a public IP literal (`93.184.215.14`) as the attached page, so the server tried that
  address directly. The test now sends only a loopback address, which the server refuses before connecting.

## Follow-ups
- `owc mock-llm` (outside both repos): remove the forbidden word from its vocabulary (audit S18). Until then e2e
  screenshots of replies show it; this repo keeps none of them, and recorded fixtures are scrubbed.
- Re-enable the composer step when ar-audit-fix-1 is fixed (`BACKEND_GAP_AR_AUDIT_FIX_1 = false`).
- S7 in the audit (other permission keys that may exist upstream later) is the owner's decision; nothing here.

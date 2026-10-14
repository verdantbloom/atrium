# ar-chat
Status: done

The conversation — chat thread, message rendering and composer — now runs on **Atrium API v1** (atrium-server)
through the new core only: the generated client (`Server.*`), `Auth` / `MySettings` / `ModelCatalog`, the realtime
client and the run stream (`Runs`, `RunStream`, `RunReducer`). The three features set `usesServerApi = true`, so the
shell mounts them instead of its stand-in chat page. Python runs in the browser with Pyodide.

## Implemented

**chat-thread** (`features/chatthread/`, the `ConversationStore` seam: `ThreadStore`)
- Opening a chat: `GET /chats/{id}` + `GET /chats/{id}/thread` (newest 60), older pages on demand
  (`before=<first>`, "Show earlier messages (n)", also when scrolling to the top, keeping the reader's place).
- Sending streams the run in the send response (`Runs.send`, `Accept: text/event-stream`); a new chat is created
  first (`POST /chats` with the composer's models, project, switches and tools) and gets its `/c/<id>` URL; the local
  question is replaced by the server's copy; a refused send puts its text and attachments back into the composer.
- Stop (`POST /chats/{id}/stop`), continue (`…/continue`, the same message grows), regenerate (a sibling with a
  client-chosen id), versions "‹ 2/3 ›" for questions and answers (`through=` + `PATCH activeLeafId`, remembered on
  every device), edit as a new version (send under the same parent) or in place (`PATCH …/messages/{id}`, "edited"),
  delete a question with its answers or an answer (confirmed; the branch is read again).
- Late join and resume: `activeRunIds` → `Runs.attach` (snapshot, then events after `lastEventId`); runs started in
  other tabs/devices (`run.started` on `user:`, run events on `chat:<id>`) are followed live; `chat.messages_changed`,
  `chat.updated`, `chat.deleted`, reconnects and refused topics keep the view right; replies left `pending`/
  `streaming` with no run are shown as "interrupted".
- Several models at once: their replies side by side (live from the run, and after a reload from the stored versions
  of the same run); "Continue with this" makes another one carry the conversation on.
- Tool confirmations (`input.requested` `tool_confirmation`): the prompt, the arguments, Allow / Deny and "Allow for
  the rest of this reply" (`alwaysAllow`); shown again after a reload (`pendingInputs`).
- What a run skipped (`message.warning`: `models.no_vision`, `context_truncated`, `feature_disabled`, …) under the
  reply; usage (tokens, calls, first token, duration, estimated) behind an info button; follow-ups (choosing one sends
  it); title and tags in the header and the document title; read state (`POST /chats/{id}/read` while visible).
- Temporary chats: `POST /completions` with the whole conversation, nothing stored, stop / regenerate / edit / delete
  in the tab, "leave?" confirmation; `chat.temporary_enforced` users only ever get temporary chats.
- Rights: `chat.edit`, `chat.delete_message`, `chat.regenerate`, `chat.continue`, `chat.temporary` hide their
  controls; problems are shown in plain words (`runs.already_running`, `chats.archived`, `chats.run_in_progress`,
  `rate_limited`, `403 permission_denied` with the key, network); 404 is "Chat unavailable"; "This chat was deleted".
- The composer shows Stop only while a reply is being written (not while the run still writes the title).

**message-render** (`features/messagerender/`, the `MessageView` seam: `MessageBody`)
- The reply's `parts` in order: reasoning (live "Thinking…", then "Thought for n seconds", redacted), text as
  markdown (code with highlight.js, copy, download; KaTeX math; tables; raw HTML neutralised; images from other sites
  click-to-load), tool calls (status from `pending_approval` to `succeeded` / `failed` / `denied` / `expired` /
  `cancelled`, arguments while they stream, result text and files, "cut" note), code runs (status, stdout, stderr,
  result, files, duration, "in your browser"), generated files (images inline or through the images feature's viewer,
  documents as download chips), embeds (sandboxed frames), the error (`Problem`) in plain words.
- Citations: `[n]` markers only for numbers that have a citation (others stay text), source chips, the sources panel
  (snippets with relevance, page, location; link to the page or the file). Progress lines from `statusSteps` in our
  words per `kind`, with the searched links.
- **Pyodide** (MPL-2.0): a module Web Worker (`resources/features/message-render-pyodide.js`) loads Pyodide on first
  use from `<meta name="atrium-pyodide-base">` (default same-origin `/pyodide/`, never a CDN), one namespace per chat,
  output streamed and capped at 64 KiB, the time limit from `GET /code/config` (the worker is terminated and Python
  starts fresh after a timeout), matplotlib figures as PNG. Used for:
  - the **Run** button on Python blocks when `code_execution` is available (engine `pyodide` in the browser; `jupyter`
    through `POST /code/executions`), output under the block;
  - the code interpreter's `browser_code` requests (`Runs.browserCodeRunner`): figures are uploaded and their ids
    sent in `codeResult.fileIds`.
- `scripts/pyodide.sh fetch` downloads the pinned Pyodide core (314.0.7, sha512-checked) into `.tools/pyodide/`;
  `link [dir]` puts a hard-linked copy into a frontend build as `/pyodide/` (the e2e test does this). Pyodide is on the
  licences page.

**composer** (`features/composer/`, the `ComposerView` seam and the top bar's model picker)
- Draft on `DraftController`; Enter / Shift+Enter, or Ctrl+Enter with `sendWithEnter` off (`/me/settings`, live).
- Attachments: button, paste, drop; the server's limits first (`GET /instance` `limits`: size, count, extensions);
  upload progress (`POST /files`, `image_input` for images), then "Reading…" until the server has read the document
  (`file.changed`, with a poll as fallback), "Try again" (upload again, or `POST /files/{id}/reprocess`), remove;
  sending waits for documents being read; "can't see images" for models without vision.
- `/` inserts a prompt (`GET /prompts`, live ones) with the client-side variables filled (`USER_NAME`, `USER_EMAIL`,
  `USER_LANGUAGE`, `USER_LOCATION`, `CURRENT_*`, `CLIPBOARD`) and the first `{{…}}` left selected.
- `#` attaches a knowledge base (`GET /knowledge-bases?q=`), an earlier file (`GET /files`) or a web page (an
  address; `chat.web_upload`).
- "Search the web" and "Run code" switches only when the flag, the permission and the model's capability allow them,
  with the model's default features; tools from `GET /tools?modelId=` (the built-ins the user turns on themselves,
  and tool servers with `chat.tools`), unavailable ones explained; the chat remembers switches and tools.
- Model picker on `ModelCatalog`: search, recent, compare (`chat.multiple_models`, up to 4), default models saved in
  `/me/settings` `defaultModelIds`.

## Screens and flows (screenshot paths)

All in `reports/ar-chat/`, each at 1440×900 (`-1440`) and 390×844 (`-390`); looked at: design tokens, JetBrains
Mono, dark teal; no sideways overflow from 320 to 1440 px (`noSidewaysScroll` on each screen below).

- Thread: `chat-empty`, `chat-thread`, `chat-edit`, `chat-long` (long chat, tags, follow-ups), `chat-compare` (two
  models side by side), `tool-confirmation`, `chat-no-models`, `chat-unavailable`, `temporary-empty`,
  `temporary-chat`, `temporary-enforced`.
- Message rendering: `markdown-code-math`, `reply-top` (progress, reasoning, citations), `sources-panel`,
  `tools-code` (tool calls, code run, files, embed), `error`, `code-run` (Run button outputs from Pyodide).
- Composer: `composer-empty`, `composer-models`, `composer-prompts`, `composer-attachments`, `composer-knowledge`,
  `composer-docked`, `composer-user`.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, unit tests in Chrome headless, production bundle).
- Unit tests: 476 in total, all passing; 73 in my packages — chatthread 15 (merging runs into the branch: send,
  streaming, regenerate, continue, multi-model, temporary; earlier pages; compare groups; continue/interrupted rules;
  temporary history; suggestions), messagerender 32 (blocks from parts and argument drafts, citations and gaps in
  numbering, status wording, Run outputs and escaping, error texts, markdown, math), composer 26 (triggers, Enter
  rules, prompt variables, picker, switches and defaults, choosable tools, file limits, attachment phases, reading).
- E2E (each file on a fresh atrium-server with `owc mock-llm`), by criterion:
  - `chat-thread/1-thread` RUN-1, RUN-4, RUN-29, RUN-8, RUN-17, RUN-15, CHAT-26, CHAT-27, RUN-47, CHAT-30, CHAT-31,
    copy, usage, CHAT-33, CHAT-34, follow-the-bottom / jump, Ctrl+Shift+O; `2-temporary` RUN-36, CHAT-51, stop /
    regenerate / delete in a temporary chat, leave confirmation, palette; `3-live` CHAT-25, CHAT-29, RUN-30, RUN-40,
    RUN-5, RUN-6, second tab, RUN-11; `4-confirm` RUN-22 (Allow with alwaysAllow, Deny, reload while waiting), RUN-28
    warning; `5-access` CHAT-4, rights, RUN-35 (`chats.archived`), CHAT-37.
  - `message-render/render` markdown, code, math, progress, reasoning, citations, sources panel, tool calls, code
    run, files, embed, error; `live` RUN-18, RUN-19, RUN-24 / CODE-22 (Pyodide answers `browser_code`), Run button
    (variables kept, error, time limit, fresh Python after a timeout).
  - `composer/composer` the flows listed above.
  - `foundation` (core) still green with these features mounted.
- SQLite (`SKIP_BUILD=1 scripts/e2e.sh 22420 chat-thread message-render composer foundation 3`): **3/3 runs passed**,
  12 files per run, 0 problems (per run about 8 min: 1-thread 71 s, 2-temporary 61 s, 3-live 58 s, 4-confirm 32 s,
  5-access 17 s, message-render/live 55 s, render 25 s, composer 45 s, foundation 113 s). One earlier 3-run set had
  a single failure in `3-live` (RUN-11, waiting for the six replies after a reload, 1 time in about 15 runs of that
  file); it did not come back in 8 more runs. `waitReplies` now reports what was on screen if it ever happens again.
- Postgres (`ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22423)" ATRIUM_DB_RESET="scripts/pg-fresh.sh 22423"`, same
  suites): **1/1 run passed**, 12 files, 0 problems (each file on an emptied Postgres 17 database).
- Axe: no serious or critical violations on any checked screen. No console errors, failed requests or unexpected
  HTTP >= 400 (the expected ones are declared in the tests: 404 for other users' chats, 409 `chats.archived`, 503
  injected to test "Try again").
- Retired API: `grep -rnE "/api/v1/auths|/api/chat|/ws/socket|socket\.io|/api/config|profile_image_url|chat_id|
  tool_ids|/api/v1/chats/new|statusHistory|function_call|/cache/image|atrium\.core\.(api|auth|config|settings|socket|
  streaming|chat)\b|…"` over my packages, tests, CSS, the worker, my e2e suites and `scripts/pyodide.sh` finds
  nothing.

## Shared-file edits

- `src/jsMain/resources/index.html`: `<meta name="atrium-pyodide-base" content="/pyodide/">` (where Pyodide is loaded
  from; an operator may change it).
- `src/jsMain/resources/features/message-render-pyodide.js` (new): the Pyodide worker (plain JS: it is loaded as a
  module worker from the same origin; it gets no page CSP, so WebAssembly can compile without loosening the page's).
- `src/jsMain/kotlin/atrium/app/pages/LicencesPage.kt`: a Pyodide (MPL-2.0) entry.
- `scripts/pyodide.sh` (new): fetch Pyodide into `.tools/pyodide/`, link it into a build.
- `src/jsTest/kotlin/atrium/security/SecurityTest.kt`: `safeImageUrl` no longer accepts the retired server's
  `/cache/image/…` path (one assertion turned around).
- `e2e/foundation/shared.js`: `lastReply` also reads the message-render body (the default view's `message-text` is
  not on screen once message-render is mounted); `e2e/foundation/4-runs.mjs`: the gap-skipped confirmation step finds
  either confirmation UI.
- `.gitignore`: `e2e/.scratch/`.

## Backend gaps (see reports/backend-gaps/)

- **ar-chat-1**: a new version of the *first* question (`parentId: null` on a chat with messages) is refused with 422
  (runs.md rule 2), while chats.md rule 16 says editing the first question makes another root. Test step in
  `e2e/chat-thread/1-thread.mjs` marked `// BACKEND-GAP ar-chat-1` and skipped; RUN-47 on a later question passes.
- **ar-chat-2**: knowledge-base and note attachments come back without their read-only `name` / `title`; the
  question's chip says "Knowledge". The name check in `e2e/composer/composer.mjs` is marked `// BACKEND-GAP ar-chat-2`.
- (ar-core-1, built-in tools that need confirmation run without asking, still stands; confirmations are tested here
  through a tool server with `confirmTools: all`, which works.)

## Follow-ups

- Every tab that follows a run answers its `browser_code` requests (core `RunStream` auto-answers); with two tabs on
  the same chat the second answer gets `409 runs.input_closed` and a console error. Only the tab that started the
  run (or the visible one) should answer — a core change.
- Pyodide's npm package is the core only: `numpy`, `matplotlib` and other packages need the full release unpacked into
  `/pyodide/` (documented in `scripts/pyodide.sh`); the release tarball and Docker image should ship it.
- Not exposed yet (no screen in my scope asks for it): chat controls (per-chat system prompt and parameters,
  `chat.controls`), regenerate with an instruction, ratings (`chat.rate`, evaluations), notes as `#` attachments (the
  notes feature can add a draft extension), arena reveal.
- `e2e/foundation/4-runs.mjs`'s gap step sends `parentId: null` to a chat that has messages; when ar-core-1 is fixed it
  will also meet ar-chat-1 (or needs the chat's leaf as parent).
- The shell's stand-in chat page (`app/pages/ChatPage.kt`) is no longer reached; the integration task can drop it with
  the legacy seams.

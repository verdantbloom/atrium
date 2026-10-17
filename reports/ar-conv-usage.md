# ar-conv-usage
Status: done

Conversation usage, cost and context in Atrium, on atrium-server's new per-conversation usage, context measurement
and automatic summaries (`spec/features/context-usage.md`, server report `as-conv-usage.md`).

## Implemented

- **Client regenerated** from atrium-server's current `spec/openapi.yaml` (`node scripts/gen-api.mjs --update`):
  `getChatUsage`, `getUserChatUsage`, `listChatUsageReport`, `listMyChatUsage`, `getChatContext`,
  `listChatContextSummaries`, `refreshChatContextSummary`, `deleteChatContextSummaries`, `ChatUsageSummary` on
  `Chat`/`ChatSummary`, `contextSummaryEnabled`, `Model.contextWindow`/`contextWindowSource`, `Usage.costMicros`,
  `RunsSettings.contextSummary`, the `context.summarized` run event (also the calendar additions of the same spec).
  The generator learnt the two attribution headers (`Atrium-Chat-Id`, `Atrium-Message-Id` → `usageChatId`,
  `usageMessageId` parameters on speech and transcription).
- **Conversation usage (telemetry):** a chip in the chat's top bar ("18.4k tokens · $0.042"; the cost only when the
  server sends one, "~" while some calls had no price), kept live by `chat.usage.updated`. It opens a side sheet (a
  bottom sheet on phones) with totals, a small daily chart (our `TimeChart`), and tables by model, by kind of work
  (replies; titles, tags and follow-ups; summaries; web search; tools; retrieval; read aloud; dictation; images) and
  by reply. A reply row opens the message in the thread (`/c/<id>?message=<id>`: older pages load, or its branch
  is shown; it is scrolled to and marked). Admins whose chat has unpriced calls get "Set prices" (Admin › Settings ›
  Usage). Costs, cost columns and tiles are absent when the server hides costs (`showCostToUsers` off).
- **Per reply:** the reply's info button ("Usage") lists input and output tokens and now its cost (`usage.costMicros`).
- **Context meter (chat-thread, a composer extension next to Send):** an SVG ring and "41k / 262k" ("unknown window"
  without one), the server's measure of the path (`GET /chats/{id}/context`, measured again when the chat, branch,
  model or switch changes, after every reply, `context.summarized` and reconnects) plus the client's draft rule
  (`ceil(length / 4) + 4`, 800 per image, text files by size, other files and knowledge as 5 × 400). Hover shows the
  breakdown (system, summary, messages, files and knowledge, tools, this message, its attachments, kept for the
  reply), whether counts are exact or estimated, and "Older messages will be summarised on the next reply" / "The
  oldest messages will be left out of the next reply" / the unknown-window note; a click or tap pins it open with
  the chat's switch for automatic summaries. A new chat measures the draft against the model's window.
- **Summaries in the thread:** a quiet divider after the last covered message ("Earlier messages summarised · saved
  2.8k tokens · View"), from the run's `context.summarized` while it writes and from the measure afterwards. View
  opens the summary (what it stands for, tokens before → after, model, age) with Refresh (`POST …/refresh`, `409
  runs.nothing_to_summarize` worded), Clear (confirmed `DELETE`) and the chat's switch. The reply's status step
  `context_summary` reads "Summarising / Summarised earlier messages" (message-render). The `context_truncated`
  warning now says why: the summary failed (rule 25), or summaries are off for this chat.
- **Per-chat switch:** in the sidebar's chat menu, "Chat settings…" (a dialog with "Summarise older messages
  automatically"), and in the meter and the summary dialog (`updateChat contextSummaryEnabled`).
- **Sidebar:** each chat's cost (or tokens when it has no cost) on hover and in its tooltip, from `usageSummary`;
  search results can be sorted "By cost" (cost, then tokens; the loaded results, see follow-ups).
- **Settings › My usage › Conversations** (`GET /me/usage/chats`): by tokens or by cost, following the tab's range;
  rows open the chat. **Admin › Usage › Conversations** (`/admin/usage/chats`, `GET /admin/telemetry/chats`): the
  shared filter row (range, model, group; a person by clicking an owner; ranges over 92 days are refused before
  asking), by cost or by tokens, "Load more"; a row opens the chat's usage through the audited admin read
  (`GET /users/{u}/chats/{c}/usage`) and, on request, its messages read-only (`GET /users/{u}/chats/{c}/thread`).
  Titles and drill-in need admin chat access; the tab says so when it is off.
- **Admin › Settings › Conversations** (`runs.contextSummary`): on/off, trigger %, kept recent tokens (empty = a
  quarter of the window), the model that writes summaries (Default = null), longest summary, time limit; limits of
  `config.md` checked before saving.
- **Context windows:** Admin › Models' model settings and the workspace model editor show the window in use and its
  source ("Now 6,000 tokens, reported by the connection." / "set on the model" / "from the known model families" /
  unknown) next to the override (`params.contextWindow`).

## Screens and flows (screenshot paths)

All in `reports/ar-conv-usage/`, `<name>-1440.png` and `<name>-390.png`, taken by `e2e/chat-thread/9-usage-shots.mjs`
against the real atrium-server with a fixed-reply model of ours (the test LLM's words never show). I looked at
every one: design tokens, JetBrains Mono, dark teal, nothing overflowing.

- `usage-chat`: a chat with the chip ("350 tokens · $0.0019") and the meter ("919 / 6k").
- `usage-panel`: the conversation usage sheet (tiles, daily chart, by model / kind / reply).
- `context-meter`: the meter's breakdown past the trigger ("Older messages will be summarised on the next reply").
- `summary-divider`: the divider in the thread after a summarising reply.
- `summary-dialog`: the summary with Refresh, Clear and the switch.
- `drop-warning`: summaries off, the reply's warning that the oldest messages were left out.
- `admin-conversations`, `admin-chat-usage`: Admin › Usage › Conversations and one conversation's usage.
- `my-conversations`: Settings › My usage › Conversations.
- `admin-settings-conversations`: Admin › Settings › Conversations.
- `sidebar-usage-hover` (1440 only: hover), `sidebar-search-cost`: the sidebar.
- `model-window`: the context window and its source in a model's settings.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- **Unit:** 537 tests, 0 failures (`./gradlew build`, Chrome headless). New: `ContextLogicTest` (draft rule,
  attachment estimates, meter against the recorded measure, summarise/drop predictions, unknown window and new chats,
  compact counts, the divider's source, the `chat.usage.updated` payload, warning wording; decodes a recorded
  `ChatContext` and `context.summarized`), `ConversationUsageTest` (cost and chip formats, the recorded `ChatUsage`
  and report page and their sums, kind and reply names, report ranges and titles), `SidebarUsageTest`,
  `ConversationsSectionTest`; `RunReducer` keeps `context.summarized` per reply. Fixtures: the core recordings were
  captured again (`scripts/capture-streams.mjs` on a fresh backend); hand-written chat and model fixtures gained the
  new required fields.
- **E2E (new):** `chat-thread/6-usage.mjs` (chip and panel equal the server's numbers and the records' sums; costs
  after a price, "~" while incomplete; reply cost; `chat.usage.updated` keeps it live; reply rows open the message;
  hidden for a user while `showCostToUsers` is off, shown when on), `chat-thread/7-context.mjs` (meter on a new chat
  grows while typing and with an image; past the trigger; the summarising reply, its status step, the divider and
  the saved tokens; View, Refresh, Clear; summaries off → drop warning, no summary), `chat-thread/8-summary-fallback.mjs`
  (summary timeout → reply completes with "Summarising earlier messages failed…", nothing stored),
  `chat-thread/9-usage-shots.mjs` (the screens; checks the provider window and the stored summary),
  `telemetry/2-conversations.mjs` (order by cost and tokens, person/group/model filters, audited drill-in and the
  audit entry, read-only messages, My usage lists only the caller's), `admin-settings/12-conversations.mjs`,
  `workspace-models/3-context-window.mjs` (CTX-12 sources, admin override, workspace model), `sidebar/6-usage.mjs`.
  axe (no serious violations) and sideways-scroll checks at 320–1440 in each.
- **Runs** (each file on a fresh atrium-server serving a snapshot of this build, `owc mock-llm`):
  - Collection passes first: every suite once (SQLite) and my suites once. They found two problems of mine, both
    fixed: a measure of a just-deleted leaf (`404` on `GET …/context` in `chat-thread/1-thread.mjs`: the meter now
    re-measures on thread changes, not on the chat record's own updates) and axe contrast measured while a dialog was
    still fading in (my tests now wait for the dialog). Failures outside my suites in the full pass:
    `auth-screens/1-password.mjs` and `journeys/1-team.mjs` (see follow-ups: stale test, not this change) and
    `channels/1-channels.mjs` (passed when run again alone: a flake).
  - **Final, SQLite, 3 runs in a row** of chat-thread, message-render, composer, sidebar, telemetry, admin-settings,
    workspace-models, settings-account: **39/39 files green each time** (≈ 25 min per run).
  - **Final, Postgres 17** (`scripts/pg-fresh.sh`, checked: `features.database_export` false): the same 39 files,
    **all green**.
  - No console errors, failed requests, unexpected HTTP ≥ 400 or realtime error frames (the runner fails on any).

## Shared-file edits

- `scripts/gen-api.mjs`: the two attribution headers (`Atrium-Chat-Id`, `Atrium-Message-Id`) in its header table
  (the spec added them; the generator refused unknown headers).
- `src/jsMain/kotlin/atrium/core/runs/RunReducer.kt`: `RunView.summaries` and the `ContextSummarizedEvent` branch
  (the regenerated sealed `RunEvent` made the `when` non-exhaustive).
- `src/jsMain/kotlin/atrium/core/realtime/Events.kt`: `RealtimeEvents.ChatUsageUpdated` (`chat.usage.updated`,
  `ChatUsageUpdatedData`), so the catalogue stays complete.
- `src/jsMain/kotlin/atrium/core/format/Format.kt`: `Format.cost(micros, currency)` (used by telemetry, chat-thread and
  the sidebar).
- `src/jsMain/kotlin/atrium/features/adminconnectionsmodels/ModelDialog.kt`: the context window field's label and a
  hint with the window in use and its source (task item 7, "models admin").
- Test fixtures outside my packages, for the regenerated models only: `core/server/RecordedResponses.kt`,
  `core/runs/RecordedStreams.kt`, `core/realtime/RecordedFrames.kt` (re-captured), `features/calendar/CalendarLogicTest.kt`,
  `features/adminconnectionsmodels/AdminConnectionsModelsTest.kt` (new required fields).

## Backend gaps (see reports/backend-gaps/)

- **ar-conv-usage-1** (`reports/backend-gaps/ar-conv-usage.md`): `GET /chats/{id}/context` counts the built-in
  tools' definitions (815 tokens with the mock) in `used` and `nextAction`, but the next reply neither sends them nor
  counts them against the trigger, so `nextAction: summarize` is answered while the reply does not summarise and the
  meter warns a few turns early. Test step skipped with `// BACKEND-GAP ar-conv-usage-1` in `chat-thread/7-context.mjs`.

## Follow-ups

- The chat list has no server-side cost order (`listChats` sorts by `-updatedAt`, `-createdAt`, `title`), so "By
  cost" in the sidebar search sorts the results loaded so far; a `sort=-cost` on `listChats` (or the search) would
  make it exact over every page.
- `message.warning` is not stored on the message: after a reload the reply no longer says that older messages were
  left out (the run stream is the only source). A stored `warnings` on `Message` would keep it.
- The context endpoint's `tools` part (gap ar-conv-usage-1) also makes the breakdown show tools the model never
  receives; the UI shows the server's numbers as they are.
- Tokenizer settings (`models.tokenizerDownloads`, `tokenizerBaseUrl`) have no admin form yet (they are in the
  models settings section).
- **Stale tests of other tasks:** `e2e/auth-screens/1-password.mjs` (step AUTH-4) and `e2e/journeys/1-team.mjs` (Bob's
  waiting screen) expect the admin's contact on the waiting screen without turning `auth.showAdminContact` on, but
  atrium-server made it off by default on 2026-10-14 (commit `4cde87f`, `spec/config.md`: "off by default"). Probed
  on the server: `GET /me` of a pending user answers `adminContact: null` with the default settings; this change
  touches neither that screen nor its data (not re-run on the base build). Their owners should set
  `showAdminContact: true` in the test's seeding.
- `e2e/channels/1-channels.mjs` failed once in the full pass (a message row not found) and passed alone.

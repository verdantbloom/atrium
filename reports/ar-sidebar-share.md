# ar-sidebar-share
Status: done

The sidebar (chats panel, search, palette, projects, tags, import/export, archived page) and sharing (share dialog,
Shared links tab, public page `/s/<token>`) now run on Atrium API v1 only: the generated client (`Server.chats`,
`Server.projects`, `Server.sharing`, `Server.usersGroups.searchDirectory`, `Server.files`, `Server.knowledge`,
`Server.platform.getJob`), `Auth` (`can`, `feature`), `Realtime` and the conversation seam. Both features declare
`usesServerApi = true`, so the shell mounts them instead of its default chats list. Two server gaps (share link
titles, "Continue this chat") are written down and their two e2e steps skipped.

## Implemented

**Sidebar (`features/sidebar`)**
- Sections per `features/chats.md` Rule 8: Pinned (`pinned=true`, project chats included), Projects (tree from
  `GET /projects`, each open project lists `projectId=<id>`), Chats (`pinned=false&projectId=none`; with projects
  off, every unpinned chat, so project chats never vanish). Cursor paging everywhere (`nextCursor`, 60 rows), infinite
  scroll for Chats, "Show more" for Pinned and projects; a reload reads as many rows as were loaded.
- Sort by last updated / date created / title through the server's `sort` (`-updatedAt`, `-createdAt`, `title`);
  time groups ("Today", "Yesterday", …, month, year) from the sort time; remembered per browser.
- Live over realtime: `chat.created` (inserted at once), `chat.updated` (patched in place from `changes`; rows that
  move between sections or in the order trigger a coalesced reload), `chat.deleted`, `chats.bulk_changed`,
  `project.changed`, `run.started` / `run.finished` (the "writing" dot), reconnect → reload, `ConversationSignals`.
  Optimistic edits are guarded so a reload that overlapped one runs again instead of undoing it.
- Unread state (Rule 4): unread dot from `unread`; the open chat is marked read with `POST /chats/{id}/read` when the
  sidebar shows it unread (the server writes at most once per change); screen-reader text for "unread" / "reply
  being written".
- Row actions: pin (menu and Shift-click), rename (menu, F2; trimmed; inline errors), mark as unread (CHAT-8), tags…, move to project…,
  remove from project (projects off), make a copy (`cloneChat`, opens it), download as Markdown / plain text / JSON
  (`exportChat`), archive, delete (Delete key; leaves the chat first if it is open). Each is hidden without its
  permission (`chat.delete`, `chat.export`, `features.projects` + feature `projects`).
- Tags: the tags dialog (chips, Enter/comma to add, normalised and de-duplicated by key as Rule 9, 30 per chat / 50
  characters, suggestions from `GET /chat-tags`); the tag manager (every tag with its count; show its chats as a
  `tag:` search; rename, which merges; delete everywhere).
- Search: inline box and the Ctrl+K palette use `GET /chats?q=` (2–200 characters; a hint below that), with snippets
  and the matched ranges marked (`<mark>`), tags on results, operators passed through (`tag:`, `project:`,
  `pinned:`, `archived:`; no `archived` parameter is sent when the query has its own operator, which would be
  `400 invalid_query`).
- Projects: create (inline; `409 projects.name_taken` etc. in our words), subprojects (not under level 8), rename,
  open/close stored on the server (`expanded`, so other devices follow), move chats by drag and drop or a dialog,
  nest projects by drag and drop or a dialog (no cycles, depth limit checked before asking), "New chat here"
  (`createChat` with `projectId`), the settings dialog with instructions (20,000 characters) and knowledge (upload a
  file, add a knowledge base, remove; unreadable items shown as unavailable; `422 knowledge[i]` named), chat count and
  a marker on projects with instructions or knowledge, delete keeping or deleting the chats (the second only with
  `chat.delete`).
- Import / export: "Import chats…" (Atrium JSON Lines or JSON, history-map exports, ChatGPT `conversations.json`;
  multipart `importChats`; a `202` job is followed with `GET /jobs/{id}` and its result shown; created / failed /
  warnings listed; `chats.import_unreadable`, `chats.import_format_unknown`, `chats.import_too_large`, `413` in our
  words), "Export all chats" (`exportChats`, JSON Lines download); both also as command-palette commands.
- Archived page `/archived`: cursor paging, search over titles and messages (`archived=true&q=`) with snippets, sort,
  restore one, restore all (`unarchive-all`), delete one, delete all archived (`DELETE /chats?scope=archived`),
  count from `GET /chats/stats`, live on `chats.bulk_changed` / archive changes.

**Share (`features/share`)**
- Share dialog (top-bar button on `/c/<id>`, "Share this chat" command): reads `GET /chats/{id}/share` (404 = no
  link), creates (`POST /chats/{id}/share`), copies the server's `url`, "Update link" (`refresh`), deletes
  (`DELETE /share-links/{id}`); the audience (only people you add / everyone signed in / anyone with the link) with
  each option gated by `sharing.chats_signed_in` / `sharing.chats_public` (the stored audience stays selectable);
  people and groups through `GET /directory` (`sharing.with_users`, `sharing.with_groups`), shown as chips from the
  grants' `principal`; expiry (never / 1 / 7 / 30 days, expired links flagged); the "narrowed" notice when
  `effectiveAudience` differs (Rule 8); `422 not_allowed` on `audience` / `grants[i]`, `not_found`,
  `sharing.chat_empty`, `sharing.snapshot_too_large` in our words; `chat.share` off → explained, create disabled.
- Settings → Shared links: `GET /share-links` with cursor paging, search (2+ characters), sort (updated, newest,
  title), per row audience and expiry tags, message count, copy, open the chat, delete; delete all.
- Public page `/s/<token>` (public route, bare layout): `GET /shared/{token}`; user turns with their image
  attachments through the link's file URLs (others by name only), replies through `Seams.messageView`, owner shown
  to signed-in readers only; problems per Rule 7 (404 not found, 410 expired, 401 sign in → `/auth?redirect=/s/…`
  and back, 403 not admitted, pending account); "Continue this chat" (`continueSharedChat`, enabled by
  `canContinue`, reasons when not).

**Old API removed** from both packages: no `atrium.core.api` / `auth` / `config` / `socket` / `chat` / old seam
models; `ShareApi.kt` deleted; old e2e suites replaced.

## Screens and flows (screenshot paths)

All in `reports/ar-sidebar-share/`, `-1440` (1440×900) and `-390` (390×844) unless noted. Looked at: tokens, JetBrains
Mono, dark teal; no sideways overflow from 320 to 1440 px (checked by `noSidewaysScroll` on the archived page,
projects, a chat with the sidebar, shared links and the shared page).
- Sidebar: `sidebar`, `sidebar-search` (snippets with marks), `sidebar-tags`, `sidebar-manage-tags`, `palette`,
  `archived`, `projects`, `project-dialog`, `import-dialog`, `sidebar-restricted` (no projects / delete / export),
  `sidebar-collapsed-1440`, `sidebar-live-1440` (writing dot).
- Share: `share-dialog`, `share-dialog-narrowed-1440`, `shared-links`, `shared-page` (with the image),
  `shared-sign-in`, `shared-no-access`, `shared-not-found`.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, 495 unit tests in Chrome headless, production bundle).
- Unit tests of this task: 36 — `SidebarLogicTest` 17 (sorts, time groups, sections, applying `chat.updated`,
  which changes move rows, unread, project tree / nesting / 8-level limit / paths, snippet ranges, search operators,
  tags, problem texts, file names, decoding a real `ChatPage`), `SidebarStoreTest` 4 (against a fake API v1: cursor
  paging, reload reads as many rows, sort parameter, optimistic pin then server agreement), `PaletteLogicTest` 4,
  `ShareTest` 11 (link / grant decoding, audience permissions, grants, directory entries, Rule 7 problems, refused
  changes, expiry, readable files, a real `SharedChat`).
- E2E (`e2e/sidebar`: `1-chats` 17 steps, `2-projects` 13, `3-live` 6, `4-transfer` 5, `5-restricted` 6;
  `e2e/share`: `1-dialog` 13 + 1 skipped gap step, `2-page` 7 + 1 skipped gap step), named by acceptance criterion:
  - SQLite, `scripts/e2e.sh 22430 sidebar share -n 3`: **3/3 runs passed**, every file 0 problems (per run:
    sidebar 1-chats 17/17, 2-projects 13/13, 3-live 6/6, 4-transfer 5/5, 5-restricted 6/6; share 1-dialog 13/13,
    2-page 7/7; the two gap steps skipped and announced).
  - Postgres 17 (`ATRIUM_DATABASE_URL=$(scripts/pg-fresh.sh 22432)`, `ATRIUM_DB_RESET=…`): **1/1 run passed**, same
    counts, 0 problems.
  - Foundation (`scripts/e2e.sh 22430 foundation`, now with this sidebar and share mounted): **1/1 passed** (15, 6, 6,
    6 steps; ar-core-1 still skipped), after the two test edits below.
  - Criteria covered: CHAT-5, 7, 8, 9, 10, 11, 12, 15, 16, 18, 20, 21, 22, 37, 38, 39, 40, 41, 42, 44, 45, 47, 49;
    PROJ-1, 2, 4, 6, 8 (stored), 9, 10, 11, 12, 13, 14, 15; SHARE-1 (but title, gap 1), 2, 3, 4, 5, 6, 7, 8, 9, 10
    (list, date sort; title search/sort is gap 1), 11, 12, 16, 17; SHARE-14 skipped (gap 2). Live updates
    (RT, reconnect after a server restart), axe (no serious or critical violations on any checked screen or dialog),
    keyboard paths (F2, Delete, Shift-click, Ctrl+K, Enter in dialogs, focus return).
- Retired API: `grep -rnE "/api/v1/auths|/api/chat|socket\.io|/api/v1/folders|share_id|/chats/shared|/clone/shared|access_grants|chat:active|folder_id|/chats/pinned|archive/all|sort_by|order_by|atrium\.core\.(api|auth|config|settings|socket|streaming|chat)|ChatListSignal|SessionUser|ApiError|owui|WEBUI_"`
  over both packages, their tests, CSS and e2e folders finds nothing.

## Shared-file edits

Only in the foundation e2e suite (assertions that described the shell's stand-ins, which these features replace):
- `e2e/foundation/1-shell.mjs`: after the deep link to `/settings`, accept `/settings/<tab>` (the settings frame opens
  its first tab now that share registers "Shared links").
- `e2e/foundation/2-session.mjs`: the "401 on any request" step triggers the sidebar's reload with an "archive all"
  elsewhere (`chats.bulk_changed`) in addition to the new chat: the sidebar adds a chat from `chat.created` without a
  request, where the stand-in panel refetched.

No core, app, CSS-kit, build or dependency changes.

## Backend gaps (see reports/backend-gaps/)

`reports/backend-gaps/ar-sidebar-share.md` — both from the sharing module's fallback chat source:
- **ar-sidebar-share-1**: share links and shared chats have `title: null` (Rule 3, SHARE-1, SHARE-10), so links
  show as "Untitled chat" and `q` / `sort=title` find nothing. Skipped: `e2e/share/1-dialog.mjs` "SHARE-10: the links
  list searches and sorts by title".
- **ar-sidebar-share-2**: `POST /shared/{token}/continue` answers `501 not_implemented` (Rule 9, SHARE-14).
  Skipped: `e2e/share/2-page.mjs` "SHARE-14: continue this chat".

## Follow-ups

- Re-enable the two gap steps when the chats module provides the sharing source (search `BACKEND-GAP ar-sidebar-share`).
- settings-account still has its own (legacy) chats tab with import / archive all / delete all; once it moves to
  API v1 the two import UIs could share one component (both call `importChats`).
- `exportChat?format=md|txt` is read through `Http.binary` in `SidebarApi.downloadChat` because the generated
  operation decodes only the JSON answer; the generator could emit a `…Binary` variant for operations with several
  content types.
- A "New chat" in a project creates the (empty) chat first and opens it, because the shell's stand-in chat page
  opens `/` without a project; when chat-thread serves `/`, `ConversationStore.open(null, projectId)` from a
  `/?project=` link would avoid the empty chat.
- PROJ-8 (instructions reach the system message) is checked as stored; observing the upstream request needs a mock
  that echoes its system prompt.
- Not built here: admin moderation of share links (`GET /admin/share-links`, delete by id; SHARE-13, SHARE-22) belongs
  on an admin screen (admin tasks).

# ar-notes
Status: done

Notes run on Atrium API v1 (`usesServerApi = true`): the list, the editor with live co-editing over the new realtime
socket, pins, export, AI help, files, sharing on `AccessControl`, and attaching a note to a chat through the new draft
seam. The old client, old models and `ydoc:*` / `events:note` / `join-note` socket events are gone from the feature.

## Implemented

**Live session (`CollabSession.kt`)**, the realtime protocol of `features/notes.md` on `Realtime.subscribe("note:<id>")`:
- One Yjs document per note with the root `Y.Text` `content` (rule 5). The client never seeds text (rule 6): new
  notes are created with `POST /notes` and the server's document arrives through the handshake.
- Handshake: on the server's `step1` the client answers `step2` (only when it has something the server lacks, e.g.
  offline edits; readers never send it) and its own `step1`; the server's `step2` joins the session. The client waits
  for the server's `step1` before sending, so it never races the server's subscribe hook.
- Edits are batched every 80 ms (`Y.mergeUpdates`) into one `update` with a `ref`; "Saving…" until `yjs.saved` for
  every ref, then "Saved". Relayed updates are applied with a remote origin and never sent back.
- `yjs.error`: `read_only` refetches the note (new `myAccess`, editor turns read-only); `update_too_large` /
  `document_too_large` show "Not saved" with an explanation; `rate_limited` waits 2 s; others resync (unconfirmed
  changes sent again plus a `step1`).
- Offline: the browser's `offline` event shows "Offline: changes are kept here" at once and holds changes; `online`
  resyncs both ways; a dropped socket rejoins through the handshake, whose `step2` delivers the offline edits.
- HTTP fallback: while the socket can't be used (status "Offline" after 3 failures) but the browser is online,
  pending changes go with `POST /notes/{id}/yjs` and missing ones come from `GET …/yjs?stateVector=` (base64url,
  `Atrium-Yjs-State-Vector` read), every 4 s until the socket is back.
- Changes still unconfirmed when the editor closes are kept in `NotesOutbox` and sent with `POST …/yjs` on the next
  reconnect, `online` event or visit to the note.
- Awareness (`yjs.awareness`, y-protocols): `{user: {id, name, color}, cursor}` (y-codemirror's cursors), at most
  ~8 frames a second, cleared on leave; remote states dropped while offline. Presence chips, and "<name> left" for 5 s.
- `note.changed` updates title / version / last editor live (title only if you are not editing it; `access` refetches
  the note); `note.deleted` and `note.access_revoked` (or the topic ended) show "Gone" and drop the local copy.

**Editor (`NoteEditorPage.kt`, `NoteCodeEditor.kt`)**: title (writers; trimmed, empty shows "Untitled"), save state,
access summary (owner opens the share dialog; writers see it; readers see "Read only" and a notice), presence,
preview (markdown-it + DOMPurify), AI help, add an image or file (`POST /files` `purpose=note_attachment`, Markdown
link inserted at the caret, rule 24), pin, share (owner), "Use in chat", download (`GET /notes/{id}/export`, server
file name), delete (owner). Load errors: 404 "This note isn't available", 403 feature/permission "Notes aren't
available on your account".

**AI help (`AssistPanel.kt`)**: `POST /notes/{id}/assist` streamed (`assist.started` / `delta` / `completed` /
`failed`), actions improve, fix grammar, shorten, expand, summarise, continue, translate (language), custom
(instruction), model picker ("Default model" lets the server choose; preselected to the model new chats start with
when the user has no default of their own, since the server then answers `notes.no_model`). The selection is kept as
Yjs relative positions (taken while the editor has focus or when it loses it), so "Replace selection" / "Insert below"
land correctly after concurrent edits; readers can copy or discard. Stop cancels the stream. 422 / 429 messages.

**List (`NotesListPage.kt`)**: pinned (`pinned=true`) then the rest (`pinned=false`) grouped by day; search
(`q`, 2+ characters, hint below that), All / Created by me / Shared with me (`ownership`), sort (last edited,
created, title), cursor paging ("Show more"), row actions pin / rename (writers) / download / delete (owner),
previews from the server, shared icon, owner and read-only marks. Refreshes on focus and reconnect.

**Sharing (`AccessDialog.kt`)**: owner only; everyone none / read / write (only with `sharing.notes_public`), people
(`sharing.notes` + `sharing.with_users`) and your groups (`sharing.with_groups`) from `GET /directory`, "Can read" /
"Can edit"; saved with `PATCH` + `If-Match` (412: reloads the current sharing); refused grants (422 `not_allowed`,
`not_found` on `access.grants[i]` / `access.everyone`) are shown on their rows.

**Chat**: `DraftExtension` "Attach a note" (search with `GET /notes?q=…&limit=20`, attached notes listed with
remove, count badge), and "Use in chat" hands a `NoteAttachment` to the composer.

**Gates**: sidebar entry and command use `feature = "notes"`, `permission = "features.notes"`; the pages check the
same and show "Notes aren't available on your account" (rule 1) instead of the shell's 404 / "Not allowed".

## Screens and flows (screenshot paths)

`reports/ar-notes/`, at 1440×900 and 390×844 unless noted: `list-empty`, `list`, `editor`, `missing`, `assist`,
`attach-picker`, `share-dialog`, `collab-owner`, `collab-writer`, `read-only`, `notes-off`, and `offline-1440.png`,
`gone-1440.png` (desktop only: a phone-size shot reloads the page, which can no longer open the note). Looked at all
of them: tokens, JetBrains Mono, dark teal, other people's named cursors; `noSidewaysScroll` 320–1440 px on the list,
the editor and the collaboration screen. The AI help panel got a solid background after the first shots showed the
page's light streaks through its text.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, 489 unit tests in Chrome headless, production bundle).
- Unit tests of this task: 21 — `NotesLogicTest` 12 (access model round trip, summaries, refused-grant mapping, save
  states, presence, base64 / base64url, assist rules, insertions, file Markdown, day groups, paging),
  `NotesModelsTest` 5 (real server answers in `NotesRecorded.kt`: note with grants, page, HTTP Yjs apply, problem,
  assist stream, `note.changed`), `CollabSessionTest` 4 (the session against a scripted server through the real
  `Realtime` client on a fake socket and real Yjs: handshake, batched update with ref and `yjs.saved`, relayed update
  not echoed, errors, offline edits delivered by the next handshake's `step2`, deletion; readers send nothing;
  selection anchors follow edits; an ended topic is not unsubscribed again).
- E2E (`e2e/notes/`, steps named by criterion): `1-notes.mjs` 17 steps (NOTE-3, 4, 6, 7, 8, 15, 17, 18, 19, 20, 29,
  32, 33, 34, 35, rule 24, list / editor / picker flows); `2-collab.mjs` 16 steps in two browsers (NOTE-2, 10, 11,
  12, 13, 14, 16, 20, 21, 25, 26 join and leave, 28, 29, rule 6, renames live, offline merge, HTTP fallback with the
  socket blocked).
- SQLite: `scripts/e2e.sh 22470 notes 3` — **3/3 runs passed**, every file 0 problems.
- Postgres: `ATRIUM_DATABASE_URL=$(scripts/pg-fresh.sh 22472) ATRIUM_DB_RESET=… scripts/e2e.sh 22470 notes` —
  **1/1 run passed**, 0 problems.
- Foundation: `scripts/e2e.sh 22470 foundation` — 1/1 passed (33/33 steps, 0 problems) after the realtime change.
- Axe: no serious or critical violations (list, editor, AI help, picker, share dialogs, collaboration, read-only,
  gone, notes off).
- Retired API: `grep -rnE "/api/v1/auths|socket\.io|ydoc:|events:note|join-note|access_grants|write_access|is_pinned|/notes/create|/notes/search|/notes/pinned|/access/update|user_id|view_option|principal_id|atrium\.core\.(api|auth|socket|config)|Socket\.|Session\.user"`
  over `features/notes/`, its tests, `notes.css` and `e2e/notes/` finds nothing.

## Shared-file edits

- `src/jsMain/kotlin/atrium/core/realtime/Realtime.kt` (small, backwards compatible): a topic the server ended or
  refused (`unsubscribed` other than `requested`, or a topic `error`) is remembered, so removing its last handler no
  longer sends `unsubscribe` (the server answered `error not_found` "Not subscribed to this topic", which fails e2e
  runs) and a reconnect no longer re-subscribes it. A new subscription clears the mark; sign-out clears all. Covered
  by `CollabSessionTest.anEndedTopicIsNotUnsubscribedAgain`; foundation suite still green.

## Backend gaps (see reports/backend-gaps/)

None (`reports/backend-gaps/ar-notes.md`); no test is skipped.

## Follow-ups

- The default composer does not show draft attachments; the note picker lists attached notes itself (with a count
  badge). Once the `composer` feature shows `NoteAttachment`s, the picker's "attached" list may be redundant.
- AI help preselects a concrete model when the user has no default chat model, which bypasses an admin's
  `notes.assistModelId`; the instance does not expose whether one is set. A public hint (e.g. in `/instance`) would
  let "Default model" be the safe default.
- There is no list-level realtime event for notes (only `note:<id>`); the list refreshes on focus and reconnect.
- User grants' `principal` carries no email, so existing people in the share dialog show only their name.
- Admin settings for notes (`/admin/settings/notes`) belong to the admin-settings task.

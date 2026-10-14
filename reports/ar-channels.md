# ar-channels
Status: done

Channels are built on Atrium API v1 (`usesServerApi = true`): the Channels sidebar tab with unread and mention
badges, the channel list, channel pages with threads, reactions, pins, typing, read markers, @mentions of people and
models (model replies stream into the thread), attachments, search, settings, members, archive and delete, all kept
live over the `channel:<id>` realtime topic. The package was a registered stub; it uses only the new core (typed
client, session, realtime) and the message-render seam. The old client, old models and socket events are not used.

## Implemented

**State**
- `ChannelDirectory` (store, started in `onSignedIn`): `GET /channels?sort=-lastMessageAt` (all pages up to 500),
  subscribes the `channel:<id>` topics of the first 100 listed channels and counts `channel.message_created` by others
  (top-level → unread, a mention of me → mention, capped at 100) unless that channel is open and visible (rule 16);
  applies `channel.unread_changed`, `channel.changed` (archived ones leave the list), `channel.deleted`, ended topics;
  refetches on reconnect and when the tab is shown (new grants have no event).
- `ChannelRoom` (one per open channel): channel + newest 50 top-level messages, older pages on scroll (`before`),
  catch-up after reconnect (newest page merged, or replaced when there is a gap), the open thread (parent + all reply
  pages), pins, typing (5 s, pruned by timer), streaming model replies by thread, pending/failed sends. Applies every
  `channel:` event: created / updated / deleted (incl. tombstones and the second delete), deltas (only while
  `streaming`), `reaction_changed` (deriving `reactedByMe`), typing (others only), `channel.changed` (refetch for my
  role), `channel.deleted`, `unsubscribed` (`access_revoked`, `deleted`, `feature_disabled`).
- Sending: optimistic, with a client UUIDv7 `id` that is also the `Idempotency-Key` (rule 6): the message shows at
  once ("Sending…"), and a failed send offers Retry (same id and body) and Discard.
- Read marker (rule 15): while the page is visible and scrolled to the bottom, the marker moves forward to the newest
  seen message (main list or open thread), debounced; the "New" divider is placed at open; "Mark unread" moves the
  marker back to just before a message and holds it while the channel stays open.
- Typing (rule 17): `Realtime.publish("channel:<id>", "channel.typing", {channelId, parentId})` at most every 3 s;
  "Ada is typing…" in the main list or the thread it belongs to.

**Screens**
- Sidebar tab "Channels" (`SidebarTab`, order 10, gated `feature = "channels"`, `permission = "features.channels"`):
  rows with `#`/lock icon, bold when unread, `@n` mention badge and unread badge (with screen-reader text), "New
  channel" (+, only with `workspace.channels`), "Browse channels". The tab badge sums unread counts ("99+").
- `/channels`: search (name and description, 2+ letters), All / Owned by me / Shared with me (`ownership`), Archived
  toggle, role / access / archived tags, unread badge, last activity, "Show more"; "New channel" (`?new=1` from the
  command palette's "New channel").
- New channel dialog: the server's name rule previewed ("It will be #release-team"), client-side check (spaces,
  first character, length), `409 channels.name_taken` on the field, description (1,000), private or everyone (only
  with `sharing.channels_public`).
- `/channels/<id>` (fill page; top bar shows `#name`; selects the Channels sidebar tab): header (name, description,
  Search, Pinned, Members, Settings), "This is the start of #name", day separators, the "New" divider, runs of
  messages by the same author, "Show older messages" / scroll-up loading, "Jump to latest", typing line, composer.
  404/403 → "Channel not found"; a channel deleted or access lost while open → a notice and no composer; archived →
  read-only notice.
- Message: avatar (models get a bot avatar and a "model" tag), time, "(edited)", Markdown body through
  `Seams.messageView` (mention tokens shown as `@Name`; a streaming model reply gets the caret), attachments (images
  inline, files as download links), "Writing…", "Stopped", failure text, Stop (triggering user or writer),
  reactions (pressed when mine, toggle on click, the label names who reacted, loaded on hover/focus), "n replies · last
  5m" or "mock is replying…", and a toolbar shown on hover/focus/tap: React (quick emoji + any emoji or `:shortcode:`),
  Reply in thread, More (Edit, Pin/Unpin, Mark unread, Copy text, Copy link, Delete with confirmation). Offered actions
  follow rules 3, 7, 8, 12-14 (`ChannelsLogic.canEdit/canDelete/canPin/canReact/canStop`).
- Thread side panel (`?thread=<id>`, 400 px; covers the channel under 900 px): the top-level message, replies, typing,
  reply composer. Posting a top-level message that mentions a model opens its thread.
- Composer: growing textarea, Enter sends (the user's send-with-Enter setting), `@` picker (listbox with
  `aria-activedescendant`; arrows, Enter/Tab, Escape) over usable models (`ModelCatalog`) and people (`GET /directory`;
  local filter under 2 letters, server search from 2); the text keeps `@Name` and is sent with `<@user:ID>` /
  `<@model:ID>` tokens; attachments (`POST /files` `purpose=channel_attachment`, progress, at most 10); 20,000-character
  limit; edit mode (Save/Cancel, Escape).
- Settings dialog: About (writers rename and describe with `If-Match`; 412 refetches), facts (owner, created, my
  role), owner actions Archive / Reopen and Delete (confirmations). Members: the owner edits everyone (none / read and
  post / moderate, the public options only with `sharing.channels_public`), people and groups as Member (read) or
  Moderator (write) with field errors from 422; moderators see the list read-only; members see the owner and their role.
- Pins sheet (newest pin first) and Search sheet (`q` over messages and replies, "in a thread"); a result opens its thread.

## Screens and flows (screenshot paths)
All in `reports/ar-channels/`, 1440×900 and 390×844 unless noted (looked at: tokens, JetBrains Mono, dark teal; no
overflow between 320 and 1440 px, checked by `noSidewaysScroll` on the channel and the list).
- `sidebar-empty-*`, `sidebar-unread-*` (Bea: `@1` mention and `2` unread, tab badge), `create-dialog-*`
- `channel-*` (Markdown, edited, reactions, reply counts), `channel-thread-*` (model reply in the thread; phone: the
  panel covers the channel), `live-typing-1440` ("Bea … is typing…")
- `pins-*`, `settings-*`, `members-*` (owner editor), `members-member-*` (member view), `index-*`, `index-archived-*`,
  `access-removed-1440` (Bea after losing access)

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- Unit (`./gradlew build`, Chrome headless): 18 new in `src/jsTest/kotlin/atrium/features/channels/` (14
  `ChannelsLogicTest`: names, mention display/encode/edit round trip, `@` query, candidates, timeline order, deltas,
  rows/divider/runs, read marker, unread counting, typing, emoji, permissions; 4 `ChannelsModelsTest`: real server
  answers and realtime frames recorded by `e2e/channels/support/record.mjs` decode, and the room reducer applies the
  recorded created → model placeholder → delta → completed → reaction → typing frames). Whole project: 450 tests, 0
  failures; build clean (compile with warnings as errors, ktlint, bundle).
- E2E `e2e/channels/` (each file on a fresh server; `*.env` turns the feature on and tunes the mock):
  - `1-channels.mjs` (20 steps): CHAN-1, CHAN-3 (invalid name, name taken), CHAN-13 Markdown, CHAN-14 edit, CHAN-26/27
    reactions, CHAN-11 thread, CHAN-21 model mention via `@` picker, CHAN-29 pins, CHAN-9 attachment download, CHAN-35
    search, CHAN-32 mark unread, CHAN-15/16 delete and tombstone, rename/describe, CHAN-34 archive and reopen, list
    search, CHAN-36 delete channel; axe on 5 screens, overflow checks.
  - `2-live.mjs` (11 steps, two browsers): members editor, CHAN-30 live unread badge, CHAN-2 no "New channel" for a
    user, CHAN-17 mention badge, CHAN-31 divider and cleared badges, CHAN-13 live message (< 1 s), CHAN-33 typing,
    CHAN-26 live reactions and who reacted, CHAN-6 member limits, CHAN-14/15 live edit and delete, CHAN-40 access removed
    while open.
  - `3-models.mjs` (5 steps): CHAN-21 streaming into the thread ("mock is replying…", text grows), CHAN-23 Stop keeps
    the text, a mention in a thread answers in that thread, a member gets no Stop on someone else's reply.
  - `4-off.mjs` (2 steps): CHAN-2 feature off: no tab, `/channels` and channel pages 404, no channels requests.
- Results: `scripts/e2e.sh 22540 channels 3` → 3/3 runs passed on SQLite (an earlier series had a flaky step: a toast
  covered the lowest menu item; the helper now picks menu items with the keyboard). Postgres
  (`scripts/pg-fresh.sh 22548`) → 1/1 passed. `scripts/e2e.sh 22540 foundation` → passed (reports/ar-core restored
  afterwards). One start of the prebuilt server once failed with "No native library found" for SQLite (environment);
  the rerun passed.
- `grep` over the feature, its tests and e2e finds no `atrium.core.{api,auth,config,settings,socket,streaming,chat,seams}`,
  no `socket.io`, no old paths or snake_case fields.

## Shared-file edits
None. (The channel page calls `ShellState.selectTab("channels")`, an existing shell function; `e2e/channels/README.md`
was replaced by the tests.)

## Backend gaps (see reports/backend-gaps/)
None (`reports/backend-gaps/ar-channels.md` lists notes that are not gaps).

## Follow-ups
- Direct messages: the design mockup has a "Direct" section, but direct messages are out of v1
  (`spec/open-questions.md` §6); the sidebar shows channels only.
- Presence: `subscribed` carries `presence` for `channel:` topics, but the core realtime client does not expose it
  (only `presence.changed` events); a "who is here" row would need that in core.
- Admin settings `GET/PATCH /admin/settings/channels` (model replies on/off, context size) are not in an admin screen
  yet: that belongs with the admin settings feature (or an `adminTabs` entry later).
- Mentions are shown as plain `@Name` text inside the Markdown (the message-render seam has no mention highlighting).
- The `@` picker offers people from the directory, not only channel members (the server ignores mentions of people
  without access, rule 9).
- Unread counts are live for the first 100 listed channels (topic budget); others refresh on reconnect or when the tab
  is shown.

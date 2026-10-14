# ar-scaffold
Status: done

## Implemented
- **Six stub packages**, registered in `Registry.kt` after the existing features: `atrium.features.channels`
  (`ChannelsFeature`), `calendar`, `automations`, `notifications`, `telemetry`, `evaluations`. Each is an object with
  `id` and `usesServerApi = false`, plus a KDoc naming its spec and scope. The registry unit test's manifest lists the
  six new ids.
- **CSS**: `src/jsMain/resources/features/{channels,calendar,automations,notifications,telemetry,evaluations}.css`
  (header comment only), linked from `index.html` after the others.
- **E2E folders**: `e2e/<name>/README.md` for the six. A full run (`scripts/e2e.sh <port>` with no suite) skips a
  folder that has no `*.mjs` yet ("no tests yet, skipped"); naming an empty suite still fails, as before.
- **Hooks checked against the specs** (channels, calendar, automations, notifications, telemetry, evaluations). Already
  present: top-bar items (bell), settings tabs with `feature` (notification preferences, `my_usage`), admin tabs
  (dashboards, ratings, leaderboard), reply actions, routes, and Main/Workspace sidebar entries (calendar,
  automations), `onSignedIn`/`onSignedOut` (realtime counts). Arena reveal needs no new hook: the message carries
  `arena`/`rating`, and the server's `chat.messages_changed` reloads it (chat-thread already handles that event).
  Added, all backwards compatible (new members with defaults):
  - `Feature.sidebarTabs: List<SidebarTab>` (`id`, `label`, `component: FC<SidebarTabProps>`, `order`, `badge`,
    `feature`, `permission`, `show`): a sidebar tab after Chats and Workspace, as the design mockup draws Channels.
    `Registry.sidebarTabs(me)`; the shell renders the tab and its panel.
  - `SidebarEntry.badge: FC<Props>?` (a live count at the end of a nav row, hidden in the rail) and kit
    `TabItem.badge` (count after a tab label; used by sidebar tabs). `/dev/kit` shows an example.
  - Admin sub-pages: the admin frame's route is now `/admin/:tab/*`, so `/admin/usage/users` stays on the `usage` tab
    inside the frame (ratings detail, dashboard drill-down, the notification link `/admin/settings/webhooks`).
  - Reply actions now also render in chat-thread's compare columns (multi-model and arena siblings). Without this,
    arena siblings couldn't be rated.
- **CONVENTIONS.md**: §3.1 "Where each kind of UI goes" (a hook per kind of UI, sidebar tabs, badges, admin
  sub-pages); §8 reply actions in compare columns, `chatId` null in temporary chats, arena reveal; the "where we are"
  note on the stubs; §12 the e2e skip rule.

## Screens and flows (screenshot paths)
- `reports/ar-scaffold/shell-1440.png`, `shell-390.png`: the signed-in shell, unchanged (the stubs are not mounted;
  sidebar tabs are still Chats, Workspace).
- `reports/ar-scaffold/kit-tab-badge-1440.png`, `kit-tab-badge-390.png`: `/dev/kit` tabs with a badge (teal
  `ui-badge`, JetBrains Mono; accessible name "Interface 3 new"; arrow keys move focus onto it).
- Checked with a one-off script against a fresh atrium-server: tab text and badge colour; keyboard focus; axe (no
  serious violations); no sideways scroll at 320–1440 px; `/admin/users/some/deeper/page` stays in the admin frame
  on the Users tab; `/admin` goes to `/admin/users`. 3/3 steps, 0 problems. The script isn't committed: it checks the
  shell, not a feature suite.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- `./gradlew build`: green (Kotlin warnings as errors, ktlint, unit tests in Chrome headless, production bundle with
  no webpack warnings). Unit tests: 432 in total, 0 failures. `RegistryTest` has new checks: the manifest with the
  six new ids, sidebar tab ids unique and not `chats`/`workspace`, and `/admin/usage/users/42` resolving to
  `/admin/:tab/*` with `tab=usage`.
- Foundation e2e, SQLite (`scripts/e2e.sh 22530 foundation 3`), final build: **3/3 runs passed**, each file 0
  problems (1-shell 15/15, 2-session 6/6, 3-realtime 6/6, 4-runs 6/6).
- Foundation e2e, Postgres (`scripts/pg-fresh.sh 22538`, `ATRIUM_DB_RESET`): **1/1 passed**, 0 problems.
- Flaky test, and it was already flaky before my changes: `foundation/3-realtime.mjs`, step "the server restarts…",
  sometimes times out on "event after the restart". After the restart, a rename doesn't reach the sidebar. It failed
  once in my first 3-run batch and once in 5 runs of that file alone. On the base commit `46d6979`, without my
  changes, it also failed 1 of 8 runs with the same error. My diff doesn't touch the realtime client or the
  sidebar's chats panel.

## Shared-file edits
- `src/jsMain/kotlin/atrium/core/ui/Tabs.kt`: `TabItem.badge: FC<Props>? = null`, rendered in `span.ui-tab-badge`.
- `src/jsMain/resources/css/kit.css`: one rule `.ui-tab-badge`.
- `src/jsMain/resources/css/shell.css`: `.shell-nav-badge` (and hidden in the collapsed rail).
- `src/jsMain/kotlin/atrium/features/chatthread/MessageRow.kt` (chat-thread): `CompareRow` renders
  `Seams.replyActions` per column, next to Copy.
- `scripts/e2e.sh`: a run of every suite skips folders without tests.
- `src/jsMain/kotlin/atrium/app/{Feature,Registry,Shell,Builtins}.kt`, `app/pages/{Frames,DevKitPage}.kt` (the app,
  this task's area): the hooks above, the badge example in the kit.

## Backend gaps (see reports/backend-gaps/)
None: this task makes no API calls of its own.

## Follow-ups
- Flaky `foundation/3-realtime.mjs` (see Tests). It needs someone who owns the sidebar or realtime code. A likely
  suspect: `SidebarStore.reload()` from `Realtime.onReconnect` is still fetching when the rename's `chat.updated`
  patches the row, and the fetch then writes back the stale page (its stale-edit guard counts only local edits). Not
  confirmed.
- `admin-settings` could read its section from the sub-path (`/admin/settings/webhooks`, the link in notification
  kind `system`) now that the route allows it. Today it uses `?section=`.
- Feature tasks: the `order` of Main sidebar entries in use: New chat 0, Notes 20, Images 30.

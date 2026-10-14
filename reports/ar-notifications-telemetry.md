# ar-notifications-telemetry
Status: done

## Implemented
Both packages are on Atrium API v1 only (`Server.notifications`, `Server.telemetry`, `Auth`, `Realtime`,
`ModelCatalog`) and have `usesServerApi = true`. The registry is unchanged.

**Notifications** (`features/notifications/`, spec `features/notifications.md`)
- **Bell** (top-bar item, order 80): an `IconButton` with an unread badge (`99+` above 99; the accessible name says
  "Notifications, 3 unread", `999+` where the server stops counting). The count is live: `Inbox` listens to
  `notification.created` (+1 for a new notification; a fold into an unread one leaves the count alone),
  `notification.changed`, `notification.deleted`, `notifications.read_all` and `notifications.cleared`, and asks the
  server again (`limit=1`, debounced) after events whose effect on the count a list can't know. It refetches on
  reconnect.
- **Panel** (kit `Popover`, dialog role, focus moves in and Escape returns it to the bell): the latest 15, an
  All/Unread switch (each list is its own keyed component on its own feed), mark all read, "See all notifications",
  and a link to the preferences. A row shows the kind's icon, title with `×3` for folded events (NOTIF-10), body,
  kind · actor · time, and an unread dot. Clicking a row marks it read and opens its link (in-app paths only,
  `safeAppPath`); its button marks read/unread.
- **`/notifications` page**: All/Unread, a kind filter (kinds of features that are off are hidden, `system` only for
  admins), "Load more" paging (20 per page, ordered like the API), mark read/unread and delete per row, mark all
  read, "Clear read" and "Clear all" behind a confirmation. Every list on screen is a `NotificationFeed` that the
  realtime events update through the pure `Feed` reducer (upsert and move to top, filter-aware, never inserting
  below an unloaded page).
- **Settings › Notifications**: a table of kinds × In app / Webhook switches, each saved as a one-switch merge
  patch (NOTIF-16), shown at once and rolled back on error; `webhookDisabled` can't be forwarded (NOTIF-17).
  **Personal webhook**, offered only with the feature `user_webhooks` and the permission `features.webhooks`
  (feature on but permission missing: a note; feature off: nothing): receiver URL with checks before sending
  (http(s), ≤ 2048 characters, no user info or fragment) and the server's `422 address_not_allowed` / `unresolvable`
  shown on the field; a deliveries switch; the signing secret shown once after creating or "New secret", with Copy;
  status (Sending / Paused / Turned off with the reason: failures or 410 Gone); last delivery, last success, failures
  in a row; "Send test" with the outcome (rate limit handled); Remove; a "Verifying deliveries" explanation of the
  signature headers. A `webhook_disabled` notification reloads the section.
- Palette commands "Show notifications" and "Mark all notifications read". The reply chime stays in
  settings-account (rule 7: the client plays its own sound for hidden tabs).

**Telemetry** (`features/telemetry/`, spec `features/telemetry.md`)
- **Admin › Usage** (`/admin/usage`, sub-pages `/admin/usage/activity`, `/admin/usage/records`), with one filter row
  above everything it scopes: date range (24 h hourly, 7/30/90 days daily, 12 months weekly, all in whole UTC
  buckets; or a custom range of UTC days, checked for order and the 400-day limit), model, group, kind, source, and a
  user chip set by drilling into a row. Filters are kept per browser tab (`sessionStorage`).
  - **Overview**: freshness (`dataUntil`, hourly/daily rollups, "no rollup has run yet"), tiles (requests with error
    rate and stopped, tokens in/out, estimated cost in the configured currency, active users, average duration and
    time to first token), **usage over time** (metric: requests, tokens, input, output, cost, users, errors, average
    duration; split by model, user, group, connection, kind or source with the top 5 plus "Other"), and the **top**
    table (by model, user, group, connection, kind or source; ordered by tokens, requests, cost, users or errors)
    with an inline bar, an "Other" row, "Show only …" drill-down and, for users, a link to their records. Deleted
    items show as "Deleted user" etc. **Export CSV** links `/admin/usage/export` for the range, model and user.
  - **Live activity**: online now, active in 5 minutes, replies in progress, replies by model, recently active
    people; refreshed every 15 seconds.
  - **Records**: raw records newest first, with the range, user, model and kind filters plus status, "Load more",
    and `?runId=` / `?chatId=` / `?userId=` drill-in.
- **Settings › My usage** (`feature = "my_usage"`): 7/30/90 days, tiles, a stacked daily chart of input and output
  tokens, per-model table; costs only when the server sends them (`showCostToUsers`); `403 feature_disabled` shown
  as a note.
- **Charts** are our own SVG components (`Charts.kt`): columns (stacked with a 2px gap, rounded data end), 2px lines
  with end dots for metrics that don't add up, hairline grid, round ticks, spaced x labels, a legend for two or more
  series, one tooltip with every series at the bucket on hover or with the arrow keys (the plot is focusable and
  announces values), and a "Show table" view with every value. Drawn at the measured width. Series colours follow
  the entity, not its rank (`assignColors`, remembered per dimension); the 8-slot categorical palette in
  `telemetry.css` was checked with the dataviz validator against the dark panel (lightness band, chroma, ≥ 3:1
  contrast, adjacent CVD ΔE ≥ 13, normal ΔE ≥ 19); slot 1 is the accent teal stepped down into the band, "Other" is
  neutral grey.
- Palette commands "Usage dashboard" and "Live activity" (admins). Prices, tracking switches and currency stay in
  Admin › Settings › Usage (admin-settings).

## Screens and flows (screenshot paths)
All in `reports/ar-notifications-telemetry/`, each at 1440 and 390 (`-1440.png`, `-390.png`):
- `notifications-panel`: the bell's panel with a folded mention (×3), shares and a finished reply
- `notifications-page`, `notifications-page-one`: the page with read and unread rows; after clearing, one new arrival
- `notifications-settings`: preferences and the webhook with its one-time secret (the 390 shot is after the
  phone-viewport reload, so the secret is gone, as it should be); `notifications-settings-no-webhook`: feature off
- `usage-overview`, `usage-split` (chart split by model, keyboard tooltip), `usage-activity`, `usage-records` (one
  run's records), `usage-mine`

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- Unit: 19 new (`NotificationsTest` 11: page decoding with folded and unknown kinds, feed upsert/order/filter/paging
  boundary, read/unread, read-all with `before`, clear, unread delta and badge text, one-switch patches, defaults,
  webhook URL checks, status and test-result texts; `TelemetryTest` 8: presets in whole UTC hours/days/ISO weeks,
  custom ranges, filter persistence, ticks, stacking, colour stability, number/label formats, decoding the
  dashboard answers). Whole suite 451, green in `./gradlew build`.
- E2E (`scripts/e2e.sh 22570 notifications telemetry 3`, each file on a fresh server):
  - `notifications/1-inbox.mjs` (channels on): NOTIF-28, NOTIF-13, NOTIF-1, NOTIF-10, NOTIF-5, a second tab's change
    followed live, NOTIF-2, NOTIF-3, NOTIF-12, NOTIF-4, NOTIF-6, NOTIF-7, keyboard; axe, overflow.
  - `notifications/2-preferences.mjs`: NOTIF-15, NOTIF-16, NOTIF-18 (in-app part), NOTIF-20, NOTIF-19, NOTIF-26,
    remove, NOTIF-27 (permission and feature); axe, overflow.
  - `telemetry/1-dashboard.mjs` (about 5.5 min: it waits for the server's first rollup, 5 minutes after start):
    TEL-1, TEL-17, TEL-19, TEL-7, TEL-10, TEL-11, TEL-12, TEL-14, TEL-15, TEL-9, custom range check, TEL-16, TEL-22,
    TEL-20, TEL-18, TEL-21; axe, overflow.
  - SQLite: 3/3 runs passed in a row (after fixing a panel race that failed 2 of the first 3 runs: switching to
    "Unread" rendered the other list's rows for one frame; the inbox file then passed 5/5 alone and 3/3 in the
    sequence). Postgres (`scripts/pg-fresh.sh 22578`): 1/1 passed.
  - `foundation`: 1/1 passed (its screenshots in `reports/ar-core/` restored afterwards).
- `grep` over the owned paths finds none of the retired client (`core.api`, `core.socket`, `core.streaming`,
  `core.chat`, `core.seams`, `SessionUser`, old paths, socket.io). `scripts/check.sh` ok.

## Shared-file edits
- `src/jsMain/kotlin/atrium/core/ui/Icons.kt`: two icons added, `IconName.Bell` (the bell, notifications tab) and
  `IconName.Chart` (usage tabs). Backwards compatible; `/dev/kit` lists them automatically.

## Backend gaps (see reports/backend-gaps/)
None found: every endpoint and event used behaved as `spec/` says, so there is no `reports/backend-gaps/` file for
this task.

## Follow-ups
- **"Send test" is not run end to end.** Personal webhooks reach public addresses only (rule 9; documentation ranges
  are blocked too), so a test delivery from e2e would leave the machine. The suite saves a webhook in the IPv6
  discard prefix with deliveries off and never clicks "Send test"; the result text is unit-tested. For the same
  reason NOTIF-21–25 (signatures, retries, turning off after failures, re-enabling) have no e2e; the status texts are
  unit-tested.
- **Generated client: 32-bit counters.** `costMicros`, token totals and `requests` decode as `Int`; a summary above
  2,147,483,647 (for example USD 2,147 of cost, or 2.1 billion tokens over a year) would fail to decode. `gen-api`
  (core) should map these integer fields to `Long`.
- **Admin notification settings** (`/admin/settings/notifications`: retention days, max per user, coalesce minutes;
  NOTIF-30) have no screen yet; they belong in Admin › Settings (admin-settings).
- **E-mail**: the server offers no e-mail channel, so the preferences show In app and Webhook only.
- The server's rollups are not configurable and first run 5 minutes after start, so the dashboard e2e file takes
  about 5.5 minutes per run.
- On phones the usage filter row is tall (five selects); a "Filters" disclosure would shorten it.

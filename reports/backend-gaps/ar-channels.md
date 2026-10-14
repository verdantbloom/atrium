# Backend gaps found by ar-channels

None. Every channels flow (create, post, edit, delete and tombstones, threads, reactions, pins, attachments, search,
read markers, typing, model replies and stop, settings, members, archive, delete, the feature gate) ran against
atrium-server `main` (prebuilt `_server/build/install/atrium-server`) as `spec/features/channels.md` and
`spec/realtime.md` describe, on SQLite and Postgres; no e2e step is skipped (`grep -rn "BACKEND-GAP" e2e/channels`
finds nothing).

Notes that are not gaps (the spec allows them; the UI handles them):

- When a member loses access while the channel is open, the server first sends `channel.changed` (the access
  changed) on `channel:<id>`, so the page's refetch of `GET /channels/{id}` answers `404` before `unsubscribed`
  (`access_revoked`) arrives. This is the spec's edge case "their next HTTP call returns 404"; the page shows "You no
  longer have access" either way. `e2e/channels/2-live.mjs` declares that 404 as expected.
- `Channel.access` is present for writers too, not only owners (`AccessControlNullable`: "Present for callers with
  write access; null for readers"), so moderators see the member list read-only.
- Direct messages are out of v1 (`spec/open-questions.md` §6, `spec/REVIEW.md`); there is no endpoint for them.

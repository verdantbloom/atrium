# Backend gaps found by ar-notes

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

**None.** Every notes endpoint, the `note:<id>` topic (handshake, `yjs.sync` / `yjs.saved` / `yjs.error`,
awareness, `note.changed`, `note.deleted`, `note.access_revoked`, `unsubscribed`) and the HTTP Yjs fallback behaved as
`spec/features/notes.md`, `spec/realtime.md` and `openapi.yaml` describe in every flow the e2e suites
(`e2e/notes/1-notes.mjs`, `e2e/notes/2-collab.mjs`) exercise. No test is skipped.

Observations (not gaps; nothing in the spec asks otherwise):

- A user grant's read-only `principal` is a `UserRef` (id, name, avatar), without the email, so the share dialog shows
  emails only for people added in the current session (from `GET /directory`).
- When a subscriber loses access, the server sends `note.changed` (`changes: ["access"]`) on the topic before
  `note.access_revoked`; the client waits briefly before refetching the note so that it does not ask for a note it can
  no longer read.

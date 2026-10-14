# Backend gaps found by ar-chat

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

## ar-chat-1: a new version of the first question is refused

- **Endpoint:** `POST /api/v1/chats/{chatId}/messages` (`sendMessage`).
- **Request:** in a chat Q1 → A1 → …, editing Q1 as a new version: `{"id":"<uuid7>","parentId":null,
  "content":"How are lighthouse lenses made?","models":["mock"]}` (the edited message's own `parentId`, which is
  `null` for the first question; `spec/features/runs.md` rule 9: "Edit as new branch is a send with the edited
  message's `parentId`").
- **Expected:** `201` and a second root: `spec/features/chats.md` rule 16 ("A chat may have several roots (editing the
  first question)") and rule 17/`siblingIds` ("Children of this message's parent (the roots, for a root)").
- **Actual:** `422 validation_failed`, field `parentId` code `required`, "The chat already has messages; reply to one
  of them." — `spec/features/runs.md` rule 2 says `null` is allowed "only while the chat has no messages". The two
  spec files disagree; the client follows chats.md (the only way to ask the first question again).
- **Test:** `e2e/chat-thread/1-thread.mjs`, step "a new version of the first question" — marked
  `// BACKEND-GAP ar-chat-1` and skipped. RUN-47 (a new version of a later question) is tested and passes.

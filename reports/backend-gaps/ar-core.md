# Backend gaps found by ar-core

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

## ar-core-1: tools that need confirmation run without asking

- **Endpoint:** `POST /api/v1/chats/{chatId}/messages` (`sendMessage`), `Accept: text/event-stream`.
- **Request:** a chat with model `mock-tools`, body
  `{"parentId":null,"content":"Make a note","models":["mock-tools"],"toolIds":["builtin:note_create"]}`.
- **Expected:** `builtin:note_create` is marked "Confirmation: yes" (`spec/streaming.md` §6.4 table,
  `spec/features/tools.md` built-in tools table). Per `streaming.md` §6.3 and §7 the call goes
  `tool_call.started` → `tool_call.updated` with status `pending_approval` → `input.requested`
  (`request.kind: "tool_confirmation"`), the run status becomes `waiting_input`, and the call runs only after
  `POST /runs/{runId}/inputs` with `decision: "approve"` (`spec/features/runs.md` RUN-22).
- **Actual:** status 200, the stream has no `input.requested` and no `pending_approval`: `tool_call.started` →
  `tool_call.updated` (`running`, twice) → `tool_call.updated` (`succeeded`, the note is created) → the reply
  completes. The note exists although nobody approved it.
- **Test:** `e2e/foundation/4-runs.mjs`, step "a tool that needs confirmation waits for Allow" — marked
  `// BACKEND-GAP ar-core-1` and skipped. The client side (pending inputs in `RunView`, `RunStream.confirm`, the
  Allow / Deny buttons of the default chat page) is covered by unit tests (`RunReducerTest.inputRequestsOpenAndResolve`).

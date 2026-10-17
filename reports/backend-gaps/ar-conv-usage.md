# Backend gaps found by ar-conv-usage

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main` at `19702a0`, 2026-10-16), started by `scripts/backend.sh` with `owc mock-llm`.

## ar-conv-usage-1: the context measure counts tools the reply does not count, so `nextAction` is wrong

- **Endpoint:** `GET /api/v1/chats/{chatId}/context` (`getChatContext`), then `POST /api/v1/chats/{chatId}/messages`.
- **Request:** model `mock` with `params.contextWindow: 4000` (budget 3,000, trigger 80 % = 2,400), a chat whose
  history is about 2,000 tokens (12 imported turns), default settings (summaries on, no tools chosen).
- **Expected:** `features/context-usage.md` rule 17: `nextAction` is "for the next send without its draft:
  `summarize` when summaries are on, `used` exceeds `triggerPercent` of `budget` and older messages beyond the kept
  recent ones exist". Rule 20: the reply summarises when "the system message, the history …, the attachments and the
  new message exceed `triggerPercent` of the budget". So a `summarize` answer means the next reply summarises
  (CTX-13 relies on it), and the meter (rule 18: `used + draft` against the trigger) predicts the same thing as the
  reply.
- **Actual:** `200` with `parts: {"system":0,"summary":0,"history":~2000,"attachments":0,"tools":815}`,
  `used` ≈ 2,815, `percent` ≈ 94, `nextAction: "summarize"`. The next reply makes **no** summary (no
  `context_summary` status step, no `context.summarized`, `GET …/context/summary` stays `{"items":[]}`): the reply's
  own trigger leaves out the 815 tokens of built-in tool definitions, which it does not send to this model either
  (its upstream `prompt_tokens` are about `used − tools`). Probed by hand on 2026-10-17: after four replies past 80 %
  by the measure, the first summary came only when `used − tools` passed 2,400.
- **Effect in Atrium:** the meter's ring and "Older messages will be summarised on the next reply" show a few turns
  early; nothing is worked around in the UI (it shows the server's measure and `nextAction`).
- **Test:** `e2e/chat-thread/7-context.mjs`, step "CTX-13/rule 17: when the measure says summarize, the next reply
  summarises" — marked `// BACKEND-GAP ar-conv-usage-1` and skipped (`BACKEND_GAP_AR_CONV_USAGE_1 = true`). Enabled
  it fails with "nextAction was summarize, the reply made 0 summaries (tools part 815)".
- **Fix (either):** count in `parts.tools` only the tool definitions the reply would send for that chat and model, or
  count the same parts in the reply's trigger as in the measure.

# Backend gaps found by ar-evaluations

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection and
`ATRIUM_MODELS_ARENA_ENABLED=true`.

## ar-evaluations-1: regenerating an arena reply reuses the sibling's model

- **Endpoint:** `POST /api/v1/chats/{chatId}/messages/{messageId}/regenerate` (`regenerateMessage`), on a reply
  of an arena model.
- **Request:** an arena `{"kind":"arena","id":"blind","name":"Blind test","arena":{"candidateModelIds":["mock","mock-reasoner"]}}`
  (both candidates usable by the user). The user sends one question to `blind`, waits for the reply, then
  regenerates that reply with body `{}` (the app sends `{"id":"<new uuid>"}`; same result).
- **Expected:** `spec/features/models.md` rule 41: "the server picks uniformly at random among the usable
  candidates, leaving out actual models already used by sibling replies (same parent message) of the same arena
  model while unused ones remain"; acceptance criterion **ARENA-5**: "Regenerating an arena reply whose sibling used
  `a` picks `b` when the candidates are `a` and `b`." So the second reply is always by the other candidate, and
  rating both replies forms a comparison (`spec/features/evaluations.md` rule 8, **EVAL-10**; user story "I chat
  with the arena, regenerate to get a second answer, rate both, and only then see which models answered").
- **Actual:** status 200 and the regenerated reply (same `parentId`, `model: "blind"`) is usually written by the
  **same** candidate as its sibling. Rating both replies (`PUT …/rating`) shows `actualModel.id` equal on both and
  `comparisons: []`. Counts over fresh chats: 6 of 6, 7 of 8 with the first reply not revealed, 6 of 8 with it
  revealed (rated and the rating removed) before regenerating: 19 of 22 regenerations reused the sibling's
  candidate, where the spec allows none. One send to the same arena twice is not a way round it: duplicate
  `models` are removed (`features/runs.md` rule 6).
- **Test:** `e2e/evaluations/2-arena.mjs`, step "ARENA-5/EVAL-10: regenerate an arena reply, rate both versions: two
  models, one comparison", marked `// BACKEND-GAP ar-evaluations-1` and skipped (it passes only in the rare runs
  where the server happens to pick the other candidate). Blind comparisons themselves work and are covered through
  a valid path: one question sent to two different arena models at once (step "EVAL-10: two arena answers to one
  question…" and the leaderboard of `3-admin.mjs`).

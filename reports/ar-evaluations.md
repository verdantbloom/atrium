# ar-evaluations
Status: done

## Implemented
Feature `evaluations` (`atrium.features.evaluations`, `usesServerApi = true`), built new on Atrium API v1 (there was
no older evaluations screen to port: the package was a registered stub). It uses only the new core: the generated
client (`Server.evaluations.*`), `Auth` (`feature("ratings")`, `can("chat.rate")`), `ModelCatalog`, `Realtime`
(`rating.changed`), the conversation seam (`Seams.conversationStore`) and the kit.

- **Rating a reply** (reply action `evaluations.rate`, order 20, also in multi-model and arena compare columns):
  thumbs up and down (`aria-pressed`, tooltips, feature-local thumb glyphs styled like the kit's `IconButton`). A
  click rates at once (`PUT …/messages/{m}/rating`, 201 then 200) and opens "Rate this reply": Good/Bad, the reasons
  that fit the value (rule 3; the other side's reasons are dropped when switching), tags (comma separated, trimmed,
  de-duplicated case-insensitively, at most 10 of 1–50 characters), a comment with a counter (at most 2000). Save
  sends the whole rating (rule 4: a set, not a patch); field problems of a 422 are shown on their field. Clicking the
  chosen thumb opens the details again; the other thumb switches the value and keeps tags and comment. "Remove
  rating" deletes it (`DELETE`).
- **Who sees thumbs** (rules 1–2, EVAL-2): only on finished replies (completed, stopped, failed with content; not
  while streaming) of stored chats (`chatId` null in temporary chats) owned by the signed-in user, with the `ratings`
  feature on. Without `chat.rate` an unrated reply shows nothing and a rated one shows only its thumb, which opens a
  dialog that can only remove the rating (removal needs only the feature).
- **Live**: a `Ratings` store keeps what this tab learnt (PUT/GET answers, `rating.changed` events from other tabs or
  an admin's deletion, EVAL-25) over the message's own `rating`; it is reset on sign-out.
- **Arena** (features/models.md rules 42–43): the reply shows the arena's name (chat-thread's label) and a muted tag
  "Hidden model: rate to reveal"; after rating, "Answered by <model>" from the `PUT` answer's `actualModel` (then from
  the message's `arena.actualModelId` once chat-thread reloads it); it stays after the rating is removed (EVAL-9).
  Picking an arena is the composer's model picker (arena models are in the catalogue).
- **Admin › Evaluations** (`AdminTab("evaluations")`, order 45, no feature guard: rule 13 / EVAL-26), sub-paths
  `/admin/evaluations/{leaderboard|ratings|ratings/<id>|tags}` with kit tabs; filters are kept while switching views.
  - **Leaderboard** (`GET /evaluations/leaderboard`): rank, model (opens its ratings), Elo, wins/losses/ties,
    good/bad, and a **confidence** column: the 95 % Wilson interval of the win rate (ties count half) with a bar and
    "low / medium / high confidence" (computed in the client from the entry's counts; the API has no interval).
    Filters: time (all, last 7 / 30 days, between two days; `to` is exclusive, so the end day is included) and
    minimum comparisons. Summary line with rating and comparison counts, start rating and K.
  - **Ratings** (`GET /ratings`, "Show more" pages): newest first; filters model (chosen or actual, arena ids
    included), good/bad, arena or not, time, and a person ("All their ratings" from a rating; a removable chip). Rows
    show value, "Arena (arena) → model", reasons, tags, comment, who and when.
  - **One rating** (`GET /ratings/{id}`): facts, comparisons ("Beat / Lost to / Tied with"), and the **snapshot**
    (question, attached file names, reply as plain pre-wrapped text, never the live chat); a notice when the chat or
    message was deleted; "Delete" (`DELETE /ratings/{id}`); a 404 shows "This rating is gone".
  - **By tag**: ratings in the range (and model filter) grouped by tag case-insensitively, good/bad overall and per
    model (a native `<details>` per tag). Built from `GET /ratings` (newest 5000, a notice says so when capped).
  - **Export** (`GET /evaluations/export` with model and time filters) saves `atrium-ratings-YYYY-MM-DD.jsonl` (the
    server's file name). **Delete ratings…**: every rating, or those of one model (`DELETE /ratings?confirm=true`).
- **Palette**: "Model leaderboard" and "Reply ratings" (admins).

## Screens and flows (screenshot paths)
All in `reports/ar-evaluations/`, each at 1440×900 and 390×844 (`-1440.png`, `-390.png`); I looked at every one
(tokens, JetBrains Mono, dark teal; nothing overflows):
- `rate-dialog`: the details dialog after a thumbs up.
- `rated-reply`: a reply rated down (pressed thumb in teal).
- `arena-hidden`, `arena-revealed`: an arena reply before and after rating.
- `arena-compare`: two arena answers to one question, rated up and down, both revealed.
- `admin-leaderboard`, `admin-ratings`, `admin-rating-detail`, `admin-tags`, `admin-empty`.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)
- `./gradlew build`: green on the final commit (Kotlin warnings as errors, ktlint, unit tests in Chrome headless,
  production bundle without webpack warnings).
- Unit tests (`src/jsTest/kotlin/atrium/features/evaluations/`, 21 tests in 7 classes) on answers recorded from
  atrium-server (`EvaluationsRecorded.kt`: an arena reply, its rating, the admin detail, a leaderboard): decoding,
  reasons per value (EVAL-4), the PUT body (rule 4), switching, tags and comment limits (EVAL-5), rateable messages
  (rule 2, EVAL-3), local ratings and `rating.changed` (EVAL-25), the reveal, the Wilson interval, time ranges, the
  tag summary, admin sub-paths and filter parameters. Whole suite: 453 tests, 0 failures.
- E2E `e2e/evaluations/` (real atrium-server, this build, `owc mock-llm`; `2-arena` and `3-admin` with
  `ATRIUM_MODELS_ARENA_ENABLED=true`):
  - `1-rate.mjs` (11 steps): thumbs, EVAL-1, EVAL-4/6, switching, EVAL-5, EVAL-7, EVAL-25 (another tab, admin
    deletion), keyboard (Tab, Enter, focus in the dialog, Escape returns focus), reload, EVAL-2 (no `chat.rate`;
    feature off).
  - `2-arena.mjs` (4 steps + 1 skipped gap): pick the arena in the model picker, ARENA-6, EVAL-9 (reveal; stays
    after removal and reload), EVAL-10 (compare columns rated up and down, comparison win/loss).
  - `3-admin.mjs` (13 steps): non-admin refused, EVAL-11/13 (1016 / 1001 / 983, ranks, W/L/T, thumbs EVAL-17,
    interval), EVAL-16, time range, EVAL-19 (model filter by actual and arena id, newest first), EVAL-20, EVAL-21
    (snapshot equals the stored question and reply; after the chat is deleted), person filter, by tag, EVAL-24
    (download parsed, oldest first), EVAL-26, delete one, EVAL-23 (a model's, then all).
  - Every page checked: axe (no serious or critical violations), no sideways scroll at 320–1440 px, no console
    errors, failed requests, unexpected HTTP ≥ 400 or realtime errors.
  - SQLite, `scripts/e2e.sh 22580 evaluations 3`, final build: **3/3 runs passed** (1-rate 11/11, 2-arena 4/4 +
    1 skipped gap, 3-admin 13/13 each run, 0 problems). An earlier 3-run batch on the commit before the last change
    (a render optimisation of the thumbs) also passed 3/3.
  - Postgres (`scripts/pg-fresh.sh 22588`, `ATRIUM_DB_RESET`, a fresh database per file): **1/1 passed**, 0 problems.
  - Foundation suite (`scripts/e2e.sh 22580 foundation`) on the final build: **1/1 passed** (all four files ok).
    Its screenshots in `reports/ar-core/` were restored afterwards (not part of this commit).

## Shared-file edits
None.

## Backend gaps (see reports/backend-gaps/)
- `ar-evaluations-1`: regenerating an arena reply usually reuses its sibling's candidate (features/models.md rule
  41, ARENA-5; 19 of 22 tries), so "regenerate and rate both" rarely forms a comparison. The e2e step is marked
  `// BACKEND-GAP ar-evaluations-1` and skipped; comparisons are tested through one question sent to two arenas.

## Follow-ups
- **Per-tag view on the server**: `GET /ratings` and the leaderboard have no `tag` filter, so "By tag" groups the
  newest 5000 ratings in the browser (counts only, no per-tag Elo). A `tag` query parameter (or a tag summary
  endpoint) would make it exact for any volume and allow a per-tag leaderboard.
- **Confidence on the server**: the interval is a Wilson interval on the win rate computed from the entry's counts;
  an Elo interval (e.g. bootstrap over comparisons) would need the server.
- The arena reveal tag lives in chat-thread's reply action row, which is shown on hover (always on the last reply
  and on touch screens). chat-thread could show `arena.actualModelId` in its own model label after the reveal (today
  the label keeps the arena's name, as the message's `model` stays the arena id).
- No personal "my ratings" page: the spec has none in v1 (rule 15).

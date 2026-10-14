# e2e/evaluations

End-to-end tests of the `evaluations` feature, run by `scripts/e2e.sh <port> evaluations 3`:

- `1-rate.mjs`: rating replies in a chat (thumbs, reasons, tags, comment, switching, removing, live updates, limits,
  keyboard, permissions and the `ratings` feature).
- `2-arena.mjs` (`2-arena.env`: arena feature on): picking an arena, the hidden model, the reveal, a blind comparison.
- `3-admin.mjs` (`3-admin.env`): Admin › Evaluations: leaderboard, ratings with filters, one rating with its
  snapshot, by tag, export, deletion.

`lib/eval.mjs` holds shared helpers (not a test). Screenshots go to `reports/ar-evaluations/`.

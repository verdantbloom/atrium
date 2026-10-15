# Atrium design source

- `chat-shell.html`: the interactive mockup (open it in a browser). Layout, spacing, palette and behaviour
  (centred "Ask anything" bar, collapsible Hermes-style sidebar with projects and sessions) are the reference.
- `shot-empty.png`, `shot-chat.png`, `shot-collapsed.png`, `shot-mobile.png`: the same states (new chat, a chat,
  sidebar collapsed to the rail, phone) in the real app against atrium-server, taken by `scripts/screenshots.mjs`
  with seeded data and fixed replies (see `CLEAN-ROOM.md`). Re-take them with that script when the look changes.

Changes from the mockup, decided by the owner:
- **Font: JetBrains Mono everywhere** (the mockup uses IBM Plex Sans/Mono and Instrument Serif).
- Dark theme only for now; keep the teal accent `#46c7dc` and the mockup's palette exactly.
- Product name: **Atrium**.

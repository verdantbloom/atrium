# Third-party notices

Atrium is our own code. This file lists what it ships or loads from others and anything adapted from another
project, with where the licence texts are. Add a row whenever something is adapted (see `CLEAN-ROOM.md`).

## Bundled libraries (generated)

Every build writes the full list with versions and licence texts into the bundle (`scripts/licences.mjs`, run by
`scripts/dist.mjs` after `./gradlew jsBrowserDistribution`):

- `licences/third-party.txt`: the licence texts, and the licence comments webpack kept in the bundle;
- `licences/third-party.json`: the list the in-app **Licences** page (`/licences`) shows.

The list is read from the bundle itself (its source maps), so it names exactly what ships. At the time of writing:
44 npm packages, among them React, markdown-it, DOMPurify, highlight.js, KaTeX, CodeMirror 6, Yjs and
y-codemirror.next (MIT, BSD-3-Clause, Apache-2.0, ISC and similar permissive licences), and 17 Kotlin libraries
(Kotlin standard library, kotlinx-coroutines, kotlinx-serialization, JetBrains' kotlin-wrappers; Apache-2.0).
`release.sh` ships the same texts in the release tarball.

## Fonts

| Font | Licence | How it ships |
|---|---|---|
| JetBrains Mono | SIL Open Font License 1.1 | The `@fontsource/jetbrains-mono` npm package, bundled; its licence is in the generated list. No web-font CDN. |

## Loaded at run time (not bundled)

| Component | Licence | Use |
|---|---|---|
| Pyodide | MPL-2.0 | Python in the browser, served from this server's `/pyodide/` (`scripts/pyodide.sh`); the MPL text is in the generated list. |
| CPython (inside Pyodide) | PSF-2.0 | The interpreter and standard library Pyodide is built from. |

## Adapted in Atrium's own code

| Our file | Source project | Licence | What was adapted |
|---|---|---|---|
| `src/jsMain/kotlin/atrium/core/ui/Icons.kt` | Feather (feathericons.com, Cole Bemis) | MIT | The geometry of many of the line icons (for example search, note, book, terminal, message, image, users, link, paper clip, globe), redrawn as our own shorter path data. The logo (`Mark`) and the remaining icons are ours. Licence text: [`licences/feather-MIT.txt`](licences/feather-MIT.txt); also in the generated list and on the licences page. |

## Allowed references, nothing copied

- Pyodide's documentation: how to load and run Pyodide in a worker (`features/messagerender`).
- Parrot (MIT): allowed for voice-setting ideas (`features/memoriesvoice`); the clean-room audit compared the voice
  settings and sound cues with it and found no copied code or text.

## The server

atrium-server is a separate repository with its own `NOTICES.md` and licence texts; it ships them itself.

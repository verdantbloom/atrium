# Clean-room rules

Atrium is written from its own specification, its own design and the API of its own backend. These rules keep it
that way. The project the old backend was derived from, and the versions of it that may be consulted, are named in
atrium-server's `CLEAN-ROOM.md`; this repo does not name it.

## Sources Atrium may use

- This repo: `design/` (the mock-up and the token file are the visual source of truth), its own code and docs.
- atrium-server (read-only): `spec/` (`openapi.yaml` is the source of truth for every request and response;
  `realtime.md`, `streaming.md`, `features/*.md`, `config.md`, `permissions.md`), its source and docs.
- The references allowed by atrium-server's `CLEAN-ROOM.md` (for example Pyodide's documentation for running code,
  Parrot (MIT) for voice-setting ideas).
- Libraries through npm and Gradle, with their documentation. Their licences are listed by the build (`NOTICES.md`).
- Public standards (HTML, CSS, WebSocket, Server-Sent Events, WAI-ARIA).

## Rules

- **No code, text or design** from the project named in the server's `CLEAN-ROOM.md`, in any version, from any copy
  (repos, npm, websites). Not its UI strings, prompt texts, icons, screenshots, API paths or field names.
- **No names or product terms** of it: not its name in any spelling, not its terminal add-on, not the nouns its
  plugin kinds and plugin settings go by (`scripts/check.sh` has the patterns). The UI says **Atrium**.
- **Only Atrium API v1.** Nothing of the retired backend API: its paths, snake_case fields, socket transport and event
  names (`scripts/check-retired.sh` lists them).
- **Adapting anything** from an allowed source (code, geometry, data) needs a row in `NOTICES.md` and its licence
  text in the build's notices (`scripts/licences.mjs`). A comment in the code names the source.
- **Test data is ours.** Fixtures, mock replies, seeded chats and screenshots must not show the forbidden names. The
  test LLM's (`owc mock-llm`) word list contains one, so recorded fixtures replace it (`scripts/capture-streams.mjs`)
  and screenshot scenes use fixed replies (`scripts/screenshots.mjs`).

## The check

`scripts/check.sh` is part of `./gradlew check` (the `cleanRoomCheck` task, so every `./gradlew build`) and of
`e2e.sh` and `release.sh`. It scans the whole repo except build output, dependencies, lockfiles and `reports/` (the
development history, not shipped) for the names and terms, checks that the page's CSP and its header form agree,
and runs `scripts/check-retired.sh` for the retired API.

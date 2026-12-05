# Atrium

Atrium is the web frontend of **atrium-server**, our Kotlin backend: a chat workspace for language models,
with notes, knowledge collections, custom models, prompts, tools, image generation, voice, sharing and the admin
screens to run it all. It is written in Kotlin/JS with React, dark, keyboard-first, set in JetBrains Mono, and it
works from 320 px phones to wide desktops.

Atrium speaks **Atrium API v1** (the server's `spec/`: `openapi.yaml`, `realtime.md`, `streaming.md`): a typed client
generated from the OpenAPI document, cookie sessions, one realtime WebSocket (`atrium.v1`) and replies streamed as
Server-Sent Events. The server serves Atrium's static files itself (`ATRIUM_FRONTEND_DIR`), so the app, the API and
the realtime connection share one origin and one session.

<p>
  <img src="docs/screenshots/chat-1440.webp" alt="A chat: the sidebar with chats and projects, a question and the model's streamed answer" width="720">
  <img src="docs/screenshots/chat-390.webp" alt="The same chat on a phone" width="180">
</p>
<p>
  <img src="docs/screenshots/sources-1440.webp" alt="An answer grounded in an attached file, with the sources panel open" width="452">
  <img src="docs/screenshots/notes-1440.webp" alt="A note open in the collaborative editor" width="452">
</p>
<p>
  <img src="docs/screenshots/admin-1440.webp" alt="Admin settings: a section of the server settings form" width="452">
  <img src="docs/screenshots/workspace-1440.webp" alt="The workspace: a custom model in the model editor" width="452">
</p>

## What it does

- **Chat** with any model the server connects to (OpenAI-compatible APIs, Ollama): streamed answers with Markdown,
  code highlighting, maths and tables; edit, regenerate and branch messages; temporary chats; follow-up suggestions.
- **Organise**: search, pin, archive, projects (folders), share links, export and import.
- **Ground answers** in files and knowledge collections, with the sources shown next to the answer; web search and
  tools when the admin enables them.
- **Run Python** in the browser (Pyodide) in a sandbox that can't use your account; model-written code asks first.
- **Notes** with live collaboration, **channels** with mentions and model replies, a **calendar** with reminders,
  **automations** (scheduled prompts), **notifications**, **image generation**, **voice** (dictation and read aloud),
  **memories**, ratings and blind comparisons.
- **Workspace**: custom models (base model, system prompt, knowledge, tools), prompts, skills, tools.
- **Admin**: users, groups and permissions, single sign-on and SCIM, connections and models, evaluations, usage
  dashboards, the audit log and the server settings (sign-in, documents, web search, audio, images, code execution,
  tools, banners, webhooks, backup).
- Search (`Ctrl+K`), a command palette (`Ctrl+/`) and shortcuts for the common actions (⌘ on a Mac); labelled
  controls and visible focus throughout.

## Documentation

| | |
|---|---|
| [docs/USER-GUIDE.md](docs/USER-GUIDE.md) | Using Atrium: chats, files and knowledge, notes, workspace, settings, shortcuts |
| [docs/ADMIN.md](docs/ADMIN.md) | Installing, the admin screens and the server settings each one maps to, security headers |
| [docs/DEVELOPING.md](docs/DEVELOPING.md) | Building, running, testing, adding a feature, licence notices, releases |
| [RUNNING.md](RUNNING.md), [CONVENTIONS.md](CONVENTIONS.md) | Developer reference: scripts, dev server, e2e runner; package layout and the feature API |

## Quick start

```sh
./gradlew jsBrowserDistribution                     # -> build/dist/js/productionExecutable/
set -a; . scripts/security-headers.env; set +a      # Atrium's CSP as the server's header (ATRIUM_CSP)
ATRIUM_FRONTEND_DIR="$PWD/build/dist/js/productionExecutable" ATRIUM_SECRET_KEY="$(openssl rand -base64 32)" \
  ATRIUM_PUBLIC_URL=http://localhost:8080 <atrium-server>/bin/atrium-server
```

Open `http://localhost:8080/`; on an empty database Atrium asks you to set up the admin account. For development,
`scripts/backend.sh <port>` starts the prebuilt server with a fresh database, a mock model and a seeded admin
([RUNNING.md](RUNNING.md)). For a packaged install, use the release
tarball (`atrium/scripts/release.sh`), a Linux server bundle or the Docker image, which ship Atrium by default:
[docs/ADMIN.md](docs/ADMIN.md#install).

## Built with

Kotlin 2.4 (Kotlin/JS IR), React 19 through JetBrains' kotlin-wrappers, kotlinx.coroutines and
kotlinx.serialization; markdown-it, DOMPurify, highlight.js, KaTeX, Yjs and CodeMirror 6 from npm;
the JetBrains Mono typeface (SIL Open Font License 1.1); Pyodide (MPL-2.0), loaded from the server when Python runs.
No CSS framework and no UI kit from npm: the components, icons and styles are Atrium's own. Every bundled library and
its licence is listed on the in-app `/licences` page and in `/licences/third-party.txt`, which every build generates
(`scripts/licences.mjs`).

## License

Atrium's own code is released under [0BSD](LICENSE). Bundled third-party libraries keep their own licences (see above and [NOTICES.md](NOTICES.md)).

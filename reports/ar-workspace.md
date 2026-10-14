# ar-workspace
Status: done

Workspace › Models, Prompts, Tools (OpenAPI and MCP servers, with the MCP OAuth sign-in), Knowledge, Images and the
new Skills page now run on Atrium API v1 only (generated client, `Auth`, `Realtime`, the conversation seams). All five
features set `usesServerApi = true`; none imports the legacy client, models, socket or seams (only the
`ComposerSlot`/`ComposerPlacement` enums).

How the work was done: four sub-agents started the port in parallel worktrees and were interrupted; their work was
merged into this branch and finished here, sequentially (review, fixes, every e2e suite rewritten or finished,
verification).

## Implemented

**Workspace › Models** (`features/workspacemodels`, spec models.md rules 19–28)
- List: search (≥ 2 characters), tag chips, ownership, sort, paging ("Show more"), Hidden / Off tags, row menu (edit or
  view, Chat with it, clone, export, hide/show in the picker, turn off/on, delete), keyboard use. Live on
  `models.changed` and after a reconnect.
- Editor: name and id (from the name, reserved and taken ids explained), base model (admin-connection base models the
  person can use), description, tags, icon upload (type and 2 MB checks before sending; `PUT /models/{id}/icon`,
  remove), system prompt, parameters (incl. `extra` JSON; emptied values are cleared by the merge patch),
  suggestions, knowledge bases, tool servers, built-in tool families, skills (deleted attachments show "Not available
  any more"), default voice (one voice or a weighted blend) and speed, capabilities and default features
  (`capability_off` prevented), visibility, access (owner/admin only; `sharing.models*` respected). `If-Match` on
  save (412 → "Someone else changed this model"); readers get a read-only view without instructions, parameters or
  access.
- Clone (reference_dropped warnings shown), export (`atrium.models.v1`, all or one), import (id_renamed /
  reference_dropped explained), delete.
- "Chat with it" opens `/?model=<id>` (see shared edits). The list and editor are open to everyone (shared models are
  theirs to use); creating needs `workspace.models` and the new-model page says so otherwise.
- Fixed while finishing: switching a stored voice blend to a single voice sent a merge patch that kept the blend (422
  `exclusive`); the voice is now sent with every key.

**Workspace › Prompts** (`features/promptstools`, prompts.md)
- List (search, tags, ownership, on/off filter, sort, paging), create/edit (command without `/`, name, content with
  `{{…}}` kept verbatim, tags, on/off, version note), versions (history, view, restore, delete non-live), `If-Match`
  with "Load their version", access (users/groups/everyone, read/write; owner only), export / import, delete; readers
  read-only. The new-prompt page explains a missing `workspace.prompts` itself.

**Workspace › Tools** (`features/promptstools`, tools.md)
- List of readable tool servers with status (Off, Not checked yet, Ready, Not loading + last error), sign-in state,
  tool count, owner; toggles, check, edit, remove for owners; search, ownership and kind filters; the tools of a
  server; export / import (idMap, servers needing a secret come in off).
- Editor for OpenAPI (base address, document address or pasted document, `local` for admins) and MCP servers
  (streamable HTTP / SSE): sign-in none / API key (+ header) / Atrium identity / single-sign-on token / OAuth 2.1
  (dynamic or static client, scopes, authorization server), extra headers, timeout, which tools to offer and which to
  confirm, access ("can use" only). "Check connection" shows the server or document, tools, skipped operations and the
  OAuth discovery. Masked secrets: a new address needs the key again (`secret_required` shown at the field).
- **MCP OAuth sign-in**: "Sign in" calls `oauth/start` with the tools page as return path and goes to the
  authorization server; the callback's `toolServerOauth=connected|error` (+ reason) is shown and cleared; Disconnect.
  Live on `tool_server.changed` / `tool_server.oauth_changed`, refetched after a reconnect.
- Personal servers only when the feature and both keys allow; the add page says why not otherwise.

**Workspace › Knowledge** (`features/knowledge`, knowledge.md rules 1–24)
- List (search, ownership, sort, paging with total, Read only / External / Needs reindex tags), create (Private /
  Everyone with grants; `sharing.knowledge*` respected), details and access dialogs with `If-Match`, delete with the
  spec's warning.
- Detail: folders (tree, breadcrumbs, `?folder=` deep link, create, rename, move with cycle and name-clash errors,
  delete keeping or with files), files (upload with progress, drag and drop, folder upload recreating folders, at most
  3 uploads at a time, duplicates per file, Dismiss), **processing status over realtime** (`knowledge:<id>`
  subscribed once the base loaded; `knowledge.file_changed`, `knowledge.changed`, `knowledge.deleted`,
  `onTopicEnded`; refetch on reconnect), rename, move, remove (single and bulk), read again, reindex the base, search
  names and text, the extracted text, **sync with a local folder** (hidden files skipped, SHA-256, plan → review "N
  new, N changed, N removed, N unchanged" / "Already in sync" → folders, uploads, apply → "N added, N updated, N
  removed"), **"Try a search"** (query preview with scores, file, page, headings; needs-reindex and bypass
  explained), "Chat with it" (the base attached to the next composer through a `DraftExtension`), external bases for
  admins (vector connection, collection, text and vector fields, a test search, the source facts).
- Fixed while finishing: the details and access dialogs took the base's version from the page, which refetches on
  realtime hints, so a save after someone else's change silently overwrote it; they now keep the version they opened
  on (412 → Reload). A base whose access is taken away while open now says "You no longer have access" (it said "not
  found"); the page no longer subscribes to the topic of a base that didn't load.

**Images** (`features/images`, images.md)
- `/images`: create (description, size from `GET /images/config`, custom size, 1–4, "leave out") and edit (an
  uploaded picture or one of your images; the upload must finish first) as jobs followed through `image_job.changed`
  (refetch on reconnect), "Latest images" with status, cancel, failures in plain words, the engine's or improved
  prompt; "Your images" (newest first, paging, edit, delete); viewer (arrows, Escape, download, copy); gates
  (`image_generation` / `image_edit` features and permissions, "You can't edit images").
- Chat: the composer's "Create image" switch (chip, docked button, note) through `DraftExtension`s; reply images
  through the `ReplyImagesView` seam (tiles, viewer, download, copy, a placeholder for deleted images).
- Fixed while finishing: a job's `image_job.changed` that arrived before its `POST /image-jobs` answer was lost, so a
  running job stayed "Waiting"; early events are now kept and applied.

**Workspace › Skills** (new package `features/skills`, skills.md)
- List (search, on/off, ownership, paging, turn on/off, delete), **import a skill folder or zip** (the folder is
  packed in the browser by a small store-only zip writer; `skills.zip_invalid` detail, taken id → choose another,
  413), **view** (instructions as sanitised Markdown, files with downloads, metadata), **enable/disable**, **delete**,
  export (needs `workspace.skills_export`), create/edit (id from the name, fixed after create, `If-Match`), files (put,
  delete), sharing (users/groups/everyone, owner only). The new-skill page explains a missing `workspace.skills`.
- Fixed while finishing: the zip writer put a wrong central-directory size in the end record; the sharing panel asked
  the directory for 50 groups (the spec's maximum is 20, 400).

## Screens and flows (screenshot paths)

All in `reports/ar-workspace/`, 1440×900 (`-1440`) and 390×844 (`-390`); dialogs and in-progress forms at 1440 only
(switching to the phone viewport reloads the page). Looked at: design tokens, JetBrains Mono, dark teal; no sideways
overflow from 320 to 1440 px (`noSidewaysScroll` on every main screen).

- Models: `workspace-models-empty`, `-list`, `-editor`, `-editor-new` (1440), `-reader`, `-import-warnings` (1440).
- Prompts: `prompts-tools-prompts-empty`, `-prompts-list`, `-prompt-editor`, `-prompt-versions`, `-prompt-access`,
  `-prompt-readonly`, `-prompt-conflict` (1440).
- Tools: `prompts-tools-tools-empty`, `-tools-list`, `-tool-new` (1440), `-tool-editor`, `-tools-reader`.
- Knowledge: `knowledge-empty`, `-list`, `-create-dialog` (1440), `-detail`, `-folder`, `-viewer` (1440),
  `-upload-failed` (1440), `-query`, `-access` (1440), `-sync-review` (1440), `-chat-handoff` (1440), `-missing`,
  `-user-list`, `-user-readonly`, `-not-found`, `-external`, `-external-dialog` (1440).
- Images: `images-off`, `-create` (1440), `-page`, `-viewer` (1440), `-queued` (1440), `-edit` (1440), `-error`
  (1440), `-no-permission`, `-composer-centred` (1440), `-chat-reply`, `-composer-edit` (1440).
- Skills: `skills-empty`, `-list`, `-editor` (1440), `-page`, `-import` (1440), `-sharing`, `-reader`.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, unit tests in Chrome headless, production bundle).
- Unit tests in my packages: workspacemodels 25, promptstools 29, knowledge 28, images 19, skills 11 (112), all
  passing; the whole suite (459 tests) passes.
- E2E (13 files, 124 steps; each file on a fresh server with `owc mock-llm`; fakes on ephemeral ports: an OpenAPI
  service, an MCP server and an OAuth 2.1 authorization server, a Qdrant-like store, an image engine):
  - `workspace-models`: `1-models` 15 steps, `2-access` 8.
  - `prompts-tools`: `1-prompts` 17, `2-prompts-people` 7, `3-tools` 13, `4-tools-people` 6.
  - `knowledge`: `1-manage` 20, `2-users` 7, `3-external` 5.
  - `images`: `1-page` 11, `2-chat` 7.
  - `skills`: `1-skills` 10, `2-people` 5.
  - SQLite (`scripts/e2e.sh 22440 workspace-models prompts-tools knowledge images skills 3`): **3/3 runs passed**,
    every file 0 problems (39 file runs). An earlier set of 3 runs failed once in run 3 (`images/1-page`: the test
    applied an edit before the picture had finished uploading; the page rightly refused). The test now waits for the
    upload, and the 3 runs above were repeated from scratch after that fix.
  - Postgres (`ATRIUM_DATABASE_URL=$(scripts/pg-fresh.sh 22448)`, `ATRIUM_DB_RESET="scripts/pg-fresh.sh 22448"`): **1/1
    run passed**, all 13 files, 124 steps, 0 problems.
  - Foundation suite (`scripts/e2e.sh 22440 foundation`): green (15 + 6 + 6 + 6 steps; its one skipped step is
    ar-core's own gap ar-core-1).
- No console errors, failed requests, unexpected HTTP ≥ 400 or realtime error frames; axe: no serious or critical
  violations on any checked screen.
- Retired API: `grep -rnE "/api/v1/(auths|knowledge/|models/create|models/model|prompts/create|prompts/command|tools/|skills/create|skills/id|images/generations|files/\?|groups/create|retrieval/)|/api/models|/api/chat|socket\.io|Socket\.|access_control|access_grants|user_id|knowledge_id|base_model_id|import atrium\.core\.(api|auth|config|settings|socket|streaming|chat)\.|onSessionStart|onSessionEnd|ComposerExtension|MessageImagesRenderer"`
  over my packages, tests, CSS and e2e folders finds nothing.

## Shared-file edits

- `src/jsMain/kotlin/atrium/app/Registry.kt`: `SkillsFeature` registered (after prompts-tools).
- `src/jsMain/resources/index.html`: `<link>` for `/features/skills.css`.
- `src/jsTest/kotlin/atrium/app/AppTest.kt`: `"skills"` in the feature manifest.
- `src/jsMain/kotlin/atrium/features/composer/ModelPicker.kt` (composer's): a new chat opened as `/?model=<id>`
  starts with that model instead of the defaults (3 lines; "Chat with it" in Workspace › Models). Without the
  parameter nothing changes.

## Backend gaps (see reports/backend-gaps/)

None (`reports/backend-gaps/ar-workspace.md`; no e2e step is skipped).

## Follow-ups

- The shell's screen for a route `permission` the person lacks says "Admins only"; my create pages (models, prompts,
  tools, skills) no longer use route permissions and explain the missing right themselves. The shell could word it
  for permissions.
- Four access editors (models, prompts-tools, knowledge, skills; and admin's) duplicate the same logic on
  `AccessControl`: a shared kit component would remove them.
- `e2e/journeys/workspace.mjs` and `e2e/journeys/knowledge.mjs` (integration's) still call the retired API.
- Images: "Latest images" belong to the visit (not restored after a reload); arena and base-model overrides,
  connections, vector connections and the retrieval / images / tools settings are the admin tasks' screens.
- Skills: the list shows "needs an admin's permission" only while it is empty; choosing skills per chat is not in v1.
- Clean-up done: the four sub-agent worktrees under the main checkout's `.claude/worktrees/` and their
  `worktree-agent-*` branches were removed after merging.

# ar-admin
Status: done

Admin moved onto **Atrium API v1**: the three admin features (`admin-users-groups`, `admin-connections-models`,
`admin-settings`) call only the new core (`atrium.core.server` generated client and `Http`, `ApiProblem`, `Paging`,
`atrium.core.session`, `atrium.core.realtime`) and are mounted by the shell (`usesServerApi = true`). None of the old
client, old models, old paths or socket events remain in what this task owns.

How the work went: the task was first split across four sub-agents in separate worktrees; that session ended with
their work uncommitted. Their partial changes were taken over into this worktree, reviewed and finished here (most of
users/groups and connections, part of the settings), the rest written here; the extra worktrees and branches were
removed. Everything below was built and verified in this worktree.

## Implemented

**Users (Admin › Users)** — `adminusersgroups/UsersTab.kt`, `UserDialogs.kt`, `UserChatsDialog.kt`, `UsersLogic.kt`
- Table on `GET /users` with offset paging (30 per page, range "31–60 of 75"), `total` and `roleCounts` (role
  filter chips with counts, deactivated filter), search (`q` from 2 characters), sort by every allowed key
  (clickable headers with `aria-sort`, a select on phones), groups per row with `groupCount`, last active ("Active
  now" within 3 minutes), joined date, "(you)".
- Add (name, email, starting password, role, language), edit (name, email, role, new password, language), approve
  (`PATCH role`) and reject (`DELETE`), deactivate / reactivate (`active`), delete with optional hand-over
  (`transferTo`, a people picker over `GET /directory`), a user's chats and transcripts (`/users/{id}/chats`).
- Server rules in our words: `users.self_change` (your own role/active/delete shown disabled), `users.last_admin`,
  `users.email_taken` (on the email field), `users.managed_externally` (SCIM-linked name and email locked after the
  answer), `transferTo` field errors.
- Sign-in identities of an account (LDAP / single sign-on / trusted header) with unlink.
- "N people are waiting" notice and every list live on `user.created` / `user.changed` / `user.deleted` (topic
  `admin`) and after reconnects.

**Groups and permissions (Admin › Groups)** — `GroupsTab.kt`, `GroupDetail.kt`, `PermissionsEditor.kt`,
`PermissionsLogic.kt`, `PeoplePicker.kt`
- List, create (name, description, first members, permissions), details (rename, describe, delete with confirm),
  `version` / `If-Match` with `412` → "Someone else changed this group" and the latest version shown.
- Members over `GET /groups/{id}/members?scope=all` (members first, cursor paging, search): a switch per person
  (`PUT` / `DELETE` member) and selection + "Add n" / "Remove n" (`PATCH …/members`).
- Groups synced by LDAP, single sign-on or SCIM: source tag and notice; name and members read-only, description and
  permissions editable (`groups.managed_externally` handled).
- Permission editor from `GET /permissions/catalog`: sections, labels, descriptions, `requires` ("Also needs …"),
  "N of M on" per section and overall, "All on" / "All off", "Everyone has this" for keys the defaults grant.
- Default permissions (`GET` / `PATCH` / `PUT /permissions/defaults`, `If-Match`), "Reset to built-in defaults"
  (`?builtIn=true`, saved with `PUT`), live on `settings.changed` for `permissions`.
- Live: `group.changed`, `group.deleted` (a deleted group shows "This group doesn't exist" without asking again).

**Provisioning (Admin › Provisioning, SCIM)** — `ScimTab.kt`, `ScimLogic.kt`
- The endpoint address (`<public URL>/scim/v2`, copy), the `scim` settings section (on/off, what deprovisioning
  does, role of new accounts, adopting admins; `If-Match`, locked fields), tokens (list with last characters,
  created, last used, expiry; create with a name and expiry → the `atscim_…` secret shown once with copy; delete).

**Connections (Admin › Connections)** — `adminconnectionsmodels/ConnectionsPage.kt`, `ConnectionDialog.kt`,
`ConnectionsLogic.kt`, `AdminConnectionsModelsApi.kt`
- Every kind of the API: OpenAI-compatible (also Azure: API version + deployments), OpenAI Responses, Ollama,
  Anthropic; name, base URL, local/external, sign-in type (none, API key, Atrium identity, the user's sign-on
  token), key as a secret (mask kept, a new address needs the key again → `secret_required` on the key field),
  prefix, "only these models", tags, extra headers (JSON), time limits.
- "Check" with the unsaved values before saving (`POST /connections/check`, also with `connectionId` for the stored
  key) and per row; model counts and status (ready, no models, paused, off); refresh one or all; reorder; on/off;
  remove; the master switch of each kind; options of the `models` settings (people's own connections, list caching
  and its age, time limits).

**Models (Admin › Models)** — `ModelsPage.kt`, `ModelDialog.kt`, `ArenaSection.kt`, `AccessEditor.kt`,
`OrderDialog.kt`, `ModelsLogic.kt`
- Every base model of the admin connections (also turned off, hidden and unavailable ones) in the picker's order,
  search and filters (on, off, hidden, changed, not offered), "also offered by …".
- Settings of a model (its override): name, description, on/off, hidden, tags, who can use it (default access,
  everyone, or admins plus groups and people from the directory), system prompt, parameters, capabilities; reset one,
  reset all; on/off from the list.
- Picker order (`PUT /models/order`, back to the connections' order), default models for new chats and the default
  access (`/admin/settings/models`).
- Arena: the `arena` feature switch, the built-in arena (admins only), arena models (name, id, candidates, access,
  on, hidden; create, edit, remove).
- Live on `models.changed` (and the app's model catalogue follows it).

**Settings (Admin › Settings)** — `adminsettings/`
- One page, a tab per section, unsaved-changes guard. Every settings form is the shared `useSectionForm`
  (`SectionForm.kt`, `Forms.kt`): loads the section JSON, edits it by path, saves a JSON merge patch with
  `If-Match`, maps `422` field errors to the fields (`a[2].b` paths too), shows `412` and `settings.changed` from
  elsewhere ("Someone else changed these settings" + Reload; untouched forms reload by themselves), honours
  `lockedFields` (fields disabled with "Set by the server's environment"), keeps masked secrets and sends the mask
  with a changed address so the server can refuse it (`secret_required`).
- General (name, public URL, default language, every feature switch), Sign-in (methods on offer, sign-ups and the
  role and groups of new accounts, password sign-in and API keys, session lengths, waiting screen; LDAP with a step
  by step connection test on unsaved values and the bind-password rule; single sign-on options and the providers set
  in the environment with their redirect URIs; trusted header info).
- Documents (embedding engine and key, check, chunking, search and reranking, context template, reindex job with
  progress, vector store connections with a test search), Files (uploads: size, count, types, image pixels; text
  extraction: built-in / Tika / Docling with options and a check on a sample document).
- Web search (every provider of the API with its fields, "Try a search" on unsaved values, results, domain filter,
  snippets / whole pages / ask first / proxy) and page loading (engine, limits, user agent, TLS).
- **Audio, every admin knob**: dictation engine, service URL and key, default and other models, longest recording;
  reading-aloud engine (built-in, OpenAI-compatible, browser, off), default voice, speed, language, how long replies
  are cut, **allowed voices** (a tick per voice of the engine), **format**, **sample rate**, **longest text per
  request**, **characters per person per day**, **phrase cache** and its lifetime; the built-in engine's **model
  file (precision)**, **unloading**, **workers**, **threads**, **style row**, **model and cache folders**, **espeak-ng
  program and data paths** (locked unless the server allows it), and its live state (model files, loaded, effective
  workers/threads, espeak-ng, MP3 encoder, last error). Changing the engine clears the engine-specific voices.
- Images (generation and editing: engines OpenAI/Azure, Gemini, ComfyUI with workflow and node map as checked JSON,
  AUTOMATIC1111; model, size rule, steps; limits).
- Code execution (Run button and interpreter, Pyodide or Jupyter, sign-in, the shared-server acknowledgement, idle
  time and kernels, interpreter instructions, output limit).
- Tools (`tools` section: people's own servers and their limit, time limit, tool list cache; every tool server of
  the server with status, check, on/off, remove; adding and editing stays in Workspace › Tools).
- Interface (prompt suggestions with their limits and order; defaults of people's own settings), Banners (kind,
  title, Markdown text with a sanitised preview, dismissible, on/off, start/end, reorder, 50 limit), Webhooks (event
  patterns from the catalogue, the `whsec_` secret once, test, rotate, on/off with the reason the server turned it
  off, deliveries with a status filter, detail with the payload and the receiver's answer, send again; live
  `webhook.changed`), Usage (last 30 days: totals, busiest models/people/groups/kinds, CSV export; recording,
  retention, what people see; currency and prices), Backup (export with or without secrets and with a passphrase;
  restore: dry run with per-section changes, then apply; the SQLite database download, replaced by a note when the
  server does not offer it, `admin.database_not_sqlite` explained), Audit log (filters by action, target type and day,
  cursor paging, details).

## Screens and flows (screenshot paths)

All in `reports/ar-admin/`, at 1440×900 (`-1440`) and 390×844 (`-390`) unless noted; looked at: design tokens, JetBrains
Mono, dark teal accent, no sideways overflow (`noSidewaysScroll` 320–1440 px on every list page and settings section
checked):
- Users: `admin-users-groups-users`, `-add-user`, `-user-chats-1440`, `-delete-1440`; groups: `-groups`,
  `-group-permissions`, `-group-members`, `-defaults`; provisioning: `-scim`, `-scim-secret-1440`.
- Connections and models: `admin-connections-models-connections`, `-connection-dialog-1440`, `-models`,
  `-model-dialog-1440`, `-arena`.
- Settings: `admin-settings-general`, `-sign-in`, `-ldap-test-1440`, `-documents`, `-files`, `-audio`, `-images`,
  `-code`, `-tools`, `-web-search`, `-interface`, `-banners`, `-banner-dialog-1440`, `-webhooks`,
  `-webhook-dialog-1440`, `-usage`, `-backup`, `-audit`, `-locked-1440`.

## Tests (unit counts; e2e runs and results, SQLite and Postgres)

- `./gradlew build`: green (warnings as errors, ktlint, unit tests in Chrome headless, production bundle).
- Unit tests: 452 in total, all passing; this task's: `AdminUsersGroupsTest` 10 (sorting, offset paging, active now,
  form validation and minimal patches, problems, catalogue sections and counts, permission patches, member
  selection, SCIM helpers), `AdminConnectionsModelsTest` 6 (merge patches, connection drafts incl. the moved-key rule,
  model override patches and access, filters and order, arena forms; on answers recorded from atrium-server),
  `AdminSettingsLogicTest` 18 (paths, merge patch, locked fields, problem field paths, numbers, secrets that follow an
  address, JSON fields, audio checks, image sizes, domain filter, prices, webhook events and edits, backup files and
  passphrases, audit details, general/interface/banner/sign-in checks). They caught one real bug: the field-path
  regex was invalid in JavaScript's unicode mode.
- E2E (`scripts/e2e.sh 22460 admin-users-groups admin-connections-models admin-settings foundation 3`, each file on a
  fresh atrium-server with `owc mock-llm`, SQLite): **3/3 runs passed**, 127 admin steps per run plus the foundation
  suite (33 steps), 0 problems (no console errors, failed requests, unexpected HTTP ≥ 400 or realtime errors; axe:
  no serious or critical violations). Local stand-ins bound to ephemeral ports where an upstream is needed:
  Anthropic and OpenAI Responses model lists, a Qdrant-like store, a SearXNG-like search, an OpenAPI tool service, a
  webhook receiver (signatures verified with the Standard Webhooks scheme).
  - `admin-users-groups` (4 files, 36 steps): USER-1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 13, 14, 20; GROUP-1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 16; SCIM-1, 3, 6, 34; user chats, live deletion.
  - `admin-connections-models` (3 files, 26 steps): CONN-2, 4, 5, 6, 7, 8, 9, 12, 14, 20; MODEL-6, 7, 8, 9, 12, 13;
    ARENA-1, 3; group access, defaults, default access, live `models.changed`, a user's model picker.
  - `admin-settings` (11 files, 65 steps): ADMIN-1, 2, 3, 5, 6, 7, 8, 10, 11, 12, 13, 14, 15, 16, 19, 20, 22, 23, 25,
    28, 30, 31, 32, 33, 35, 36, 38, 40, 41; AUDIO-27, 30, 31 and every audio knob (with the engine state); IMG-21; CODE-27; TOOL-1;
    PLAT-15; LDAP test, sign-ups, sessions, web search try, usage export and prices, locked fields.
- E2E on Postgres (`ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22468)" ATRIUM_DB_RESET="scripts/pg-fresh.sh 22468"
  scripts/e2e.sh 22460 admin-users-groups admin-connections-models admin-settings`, Postgres 17, an emptied database
  per file): **1/1 run passed**, same steps, 0 problems. On Postgres the database download is not offered
  (`GET /instance` → `database_export: false`, `POST /admin/database/export` → `409 admin.database_not_sqlite`): the
  Backup section says so instead of showing the button, and the test checks that branch.

## Shared-file edits

- `src/jsMain/kotlin/atrium/core/ui/Fields.kt`: `TextArea` gives its hint and error ids and `aria-describedby`, as
  `TextField` already did (screen readers announced no error for text areas; backwards compatible).

## Backend gaps (see reports/backend-gaps/)

- **ar-admin-1**: `PATCH /users/{id}` renames a SCIM-linked account (`200`) instead of `409
  users.managed_externally` (USER-12, USER-23, SCIM-27). Step "USER-12 name and email of a SCIM account belong to the
  provider" in `e2e/admin-users-groups/3-scim.mjs` is marked and skipped.
- **ar-admin-2**: after the stored public URL changes, the server refuses the origin of `ATRIUM_PUBLIC_URL`
  (`403 csrf_rejected`), so the admin's browser is locked out (rule G2). Step "G2 the server's own address keeps
  working after the public URL changes" in `e2e/admin-settings/1-general.mjs` is marked and skipped.

## Follow-ups

- **Pyodide base URL**: Atrium API v1 has no such setting (code.md: the client ships Pyodide; `code` has only
  engines, Jupyter and sessions), so the code section shows none; whoever adds browser code execution decides where
  the runtime is loaded from.
- Settings sections other modules own and that are not in this task's scope are not shown yet: `memories`, `notes`,
  `channels`, `automations`, `calendar`, `notifications`, `runs`, `tasks`; `storage` is environment-only (read-only).
  The section form makes each a small file.
- Usage: the time series, raw records and live activity (`/admin/usage/timeseries`, `/records`, `/admin/activity`)
  are not shown; the page has totals, a breakdown and the CSV export.
- Single sign-on providers are environment settings (listed read-only); trusted header likewise.
- The kit's toasts sit over a modal's footer buttons (bottom right); e2e helpers click through the DOM because of it.
  A toast position or a modal z-order rule in `css/kit.css` would help people too.
- axe reports a moderate `landmark-unique` on `.shell-frame-body` (shell).
- `withSectionLocks` in `KnobForms.kt` is now redundant with the locked-field handling in `ConfigForm` and can go.

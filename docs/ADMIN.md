# Atrium admin guide

How to install Atrium with atrium-server, and what each admin screen does. Every server variable is listed in the
server's `spec/config.md`; its `RUNNING.md` covers production settings (memory, database pool, several instances).

## Install

Atrium is a directory of static files that atrium-server serves itself, on the same origin as the API
(`/api/v1`), the realtime WebSocket (`/api/v1/realtime`) and the reply streams. There is nothing else to run.

1. **Atrium's files.** Either build them (`./gradlew jsBrowserDistribution` → `build/dist/js/productionExecutable/`)
   or unpack a release tarball (`scripts/release.sh` → `atrium-<version>-<commit>.tar.gz`, directory `site/`).
2. **Python in the browser** (optional, for "Run" on code blocks and the code interpreter): Pyodide is served from
   the same origin, `/pyodide/`. `scripts/pyodide.sh fetch` downloads the pinned version once (checked against the
   registry's hash), `scripts/pyodide.sh link <files>` puts it into the directory from step 1. Nothing is loaded from
   a CDN unless you point `<meta name="atrium-pyodide-base">` in `index.html` at one.
3. **Run the server** with the directory as `ATRIUM_FRONTEND_DIR` and Atrium's security headers
   ([`scripts/security-headers.env`](../scripts/security-headers.env), see below):

   ```sh
   set -a; . scripts/security-headers.env; set +a
   ATRIUM_FRONTEND_DIR=/srv/atrium/site ATRIUM_SECRET_KEY="$(openssl rand -base64 32)" \
     ATRIUM_PUBLIC_URL=https://chat.example.com ATRIUM_DATABASE_URL=postgresql://atrium:secret@db:5432/atrium \
     <atrium-server>/bin/atrium-server
   ```

   Without `ATRIUM_DATABASE_URL` the server keeps a SQLite database in `ATRIUM_DATA_DIR`.

**Updating Atrium** on its own: replace the directory. The server reads the files on every request; `index.html` is
revalidated on each load and the script and stylesheet carry a content hash in their names, so open pages pick up
the new version on their next reload and nothing is cached twice.

**Behind a reverse proxy**: pass the WebSocket upgrade for `/api/v1/realtime`, don't buffer event streams
(`Accept: text/event-stream` replies), and keep `%2F` in paths as sent (the server's `spec/config.md` §7). Set
`ATRIUM_PUBLIC_URL` to the address people use: the server checks the `Origin` of cookie requests and of the socket
against it (and `ATRIUM_CORS_ORIGINS`).

### Security headers

Atrium runs under a strict Content-Security-Policy: no inline scripts, no `eval`, no requests to other hosts. The
policy is in `index.html` as a `<meta>` tag and, with `frame-ancestors 'none'` (which a `<meta>` tag can't carry), in
`scripts/security-headers.env` as `ATRIUM_CSP`, the policy the server sends with every page.

- `'wasm-unsafe-eval'` and `worker-src blob:` are there for the Python sandbox (below); they allow WebAssembly and a
  worker started from the page's own data, not `eval` and not scripts from `blob:`.
- The server always sends `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` and
  `Referrer-Policy: strict-origin-when-cross-origin`; with pages also `Permissions-Policy` (microphone for this site
  only, for dictation) and `Cross-Origin-Opener-Policy: same-origin`; `Strict-Transport-Security` on https.
- Uploaded files are always downloaded as attachments (with `nosniff` and a sandbox policy): an uploaded HTML or SVG
  file never runs on Atrium's origin.

### Python in a sandbox

Model-written code and the Run button run Python with Pyodide in the person's browser, never in Atrium's origin: a
hidden frame with `sandbox="allow-scripts"` (an opaque origin, so no cookies, no storage, no access to the page)
hosts a worker that runs the code. Requests the code makes to the server carry no session and their answers can't be
read; the page hands the frame only Pyodide's own files. Before code a model wrote runs, Atrium asks ("Run", "Always
for this chat", "Don't run"); people can turn the question off in Settings › General. (An admin default for that
setting needs a server setting that doesn't exist yet.) With Jupyter configured in Settings › Code execution, the
server runs the code instead.

## The first admin

On an empty database `/auth` shows "Set up Atrium": the account created there is the administrator, and setup is
closed afterwards. Sign-ups stay off until you open them in Settings › Sign-in.

## Settings: environment or screen?

Most settings can be changed in Admin › Settings and are stored in the database. A setting that the server's
environment sets wins and is shown read-only, marked "Set by the server environment". Exports (Settings › Backup)
leave secrets out unless you ask for them with a passphrase.

## Admin screens

The account menu's "Admin" (or `/admin`) opens these tabs. Admins also see the Workspace tab's "Admin" group.

| Tab | What you do there | Server feature (`spec/features/`) |
|---|---|---|
| Users | Add accounts, approve people who signed up (a live "N people are waiting" notice), edit names, roles and passwords, deactivate (their sessions end at once), delete, read a person's chats | `users-groups.md`, `auth.md` |
| Groups | Groups with members and extra permissions; the default permissions everyone has | `users-groups.md`, `permissions.md` |
| Provisioning | SCIM 2.0 endpoint and tokens for your identity provider | `scim.md` |
| Connections | Model servers (OpenAI-compatible, OpenAI Responses, Ollama, Anthropic): check, add, order, refresh; whether people may add their own | `models.md` |
| Models | Every base model: on/off, rename, who may use it, the picker order, default models, arena models | `models.md` |
| Evaluations | The leaderboard from blind comparisons, every rating, ratings by tag, export | `evaluations.md` |
| Settings | General (name, address, features), Sign-in (password, LDAP, single sign-on, trusted header, sign-ups), Documents (embedding, retrieval), Files, Web search, Audio, Images, Code execution, Tools, Interface (prompt suggestions, people's default settings), Banners, Webhooks, Usage, Backup, Audit log | `admin-settings.md` and each feature |
| Automations | Limits of people's scheduled prompts | `automations.md` |
| Usage | Dashboards (after the first rollup, five minutes after start), live activity, every model call, CSV export | `telemetry.md` |

Changes reach open pages at once: a banner appears, a feature switched off leaves people's sidebars, a model shared
with someone shows up in their picker.

## Troubleshooting

- **Blank page, or a 404 for `/atrium-<hash>.js`**: `ATRIUM_FRONTEND_DIR` doesn't point at Atrium's files (the
  directory with `index.html`), or a proxy doesn't pass `/atrium-*.js`, `/chunks/`, `/css/`, `/features/`,
  `/assets/` and `/licences/` through.
- **Console errors about the Content-Security-Policy**: the server or a proxy sends another policy. Send exactly
  the one in `security-headers.env` (the server's own default may be older than this Atrium).
- **"Can't reach the server"** right after the page loads: Atrium can't load `/api/v1/instance` on its own origin.
- **"Offline" in the status bar**: the realtime WebSocket (`/api/v1/realtime`) doesn't get through, usually a proxy
  without WebSocket upgrade or an `Origin` the server doesn't allow (`ATRIUM_PUBLIC_URL`). Replies still stream, but
  live updates (notes, channels, other tabs) need the socket.
- **Every change fails with `403 csrf_rejected`**: the page's address differs from `ATRIUM_PUBLIC_URL` /
  `ATRIUM_CORS_ORIGINS`.
- **"Python could not start"**: Pyodide isn't at `/pyodide/` (run `scripts/pyodide.sh link`), or the page's policy
  lacks `'wasm-unsafe-eval'` or `worker-src blob:`.

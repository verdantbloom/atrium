# Atrium admin guide

How to install Atrium with the server, and what each admin screen does, with the server setting behind every
control. Setting names are the server's environment variables, as listed in
[`kotlin/docs/CONFIG.md`](../../kotlin/docs/CONFIG.md).

## Install

Atrium is a directory of static files. The server serves it from `FRONTEND_BUILD_DIR`, on the same origin as the API
and the socket.io connection; there is nothing else to run. Pick one:

| | How | Atrium's files | Its security headers |
|---|---|---|---|
| **Docker image** | `docker build -f kotlin/packaging/Dockerfile -t owui-kotlin .` from the repo root (`FRONTEND=atrium` is the default) | `/opt/owui/frontend` | loaded by the entry point from `/opt/owui/frontend.env` |
| **Linux server bundle** | `kotlin/packaging/release.sh` (default `FRONTEND=atrium`), then `bin/owui` or the systemd unit | `frontend/` | loaded by `bin/owui` from `frontend.env` |
| **Atrium release tarball** with any server build | `atrium/scripts/release.sh` → `atrium-<version>-<commit>.tar.gz` | `site/`: set `FRONTEND_BUILD_DIR` to it | `security-headers.env`: load it into the server's environment |

```sh
docker run -d -p 3000:8080 -v atrium-data:/app/backend/data -e WEBUI_SECRET_KEY=... --name atrium owui-kotlin
```

Packaging details (stages, volumes, non-root user, systemd, health checks): [`kotlin/packaging/README.md`](../../kotlin/packaging/README.md).
The server's own settings and operation: [`kotlin/RUNNING.md`](../../kotlin/RUNNING.md).

**Updating Atrium** on its own: replace the directory (`frontend/`, or the tarball's `site/`). The server reads the
files on every request; open pages load the new version on their next reload.

### Security headers

Atrium is written to run under a strict Content-Security-Policy: no inline scripts, no `eval`, no requests to other
hosts. The policy is in `index.html` as a `<meta>` tag and, with the headers a `<meta>` tag can't carry, in
[`scripts/security-headers.env`](../scripts/security-headers.env):

| Variable | Header |
|---|---|
| `CONTENT_SECURITY_POLICY` | the same policy plus `frame-ancestors 'none'` (no embedding in other sites) |
| `XFRAME_OPTIONS=DENY` | the same, for older browsers |
| `XCONTENT_TYPE=nosniff` | `X-Content-Type-Options: nosniff` |
| `REFERRER_POLICY` | `strict-origin-when-cross-origin` |
| `PERMISSIONS_POLICY` | microphone for this site only (dictation); no camera, location, payment, USB |
| `CROSS_ORIGIN_OPENER_POLICY` | `same-origin` |

The image and the bundle load them for you; a variable you set yourself wins, and an empty value sends no such
header (use that when a reverse proxy sends them instead; keep the two in step). Behind a reverse proxy also:

- send `Content-Security-Policy: sandbox; default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'` on
  `/api/v1/files/*/content/html` (that endpoint renders uploaded HTML on your origin);
- send `Content-Disposition: attachment` on `/cache/*.svg`;
- behind HTTPS, send `Strict-Transport-Security` (or set `HSTS`) and set `WEBUI_AUTH_COOKIE_SECURE=true`;
- set `CORS_ALLOW_ORIGIN` to your origin instead of the default `*`;
- run Redis (`REDIS_URL`) if signing out must revoke tokens at once; otherwise keep `JWT_EXPIRES_IN` short.

## The first admin

- **First sign-up.** On an empty server Atrium opens **"Set up Atrium"**; that account becomes the admin, and the
  server turns sign-ups off (`ENABLE_SIGNUP`) afterwards. Turn them back on in Admin › Settings › General.
- **From the environment.** `WEBUI_ADMIN_EMAIL`, `WEBUI_ADMIN_PASSWORD` (and `WEBUI_ADMIN_NAME`) create that admin at
  start-up when there are no users, and close sign-ups.
- **Later.** Admin › Users: "Add user" with the Admin role, or change someone's role. With single sign-on,
  "Roles that make an admin" (below).

## Settings: environment or screen?

Most settings below are **stored settings**: the environment variable only gives the first value. Once an admin
saves the setting in Atrium, the stored value wins over the variable, also after restarts, unless the server runs
with `ENABLE_PERSISTENT_CONFIG=false`. Single sign-on settings are only stored with
`ENABLE_OAUTH_PERSISTENT_CONFIG=true` (otherwise Atrium warns that a restart may undo them). Settings marked
**env only** are read from the environment at start-up and have no screen.

Admin › Settings › Database › "Export settings" saves every stored setting (API keys included) to a JSON file;
"Restore" puts them back.

## Admin screens

Open them from the account menu ("Admin"), the sidebar's Admin section, or the command palette (Mod+/: "Open admin",
"Review pending users", "Edit default permissions", "Admin settings: …"). Non-admins get "Admins only".
Admin pages don't update live: reopen a page to see others' changes.

### Users (`/admin/users`)

| You can | Notes / setting |
|---|---|
| Find people: "Search users", sort, filter by role (All, Admins, Users, Pending), page through | |
| Approve or reject pending accounts ("Review them" in the notice) | New accounts are pending when "Role for new accounts" is Pending (`DEFAULT_USER_ROLE`, default `pending`) |
| "Add user": name, email, password, role | Share the password with them yourself |
| Edit name, email, role, set a new password | You can't change your own role or delete yourself |
| Delete a user | Deletes their chats, notes and files too |
| "View chats" of a user, read-only, archived included | Hidden when `ENABLE_ADMIN_CHAT_ACCESS=false` (env only) |

### Groups (`/admin/groups`)

Groups give their members extra permissions and let people share with a whole team.

| You can | Notes / setting |
|---|---|
| "New group", rename, describe, delete | |
| Members: search people and switch each one on or off | |
| Permissions of a group: one switch per permission, "All on" / "All off" per section | Groups only add to the defaults; "Everyone has this" marks what the defaults already allow |
| **"Default permissions"**: what everyone who isn't an admin can do; "Use built-in defaults" | Stored setting; first values from the `USER_PERMISSIONS_*` variables (e.g. `USER_PERMISSIONS_CHAT_FILE_UPLOAD`, `USER_PERMISSIONS_FEATURES_API_KEYS`) |

Admins can always do everything. Permission sections: **Workspace** (build models, knowledge, prompts, tools, skills;
import and export), **Sharing** (share or make public each kind of item, share chats by link), **Sharing with**
(people, groups), **Chat** (file upload, web pages, system prompt, parameters, edit, delete, regenerate, rate,
share, export, import, dictation, read aloud, several models at once, temporary chats ...), **Features** (API keys,
notes, projects, own tool servers, web search, image creation, code interpreter, memories ...), **Settings**.
Groups can also be synced from LDAP or single sign-on (Settings › Authentication).

### Connections (`/admin/connections`)

Where models come from. Every model of a connection that's on appears in Admin › Models and in the model picker.

| Control | Setting |
|---|---|
| "OpenAI-compatible APIs" on/off (OpenAI, vLLM, LM Studio, llama.cpp, OpenRouter ...) | `ENABLE_OPENAI_API` |
| "Ollama" on/off | `ENABLE_OLLAMA_API` |
| Add, edit, remove a connection; "Check connection" (lists the models found, or says why it failed) | addresses `OPENAI_API_BASE_URLS` / `OLLAMA_BASE_URLS`, keys `OPENAI_API_KEYS`, per-connection options `OPENAI_API_CONFIGS` / `OLLAMA_API_CONFIGS` |
| Per connection: "Address", "Sign-in" (API key, none, or the person's Atrium session), "API key", "Prefix", "Kind" (external or local), "Only these models", "Tags", "Azure OpenAI" + "API version", "Extra headers" (JSON; `{{USER_NAME}}`, `{{USER_EMAIL}}`, `{{USER_ID}}`, `{{USER_ROLE}}` are filled in), "Turned on" | stored in the connection's options |
| "People can add their own connections" (their key stays in their browser) | `ENABLE_DIRECT_CONNECTIONS` |
| "Remember the model list" (faster start-up; refreshed when an admin asks) | `ENABLE_BASE_MODELS_CACHE` |

Removing a connection keeps the changes made to its models in Admin › Models; they apply again if you add it back.

### Models (`/admin/models`)

| Control | Setting |
|---|---|
| Every connection model: search, filter (on, off, hidden, changed by an admin), turn on or off | stored per model |
| "Model settings": name, description, "Turned on", "Shown in the model picker" | stored per model; hidden models still answer in chats that already use them |
| "Who can use it": everyone signed in, or only admins plus chosen groups and people | stored per model; `BYPASS_MODEL_ACCESS_CONTROL=true` (env only) turns these checks off |
| "Reset" one model, "Reset all" (back to the connection's values; workspace models, order and defaults stay) | |
| "Order": the model picker's order for everyone; "Sort A–Z"; "Use the connections' order" | `MODEL_ORDER_LIST` |
| "Default models for new chats" | `DEFAULT_MODELS` |
| **Arena** on/off: a model that answers with one picked at random | `ENABLE_EVALUATION_ARENA_MODELS` |
| "Arena models": name, description, which models it picks from, who can pick it | `EVALUATION_ARENA_MODELS` |

People build their own models in Workspace › Models (with the "Build models" permission).

### Settings (`/admin/settings`)

"Server settings" apply to everyone. Each section has its own Save; leaving a section with unsaved changes asks
first. Fields Atrium doesn't show are sent back unchanged.

**General**

| Control | Setting |
|---|---|
| "Allow sign-ups" | `ENABLE_SIGNUP` |
| "Role for new accounts": Pending (an admin approves them), User, Admin | `DEFAULT_USER_ROLE` |
| "Email and password sign-in" | `ENABLE_LOGIN_FORM` |
| "API keys" (people can create personal API keys) | `ENABLE_API_KEYS` |
| "Sign-in lasts" (a number and `ms`, `s`, `m`, `h`, `d` or `w`; `-1`: no expiry) | `JWT_EXPIRES_IN` (default `4w`) |
| "Show admin contact", "Contact email" (on the pending screen) | `SHOW_ADMIN_DETAILS`, `ADMIN_EMAIL` |
| "Community sharing", "Message ratings", "Folders" (projects), "Notes", "Memories", "Channels", "Personal webhooks" | `ENABLE_COMMUNITY_SHARING`, `ENABLE_MESSAGE_RATING`, `ENABLE_FOLDERS`, `ENABLE_NOTES`, `ENABLE_MEMORIES`, `ENABLE_CHANNELS`, `ENABLE_USER_WEBHOOKS` |
| "Public URL" (the address people reach the server at) | `WEBUI_URL` |
| "Webhooks": URLs the server posts events to (`user.*`, `config.updated`, `*` ...) | stored; private and loopback addresses are refused unless `ENABLE_LOCAL_WEB_FETCH=true` (env only) |

No screen yet for: the pending screen's own title and text (`PENDING_USER_OVERLAY_TITLE`,
`PENDING_USER_OVERLAY_CONTENT`), the default group of new users (`DEFAULT_GROUP_ID`), API-key endpoint
restrictions, response watermark. Set them through the environment before the first save, or with "Restore" in
Database.

**Authentication**

| Control | Setting |
|---|---|
| "Sign-in methods": which are active (email and password, LDAP, single sign-on providers, trusted header) | providers' client ids and secrets and `WEBUI_AUTH_TRUSTED_EMAIL_HEADER` are env only |
| "LDAP sign-in" | `ENABLE_LDAP` |
| "Name on the sign-in page", "Server host", "Port", "Search base", "Bind DN", "Bind password", "Username attribute", "Email attribute", "Search filter", "Use TLS", "Check the server certificate", "CA certificate path", "TLS ciphers" | `LDAP_SERVER_LABEL`, `LDAP_SERVER_HOST`, `LDAP_SERVER_PORT`, `LDAP_SEARCH_BASE`, `LDAP_APP_DN`, `LDAP_APP_PASSWORD`, `LDAP_ATTRIBUTE_FOR_USERNAME`, `LDAP_ATTRIBUTE_FOR_MAIL`, `LDAP_SEARCH_FILTERS`, `LDAP_USE_TLS`, `LDAP_VALIDATE_CERT`, `LDAP_CA_CERT_FILE`, `LDAP_CIPHERS` |
| "Sync groups", "Create missing groups", "Group attribute" | `ENABLE_LDAP_GROUP_MANAGEMENT`, `ENABLE_LDAP_GROUP_CREATION`, `LDAP_ATTRIBUTE_FOR_GROUPS` |
| Single sign-on: "Create accounts on first sign-in", "Match existing accounts by email", "Allowed email domains" | `ENABLE_OAUTH_SIGNUP`, `OAUTH_MERGE_ACCOUNTS_BY_EMAIL`, `OAUTH_ALLOWED_DOMAINS` |
| "Roles from the provider", "Roles claim", "Roles allowed to sign in", "Roles that make an admin" | `ENABLE_OAUTH_ROLE_MANAGEMENT`, `OAUTH_ROLES_CLAIM`, `OAUTH_ALLOWED_ROLES`, `OAUTH_ADMIN_ROLES` |
| "Groups from the provider", "Groups claim" | `ENABLE_OAUTH_GROUP_MANAGEMENT`, `OAUTH_GROUP_CLAIM` |

**Documents** (files and knowledge)

| Control | Setting |
|---|---|
| Embedding "Engine" (built in, OpenAI-compatible API, Ollama, Azure OpenAI), "Model", its URL, key and API version | `RAG_EMBEDDING_ENGINE`, `RAG_EMBEDDING_MODEL`, `RAG_OPENAI_API_BASE_URL` / `RAG_OPENAI_API_KEY`, `RAG_OLLAMA_BASE_URL` / `RAG_OLLAMA_API_KEY`, `RAG_AZURE_OPENAI_*` |
| "Batch size", "Parallel requests", "Embed in the background" | `RAG_EMBEDDING_BATCH_SIZE`, `RAG_EMBEDDING_CONCURRENT_REQUESTS`, `ENABLE_ASYNC_EMBEDDING` |
| "Results", "Use whole documents", "Skip embedding" | `RAG_TOP_K`, `RAG_FULL_CONTEXT`, `BYPASS_EMBEDDING_AND_RETRIEVAL` |
| "Split by", "Chunk size", "Chunk overlap", "Split Markdown at headings first" | `RAG_TEXT_SPLITTER`, `CHUNK_SIZE`, `CHUNK_OVERLAP`, `ENABLE_MARKDOWN_HEADER_TEXT_SPLITTER` |
| "Hybrid search", "Reranker", "Reranking model", "Reranker URL" / "API key", "Results after reranking", "Minimum relevance", "Keyword weight" | `ENABLE_RAG_HYBRID_SEARCH`, `RAG_RERANKING_ENGINE`, `RAG_RERANKING_MODEL`, `RAG_EXTERNAL_RERANKER_URL` / `_API_KEY`, `RAG_TOP_K_RERANKER`, `RAG_RELEVANCE_THRESHOLD`, `RAG_HYBRID_BM25_WEIGHT` |
| "Largest file (MB)", "Files per upload", "Allowed file types" | `RAG_FILE_MAX_SIZE`, `RAG_FILE_MAX_COUNT`, `RAG_ALLOWED_FILE_EXTENSIONS` |
| "Context template" | `RAG_TEMPLATE` |
| "Reindex all knowledge" | re-embeds every collection (do it after changing the embedding engine or model) |

Content extraction engines and the web page loader have no screen in Atrium: use the environment (CONFIG.md).

**Web search**

| Control | Setting |
|---|---|
| "Web search" on/off, "Provider" (SearXNG, Google PSE, Brave, Tavily, an external URL and more) and its keys | `ENABLE_WEB_SEARCH`, `WEB_SEARCH_ENGINE`, the provider's variables (e.g. `SEARXNG_QUERY_URL`, `BRAVE_SEARCH_API_KEY`, `TAVILY_API_KEY`) |
| "Results per search", "Parallel searches", "Only these domains" | `WEB_SEARCH_RESULT_COUNT`, `WEB_SEARCH_CONCURRENT_REQUESTS`, `WEB_SEARCH_DOMAIN_FILTER_LIST` |
| "Give pages to the model whole", "Use search snippets only", "Ask before searching" | `BYPASS_WEB_SEARCH_EMBEDDING_AND_RETRIEVAL`, `BYPASS_WEB_SEARCH_WEB_LOADER`, `ENABLE_WEB_SEARCH_CONFIRMATION` |

**Audio**

| Control | Setting |
|---|---|
| Speech to text "Engine" (built-in Whisper, OpenAI-compatible, Deepgram, Azure Speech, Mistral), "Whisper model", "Model", URL and keys | `AUDIO_STT_ENGINE`, `WHISPER_MODEL`, `AUDIO_STT_MODEL`, `AUDIO_STT_OPENAI_API_BASE_URL` / `_KEY`, `DEEPGRAM_API_KEY`, `AUDIO_STT_AZURE_*`, `AUDIO_STT_MISTRAL_*` |
| Text to speech "Engine" (none, OpenAI-compatible, ElevenLabs, Azure Speech, Mistral, built in), "Model", "Voice", "Speak in pieces of", URL and keys | `AUDIO_TTS_ENGINE`, `AUDIO_TTS_MODEL`, `AUDIO_TTS_VOICE`, `AUDIO_TTS_SPLIT_ON`, `AUDIO_TTS_OPENAI_*`, `AUDIO_TTS_API_KEY`, `AUDIO_TTS_AZURE_*`, `AUDIO_TTS_MISTRAL_*` |

People choose their own voice and speed in Settings › Voice.

**Images**

| Control | Setting |
|---|---|
| "Image creation", "Improve descriptions first" | `ENABLE_IMAGE_GENERATION`, `ENABLE_IMAGE_PROMPT_GENERATION` |
| "Engine" (OpenAI-compatible, Gemini, ComfyUI, Automatic1111), "Model", "Size", "Steps", URL, key, ComfyUI workflow | `IMAGE_GENERATION_ENGINE`, `IMAGE_GENERATION_MODEL`, `IMAGE_SIZE`, `IMAGE_STEPS`, `IMAGES_OPENAI_*`, `IMAGES_GEMINI_*`, `COMFYUI_*`, `AUTOMATIC1111_*` |
| "Image editing": on/off, "Engine", "Model", "Size", URL and key | `ENABLE_IMAGE_EDIT`, `IMAGE_EDIT_ENGINE`, `IMAGE_EDIT_MODEL`, `IMAGE_EDIT_SIZE`, `IMAGES_EDIT_*` |

**Code execution**

| Control | Setting |
|---|---|
| "Code execution", "Runs in" (in the browser with Pyodide, or a Jupyter server), "Jupyter URL", "Sign-in", "Token" / "Password", "Time limit" | `ENABLE_CODE_EXECUTION`, `CODE_EXECUTION_ENGINE`, `CODE_EXECUTION_JUPYTER_URL`, `CODE_EXECUTION_JUPYTER_AUTH`, `_AUTH_TOKEN`, `_AUTH_PASSWORD`, `CODE_EXECUTION_JUPYTER_TIMEOUT` |
| "Code interpreter" (the model writes and runs code; "Run code" in the composer), "Runs in", Jupyter fields, "Instructions for the model" | `ENABLE_CODE_INTERPRETER`, `CODE_INTERPRETER_ENGINE`, `CODE_INTERPRETER_JUPYTER_*` (each falls back to the `CODE_EXECUTION_` one), `CODE_INTERPRETER_PROMPT_TEMPLATE` |

Choose **a Jupyter server** for both. Atrium has no Python runtime in the browser: with "In the browser (Pyodide)",
the server asks the page to run the code and gets no answer.

**Interface**

| Control | Setting |
|---|---|
| "Banners": announcements above every page (information, good news, warning, problem; Markdown; can be closable) | stored setting |
| "Prompt suggestions": starters for new chats (title, second line, prompt) | `DEFAULT_PROMPT_SUGGESTIONS` |

**Database**

| Control | Notes |
|---|---|
| "Export settings" / restore from a file | every stored setting; a restore replaces only the settings in the file |
| "Download database" | SQLite only; hidden when `ENABLE_ADMIN_EXPORT=false` (env only) |

## Workspace and tools for admins

- **Tools** (Workspace › Tools): admins add OpenAPI and MCP tool servers and "Check connection"; everyone else sees
  the ones available to them. Python tools stored by older servers are listed as "Not supported".
- **Knowledge, models, prompts, skills** created by people are shared through their own "Access" dialogs; admins
  see all of them while `BYPASS_ADMIN_ACCESS_CONTROL` is on (the default; env only).

## Troubleshooting

- **No Atrium at `/`**: `FRONTEND_BUILD_DIR` doesn't point at Atrium's files (the directory with `index.html`), or
  a proxy doesn't pass `/atrium.js`, `/chunks/`, `/css/`, `/features/` and `/assets/` through.
- **Console errors about the Content-Security-Policy**: a proxy or the environment sends a different policy. Send
  exactly the one in `security-headers.env`, or none and let the `<meta>` tag apply.
- **"Can't reach the server"** right after the page loads: Atrium can't load `/api/config` on its own origin; check
  the proxy forwards `/api`, `/ws` (WebSocket upgrade) and `/oauth`.
- **"Offline" in the status bar** while chats still work: WebSockets don't get through the proxy (`/ws/socket.io`);
  replies fall back to HTTP streaming, but live updates (notes, other tabs) need the socket.
- **A setting "doesn't stick"**: it was set in the environment and is a stored setting: change it in Atrium, or run
  with `ENABLE_PERSISTENT_CONFIG=false` to make the environment win. For single sign-on, set
  `ENABLE_OAUTH_PERSISTENT_CONFIG=true` to store changes made in Atrium.

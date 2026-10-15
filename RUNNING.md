# Running Atrium

Atrium is a Kotlin/JS (React) single-page app for **atrium-server**. The server serves its production build from
`ATRIUM_FRONTEND_DIR`, so the app, the API (`/api/v1`), the realtime socket (`/api/v1/realtime`) and the run streams
share one origin and one cookie session.

## Requirements

- A JDK to run Gradle (the build has no JVM target). Node.js and Yarn are downloaded by the Kotlin Gradle plugin;
  nothing is installed globally. The e2e tests and the scripts use the system `node` (and `e2e/node_modules`).
- Google Chrome at `/usr/bin/google-chrome` (or `CHROME_BIN`) for unit tests (Karma, headless) and e2e tests.
- To run against a backend: the prebuilt atrium-server (`ATRIUM_SERVER`, default
  `/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`, built from atrium-server `main`) and
  `owc` for the mock LLM (`OWC`, default `/mnt/nebula/excal/dev0/clean-refs/tools/owc`).

## Build

```sh
./gradlew build                     # compile (warnings are errors) + ktlint + unit tests in Chrome + production bundle
./gradlew jsBrowserDistribution     # production bundle only -> build/dist/js/productionExecutable/
./gradlew jsTest                    # unit tests only (Karma + Chrome headless)
./gradlew ktlintFormat              # fix formatting
```

`build/dist/js/productionExecutable/` is the deployable frontend: `index.html`, `atrium-<hash>.js`, lazily loaded
`chunks/`, `assets/` (fonts), `css/atrium-<hash>.css` (every stylesheet in one), `features/` (the Python sandbox's
scripts), `licences/` (third-party notices, text and JSON). `jsBrowserDistribution` ends with `scripts/dist.mjs`,
which gives the entry script and the stylesheet content-hashed names (the server caches those for a year and
revalidates `index.html`), writes the notices and `build/reports/bundle-sizes.txt`. All URLs are absolute (`/...`),
so deep links such as `/c/<id>` load correctly; the server answers unknown non-API paths with `index.html`.

## The API client

The client for Atrium API v1 is generated from the server's OpenAPI document:

```sh
node scripts/gen-api.mjs --update   # copy atrium-server's spec/openapi.yaml to scripts/api/ and regenerate
node scripts/gen-api.mjs            # regenerate from scripts/api/openapi.yaml
node scripts/gen-api.mjs --check    # fail if the generated files are stale (add --update: or the copy of the spec)
```

It writes `src/jsMain/kotlin/atrium/core/server/generated/` (models and one function per operation) and
`src/jsTest/kotlin/atrium/core/server/SpecOperations.kt` (the coverage test's list). The server repo is
`ATRIUM_SERVER_REPO` (default `/mnt/nebula/excal/dev0/atrium-server`). It needs `e2e/node_modules` (`yaml`).

`scripts/capture-streams.mjs <base>` records real run streams, realtime frames and JSON answers from a running backend
into the unit-test fixtures (`RecordedStreams.kt`, `RecordedFrames.kt`, `RecordedResponses.kt`). Use a fresh backend
(it adds a banner).

`scripts/screenshots.mjs <base>` takes the README screenshots (`docs/screenshots/*.webp`) and the design shots
(`design/shot-*.png`) from the real app on a fresh backend, with seeded data and fixed replies of its own model.

`./gradlew cleanRoomCheck` (part of `check`, so of `build`) runs `scripts/check.sh`: the clean-room names and terms
(`CLEAN-ROOM.md`), the CSP forms, and the retired API (`scripts/check-retired.sh`).

## Run against the backend

```sh
scripts/backend.sh 22410            # foreground; Ctrl-C stops it
scripts/backend.sh 22410 start      # background (returns when the server is ready and seeded)
scripts/backend.sh 22410 restart    # restart only the server, same data (sockets close with 1012 and reconnect)
scripts/backend.sh 22410 status
scripts/backend.sh 22410 stop
```

This starts atrium-server on the port (bound to 127.0.0.1) with a **fresh SQLite database** under
`$TMPDIR/atrium-backend-<port>/`, serving this repo's build, and `owc mock-llm` on `<port>+1`. Then, through the
API only, it creates the admin with first-run setup (`POST /api/v1/auth/setup`) and one OpenAI-compatible
connection "Mock LLM" to the mock (models `mock`, `mock-reasoner`, `mock-tools`; base models are visible to admins
only until access is granted, as on a real server).

| | |
|---|---|
| URL | `http://127.0.0.1:<port>/` |
| Admin | `admin@atrium.test` / `atrium-admin` (override with `ATRIUM_ADMIN_EMAIL`, `ATRIUM_ADMIN_PASSWORD`, `ATRIUM_ADMIN_NAME`) |
| Admin token | `$TMPDIR/atrium-backend-<port>/admin-token` (a session token for scripts: `Authorization: Bearer ats_…`) |
| Logs | `$TMPDIR/atrium-backend-<port>/server.log`, `mock.log` |

Other server variables (`spec/config.md`) pass through, e.g. `ATRIUM_AUTH_SIGNUP_ENABLED=true`. For tests the
script raises the `auth` and `runs` rate limits to 300/min and the per-address default to 6000/min (`ATRIUM_RATE_AUTH`,
`ATRIUM_RATE_RUNS`, `ATRIUM_RATE_DEFAULT` to change);
`MOCK_LLM_ARGS` tunes the mock (default `--latency-ms 5`; `--latency-ms 25` makes a 200-token reply take ~5 s). The
server reads the frontend files on each request: rebuild (`./gradlew jsBrowserDistribution`) and reload.

### Postgres

```sh
scripts/pg-fresh.sh 22412            # a throwaway Postgres 17 with an empty database; prints its URL
ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22412)" ATRIUM_DB_RESET="scripts/pg-fresh.sh 22412" scripts/backend.sh 22410 start
scripts/pg-fresh.sh 22412 stop
```

`pg-fresh.sh` runs the server repo's `scripts/pg-local.sh` with this repo as its home (binaries and data in `.tools/`,
gitignored; the binaries are taken from the Gradle cache when present, so nothing is downloaded). With
`ATRIUM_DB_RESET`, every `backend.sh start` begins on an empty database.

### Dev server (optional)

```sh
ATRIUM_CORS_ORIGINS=http://127.0.0.1:22412 scripts/backend.sh 22410 start
ATRIUM_PROXY=http://127.0.0.1:22410 ./gradlew jsBrowserDevelopmentRun --continuous
```

Serves a development build on `ATRIUM_DEV_PORT` (default: the proxy's port + 2) and proxies `/api` (including the
realtime WebSocket), `/health` and `/.well-known` to `ATRIUM_PROXY` (see `webpack.config.d/`). The page's origin is
then the dev server's, so the backend must allow it (`ATRIUM_CORS_ORIGINS`) for the CSRF and socket `Origin` checks.
Stay within your task's ports.

## Tests

```sh
./gradlew jsTest                                    # unit tests
scripts/e2e.sh 22410 foundation 3                   # build, then 3 runs of e2e/foundation, each file on a fresh server
scripts/e2e.sh 22410 notes chat-thread -n 2         # several suites, twice
SKIP_BUILD=1 ONLY='4-*' scripts/e2e.sh 22410 foundation
ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22412)" ATRIUM_DB_RESET="scripts/pg-fresh.sh 22412" \
  scripts/e2e.sh 22410 foundation                   # on Postgres
```

`e2e.sh` builds the bundle, installs `e2e/node_modules` (puppeteer-core, axe-core, yaml; `npm ci`, local only) if
needed, and for each test file starts `backend.sh <port> start` (with the file's `<file>.env`, if any), runs
`node <file> <base-url>`, and stops the backend. A run fails on any failed step or recorded problem (console error,
page error, failed request, unexpected HTTP >= 400, realtime `error` frame, serious axe violation, sideways overflow).
To run one file by hand against a running backend: `node e2e/foundation/1-shell.mjs http://127.0.0.1:22410`.

## Security headers in production

Atrium's `index.html` carries a Content-Security-Policy `<meta>` (no inline scripts, no `eval`). atrium-server sends
`ATRIUM_CSP` as the header policy of HTML responses (default: the server's own policy); set it to Atrium's policy plus
`frame-ancestors 'none'` from [`scripts/security-headers.env`](scripts/security-headers.env) (`backend.sh` does this
unless `ATRIUM_SECURITY_HEADERS=0`). The server always sends `X-Content-Type-Options`, `X-Frame-Options` and
`Referrer-Policy`, and `Strict-Transport-Security` with `ATRIUM_HSTS=true`. Send these from the reverse proxy (the
server has no setting for them): `Permissions-Policy: microphone=(self), camera=(), geolocation=(), payment=(), usb=()`
and `Cross-Origin-Opener-Policy: same-origin`. Behind a proxy also follow the server's `spec/config.md` §7 (WebSocket
upgrade for `/api/v1/realtime`, no buffering for event streams, `%2F` passed through).

## Checks

```sh
scripts/check.sh                 # the UI must not name the origin project of the old server outside the licences
                                 # data; the <meta> CSP and scripts/security-headers.env must agree; nothing of the
                                 # retired API (scripts/check-retired.sh --list shows what is looked for)
node scripts/gen-api.mjs --check # the generated client matches scripts/api/openapi.yaml
node scripts/licences.mjs [dist] # regenerate the third-party notices of a build (every build does it)
```

## Troubleshooting

- **Blank page / 404 for `/atrium-<hash>.js`**: no build at `build/dist/js/productionExecutable` or `ATRIUM_FRONTEND_DIR`
  points elsewhere (`backend.sh` prints the paths it uses).
- **"Can't reach the server"** at startup: the backend is not running on the page's origin.
- **Status bar says "Offline"**: the realtime socket can't connect (a proxy without WebSocket upgrade, or an `Origin`
  the server does not allow: set `ATRIUM_PUBLIC_URL` to the address in the browser).
- **403 `csrf_rejected`** on every change: the page's origin differs from `ATRIUM_PUBLIC_URL` / `ATRIUM_CORS_ORIGINS`.
- **Port in use**: `backend.sh` refuses to start; stop your previous run with `backend.sh <port> stop`.
- **Yarn lock mismatch** after changing npm dependencies: `./gradlew kotlinUpgradeYarnLock` (core task only).

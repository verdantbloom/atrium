# Running Atrium

Atrium is a Kotlin/JS (React) single-page app. The Kotlin backend (`kotlin/`) serves its production build from
`FRONTEND_BUILD_DIR`, so the app, the API and socket.io share one origin, one login token and one connection.

## Requirements

- A JDK to run Gradle (any version Gradle 9.8 supports; the build has no JVM target). Node.js and Yarn are
  downloaded by the Kotlin Gradle plugin; nothing is installed globally.
- Google Chrome at `/usr/bin/google-chrome` (or `CHROME_BIN`) for unit tests (Karma, headless) and e2e tests.
- For running against a backend: the prebuilt server (`ATRIUM_BACKEND`, default
  `/mnt/nebula/excal/dev0/owui-port-worktrees/_shared/kotlin/build/install/owui-server`, rebuilt from `main`) and
  `harness/target/release/owc` (the mock LLM).

## Build

```sh
cd atrium
./gradlew build                     # compile (warnings are errors) + ktlint + unit tests in Chrome + production bundle
./gradlew jsBrowserDistribution     # production bundle only -> build/dist/js/productionExecutable/
./gradlew jsTest                    # unit tests only (Karma + Chrome headless)
./gradlew ktlintFormat              # fix formatting
```

`build/dist/js/productionExecutable/` is the deployable frontend: `index.html`, `atrium.js`, lazily loaded
`chunks/`, `assets/` (fonts), `css/`, `features/` (per-feature CSS), `licences/`. All URLs are absolute (`/...`), so
deep links such as `/c/<id>` load correctly; the backend answers unknown paths with `index.html`.

## Run against the backend

```sh
atrium/scripts/backend.sh 21200            # foreground; Ctrl-C stops it
atrium/scripts/backend.sh 21200 start      # background (returns when /health answers)
atrium/scripts/backend.sh 21200 stop
```

This starts the prebuilt Kotlin server on the port (bound to 127.0.0.1) with a **fresh SQLite data dir** under
`$TMPDIR/atrium-backend-<port>/`, serving this worktree's build, with `owc mock-llm` on `<port>+1` as the only
OpenAI connection (models `mock`, `mock-reasoner`, `mock-tools`, plus the server's `arena-model`) and a seeded admin:

| | |
|---|---|
| URL | `http://127.0.0.1:<port>/` |
| Admin | `admin@atrium.test` / `atrium-admin` (override with `ATRIUM_ADMIN_EMAIL`, `ATRIUM_ADMIN_PASSWORD`, `ATRIUM_ADMIN_NAME`) |
| Logs | `$TMPDIR/atrium-backend-<port>/server.log`, `mock.log` |

Other server env vars pass through (`ENABLE_SIGNUP=true`, `DEFAULT_USER_ROLE=user`, ...); see `kotlin/RUNNING.md` and
`kotlin/docs/CONFIG.md`. `MOCK_LLM_ARGS="--latency-ms 5"` tunes the mock. Rebuild the frontend
(`./gradlew jsBrowserDistribution`) and reload the page to see changes; the server reads the files on each request.

### Dev server (optional)

```sh
atrium/scripts/backend.sh 21200 start
ATRIUM_PROXY=http://127.0.0.1:21200 ./gradlew jsBrowserDevelopmentRun --continuous
```

Serves a development build on `ATRIUM_DEV_PORT` (default: the proxy's port + 2, i.e. 21202) and proxies `/api`,
`/ws`, `/oauth`, `/health` to `ATRIUM_PROXY` (see `webpack.config.d/atrium.js`). Stay within your task's ports.

## Tests

```sh
cd atrium && ./gradlew jsTest                     # unit tests
atrium/scripts/e2e.sh 21200 foundation 3          # build, then 3 runs of e2e/foundation from a fresh DB each
atrium/scripts/e2e.sh 21200 notes 3               # a feature's suite (e2e/notes/*.mjs)
atrium/scripts/e2e.sh 21200                       # every suite once
SKIP_BUILD=1 atrium/scripts/e2e.sh 21200 notes    # reuse the current build
```

`e2e.sh` builds the bundle, installs `e2e/node_modules` (puppeteer-core, axe-core; `npm ci`, local only) if needed,
and for each run starts `backend.sh <port> start`, runs every `e2e/<suite>/*.mjs` with the base URL, and stops the
backend. Screenshots go to `reports/atrium-<suite>/`. A run fails on any failed step or recorded problem (console
error, page error, failed request, unexpected HTTP >= 400, socket chat error, serious axe violation, sideways
overflow). To run one file by hand against a running backend: `node atrium/e2e/foundation/foundation.mjs
http://127.0.0.1:21200`.

## Security headers in production

Atrium's `index.html` carries a Content-Security-Policy `<meta>` (no inline scripts, no `eval`). Serve it with the
headers in [`scripts/security-headers.env`](scripts/security-headers.env) as well: the same CSP plus
`frame-ancestors 'none'` (clickjacking; a `<meta>` policy can't say it), `X-Frame-Options`, `nosniff`, a referrer
policy, a permissions policy and `Cross-Origin-Opener-Policy`. Either export that file into the Kotlin server's
environment (`set -a; . atrium/scripts/security-headers.env; set +a`; `backend.sh` does this unless
`ATRIUM_SECURITY_HEADERS=0`) or send the same headers from the reverse proxy. Also add, at the proxy:

- `Content-Security-Policy: sandbox; default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'` on
  `/api/v1/files/*/content/html` (that endpoint renders admin-uploaded HTML on the app's origin);
- `Content-Disposition: attachment` on `/cache/*.svg`;
- `Strict-Transport-Security` (or the server's `HSTS`) and `WEBUI_AUTH_COOKIE_SECURE=true` behind HTTPS;
- `CORS_ALLOW_ORIGIN=<your origin>` instead of the default `*`.

`reports/security-atrium.md` explains each of these.

## Checks

```sh
atrium/scripts/check.sh      # the UI must not name the server's origin project outside the licences data;
                             # the <meta> CSP and scripts/security-headers.env must agree
node atrium/scripts/licences.mjs   # regenerate src/jsMain/resources/licences/third-party.txt after dependency changes
```

## Troubleshooting

- **Blank page / 404 for `/atrium.js`**: no build at `build/dist/js/productionExecutable` or `FRONTEND_BUILD_DIR`
  points elsewhere (`backend.sh` prints the paths it uses).
- **"Can't reach the server"** at startup: the backend is not running on the page's origin.
- **Port in use**: `backend.sh` refuses to start; stop your previous run with `backend.sh <port> stop`.
- **Yarn lock mismatch** after changing npm dependencies: `./gradlew kotlinUpgradeYarnLock` (foundation only;
  feature tasks don't change dependencies).

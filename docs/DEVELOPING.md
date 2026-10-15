# Developing Atrium

Atrium is a Kotlin/JS single-page app: React through JetBrains' kotlin-wrappers, kotlinx.coroutines and
kotlinx.serialization, a few npm libraries, and its own UI kit and CSS. It has its own Gradle build (no JVM target)
and talks only to atrium-server (Atrium API v1, its `spec/`), on the same origin.

This page is the short version. The details are in [`../RUNNING.md`](../RUNNING.md) (build, run, test, dev server,
troubleshooting) and [`../CONVENTIONS.md`](../CONVENTIONS.md) (package layout, the feature API, seams, kit, state,
testing rules).

## Requirements

- A JDK to run Gradle (21 or newer; Gradle 9.8 through the wrapper). The Kotlin Gradle plugin downloads Node.js and
  Yarn into the Gradle home; nothing is installed globally.
- Google Chrome (`/usr/bin/google-chrome` or `CHROME_BIN`) for unit tests and e2e tests.
- To run against a server: a built atrium-server (`ATRIUM_SERVER`, its `build/install/atrium-server` after
  `./gradlew installDist` in the server repo) and the mock LLM `owc` (`OWC`).

## Build

```sh
cd atrium
./gradlew build                   # compile (warnings are errors), ktlint, unit tests in Chrome, production bundle
./gradlew jsBrowserDistribution   # the production bundle only -> build/dist/js/productionExecutable/
./gradlew ktlintFormat            # fix formatting
```

`build/dist/js/productionExecutable/` is the whole frontend: `index.html`, `atrium-<hash>.js` (the entry script),
lazily loaded `chunks/`, `css/atrium-<hash>.css` (every stylesheet, in order), `features/` (the Python sandbox's two
scripts), `assets/` (fonts), `licences/` (third-party notices). `scripts/dist.mjs` finishes it after every
`jsBrowserDistribution` (hashed names, the notices, `build/reports/bundle-sizes.txt`). Point the server's
`ATRIUM_FRONTEND_DIR` at it.

## Run

```sh
scripts/backend.sh 21200            # atrium-server on :21200 with a fresh SQLite data dir, serving your build,
                                    # the mock LLM on :21201, admin admin@atrium.test / atrium-admin
ATRIUM_PROXY=http://127.0.0.1:21200 ./gradlew jsBrowserDevelopmentRun --continuous   # optional dev server on :21202
scripts/pyodide.sh fetch            # once: Pyodide for Python in the browser (tests link it into the build)
```

With the plain server, rebuild (`./gradlew jsBrowserDistribution`) and reload the page: the server reads the files on
every request. `backend.sh` also sends Atrium's security headers ([`scripts/security-headers.env`](../scripts/security-headers.env)),
so the Content-Security-Policy is enforced while you develop: no inline scripts, no `eval`, no requests to other
hosts.

## Test

```sh
./gradlew jsTest                          # unit tests (kotlin.test, Karma, Chrome headless)
scripts/e2e.sh 21200 notes 3              # build, then e2e/notes/*.mjs 3 times, each file on a fresh server
scripts/e2e.sh 21200 share/2-page.mjs     # one file
scripts/e2e.sh 21200 journeys security    # the cross-feature journeys and the security suite
scripts/e2e.sh 21200                      # every suite once (a little over an hour)
SKIP_BUILD=1 ONLY='1-*' scripts/e2e.sh 21200 notes   # reuse the build, only matching files
```

End-to-end tests are Node scripts using `puppeteer-core` with the system Chrome, against the real server and the
mock LLM. A run fails on any failed step, console error, failed request, unexpected HTTP status >= 400, serious axe
finding or sideways scrolling. Some suites start extra fakes on the next ports (up to `<port>+9`): give a full run a
block of ten free ports. Screenshots go to `reports/<task>/` unless `ATRIUM_SHOTS` points elsewhere. On Postgres:
`ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh <port+8>)" ATRIUM_DB_RESET="scripts/pg-fresh.sh <port+8>"`.

## Project layout

```
atrium/
  build.gradle.kts, gradle/libs.versions.toml   dependencies (Kotlin libraries, npm packages through npm(...))
  kotlin-js-store/yarn.lock                     the locked npm tree
  webpack.config.d/, karma.config.d/            webpack (public path, fonts, dev proxy) and Karma additions
  src/jsMain/kotlin/atrium/
    Main.kt                                     entry point
    app/                                        shell, router, registry of features, palette, settings/admin frames
    core/                                       server/ (Atrium API v1 client, generated from the spec), session,
                                                realtime, runs, conversation seams, UI kit, i18n
    features/<pkg>/                             one package per feature (chat thread, composer, notes, admin ...)
  src/jsMain/resources/                         index.html, css/ (tokens, kit, shell), features/<name>.css, licences/
  src/jsTest/kotlin/                            unit tests, same packages
  e2e/                                          lib.mjs + one folder of *.mjs per feature, journeys/
  scripts/                                      backend.sh, e2e.sh, check.sh, check-retired.sh, gen-api.mjs, dist.mjs,
                                                licences.mjs, pyodide.sh, release.sh
  design/                                       the visual source of truth (mockup, screenshots)
  docs/                                         this guide, USER-GUIDE.md, ADMIN.md
```

## Add a feature

1. **Package.** Create `src/jsMain/kotlin/atrium/features/<pkg>/` with an `object <Name>Feature : Feature` (see
   `app/Feature.kt`): its `routes`, `sidebarEntries`, `settingsTabs` / `adminTabs`, `commands` (command palette),
   `shortcuts`, `topBarItems`, `draftExtensions`, `replyActions`, and the `onSignedIn` / `onSignedOut` hooks.
2. **Register it** once in `app/Registry.kt`. A unit test fails if two features claim the same path or shortcut.
3. **API.** Call Atrium API v1 through the generated client (`Server.<area>.<operation>`, models in
   `atrium.core.server`, generated from the server's `spec/openapi.yaml` by `scripts/gen-api.mjs`); live updates come
   from `Realtime.on(RealtimeEvents.…)`, replies from `Runs`. Errors arrive as `ApiProblem` with a display-ready text.
4. **UI.** Build pages from the kit in `core/ui` (`/dev/kit` shows every component). Styles go in
   `src/jsMain/resources/features/<name>.css`, classes prefixed `<name>-`, colours and spacing from the tokens only;
   link the file from `index.html`. Every control needs a label or accessible name; nothing may scroll sideways
   between 320 and 1440 px.
5. **Text.** `t("<name>.key", "English text")`. The UI says "Atrium"; it never shows the server's own name.
   Render HTML only through `SafeHtml` / `sanitizeHtml` (DOMPurify).
6. **Tests.** Unit tests for state, parsing and formatting in `src/jsTest/kotlin/atrium/features/<pkg>/`; e2e flows in
   `e2e/<name>/*.mjs` using `e2e/lib.mjs` (`launch`, `step`, `signIn`, `shots`, `axe`, `noSidewaysScroll`, `api` to
   seed data). Three runs in a row from a fresh database must pass.
7. **Checks.** `./gradlew build` clean and `atrium/scripts/check.sh` passing.

Dependencies: everything in `build.gradle.kts` is bundled already. If you add an npm or Kotlin library, update the
lock (`./gradlew kotlinUpgradeYarnLock`) and check the size budget; the licence notices follow by themselves.

## Licence notices

Every build writes the notices into the bundle (`scripts/dist.mjs` → `scripts/licences.mjs`): `licences/third-party.txt`
(the texts, served at `/licences/third-party.txt`) and `licences/third-party.json` (the list the `/licences` page
shows). They list exactly what Atrium ships or loads: the npm packages found in the production source maps (with their
licence files), the Kotlin libraries of the resolved `jsRuntimeClasspath` with the licences their POMs declare (the
Gradle task `atriumKotlinLicences`), what is loaded at run time from the server (Pyodide, MPL-2.0, and the CPython it
contains), and the licence comments webpack kept in the bundle. JetBrains Mono (OFL-1.1) is among the npm packages.

## Release

```sh
atrium/scripts/release.sh                  # build, checks, size budget, tarball
atrium/scripts/release.sh --check          # with ./gradlew build (ktlint and unit tests) instead of the bundle only
atrium/scripts/release.sh --smoke 21200    # then serve the unpacked tarball with backend.sh and check it loads
```

Output in `atrium/build/release/`:

| File | Contents |
|---|---|
| `atrium-<version>-<commit>.tar.gz` | `site/` (the static files, for `ATRIUM_FRONTEND_DIR`), `licences/` (third-party notices), `security-headers.env`, `INSTALL.txt`, `BUILD-INFO.txt` |
| `atrium-<version>-<commit>-sourcemaps.tar.gz` | the `*.map` files in the same layout; unpack over the release for debugging |
| `atrium-<version>-<commit>.sha256` | checksums of both |

The version is `version` in `build.gradle.kts` (`VERSION=` overrides it); `-dirty` is added when `atrium/` has
uncommitted changes. Archives are deterministic (sorted entries, fixed owner, the commit's time, `gzip -n`); the
Kotlin/JS compiler itself is not fully byte-reproducible, so two builds of one commit can differ in a few bytes.

**Size budget** (gzip as served; each can be overridden with the variable):

| What | Budget | Variable |
|---|---|---|
| `atrium-<hash>.js`, the only script on first load | 1.25 MiB | `BUDGET_INITIAL_JS` |
| the stylesheets `index.html` links | 96 KiB | `BUDGET_INITIAL_CSS` |
| any one lazy chunk (highlight.js, KaTeX, CodeMirror, Yjs ...) | 256 KiB | `BUDGET_CHUNK` |
| `site/` uncompressed, without source maps (and without Pyodide) | 9 MiB | `BUDGET_SITE` |

atrium-server serves the unpacked `site/` (see [`ADMIN.md`](ADMIN.md#install)); add Pyodide with
`scripts/pyodide.sh link site` to offer Python in the browser.

## Rules worth knowing

- **Clean room.** Atrium is written from atrium-server's `spec/`, its source and our own design.
  Don't read, copy or search for the original project's frontend code, text, icons or styles. `scripts/check.sh`
  fails if the origin project's name appears anywhere in `atrium/` except the licences page data.
- **Security baseline.** The CSP in `index.html` and in `scripts/security-headers.env` must stay identical
  (`check.sh` compares them, and fails if any of the retired API comes back: `scripts/check-retired.sh`). Images
  from other hosts in messages are click-to-load; links open with `noopener`; Python runs only in the sandboxed frame
  (`features/messagerender/Pyodide.kt`), and model-written code asks first.
- **Kotlin/JS traps** that compile fine and fail at run time: `Regex` is compiled with the `u` flag (escape every
  `]`); stdlib extensions such as `.let` on a `dynamic` value become JS method calls; Yjs client ids are unsigned
  32-bit (keep them as `Double`). Cover regexes and such code with a unit test.

# Developing Atrium

Atrium is a Kotlin/JS single-page app: React through JetBrains' kotlin-wrappers, kotlinx.coroutines and
kotlinx.serialization, a few npm libraries, and its own UI kit and CSS. It has its own Gradle build in `atrium/`
(no JVM target) and talks only to the Kotlin server in `kotlin/`, on the same origin.

This page is the short version. The details are in [`../RUNNING.md`](../RUNNING.md) (build, run, test, dev server,
troubleshooting) and [`../CONVENTIONS.md`](../CONVENTIONS.md) (package layout, the feature API, seams, kit, state,
testing rules).

## Requirements

- A JDK to run Gradle (21 or newer; Gradle 9.8 through the wrapper). The Kotlin Gradle plugin downloads Node.js and
  Yarn into the Gradle home; nothing is installed globally.
- Google Chrome (`/usr/bin/google-chrome` or `CHROME_BIN`) for unit tests and e2e tests.
- To run against a server: a built Kotlin server (`ATRIUM_BACKEND`, or `kotlin/build/install/owui-server` after
  `cd kotlin && ./gradlew installDist`) and the mock LLM `harness/target/release/owc` (`cd harness && cargo build
  --release`).

## Build

```sh
cd atrium
./gradlew build                   # compile (warnings are errors), ktlint, unit tests in Chrome, production bundle
./gradlew jsBrowserDistribution   # the production bundle only -> build/dist/js/productionExecutable/
./gradlew ktlintFormat            # fix formatting
```

`build/dist/js/productionExecutable/` is the whole frontend: `index.html`, `atrium.js`, lazily loaded `chunks/`,
`css/`, `features/` (one stylesheet per feature), `assets/` (fonts), `licences/`. Point the server's
`FRONTEND_BUILD_DIR` at it.

## Run

```sh
atrium/scripts/backend.sh 21200            # the server on :21200 with a fresh SQLite data dir, serving your build,
                                           # the mock LLM on :21201, admin admin@atrium.test / atrium-admin
ATRIUM_PROXY=http://127.0.0.1:21200 ./gradlew jsBrowserDevelopmentRun --continuous   # optional dev server on :21202
```

With the plain server, rebuild (`./gradlew jsBrowserDistribution`) and reload the page: the server reads the files on
every request. `backend.sh` also sends Atrium's security headers ([`scripts/security-headers.env`](../scripts/security-headers.env)),
so the Content-Security-Policy is enforced while you develop: no inline scripts, no `eval`, no requests to other
hosts.

## Test

```sh
cd atrium && ./gradlew jsTest                    # unit tests (kotlin.test, Karma, Chrome headless)
atrium/scripts/e2e.sh 21200 notes 3              # build, then e2e/notes/*.mjs 3 times, each file on a fresh server
atrium/scripts/e2e.sh 21200 journeys 3           # the cross-feature journeys (about 15 minutes a run)
atrium/scripts/e2e.sh 21200                      # every suite once (about 40 minutes)
SKIP_BUILD=1 ONLY='1-*' atrium/scripts/e2e.sh 21200 notes   # reuse the build, only matching files
```

End-to-end tests are Node scripts using `puppeteer-core` with the system Chrome, against the real server and the
mock LLM. A run fails on any failed step, console error, failed request, unexpected HTTP status >= 400, serious axe
finding or sideways scrolling. Some suites start extra fakes on the next ports (up to `<port>+9`): give a full run a
block of ten free ports. Screenshots go to `reports/atrium-<suite>/` unless `ATRIUM_SHOTS` points elsewhere.

## Project layout

```
atrium/
  build.gradle.kts, gradle/libs.versions.toml   dependencies (Kotlin libraries, npm packages through npm(...))
  kotlin-js-store/yarn.lock                     the locked npm tree
  webpack.config.d/, karma.config.d/            webpack (public path, fonts, dev proxy) and Karma additions
  src/jsMain/kotlin/atrium/
    Main.kt                                     entry point
    app/                                        shell, router, registry of features, palette, settings/admin frames
    core/                                       API client and models, session, config, socket, streaming, UI kit, i18n
    features/<pkg>/                             one package per feature (chat thread, composer, notes, admin ...)
  src/jsMain/resources/                         index.html, css/ (tokens, kit, shell), features/<name>.css, licences/
  src/jsTest/kotlin/                            unit tests, same packages
  e2e/                                          lib.mjs + one folder of *.mjs per feature, journeys/
  scripts/                                      backend.sh, e2e.sh, check.sh, licences.mjs, release.sh
  design/                                       the visual source of truth (mockup, screenshots)
  docs/                                         this guide, USER-GUIDE.md, ADMIN.md
```

## Add a feature

1. **Package.** Create `src/jsMain/kotlin/atrium/features/<pkg>/` with an `object <Name>Feature : Feature` (see
   `app/Feature.kt`): its `routes`, `sidebarEntries`, `settingsTabs` / `adminTabs`, `commands` (command palette),
   `shortcuts`, `topBarItems`, `composerExtensions`, and `onSessionStart` / `onSessionEnd` hooks.
2. **Register it** once in `app/Registry.kt`. A unit test fails if two features claim the same path or shortcut.
3. **API.** Put the module's endpoints in `<Name>Api.kt` in the package, with `@Serializable` models shaped from
   `contract/endpoints.json` and the recorded responses in `contract/fixtures/<module>/`. Use the one client
   (`Api.get/post/delete`); errors arrive as `ApiError` with a display-ready `detail`.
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
lock (`./gradlew kotlinUpgradeYarnLock`), regenerate the licence notices (below) and check the size budget.

## Licence notices

`src/jsMain/resources/licences/third-party.txt` (served at `/licences/third-party.txt`, linked from the licences
page) is generated, and checked into the repository:

```sh
cd atrium && ./gradlew jsBrowserDistribution && node scripts/licences.mjs
```

It lists exactly what the bundle contains: the npm packages found in the production source maps (with their licence
files), the Kotlin libraries of the resolved `jsRuntimeClasspath` with the licences their POMs declare
(`scripts/licences.init.gradle.kts`, an init script, so the build file stays untouched), the JetBrains Mono OFL, and
the licence comments webpack kept in the bundle. The summary on the `/licences` page itself is
`app/pages/LicencesPage.kt`. `release.sh` refuses to package when the file is out of date.

## Release

```sh
atrium/scripts/release.sh                  # build, checks, size budget, tarball
atrium/scripts/release.sh --check          # with ./gradlew build (ktlint and unit tests) instead of the bundle only
atrium/scripts/release.sh --smoke 21200    # then serve the unpacked tarball with backend.sh and check it loads
```

Output in `atrium/build/release/`:

| File | Contents |
|---|---|
| `atrium-<version>-<commit>.tar.gz` | `site/` (the static files, for `FRONTEND_BUILD_DIR`), `licences/` (third-party notices; the server's notices under `server/`), `security-headers.env`, `INSTALL.txt`, `BUILD-INFO.txt` |
| `atrium-<version>-<commit>-sourcemaps.tar.gz` | the `*.map` files in the same layout; unpack over the release for debugging |
| `atrium-<version>-<commit>.sha256` | checksums of both |

The version is `version` in `build.gradle.kts` (`VERSION=` overrides it); `-dirty` is added when `atrium/` has
uncommitted changes. Archives are deterministic (sorted entries, fixed owner, the commit's time, `gzip -n`); the
Kotlin/JS compiler itself is not fully byte-reproducible, so two builds of one commit can differ in a few bytes.

**Size budget** (gzip as served; each can be overridden with the variable):

| What | Budget | Variable |
|---|---|---|
| `atrium.js`, the only script on first load | 1 MiB | `BUDGET_INITIAL_JS` |
| the stylesheets `index.html` links | 96 KiB | `BUDGET_INITIAL_CSS` |
| any one lazy chunk (highlight.js, KaTeX, CodeMirror, Yjs ...) | 256 KiB | `BUDGET_CHUNK` |
| `site/` uncompressed, without source maps | 8 MiB | `BUDGET_SITE` |

The server image with Atrium is built by `kotlin/packaging/Dockerfile` (default `FRONTEND=atrium`), and the Linux
server bundles of `kotlin/packaging/release.sh` include Atrium too; see [`ADMIN.md`](ADMIN.md#install) and
[`kotlin/packaging/README.md`](../../kotlin/packaging/README.md).

## Rules worth knowing

- **Clean room.** Atrium is written from the API contract (`contract/`), the server source and our own design.
  Don't read, copy or search for the original project's frontend code, text, icons or styles. `scripts/check.sh`
  fails if the origin project's name appears anywhere in `atrium/` except the licences page data.
- **Security baseline.** The CSP in `index.html` and in `scripts/security-headers.env` must stay identical
  (`check.sh` compares them). Images from other hosts in messages are click-to-load; links open with `noopener`.
- **Kotlin/JS traps** that compile fine and fail at run time: `Regex` is compiled with the `u` flag (escape every
  `]`); stdlib extensions such as `.let` on a `dynamic` value become JS method calls; Yjs client ids are unsigned
  32-bit (keep them as `Double`). Cover regexes and such code with a unit test.

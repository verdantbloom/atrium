# Atrium conventions (for feature tasks)

Atrium is the Kotlin/JS (React) frontend for the Kotlin backend. Twenty feature tasks build it in parallel, each in
its own package. This file is the contract that keeps them from colliding. Read it before you start; read
[RUNNING.md](RUNNING.md) for building, running and testing.

## 1. What you own, what you don't touch

A feature task named `<name>` (e.g. `notes`, `admin-users-groups`) owns exactly:

| Path | What |
|---|---|
| `src/jsMain/kotlin/atrium/features/<pkg>/` | your Kotlin code. `<pkg>` is the name without dashes: `notes`, `adminusersgroups`, `chatthread`, ... The foundation created `<Name>Feature.kt` there as a stub; replace its body, add files next to it. |
| `src/jsMain/resources/features/<name>.css` | your styles (already linked from `index.html`) |
| `src/jsTest/kotlin/atrium/features/<pkg>/` | your unit tests |
| `e2e/<name>/` | your end-to-end tests (`*.mjs`) |
| `reports/atrium-<name>/`, `reports/atrium-<name>.md` | screenshots and your report |

Do **not** edit (they are shared; every edit there is a merge conflict with nineteen other branches):

- `app/Registry.kt` (every feature is already registered), `app/Builtins.kt`, `app/Feature.kt`
- `index.html`, `css/*.css` (tokens, base, kit, shell, seams, pages)
- `build.gradle.kts`, `gradle/libs.versions.toml`, `kotlin-js-store/yarn.lock`, `e2e/package.json`, `e2e/lib.mjs`
- anything under `core/` and `app/`, and other features' packages

If you really need a shared change (a missing kit component, a core model several features need, a bug in the shell),
make the **smallest** edit, keep it backwards compatible, and list it under "Shared-file edits" in your report. If
it is only for you, put it in your package instead (a feature-local component, an `external` declaration, an API
model): that is always allowed.

Every dependency the plan needs is already declared and bundled (see §8). Don't add npm or Gradle dependencies.

## 2. Package layout

```
src/jsMain/kotlin/atrium/
  Main.kt                 entry point: fonts, Boot.start(), render App
  app/                    the shell (foundation)
    Feature.kt            the Feature interface and its building blocks (RouteDef, SidebarEntry, SettingsTab, ...)
    Registry.kt           the list of features; derives routes, sidebar, tabs, commands, shortcuts
    Seams.kt              which implementation of each seam is in use
    App.kt Boot.kt        startup, session lifecycle, routing decision (decideScreen), access rules
    Shell.kt              sidebar frame, top bar, status bar
    ChatLayout.kt         the chat page layout (centred composer when empty, docked under a thread)
    Palette.kt            command palette (Ctrl+/) and the shortcuts dialog
    Shortcuts.kt RouteMatch.kt UiState.kt ErrorBoundary.kt Builtins.kt
    chat/BasicModelPicker.kt  the fallback model menu (when no feature provides `modelPicker`)
    pages/                settings/admin frames, workspace index, dev kit, licences, 404, boot/pending screens
  core/                   shared services (foundation)
    api/                  HTTP client (Api), models, endpoint objects (AuthApi, ChatsApi, ...), Json helpers
    auth/Session.kt       session store: user, token, sign in/out, 401 handling
    config/Config.kt      /api/config (Config) and the model list (Models)
    socket/Socket.kt      the one socket.io connection; typed `events`
    streaming/            chat event reducers (MessageEvents, OutputItems), SSE parsing, CompletionRequest
    chat/MessageTree.kt   message-tree helpers, newId()
    seams/                the seam contracts + default implementations (§5)
    state/Store.kt        Store<T>, useStore, AppScope
    nav/Nav.kt            location store, Nav.go, Link
    ui/                   the component kit and icons (§6)
    i18n/ format/ js/     t(), Format.*, external declarations (fetch, socket.io, markdown-it, DOMPurify, lazy libs)
  features/<pkg>/         one package per feature
```

## 3. Registering what your feature adds

Everything goes through your `Feature` object (see `app/Feature.kt` for every field and its KDoc). The registry
reads it; you never touch a shared list.

```kotlin
object NotesFeature : Feature {
    override val id = "notes"

    override val routes =
        listOf(
            RouteDef("/notes", "Notes", NotesListPage),
            RouteDef("/notes/:id", "Note", NoteEditorPage, inPalette = false),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("notes", "Notes", IconName.Note, "/notes", SidebarSection.Main, order = 20))

    override val commands = listOf(Command("notes.new", "New note", { Nav.go("/notes/new") }, IconName.Plus))

    override fun onSessionStart(user: SessionUser) { /* subscribe to socket events, warm caches */ }
}
```

- **Routes**: `RouteDef(path, title, component, access, layout, topBar, fill, inPalette)`. Paths use `:param` and an
  optional last `*` segment; literal segments win over params (`/workspace/models/new` beats `/workspace/models/:id`).
  The component is an `FC<RouteProps>` and gets `props.params["id"]` and `props.location`.
  `access`: `User` (default), `Admin`, `Guest` (signed-out only, e.g. `/auth`), `Public`. `layout = Layout.Bare` for
  full-screen pages. `fill = true` when the page manages its own scrolling (the chat). `topBar` replaces the page
  title in the top bar (the chat's model picker). The foundation's route ids are taken: `/`, `/c/:id` (chat-thread),
  `/auth`, `/s/:id` (share), `/settings[/:tab]`, `/admin[/:tab]`, `/workspace`, `/dev/kit`, `/licences`.
- **Sidebar entries**: `SidebarSection.Main` (top of the Chats tab), `Workspace` ("Build" group of the Workspace
  tab), `Admin` (admins only). Use `order` to place yourself; the foundation's stubs use 0–40.
- **Settings and admin tabs**: `SettingsTab(id, label, icon, component)` appears at `/settings/<id>`;
  `AdminTab(...)` at `/admin/<id>` (admins only). The frame (tab list, URL, focus) is the shell's.
- **Commands** (command palette), **shortcuts** (`Shortcut(id, "Mod+Shift+K", label) { ... }`; `Mod` = Ctrl/⌘;
  combos with Mod or Alt also fire while typing), **top bar items** (`TopBarItem(id, component, showOn = { it.path.startsWith("/c/") })`),
  **composer extensions** (§5). A unit test fails if two shortcuts share a combination or two routes share a path.
- **Session hooks**: `onSessionStart(user)` runs after sign-in once config, models and the socket are ready;
  `onSessionEnd()` after sign-out.

The current owners of the built-in sidebar entries, tabs and routes are the stubs in `features/*/`; look at them to
see what the foundation pre-registered for you.

## 4. API calls and models

The one HTTP client is `atrium.core.api.Api` (same origin, Bearer token, JSON). Typed calls:

```kotlin
val notes: List<NoteItem> = Api.get("/api/v1/notes/", query = mapOf("page" to 1))
val note: Note = Api.post("/api/v1/notes/create", NoteForm(title = "x"))      // body: a @Serializable or a JsonObject
val ok: Boolean = Api.delete("/api/v1/notes/$id/delete")
val raw: JsonElement = Api.json("GET", "/api/v1/whatever")                    // untyped
```

- Errors throw `ApiError(status, detail, body)`; `detail` is display-ready (the server's `{"detail": ...}`, including
  validation lists). Show it (`toastError(e)` or a `Notice`). `status == 0` means the server was unreachable.
- A 401 makes the session store re-check the token and sign out only if it is really invalid (the server also answers
  401 for "not found" on some routes).
- `Api.post(path)` without a body, `Api.post(path, body)` with one. A `Map` body: build a `JsonObject`
  (`jsonObject("a" to 1, "b" to null)` keeps explicit nulls).
- **Models**: `@Serializable data class` with `@SerialName("snake_case")`, every field defaulted (`= null`,
  `= emptyList()`), decoded with `ApiJson` (unknown keys ignored, missing nullable fields = null; `null` properties are
  *left out* when encoding, so build a `JsonObject` when the server needs an explicit `null`). Keep free-form parts
  (`meta`, `params`, `data`, settings) as `JsonObject` and read them with the helpers in `core/api/Json.kt`
  (`.obj`, `.str`, `.bool`, `path("a", "b")`).
- **Where**: core already has the cross-cutting models and endpoint objects (`AuthApi`, `ConfigApi`, `UsersApi`,
  `ModelsApi`, `ChatsApi`, `FoldersApi`, `FilesApi`, `TasksApi`, `CompletionsApi`). Endpoints of your own module go in
  your package as `<Name>Api.kt` (an `object NotesApi { suspend fun list() = Api.get<...>(...) }`) with their models.
- **Shape them from the contract**: `contract/endpoints.json` (method, path, request/response model,
  `frontend_used`) and the recorded responses in `contract/fixtures/<module>/*.json` (`req` / `expect.json` per step).
  Add a unit test that decodes a fixture response into your model.

## 5. Seams (the parallel chat tasks)

The chat is split across four tasks that run at the same time. Each seam has a contract in `core/seams/` and a
working default, so every task can build and test alone. A feature provides its implementation through its
`Feature` object; everyone else reaches it through `atrium.app.Seams`, never through another feature's package.

| Seam | Contract | Default | Implemented by | Used via |
|---|---|---|---|---|
| Message body renderer | `MessageRenderer = FC<MessageRenderProps>` (`message`, `streaming`, `chatId`) | `DefaultMessageRenderer` (plain text, status, error) | `message-render`: `override val messageRenderer` | `Seams.messageRenderer { message = m; ... }` |
| Composer | `ComposerComponent = FC<ComposerProps>` (`controller`, `onSend`, `onStop`, `streaming`, `placement`, `extensions`) | `DefaultComposer` (textarea + send/stop + extension slots) | `composer`: `override val composer` | `Seams.composer { ... }` |
| Composer extensions | `ComposerExtension(id, slot, component)`; slots `Leading`, `Trailing`, `Above`, `Below` (chips under the centred composer); components get the `ComposerController` | none | knowledge picker, voice, image toggle, tools: `override val composerExtensions` | the composer renders `props.extensions` |
| Chat store | `ChatStore` (state: `Store<ChatState>`; `open`, `send`, `stop`, `regenerate`, `editAndResend`, `switchBranch`, `selectModels`, `setTemporary`) | `DefaultChatStore` (in-memory tree, socket-mode completions, events matched by message id) | `chat-thread`: `override val chatStore = { MyStore() }` | `Seams.chatStore` (one instance) |
| Sidebar content | `SidebarSlots.chatsPanel` | `DefaultSidebarSlots` (60 recent chats) | `sidebar`: `override val sidebarSlots` | the shell |

- `ComposerController` holds the draft (`text`, `files`, `options`: feature flags, tool ids, knowledge, extra body
  fields). Extensions call `controller.toggleFeature("image_generation")`, `controller.append(transcript)`,
  `controller.addFile(...)`, `controller.updateOptions { ... }`. `onSend` receives a `ComposerSubmission`.
- `ChatListSignal.bump()` tells the sidebar to reload its lists (after creating, renaming, moving or deleting chats).
- The chat page (routes `/` and `/c/:id`) is `chat-thread`'s `ChatPage`; the temporary-chat switch in its top bar is
  chat-thread's too (temporary state lives in the URL, `/?temporary=1`).
- Streaming: `core/streaming` already reduces every socket event type of `contract/socket.md` onto a `ChatMessage`
  (`MessageEvents.apply`, `MessageEvents.isTerminal`, `OutputItems.text/reasoning/ofType`), parses SSE
  (`SseParser`, `readSse`, `applyCompletionChunk`) and builds the completion body (`CompletionRequest`). Reuse them;
  don't write a second reducer.

## 6. UI kit, styling and the look

- **Design source**: `atrium/design/` (mockup + screenshots). Dark only; palette in `css/tokens.css` (copied from the
  mockup); JetBrains Mono everywhere (bundled, weights 300–700).
- **Use the kit** (`atrium.core.ui`): `Button` (variants Primary/Secondary/Ghost/Danger, sizes), `IconButton` (label
  is required: it is the accessible name and the tooltip), `TextField`, `TextArea`, `SelectField`, `Toggle`, `Chip`,
  `Tag`, `Tabs`, `Menu`/`MenuButton`/`Popover`, `Modal` (also `sheet = true`), `ConfirmDialog`, `Tooltip`,
  `toast(...)`/`toastError(e)`, `Spinner`, `Skeleton`, `Delayed`, `EmptyState`, `Notice`, `ListRow`, `Avatar`, `Kbd`,
  `SafeHtml`, `Icon` (`IconName.*`, our own line icons). `/dev/kit` shows all of them; open it.
- **Your CSS** goes in `resources/features/<name>.css` only, classes prefixed `<name>-` (`notes-editor`,
  `admin-users-groups-table`). Use the tokens (`var(--line)`, `var(--accent)`, `var(--sp-3)`), never raw colours.
  Text colours: `--ink`, `--ink-2`, `--muted` (`--faint` is below text contrast: borders and decoration only).
  Page scaffolding: `ui-page`, `ui-page-head`, `ui-page-title`, `ui-page-sub`, `ui-card`, `ui-section-label`.
- **No sideways scrolling** from 320 to 1440 px: give flex/grid children `min-width: 0`, let long text wrap
  (`overflow-wrap: anywhere`) or truncate (`truncate` class), and scroll wide things (tables, code) inside their own
  `overflow-x: auto` box. Phones are ≤ 760 px (the sidebar becomes a drawer).
- **Shared helpers** (use these instead of a feature-local copy): `PeopleApi` + `Person`/`GroupSummary` (user search,
  `users/{id}/info`, shareable groups) in `core/api/People.kt`; `Clipboard.copy` and `Downloads.text/blob` in
  `core/js/BrowserIo.kt`; `LoadFailed` (error + "Try again") and `EmptyState { heading = 1 }` in the kit;
  `useSyncEffect` (`core/state`) for effects whose cleanup must run at once; `Shortcuts.label("Mod+Enter")` for key
  hints (⌘ on macOS); colour tokens `--card`, `--row-hover`, `--bubble`, `--scrim`, `--*-line`, `--shadow-raise`.
- **Headings**: the top bar's title is a label, not a heading; every page renders its own `h1`.
- **Accessibility**: every control has a visible label or an accessible name; keyboard works everywhere (the kit's
  menus, tabs and dialogs already do arrow keys, Escape, focus trap and focus return); visible focus comes from the
  base styles, don't remove outlines. The e2e axe check must show no serious or critical violations.
- **Sanitise** every HTML string you render: `SafeHtml { html = ... }` or `sanitizeHtml(...)` (DOMPurify).
- **Product name**: the UI says "Atrium". Never show the server's `config.name` (or `/manifest.json`), and never
  name the server's origin project anywhere in `atrium/` (only the licences page data does; `scripts/check.sh`
  greps for it).
- Text: `t("notes.empty", "No notes yet")` (key prefixed with your feature name, English inline). Dates and sizes:
  `Format.age`, `Format.dayBucket`, `Format.dateTime`, `Format.bytes`, `Format.count`.

## 7. State patterns

- **Server data a page needs**: load it in the component with `useEffect(deps) { try { set(Api...) } catch (e:
  ApiError) { ... } }` (the effect's coroutine is cancelled on unmount); show `Skeleton`/`Spinner` while loading and
  an `EmptyState` when empty.
- **State shared across components or that outlives a page**: a `Store<T>` object in your package
  (`object NotesStore : Store<NotesState>(NotesState())`), read with `useStore(NotesStore)` or
  `useStoreSelect(store) { it.part }`, changed with `set`/`update` (immutable data classes). Long-running work:
  `AppScope.launch { }`.
- **Global stores you can read**: `Session` (user, sign out), `Config` (`/api/config`), `Models`, `Socket` (status,
  `onEvent`, `on`, `emit`), `Nav` (location; `Nav.go(path)`, `Link`), `ShellState` (sidebar, palette), `ChatListSignal`.
- **Socket events**: `Socket.onEvent { call -> if (call.type == "chat:title") ... }` for `events`;
  `Socket.on("events:channel") { json -> }` for other names; `call.reply(json)` answers RPC events. Subscribe in a
  component effect (unsubscribe in `finally`) or in `onSessionStart`.
- Heavy libraries load lazily: `Lazy.highlight()`, `Lazy.katex()` (also loads its CSS), `Lazy.yjs()`,
  `Lazy.codeMirror()` (CodeMirror 6 + y-codemirror.next + awareness, as module namespaces). Eager: markdown-it,
  DOMPurify, socket.io-client.

## 8. Libraries already bundled (don't add more)

kotlin-wrappers BOM 2026.10.0 (`kotlin-react`, `kotlin-react-dom`, `kotlin-browser`, `kotlin-web`, `kotlin-js`),
kotlinx-coroutines 1.11, kotlinx-serialization-json 1.11; npm: `socket.io-client`, `markdown-it`, `dompurify`,
`highlight.js`, `katex`, `yjs`, `y-protocols`, `y-codemirror.next`, `codemirror` + `@codemirror/{state,view,commands,
language,lang-markdown}`, `@fontsource/jetbrains-mono`. `/dev/kit` loads each of them (the foundation e2e checks it).

There is **no** `kotlin-react-router` in the current wrappers BOM; Atrium has its own small router (`RouteMatch`,
`Registry.resolve`, `Nav`). Externals live in `core/js/`; feature-specific `external` declarations go in your package.

## 9. Testing

- **Unit tests** (`src/jsTest/kotlin/atrium/features/<pkg>/`, `kotlin.test`, run in Chrome headless by `./gradlew
  jsTest`): test state, parsing, formatting, reducers, model decoding (paste fixture JSON). Tests may return a
  `Promise` (`GlobalScope.promise { ... }`) for suspend code; see `core/ApiClientTest.kt` for a fake `fetch`.
- **E2E** (`e2e/<name>/*.mjs`, run by `scripts/e2e.sh <port> <name> 3`): use `e2e/lib.mjs`:
  `launch(base, { tag, out })`, `s.step(name, fn)`, `signIn(s)` (seeded admin `admin@atrium.test` /
  `atrium-admin`), `signOut(s)`, `shots(s, dir, name)` (1440×900 and 390×844), `axe(s, label)`,
  `noSidewaysScroll(s, label)`, `apiToken(base)` + `api(base, token, method, path, body)` to seed data,
  `s.expectHttp(status, /path/)` for errors you cause on purpose, `finish(s, err)`. Any console error, page error,
  failed request or unexpected HTTP ≥ 400 fails the run. `e2e/foundation/foundation.mjs` is the worked example.
- Select elements by `data-testid` (`testId = "notes-new"` on kit components), ids, roles or labels; never by
  layout classes of other features.
- The backend is the prebuilt one; each run starts from a fresh database with only the seeded admin and the mock
  models `mock`, `mock-reasoner`, `mock-tools` (plus `arena-model`). Create everything else through the API.

## 10. Commit and report

Commit on your branch as `atrium(<name>): <summary>`. Write `reports/atrium-<name>.md` (the template is in the task
prompt) with screenshot paths, unit/e2e counts, and any shared-file or backend edits.

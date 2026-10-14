# Atrium conventions (for feature tasks)

Atrium is the Kotlin/JS (React) frontend of **atrium-server**. It talks only to **Atrium API v1** (the server repo's
`spec/`: `openapi.yaml`, `realtime.md`, `streaming.md`, `features/*.md`). Feature tasks build and port it in
parallel, each in its own package. This file is the contract that keeps them from colliding. Read it before you
start; read [RUNNING.md](RUNNING.md) for building, running and testing.

**Where we are.** The core (`atrium.core.server`, `.session`, `.realtime`, `.runs`, `.conversation`) and the shell
(`atrium.app`) run on Atrium API v1. The old client (`atrium.core.api`, `.auth`, `.config`, `.settings`, `.socket`,
`.streaming`, `.chat`, `.seams` models) is still in the tree so features that have not moved yet compile; it does not
work against atrium-server, and the shell does not mount features that use it (§3, `usesServerApi`). Each feature
task moves its feature onto the new core and sets `usesServerApi = true`; the integration task deletes the old client.
The packages `channels`, `calendar`, `automations`, `notifications`, `telemetry` and `evaluations` are registered
stubs (an empty `<Name>Feature`, an empty CSS file, an `e2e/<name>/` with only a README) that their feature tasks fill
in; §3.1 says which hook each kind of UI uses.

## 1. What you own, what you don't touch

A feature task named `<name>` (e.g. `notes`, `admin-users-groups`) owns exactly:

| Path | What |
|---|---|
| `src/jsMain/kotlin/atrium/features/<pkg>/` | your Kotlin code. `<pkg>` is the name without dashes: `notes`, `adminusersgroups`, `chatthread`, ... Your `<Name>Feature.kt` is there; edit it and add files next to it. |
| `src/jsMain/resources/features/<name>.css` | your styles (already linked from `index.html`) |
| `src/jsTest/kotlin/atrium/features/<pkg>/` | your unit tests |
| `e2e/<name>/` | your end-to-end tests (`*.mjs`, optional `<file>.env`) |
| `reports/<task>/`, `reports/<task>.md`, `reports/backend-gaps/<task>.md` | screenshots, your report, server gaps you found |

Do **not** edit (they are shared; every edit there is a merge conflict with the other tasks):

- anything under `core/` and `app/` (`Registry.kt` already registers every feature; `Feature.kt` has every hook)
- `index.html`, `css/*.css` (tokens, base, kit, shell, seams, pages)
- `build.gradle.kts`, `gradle/libs.versions.toml`, `kotlin-js-store/yarn.lock`, `e2e/package*.json`, `e2e/lib.mjs`,
  `scripts/`
- the generated client (`core/server/generated/`): it is regenerated from the spec, never edited (§4.1)
- other features' packages

If you really need a shared change (a missing kit component, a core helper several features need, a bug in the
shell), make the **smallest** edit, keep it backwards compatible, and list it under "Shared-file edits" in your report.
If it is only for you, put it in your package instead (a feature-local component or helper): always allowed.

Every dependency is already declared and bundled (§11). Don't add npm or Gradle dependencies.

## 2. Package layout

```
src/jsMain/kotlin/atrium/
  Main.kt                 entry point: fonts, Boot.start(), render App
  app/                    the shell (core task)
    Feature.kt            the Feature interface and its building blocks (RouteDef, SidebarEntry, SettingsTab, ...)
    Registry.kt           every feature; `active` = those on API v1; derives routes, sidebar, tabs, commands, shortcuts
    Seams.kt              which implementation of each seam is in use
    App.kt Boot.kt        startup, session lifecycle, routing decision (decideScreen) and route guards
    Shell.kt Banners.kt   sidebar frame, top bar, banners, user menu, status bar (realtime state)
    ChatLayout.kt         the chat page layout (centred composer when empty, docked under a thread)
    Palette.kt            command palette (Ctrl+/) and the shortcuts dialog
    Legacy.kt             `Me.toLegacyUser()` for the legacy members of Feature
    pages/                settings/admin frames, workspace index, dev kit, licences, 404, boot/pending screens,
                          and the stand-ins: SignInPage (/auth) and ChatPage (/ and /c/:id)
  core/                   shared services (core task)
    server/               Atrium API v1: Http, ApiProblem, paging, ids, SSE parsing, and generated/ (models + ops)
    session/              Auth (instance, sign-in methods, /me, can()), MySettings (/me/settings), ModelCatalog
    realtime/             Realtime (the one WebSocket), Events.kt (the typed event catalogue)
    runs/                 RunReducer (events → RunView), RunStream / Runs (SSE runs: send, resume, attach, stop, inputs)
    conversation/         the chat seams on API v1: ConversationStore, Draft/DraftController, MessageView, ComposerView
    state/ nav/ ui/ i18n/ format/ js/   Store/useStore/AppScope, Nav/Link, the component kit, t(), Format, externals
    api/ auth/ config/ settings/ socket/ streaming/ chat/ seams/   LEGACY (old client and old seams; see the top)
  features/<pkg>/         one package per feature
```

## 3. Registering what your feature adds

Everything goes through your `Feature` object (`app/Feature.kt` documents every member). The registry reads it.

```kotlin
object NotesFeature : Feature {
    override val id = "notes"
    override val usesServerApi = true   // set it once the feature calls only the new core

    override val routes =
        listOf(
            RouteDef("/notes", "Notes", NotesListPage, feature = "notes", permission = "features.notes"),
            RouteDef("/notes/:id", "Note", NoteEditorPage, inPalette = false, feature = "notes"),
        )

    override val sidebarEntries =
        listOf(SidebarEntry("notes", "Notes", IconName.Note, "/notes", SidebarSection.Main, order = 20, feature = "notes"))

    override fun onSignedIn(me: Me) { /* warm caches, Realtime.on(...) */ }
    override fun onSignedOut() { /* drop caches */ }
}
```

- **`usesServerApi`**: false (the default) means the shell does not mount the feature at all: none of its routes,
  entries, tabs, commands, shortcuts, seams or hooks are used. Set it to `true` in the commit that moves your feature
  onto the new core. Until a feature serves them, the shell's stand-ins answer `/auth` (plain sign-in), `/` and
  `/c/:id` (plain chat on the conversation seams).
- **Routes**: `RouteDef(path, title, component, access, layout, topBar, fill, inPalette, feature, permission)`. Paths use
  `:param` and an optional last `*`; literal segments win over params. `access`: `User` (default), `Admin`, `Guest`
  (signed-out only), `Public`. **Guards**: `feature = "notes"` makes the route 404 while the instance feature is off
  (`Me.features`); `permission = "workspace.models"` shows "Not allowed" without that permission key. The route ids
  `/`, `/c/:id`, `/auth` belong to chat-thread and auth-screens; `/settings[/:tab]`, `/admin[/:tab]`, `/workspace`,
  `/dev/kit`, `/licences` to the shell.
- **Sidebar entries, settings tabs, commands**: `feature`, `permission` and `show: (Me) -> Boolean` decide visibility.
  Admin tabs: `feature`. The old `visible: (SessionUser) -> Boolean` still works (a legacy user record is built from
  `Me`) but don't use it in new code.
- **Hooks**: `onSignedIn(me)` runs after sign-in once `/me`, `/me/settings` and the model catalogue are loaded and the
  realtime connection is opening (not for pending accounts); `onSignedOut()` after sign-out. (`onSessionStart`,
  `onSessionEnd` are the legacy forms.)
- **Shortcuts, top bar items**: as before. A unit test fails if two shortcuts share a combination or two routes a path,
  across every feature (active or not).
- `shellBanner` is legacy and not rendered: the shell draws the banners (`GET /banners`, `banners.changed`).

### 3.1 Where each kind of UI goes

Every hook below is a member of `Feature` with an empty default; the shell renders it. Pick the hook, don't edit the
shell.

| You add | Hook | Notes |
|---|---|---|
| A page (calendar, automations, a channel) | `routes` | `feature`/`permission` guards; one route per path across all features |
| A row in the sidebar's Chats tab (Calendar, Automations) | `sidebarEntries`, `SidebarSection.Main` | `order`: New chat 0, Notes 20, Images 30; pick a free number |
| A row in the Workspace tab (Build or Admin group) | `sidebarEntries`, `SidebarSection.Workspace` / `.Admin` | also listed on `/workspace` |
| A live count on a sidebar row | `SidebarEntry.badge: FC<Props>?` | rendered at the end of the row, hidden in the collapsed rail |
| A sidebar tab of your own with its panel (Channels) | `sidebarTabs: List<SidebarTab>` | after Chats and Workspace; see below |
| A button in the top bar (the notifications bell) | `topBarItems` | `showOn(location)` (default everywhere), `order`; keep it one `IconButton` wide, phones too |
| A user settings tab (notification preferences, my usage) | `settingsTabs` | `/settings/<id>`; `feature = "my_usage"` hides it while the instance feature is off |
| An admin tab (usage dashboards, ratings, leaderboard) | `adminTabs` | `/admin/<id>`; sub-paths `/admin/<id>/<rest>` open the same tab (below) |
| A button on finished replies (rating, arena reveal) | `replyActions` | §8; also in multi-model (compare and arena) columns |
| Background work, realtime subscriptions (unread counts) | `onSignedIn(me)` / `onSignedOut()` | keep counts in a `Store` your badge components read |
| Palette actions, global keys | `commands`, `shortcuts` | |

- **Sidebar tabs** (`SidebarTab(id, label, component, order, badge, feature, permission, show)`): the shell adds the
  tab after Chats and Workspace and renders `component` (`SidebarTabProps`: `user`, `location`) inside the scrolling
  panel with the tabpanel role. Fill it like the Workspace tab: `ui-section-label` headings and lists of `ListRow`s
  (pass a count to `ListRow` as a child: `span.ui-badge`). Ids `chats` and `workspace` belong to the shell; the unit
  test fails on duplicate ids. The collapsed rail shows only Chats.
- **Badges** (`SidebarTab.badge`, `SidebarEntry.badge`, kit `TabItem.badge`): a component without props that reads your
  own store (`useStore(UnreadCounts)`) and renders `span { className = cx("ui-badge"); +"3" }` plus a screen-reader
  text (`span.sr-only` " unread"), or nothing when the count is zero. It is part of the tab's or row's accessible name.
- **Admin sub-pages**: `/admin/:tab/*` is the admin frame's route, so `/admin/usage/users` shows your `usage` tab.
  Read the rest from the location (`useStore(Nav).path`) and link with `Link`/`Nav.go`. Register a route of your own
  only for a page that should not sit in the admin frame.

## 4. The API client (`atrium.core.server`)

### 4.1 Generated from the spec

`scripts/gen-api.mjs` generates `core/server/generated/` from `scripts/api/openapi.yaml`, the vendored copy of the
server's `spec/openapi.yaml` (`--update` copies it again; `--check` fails if anything is stale). **Never edit the
generated files**; if the spec changes, regenerate (core task / integration). One model per component schema, one
function per operation:

```kotlin
val page: ChatPage = Server.chats.listChats(limit = 50, pinned = true)          // GET /api/v1/chats
val chat: Chat = Server.chats.createChat(ChatCreate(models = listOf("mock")))    // POST, Idempotency-Key sent
val me: Me = Server.auth.getMe()
Server.chats.updateChat(chatId, ChatUpdate(title = "Q3"), clear = setOf("projectId"))   // merge patch
Server.prompts.updatePrompt(id, PromptUpdate(content = text), ifMatch = prompt.version)  // 412 version_mismatch
```

- `Server.<area>` is one object per spec tag (`auth`, `chats`, `runs`, `models`, `notes`, `knowledge`, `usersGroups`,
  `adminSettings`, ...); the function name is the `operationId`. KDoc shows the summary, method, path and permission.
- **Arguments**: path parameters first, then the body (`body: <Schema>`), then query parameters (all optional ones
  default to null and are left out; lists repeat: `tag=a&tag=b`), then headers: `idempotencyKey` (defaults to a new
  UUID; pass your own to make a retry safe), `ifMatch: Int?` (sent as `"<version>"`), `lastEventId`, `range`; then
  `opts: RequestOptions?` (an `AbortSignal`, extra headers, `quiet = true` to not end the session on a 401).
  Path segments are percent-encoded (`%2F` in model ids).
- **Bodies**: optional fields left at `null` are **not sent** (so the server keeps or defaults them); required nullable
  fields set to null are sent as `null`. To clear an optional field in a `PATCH`, name it in `clear`.
  Discriminators (`type`) are always sent.
- **Models**: field names are the spec's camelCase (Kotlin keywords get `Value`: `objectValue`). Required fields have no
  default; optional ones are `T? = null`. Enums are value classes over the string with constants and `entries`
  (`RunStatus.Completed`, `RunStatus("x")` for unknown values, `.value` for the string): an unknown value never breaks
  decoding. `oneOf` with a discriminator is a sealed interface plus an `…Unknown(raw)` variant (`RunEvent`,
  `MessagePart`, `Attachment`, `AutomationSchedule`, `ProjectKnowledgeItem`). Free-form objects are `JsonObject`;
  maps are `Map<String, T>` (`PermissionSet`, `Me.features`). Simple named types are typealiases (`Id`, `Timestamp`).
- **Answers**: a model; `Unit` for 204; `T?` when the operation may answer 204; `OkOrAccepted<A, B>` for "done (200) or
  a job (202)"; `BinaryResponse` (`blob()`, `text()`, `fileName`, `contentType`) for files and audio, plus a `…Url()`
  function for GET downloads (`Server.usersGroups.getUserAvatarUrl(id)`, for `<img src>`); `SseResponse` for event
  streams (operations that can also answer JSON get a second `…Stream` function); redirect-only operations (OAuth
  start) return the URL to open; `openRealtime()` opens the socket (use [Realtime], not this).
- **Uploads**: multipart operations take the `Blob`/`File` and its fields, and `onProgress: (Http.Progress) -> Unit`
  (`progress.fraction`), e.g. `Server.files.uploadFile(file, fileName = file.name, purpose = FilePurpose.ChatAttachment) { p -> }`.
- **Decoding** ignores unknown fields (README §4), reads a missing nullable field as null and keeps unknown enum
  values. A response that still can't be read throws `ApiProblem` code `client.unexpected_response` and logs the
  path: that is a backend gap (or a stale client), report it.

### 4.2 Errors: `ApiProblem`

Every failure is an `ApiProblem` (RFC 9457, README §10): `status`, `code` (branch on this), `title`, `detail`,
`requestId`, `errors` (field problems: `fieldError("title")`), extensions `permission`, `feature`, `limitBytes`,
`upstream`, `current` (412), and `retryAfterSeconds`. Show `problem.text` (detail, else title). `status == 0` /
`code == "network_error"`: the server was not reached. Constants: `ApiProblem.VALIDATION_FAILED`, `NOT_FOUND`,
`VERSION_MISMATCH`, `RATE_LIMITED`, ... Area codes are strings (`"chats.run_in_progress"`).

```kotlin
try { Server.notes.createNote(NoteCreate(title = t)) }
catch (e: ApiProblem) { if (e.code == ApiProblem.VALIDATION_FAILED) setError(e.fieldError("title")?.message) else toastError(e) }
```

A 401 on a signed-in page ends the session for you (the sign-in page shows why); don't handle it. 404 means "not
there or not yours" (README §9); 403 `permission_denied` names the missing key.

### 4.3 Lists and pagination

Cursor lists return a `…Page` that implements `CursorPage<T>` (`items`, `nextCursor`); small bounded lists implement
`ItemList<T>`. Helpers:

```kotlin
val all = Paging.all { cursor -> Server.prompts.listPrompts(cursor = cursor, limit = 200) }    // every page
val chats = Pager({ c -> Server.chats.listChats(cursor = c, limit = 50) }, key = { it.id })     // a "load more" Store
chats.reload(); chats.loadMore(); val st = useStore(chats)   // st.items, st.hasMore, st.loading, st.error
```

`q` needs 2–200 characters (shorter is a 400): don't search with one letter.

## 5. Session and rights (`atrium.core.session`)

- **`Auth`** (a `Store<AuthState>`): `status` (`Unknown`, `SignedOut`, `SignedIn`), `instance` (`GET /instance`:
  name, features, limits, realtime), `methods` (`GET /auth/methods`), `me` (`GET /me`), `notice` (why the session
  ended). `Auth.can("chat.share")` checks a permission key (admins have all); `Auth.feature("notes")` an instance
  feature flag (from `/me` when signed in); `Auth.isAdmin`, `Auth.isPending`. Actions: `signIn`, `signInWithLdap`,
  `signInWithTrustedHeader`, `signUp`, `setup`, `signOut(everywhere)`, `refreshMe()`, `updateMe(me)` (after
  `PATCH /me` or an avatar upload), `refreshMethods()`. Read it with `useStore(Auth)`.
- Sessions are cookies (`atrium_session`, HttpOnly): there is no token in the page. Images and downloads can use plain
  URLs (`…Url()`). The browser sends the `Origin` header the CSRF rule checks.
- The session ends by itself (sign-in page with a notice) on a 401, on `session.revoked` for this session, on the
  realtime close 4401 and on `account_deactivated`. A pending account sees `Seams.pendingScreen` (it polls `/me`
  every 15 s and listens to `user.changed`).
- **`MySettings`**: `/me/settings`, loaded after sign-in, refetched on `user.settings_changed`; change with
  `MySettings.patch(UserSettingsUpdate(sendWithEnter = false))`.
- **`ModelCatalog`**: the chat models (`GET /models`, every page), reloaded on `models.changed`; `byId`, `defaultIds()`.

## 6. Realtime (`atrium.core.realtime`)

One WebSocket (`/api/v1/realtime`, subprotocol `atrium.v1`, cookie auth) opened by the shell after sign-in. The
server subscribes `user:<me>`, `instance` (and `admin` for admins) by itself.

```kotlin
val off = Realtime.on(RealtimeEvents.ChatUpdated) { data, frame -> if (data.chatId == id) reload() }   // typed
val off2 = Realtime.subscribe("note:$noteId") { e -> when (e.event) { "note.changed" -> ... } }       // a topic
val off3 = Realtime.runEvents(chatId) { runEvent -> ... }      // RunEvents relayed on chat:<id> (same seq as SSE)
Realtime.publish("channel:$id", "channel.typing", buildJsonObject { put("parentId", JsonNull) })
val off4 = Realtime.onReconnect { reload() }                   // events are not replayed: refetch what you show
val off5 = Realtime.onTopicEnded { (topic, reason) -> ... }     // unsubscribed (access_revoked, deleted) or refused
```

- Every function returns its unsubscribe function: call it in an effect's `finally` (or `onSignedOut`).
- `subscribe` is reference-counted and survives reconnects (sent again after `ready`). Refused topics come back
  through `onTopicEnded` with the error code (`not_found`, `forbidden`).
- `RealtimeEvents` has every event of `realtime.md` §6 with lenient payload classes (missing fields default);
  `frame.decode(MyPayload.serializer())` for anything else. Unknown events are ignored.
- Status (`Realtime.value.status`: `Connecting`, `Connected`, `Offline` after 3 failures) drives the status bar.
  Reconnect: 1 s doubling to 30 s with ±30 % jitter. Don't open your own sockets.

## 7. Replies: runs and their streams (`atrium.core.runs`)

```kotlin
val stream = Runs.send(chatId, SendMessageRequest(parentId = leafId, content = text, models = listOf("mock")))
val off = stream.subscribe { st -> st.view?.messages; st.phase /* Connecting, Streaming, Reconnecting, Done, Failed */ }
stream.stop()                                   // POST /runs/{id}/cancel
stream.confirm(request, approve = true)         // a tool_confirmation input request
Runs.attach(runId)                              // late join: snapshot (GET /runs/{id}) then resume after its lastEventId
Runs.regenerate(chatId, replyId); Runs.continueReply(chatId, replyId); Runs.temporary(TemporaryCompletionRequest(...))
```

- `RunStream` reads the SSE stream, applies events with `RunReducer` (streaming.md §3.3: parts by `partIndex`,
  `content` = text parts, `message.completed` and `run.snapshot` replace state, events not above `lastSeq` ignored,
  unknown types ignored) and, if the stream drops, reopens `GET /runs/{id}/events` with `Last-Event-ID`.
- `RunView`: `replies`/`messages` (the generated `Message`), `userMessage`, `status`, `pendingInputs`,
  `argumentDrafts` (raw tool-call arguments while they stream), `warnings`, `title`, `tags`, `lastSeq`.
- `Runs.browserCodeRunner` (set by the code feature) answers `browser_code` requests automatically.
- `RunReducer` is pure: use it for runs you follow over the realtime topic too.

## 8. The chat seams (`atrium.core.conversation`)

The chat is split across features. Each seam has a contract and a working default; a feature provides its
implementation through its `Feature` object; everyone reaches it through `atrium.app.Seams`.

| Seam | Contract | Default | Provided by | Used via |
|---|---|---|---|---|
| Conversation | `ConversationStore` (`state: Store<ConversationState>`; `open`, `send(Draft)`, `stop`, `regenerate`, `editAndResend`, `switchBranch`, `answer`, `selectModels`, `setTemporary`) | `DefaultConversationStore` (thread, runs, other-tab runs, temporary chats) | `chat-thread`: `conversationStore` | `Seams.conversationStore` |
| Message body | `MessageView = FC<MessageViewProps>` (`message: Message`, `streaming`, `chatId`, `argumentDrafts`) | `DefaultMessageView` (plain text, status, error) | `message-render`: `messageView` | `Seams.messageView { ... }` |
| Composer | `ComposerView = FC<ComposerViewProps>` (`controller: DraftController`, `onSend`, `onStop`, `streaming`, `placement`, `extensions`) | `DefaultComposerView` | `composer`: `composerView` | `Seams.composerView { ... }` |
| Composer extensions | `DraftExtension(id, slot, component)`; slots `Leading`, `Trailing`, `Above`, `Below` | none | attach, voice, knowledge, tools: `draftExtensions` | the composer renders `props.extensions` |
| Reply actions | `ReplyAction(id, component: FC<ReplyActionProps>)` (`message`, `chatId`: null in temporary chats) | none | read aloud, rating: `replyActions` | `Seams.replyActions` |
| Reply images | `ReplyImagesView` (`images: List<MessageImage>`, `message`) | null (plain `<img>`) | `images`: `replyImages` | `Seams.replyImages` |
| Sidebar content | `SidebarSlots.chatsPanel` | `DefaultSidebarSlots` (60 recent chats, live) | `sidebar`: `sidebarSlots` | the shell |
| Top bar model picker | `FC<RouteProps>` | `BasicModelPicker` | `composer`: `modelPicker` | `Seams.modelPicker` |
| Pending screen | `FC<Props>` | `PendingScreen` | `auth-screens`: `pendingScreen` | the router |

- `DraftController` holds the draft: `text`, `attachments` (`DraftAttachment`: an upload with progress, or a ready
  `Attachment`), `features` (`ChatFeatures`), `toolIds`. Extensions call `upload(file, name)`, `attach(attachment,
  name)`, `append(text)`, `setFeatures { it.copy(webSearch = true) }`, `setToolIds(...)`. `onSend` gets the `Draft`.
  A composer passes each extension `send` (send the draft as it is now; dictation's "send after dictation" uses it)
  and renders extensions inside its form, in their slot.
- Reply actions show on every finished reply, in single replies and in each column of a multi-model or arena answer.
  The message carries `rating` and `arena` (`revealed`, `actualModelId`); after a rating reveals an arena reply the
  server sends `chat.messages_changed` and the conversation reloads the message (its model label changes by itself).
- `ConversationSignals.bump()` tells chat lists to reload (they also follow `chat.*` realtime events).
- Composer placement and slot enums are `atrium.core.seams.ComposerPlacement` / `ComposerSlot` (model-free; they stay).
- The old seams (`chatStore`, `messageRenderer`, `composer`, `composerExtensions`, `messageActions`, `messageImages`)
  are legacy: the shell no longer renders them.

## 9. UI kit, styling and the look

- **Design source**: `design/` (mockup + screenshots). Dark only; palette in `css/tokens.css`; JetBrains Mono
  everywhere (bundled, weights 300–700).
- **Use the kit** (`atrium.core.ui`): `Button` (variants Primary/Secondary/Ghost/Danger, sizes), `IconButton` (label
  is required: it is the accessible name and the tooltip), `TextField`, `TextArea`, `SelectField`, `Toggle`, `Chip`,
  `Tag`, `Tabs`, `Menu`/`MenuButton`/`Popover`, `Modal` (also `sheet = true`), `ConfirmDialog`, `Tooltip`,
  `toast(...)`/`toastError(e)`, `Spinner`, `Skeleton`, `Delayed`, `EmptyState`, `Notice`, `ListRow`, `Avatar`, `Kbd`,
  `SafeHtml`, `Icon` (`IconName.*`). `/dev/kit` shows all of them.
- **Your CSS** goes in `resources/features/<name>.css` only, classes prefixed `<name>-`. Use the tokens
  (`var(--line)`, `var(--accent)`, `var(--sp-3)`), never raw colours. Text colours: `--ink`, `--ink-2`, `--muted`.
  Page scaffolding: `ui-page`, `ui-page-head`, `ui-page-title`, `ui-page-sub`, `ui-card`, `ui-section-label`.
- **No sideways scrolling** from 320 to 1440 px: `min-width: 0` on flex/grid children, wrap or truncate long text,
  scroll wide things inside their own `overflow-x: auto` box. Phones are ≤ 760 px (the sidebar becomes a drawer).
- **Shared helpers**: `Clipboard.copy`, `Downloads.text/blob` (`core/js/BrowserIo.kt`); `LoadFailed`, `EmptyState {
  heading = 1 }`; `useSyncEffect`; `Shortcuts.label("Mod+Enter")`; `Format.*`. (`PeopleApi` in `core/api` is
  legacy: use `Server.usersGroups.searchDirectory` and `listGroups`.)
- **Headings**: the top bar's title is a label; every page renders its own `h1`.
- **Accessibility**: every control has a visible label or an accessible name; keyboard works everywhere; visible focus
  from the base styles. The e2e axe check must show no serious or critical violations.
- **Sanitise** every HTML string you render: `SafeHtml { html = ... }` or `sanitizeHtml(...)` (DOMPurify).
- **Product name**: the UI says "Atrium" (`Auth.instance?.name` is the admin's instance name: show it where the spec
  says so). Never name the origin project of the old server anywhere (`scripts/check.sh` greps for it).
- Text: `t("notes.empty", "No notes yet")`. Dates come as RFC 3339 strings (`Timestamp`): `Format.epochSeconds(iso)`
  turns one into the epoch seconds `Format.age`, `Format.dayBucket`, `Format.dateTime` take.

## 10. State patterns

- **Server data a page needs**: load it in the component with `useEffect(deps) { try { set(Server...) } catch (e:
  ApiProblem) { ... } }`; the effect's coroutine is cancelled on unmount and the request aborted. Show
  `Skeleton`/`Spinner` while loading and an `EmptyState` when empty.
- **Shared or long-lived state**: a `Store<T>` object in your package, read with `useStore` / `useStoreSelect`,
  changed with `set`/`update` (immutable data classes). Long-running work: `AppScope.launch { }`.
- **Keep views fresh**: listen to the realtime events of what you show (§6) and refetch on `Realtime.onReconnect`.
  HTTP is the source of truth; events are hints.
- Heavy libraries load lazily: `Lazy.highlight()`, `Lazy.katex()`, `Lazy.yjs()`, `Lazy.codeMirror()`.

## 11. Libraries already bundled (don't add more)

kotlin-wrappers BOM 2026.10.0 (`kotlin-react`, `kotlin-react-dom`, `kotlin-browser`, `kotlin-web`, `kotlin-js`),
kotlinx-coroutines 1.11, kotlinx-serialization-json 1.11; npm: `markdown-it`, `dompurify`, `highlight.js`, `katex`,
`yjs`, `y-protocols`, `y-codemirror.next`, `codemirror` + `@codemirror/{state,view,commands,language,lang-markdown}`,
`@fontsource/jetbrains-mono`. (The old socket library is gone: the realtime client is the browser WebSocket.) There is no
router library: Atrium has its own (`RouteMatch`, `Registry.resolve`, `Nav`). Externals live in `core/js/`.

## 12. Testing

- **Unit tests** (`src/jsTest/kotlin/atrium/features/<pkg>/`, `kotlin.test`, Chrome headless via `./gradlew jsTest`):
  state, parsing, reducers, model decoding. Tests may return a `Promise` (`GlobalScope.promise { }`). Real server
  answers to decode are in `core/server/RecordedResponses.kt` and `core/runs/RecordedStreams.kt`
  (`scripts/capture-streams.mjs` records them; add your own fixtures in your package).
- **E2E** (`e2e/<name>/*.mjs`, run by `scripts/e2e.sh <port> <name> 3`; a run of every suite skips folders that have no
  tests yet, a suite you name must have some): use `e2e/lib.mjs`:
  `launch(base, { tag, out })`, `s.step(name, fn)`, `signIn(s, user?)` / `signOut(s)` (through `/auth`; the admin is
  `admin@atrium.test` / `atrium-admin`), `shots(s, dir, name)` (1440×900 and 390×844), `axe`, `noSidewaysScroll`,
  `retype`, `waitPath`, `s.newPage()` (a second tab), `s.frames` / `s.frame(pred)` (realtime frames),
  `s.expectHttp(status, /path/, method)` and `s.expectRealtimeError(code)` for errors you cause on purpose,
  `s.expectReconnects()`, `restartServer(base)`, `finish(s, err)`.
- **Seed data through the API**, never the database: `const seed = await seeder(s.BASE)` then `seed.user({ name,
  role })`, `seed.shareModels()` (base models are admin-only by default), `seed.chat({ title, message }, user)`,
  `seed.send`, `seed.waitRun`, `seed.group`, `seed.project`, `seed.knowledgeBase`, `seed.prompt`, `seed.note`,
  `seed.memory`, `seed.file`, `seed.banner`, `seed.settings(section, patch)`, or any operation with
  `seed.call(method, path, body, asUser)`. API failures throw `ApiError` with `.status` and `.code`.
- A run fails on any console error, page error, failed request (an aborted superseded GET is fine; an aborted write is
  not), unexpected HTTP ≥ 400, or realtime `error` frame. A signed-out page's `GET /me` 401 is expected by default.
- Each file gets a fresh server (`scripts/backend.sh`): the admin, one connection "Mock LLM" with `mock`,
  `mock-reasoner`, `mock-tools`, nothing else. `<file>.env` next to a test sets backend variables for it (e.g.
  `MOCK_LLM_ARGS="--latency-ms 25"` for slow replies). Sign-in and run rate limits are raised for tests.
- `e2e/foundation/` is the worked example (shell, session, realtime, runs).
- Select elements by `data-testid`, ids, roles or labels; never by layout classes of other features.

## 13. Backend gaps

If atrium-server lacks something or differs from `spec/`, **don't work around it in the UI**. Write it in
`reports/backend-gaps/<task>.md`: endpoint, request, expected (with the spec reference), actual (status and body), and
the e2e test that shows it. Mark that test `// BACKEND-GAP <id>` and skip only it, so it is re-enabled when the server
is fixed. `reports/backend-gaps/ar-core.md` is an example.

## 14. Commit and report

Commit on your branch as `atrium(<name>): <summary>`. Write `reports/<task>.md` (the template is in the task prompt)
with screenshot paths, unit/e2e counts, shared-file edits and backend gaps.

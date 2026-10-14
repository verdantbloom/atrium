# Backend gaps found by ar-sidebar-share

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

Both gaps have one cause: the sharing module runs on its fallback chat source
(`atrium.sharing.defaults.ChatStoreSource`: "owner and branch through the published `ChatStore` (no title), and no
copies (`continueSharedChat` answers `501`)"), because the chats module does not provide a `SharedChatSource` yet.

## ar-sidebar-share-1: share links have no title

- **Endpoints:** `POST /api/v1/chats/{chatId}/share` (`createChatShareLink`), `POST /api/v1/share-links/{id}/refresh`,
  `GET /api/v1/share-links` (`listShareLinks`), `GET /api/v1/shared/{token}` (`getSharedChat`).
- **Request:** a chat titled `Q3 budget` with one message; `POST /api/v1/chats/{id}/share` with `{}`; then
  `GET /api/v1/share-links?q=budget` (also `q=Q3`, `q=bud`), and `GET /api/v1/shared/{token}`.
- **Expected:** `features/sharing.md` Rule 3: "`title` is the chat's title (null if untitled)"; SHARE-1 ("… the
  chat's title, `messageCount` and `models`"); SHARE-10 ("`q=budget` matches titles containing "budget"; `sort=title`
  orders A–Z with untitled last").
- **Actual:** `201` with `"title": null` (also after `refresh`), `GET /shared/{token}` answers `"title": null`, and
  `GET /share-links?q=budget` answers `200 {"items":[],"nextCursor":null}`. `GET /chats/{id}` returns
  `"title": "Q3 budget"`.
- **Visible effect:** the Shared links list and the shared page say "Untitled chat" for every link; searching links
  finds nothing; the title sort has nothing to sort by. (The share dialog shows the chat's own title from
  `GET /chats/{id}`.)
- **Test:** `e2e/share/1-dialog.mjs`, step "SHARE-10: the links list searches and sorts by title", marked
  `// BACKEND-GAP ar-sidebar-share-1` and skipped.

## ar-sidebar-share-2: "Continue this chat" is not implemented

- **Endpoint:** `POST /api/v1/shared/{token}/continue` (`continueSharedChat`).
- **Request:** a reader admitted by a `people` link (a granted user who holds `chat.import`), no body.
- **Expected:** `features/sharing.md` Rule 9 and SHARE-14: `201` with a new chat owned by the reader, titled
  "Copy of <title>", holding the snapshot's messages under new ids; `chat.created` on the reader's `user:` topic.
- **Actual:** `501` `{"type":"https://atrium.dev/problems/not_implemented","title":"This endpoint is not implemented
  yet.","status":501,"code":"not_implemented","detail":"Copying a shared chat needs the chats module.",…}`.
- **Test:** `e2e/share/2-page.mjs`, step "SHARE-14: continue this chat: a copy in the reader's chats opens", marked
  `// BACKEND-GAP ar-sidebar-share-2` and skipped. The rest of the button's behaviour is covered: signed out it is
  "Sign in to continue"; a granted reader without `chat.import` (`canContinue: false`) sees it disabled with the
  reason (step "SHARE-5: a granted reader without chat.import reads it but cannot continue").

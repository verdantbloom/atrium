# Backend gaps found by ar-audit-fix

Server: the prebuilt atrium-server at `_server/build/install/atrium-server` (built 2026-10-15 from atrium-server
`main` at `0d9c5a0`, after `as-cleanroom-audit` and `as-followups`).

## ar-audit-fix-1: a web page attached to a message ignores the page loader

- **Endpoint**: `POST /api/v1/chats/{chatId}/messages` with a `web_page` attachment.
- **Request**: `{"parentId": null, "content": "What does the page say?", "models": ["mock"], "attachments":
  [{"type": "web_page", "url": "https://93.184.215.14/kiwi-report"}]}`, with `PATCH /api/v1/admin/settings/web-loader`
  `{"engine": "firecrawl", "firecrawl": {"apiUrl": "http://127.0.0.1:<port>", "apiKey": "fc-local-key"}}` stored before.
- **Expected**: the run reads the page with the configured loader, as `POST /web-pages/fetch` does:
  `spec/features/web-search.md` Rule 7 ("Web page attachments on messages (`web_page` attachments in runs) use the
  same fetch at run start") and Rule 8 (`webLoader.engine`: `builtin`, `playwright_remote`, `firecrawl`,
  `tavily_extract`). Here the Firecrawl-style service would get `POST /v1/scrape {"url": "https://93.184.215.14/kiwi-report", ...}`.
- **Actual**: `201`, the run completes, but the loader is never called: `runs/engine/ContextBuilder.kt` `webPage(url)`
  does its own `GET` of the URL through `httpOut` (user agent `Atrium`, 5 MiB, 20 s, Jsoup text) whatever
  `webLoader.engine` says, so the server connects to the page's address itself (here a public address: the
  connection fails in this offline environment and the reply says "Could not read …"). It also skips the loader's
  other rules (`maxBytes`, `maxChars`, `timeoutSeconds`, `userAgent`, PDF handling, Markdown conversion).
  `POST /api/v1/web-pages/fetch` with the same settings and URL does call the loader (checked: `200`, title from the
  loader, one `POST /v1/scrape`).
- **Test**: `e2e/composer/composer.mjs`, step "a web page attached and sent is read with the server's page loader",
  marked `// BACKEND-GAP ar-audit-fix-1` (`BACKEND_GAP_AR_AUDIT_FIX_1 = true`) and skipped. The step before it
  ("a web page attached with # is sent with the message; one the server may not read is reported") runs: it sends a
  loopback page, which the server refuses without a connection (`page_fetch` step with `error: true`).

# Backend gaps found by ar-workspace

None. Every flow of Workspace › Models, Prompts, Tools (OpenAPI, MCP and the MCP OAuth sign-in), Knowledge, Images and
Skills ran against atrium-server `main` (prebuilt `_server/build/install/atrium-server`) as `spec/` describes, and no
e2e step is skipped (`grep -rn "BACKEND-GAP" e2e/{workspace-models,prompts-tools,knowledge,images,skills}` finds
nothing).

Notes that are not gaps (the spec leaves them open; the UI does not depend on them):

- `POST /tool-servers/check` names a skipped OpenAPI operation by method and path (`POST /upload`) even when it has an
  `operationId`; features/tools.md rule 7 only says skipped operations are listed with a reason. `e2e/prompts-tools/3-tools.mjs`
  checks the path and the reason ("request body is not JSON").
- When a reader loses access to a knowledge base they have open, the server first sends `knowledge.changed` (`access`)
  on `knowledge:<id>`, so the page's refetch answers `404` before `unsubscribed` (`access_revoked`) arrives
  (realtime.md §4 allows up to 60 s). The page treats a `404` on a base it already showed as "access taken away".

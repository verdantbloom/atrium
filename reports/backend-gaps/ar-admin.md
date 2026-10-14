# Backend gaps found by ar-admin

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

## ar-admin-1: a SCIM-linked account's name can be changed through the admin API

- **Endpoint:** `PATCH /api/v1/users/{userId}` (`updateUser`), as an admin (session).
- **Request:** SCIM on (`PATCH /admin/settings/scim {"enabled": true}`), a token from `POST /admin/scim-tokens`,
  then `POST /scim/v2/Users` with that token (`userName`/primary work email `dana.<n>@example.com`, `displayName`
  "Dana P") creates the linked account; then `PATCH /api/v1/users/<its id>` with `{"name": "Someone Else"}`.
- **Expected:** `409 users.managed_externally`: while a `scim_users` link exists, `name`, `email` and `active`
  belong to the identity provider (`spec/features/users-groups.md` rule 6, acceptance criteria **USER-12**,
  **USER-23**; `spec/features/scim.md` **SCIM-27**).
- **Actual:** `200` with the new name (`{"id":"…","name":"Someone Else","source":"scim",…}`); the provider's name is
  overwritten.
- **Test:** `e2e/admin-users-groups/3-scim.mjs`, step "USER-12 name and email of a SCIM account belong to the
  provider" — marked `// BACKEND-GAP ar-admin-1` and skipped. The client already handles the answer: on
  `409 users.managed_externally` the edit dialog restores and locks name and email ("Managed by your identity
  provider (SCIM)") and keeps role, password and language editable (`UserDialogs.kt`).

## ar-admin-2: changing the public URL locks the admin's browser out (Origin check)

- **Endpoint:** any cookie-authenticated write, e.g. `PATCH /api/v1/admin/settings/general`.
- **Request:** the server runs with `ATRIUM_PUBLIC_URL=http://127.0.0.1:<port>` (`scripts/backend.sh`); a browser
  session (cookie, `Origin: http://127.0.0.1:<port>`) saves `{"publicUrl": "https://chat.example.com"}` (`200`),
  then sends any other change, e.g. `{"instanceName": "X"}` with the same `Origin`.
- **Expected:** `200`: "So that a wrong value cannot lock admins out, the `Origin` check also accepts the origin of
  `ATRIUM_PUBLIC_URL` and of `ATRIUM_CORS_ORIGINS`" (`spec/features/admin-settings.md` rule G2, `spec/config.md`).
- **Actual:** `403 csrf_rejected` ("The request's Origin is missing or not allowed."): only the stored `publicUrl`
  is accepted, so the admin who changed it can't change it back from the browser.
- **Test:** `e2e/admin-settings/1-general.mjs`, step "G2 the server's own address keeps working after the public URL
  changes" — marked `// BACKEND-GAP ar-admin-2` and skipped. The trailing-slash rule (ADMIN-5) is tested with the
  server's own address, which does not trigger the gap.

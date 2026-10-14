# Backend gaps found by ar-automations

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

Everything the automations pages use (`/automations`, `/automations/schedule-preview`, `/automations/{id}`,
`/run`, `/runs`, `/runs/{id}/cancel`, `/admin/settings/automations`, `automation.changed`,
`automation.run_changed`) behaved as `spec/features/automations.md` and `openapi.yaml` describe, with one exception.

## ar-automations-1: `lockedFields` names pinned fields with the section in front

- **Endpoint:** `GET /api/v1/admin/settings/automations` (`getAutomationsSettings`); the same on every settings section
  (`GET /api/v1/admin/settings/general` lists `"general.publicUrl"`).
- **Request:** server started with `ATRIUM_SETTINGS_ENV_WINS=true` and `ATRIUM_AUTOMATIONS_MAX_CONCURRENT_RUNS=6`,
  then `GET /api/v1/admin/settings/automations` as the admin.
- **Expected:** `lockedFields` lists the pinned field by its name inside the section: `["maxConcurrentRuns"]`.
  `spec/features/admin-settings.md`, edge cases: "`ATRIUM_SETTINGS_ENV_WINS=true` and
  `ATRIUM_GENERAL_CHANNELS_ENABLED=false`: `channelsEnabled` is listed in `lockedFields`"; rule S3 and
  `openapi.yaml` `SettingsMeta` ("`lockedFields` lists fields pinned by the environment") describe fields of the
  section, the same names a `PATCH` body uses.
- **Actual:** `200`, `{"maxPerUser":20,…,"maxConcurrentRuns":6,…,"lockedFields":["automations.maxConcurrentRuns"]}`.
  The Admin › Automations tab reads `lockedFields` by field name, so it doesn't show the value as read-only (saving a
  changed value is still refused with `409 settings.locked`, which the tab reports).
- **Test:** `e2e/automations/5-admin.mjs`, step "a value the environment sets is read-only", marked
  `// BACKEND-GAP ar-automations-1` and skipped. (The admin-settings feature accepts both forms in its own code; this
  tab follows the spec.)

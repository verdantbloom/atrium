#!/usr/bin/env bash
# Give a throwaway local Postgres (kotlin/scripts/pg-local.sh) an empty database: stop it, delete its data dir, start
# it again (initdb + database "owui"). For running the e2e suites on Postgres, one fresh database per test file:
#
#   ATRIUM_DATABASE_URL=postgresql://postgres@127.0.0.1:21449/owui ATRIUM_DB_RESET="atrium/scripts/pg-fresh.sh 21449" \
#     atrium/scripts/e2e.sh 21440 journeys
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(dirname "$(dirname "$HERE")")"
PORT="${1:?usage: pg-fresh.sh <port>}"
PG="$REPO/kotlin/scripts/pg-local.sh"
"$PG" stop "$PORT" >/dev/null 2>&1 || true
rm -rf "$REPO/.tools/pg/data-$PORT"
"$PG" start "$PORT"

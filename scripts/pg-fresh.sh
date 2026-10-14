#!/usr/bin/env bash
# A throwaway Postgres 17 for running the e2e suites on Postgres, through atrium-server's scripts/pg-local.sh. It is
# run with this repo as its home, so its binaries and data live in .tools/ here (gitignored), never in the server repo;
# the binaries come from the Gradle cache (the zonky artefact the server's tests use) when present, so nothing is
# downloaded.
#
#   scripts/pg-fresh.sh <port>         (re)start it with an empty data directory (initdb); prints its URL
#   scripts/pg-fresh.sh <port> stop    stop it and delete its data
#
# Every e2e file on a fresh Postgres database:
#   ATRIUM_DATABASE_URL="$(scripts/pg-fresh.sh 22412)" ATRIUM_DB_RESET="scripts/pg-fresh.sh 22412" scripts/e2e.sh 22410 foundation
#   scripts/pg-fresh.sh 22412 stop
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
PORT="${1:?usage: pg-fresh.sh <port> [stop]}"
CMD="${2:-fresh}"
PG_LOCAL="${ATRIUM_SERVER_REPO:-/mnt/nebula/excal/dev0/atrium-server}/scripts/pg-local.sh"
VERSION="${PG_BINARIES_VERSION:-17.11.0}"
BIN="$ATRIUM/.tools/pg-$VERSION"
[ -f "$PG_LOCAL" ] || { echo "pg-fresh.sh: no $PG_LOCAL (set ATRIUM_SERVER_REPO)" >&2; exit 1; }

if [ ! -x "$BIN/bin/pg_ctl" ]; then
	jar="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2" -name "embedded-postgres-binaries-linux-amd64-$VERSION.jar" 2>/dev/null | head -1 || true)"
	if [ -n "$jar" ]; then
		tmp="$(mktemp -d)"
		(cd "$tmp" && unzip -q -o "$jar" '*.txz')
		mkdir -p "$BIN"
		tar -xJf "$tmp"/*.txz -C "$BIN"
		rm -rf "$tmp"
	fi
fi

# pg-local.sh finds its home from $0: give it this script's directory.
pg_local() { PG_LOCAL_SRC="$PG_LOCAL" bash -c '. "$PG_LOCAL_SRC"' "$HERE/pg-local.sh" "$@"; }

case "$CMD" in
stop)
	pg_local "$PORT" stop
	;;
fresh)
	# The binaries have no psql: an empty database is a new data directory (stop deletes it, start runs initdb).
	pg_local "$PORT" stop >/dev/null 2>&1 || true
	pg_local "$PORT" start
	;;
*)
	echo "usage: pg-fresh.sh <port> [stop]" >&2
	exit 2
	;;
esac

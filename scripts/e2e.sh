#!/usr/bin/env bash
# Build Atrium, start the backend (fresh data dir each run) and run e2e suites.
#
#   atrium/scripts/e2e.sh <port> [name] [runs]
#
#   name  a suite folder under atrium/e2e/ (e.g. `foundation`, `notes`); default: every suite
#   runs  how many times to run, each from a fresh database (default 1; the definition of done asks for 3)
#
# Each suite is every `*.mjs` in atrium/e2e/<name>/, run as `node <file> http://127.0.0.1:<port>`.
# Screenshots: $ATRIUM_SHOTS if set, else reports/atrium-<name>/ (the suites decide the file names).
# Env: SKIP_BUILD=1 reuses the current build; everything backend.sh reads (ATRIUM_BACKEND, OWC, ...).
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
REPO="$(dirname "$ATRIUM")"
PORT="${1:?usage: e2e.sh <port> [name] [runs]}"
NAME="${2:-}"
RUNS="${3:-1}"
BASE="http://127.0.0.1:$PORT"

if [ "${SKIP_BUILD:-0}" != 1 ]; then
	(cd "$ATRIUM" && ./gradlew --console=plain -q jsBrowserDistribution)
fi
"$HERE/check.sh"
[ -d "$ATRIUM/e2e/node_modules/puppeteer-core" ] || (cd "$ATRIUM/e2e" && npm ci --no-audit --no-fund >&2)

if [ -n "$NAME" ]; then
	suites=("$NAME")
else
	suites=()
	for d in "$ATRIUM"/e2e/*/; do
		d="$(basename "$d")"
		[ "$d" = node_modules ] || suites+=("$d")
	done
fi

cleanup() { "$HERE/backend.sh" "$PORT" stop >/dev/null 2>&1 || true; }
trap cleanup EXIT

failed=0
for n in $(seq 1 "$RUNS"); do
	echo "[e2e] run $n/$RUNS" >&2
	"$HERE/backend.sh" "$PORT" start
	run_failed=0
	for suite in "${suites[@]}"; do
		shopt -s nullglob
		files=("$ATRIUM/e2e/$suite"/*.mjs)
		shopt -u nullglob
		[ ${#files[@]} -gt 0 ] || { echo "[e2e] no tests in e2e/$suite" >&2; run_failed=1; continue; }
		for f in "${files[@]}"; do
			echo "[e2e] $suite/$(basename "$f")" >&2
			if ! ATRIUM_SHOTS="${ATRIUM_SHOTS:-$REPO/reports/atrium-$suite}" node "$f" "$BASE"; then
				run_failed=1
				echo "[e2e] $suite/$(basename "$f") FAILED; server log tail:" >&2
				tail -15 "${TMPDIR:-/tmp}/atrium-backend-$PORT/server.log" >&2 2>/dev/null || true
			fi
		done
	done
	"$HERE/backend.sh" "$PORT" stop
	if [ "$run_failed" = 0 ]; then echo "[e2e] run $n passed" >&2; else failed=$((failed + 1)); echo "[e2e] run $n FAILED" >&2; fi
done
echo "[e2e] $((RUNS - failed))/$RUNS runs passed" >&2
[ "$failed" = 0 ]

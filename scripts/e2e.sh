#!/usr/bin/env bash
# Build Atrium, then run e2e suites, each test file on its own freshly started backend (fresh data dir).
#
#   atrium/scripts/e2e.sh <port> [name] [runs]
#
#   name  a suite folder under atrium/e2e/ (e.g. `foundation`, `notes`); default: every suite
#   runs  how many times to run, each from a fresh database (default 1; the definition of done asks for 3)
#
# Each suite is every `*.mjs` in atrium/e2e/<name>/, run as `node <file> http://127.0.0.1:<port>`. Every file gets
# its own backend with a fresh database (backend.sh start/stop around it): files can't see each other's data, and
# the server's sign-in rate limit (15 per email per 3 minutes) only counts one file's sign-ins.
# Screenshots: $ATRIUM_SHOTS if set, else reports/atrium-<name>/ (the suites decide the file names).
# Prints the time of every file and suite and a summary per run; the server log of a failed file is kept in
# $E2E_LOGS (default ${TMPDIR:-/tmp}/atrium-e2e-logs-<port>/).
# Env: SKIP_BUILD=1 reuses the current build; ONLY=<glob> runs only the suite's files whose name matches (e.g.
# ONLY='1-*'); everything backend.sh reads (ATRIUM_BACKEND, ATRIUM_DIST, OWC, ...).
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

LOGS="${E2E_LOGS:-${TMPDIR:-/tmp}/atrium-e2e-logs-$PORT}"
STATE_LOG="${STATE_DIR:-${TMPDIR:-/tmp}/atrium-backend-$PORT}/server.log"
cleanup() { "$HERE/backend.sh" "$PORT" stop >/dev/null 2>&1 || true; }
trap cleanup EXIT

now_ms() { echo $(($(date +%s%N) / 1000000)); }
secs() { printf '%d.%01d' $(($1 / 1000)) $((($1 % 1000) / 100)); }

failed=0
for n in $(seq 1 "$RUNS"); do
	echo "[e2e] run $n/$RUNS" >&2
	run_failed=0
	run_t0=$(now_ms)
	summary=()
	for suite in "${suites[@]}"; do
		shopt -s nullglob
		files=("$ATRIUM/e2e/$suite"/${ONLY:-*}.mjs)
		shopt -u nullglob
		[ ${#files[@]} -gt 0 ] || { echo "[e2e] no tests in e2e/$suite" >&2; run_failed=1; summary+=("FAIL  -      $suite (no tests)"); continue; }
		suite_t0=$(now_ms)
		suite_ok=1
		for f in "${files[@]}"; do
			name="$suite/$(basename "$f")"
			echo "[e2e] $name" >&2
			t0=$(now_ms)
			ok=1
			if ! "$HERE/backend.sh" "$PORT" start; then
				ok=0
			elif ! ATRIUM_SHOTS="${ATRIUM_SHOTS:-$REPO/reports/atrium-$suite}" node "$f" "$BASE"; then
				ok=0
				mkdir -p "$LOGS"
				log="$LOGS/run$n-${name//\//-}.log"
				cp "$STATE_LOG" "$log" 2>/dev/null || true
				echo "[e2e] $name FAILED; server log in $log, tail:" >&2
				tail -15 "$log" >&2 2>/dev/null || true
			fi
			"$HERE/backend.sh" "$PORT" stop
			ms=$(($(now_ms) - t0))
			if [ "$ok" = 1 ]; then
				echo "[e2e] $name ok ($(secs "$ms") s)" >&2
				summary+=("$(printf '%-4s  %6s s  %s' ok "$(secs "$ms")" "$name")")
			else
				run_failed=1
				suite_ok=0
				summary+=("$(printf '%-4s  %6s s  %s' FAIL "$(secs "$ms")" "$name")")
			fi
		done
		ms=$(($(now_ms) - suite_t0))
		summary+=("$(printf '%-4s  %6s s  %s (suite)' "$([ "$suite_ok" = 1 ] && echo ok || echo FAIL)" "$(secs "$ms")" "$suite")")
	done
	echo "[e2e] run $n summary (each file on a fresh backend; times include its start and stop):" >&2
	for line in "${summary[@]}"; do echo "[e2e]   $line" >&2; done
	echo "[e2e]   total $(secs $(($(now_ms) - run_t0))) s" >&2
	if [ "$run_failed" = 0 ]; then echo "[e2e] run $n passed" >&2; else failed=$((failed + 1)); echo "[e2e] run $n FAILED" >&2; fi
done
echo "[e2e] $((RUNS - failed))/$RUNS runs passed" >&2
[ "$failed" = 0 ]

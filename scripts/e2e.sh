#!/usr/bin/env bash
# Build Atrium, then run e2e suites, each test file on its own freshly started atrium-server (fresh database).
#
#   scripts/e2e.sh <port> [suite...] [-n runs]      (or: scripts/e2e.sh <port> <suite> <runs>)
#
#   suite  folders under e2e/ (e.g. `foundation`, `notes`), or single files (`share/2-page.mjs`); default: every
#          suite (folders without tests are skipped)
#   -n     how many times to run everything, each file from a fresh database (default 1; the definition of done asks 3)
#
# Each suite is every `*.mjs` in e2e/<suite>/, run as `node <file> http://127.0.0.1:<port>`. Every file gets its own
# backend (scripts/backend.sh start/stop around it): files can't see each other's data. A file may come with
# `<file>.env` (shell assignments, e.g. MOCK_LLM_ARGS="--latency-ms 40") for its backend and test.
# Postgres: set ATRIUM_DATABASE_URL and ATRIUM_DB_RESET (see scripts/pg-fresh.sh); every file then starts on an
# emptied database.
# Prints the time of every file and suite and a summary per run; the server log of a failed file is kept in
# $E2E_LOGS (default ${TMPDIR:-/tmp}/atrium-e2e-logs-<port>/).
# Env: SKIP_BUILD=1 reuses the current build; ONLY=<glob> runs only the files whose name matches (e.g. ONLY='1-*');
# ATRIUM_SHOTS (screenshots; each suite decides its default folder under reports/); everything backend.sh reads.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
PORT="${1:?usage: e2e.sh <port> [suite...] [-n runs]}"
shift
RUNS=1
suites=()
while [ $# -gt 0 ]; do
	case "$1" in
	-n) RUNS="$2"; shift 2 ;;
	*[!0-9]*) suites+=("$1"); shift ;;
	*) RUNS="$1"; shift ;; # a bare number: the run count (`e2e.sh 22410 foundation 3`)
	esac
done
BASE="http://127.0.0.1:$PORT"

if [ "${SKIP_BUILD:-0}" != 1 ]; then
	(cd "$ATRIUM" && ./gradlew --console=plain -q jsBrowserDistribution)
fi
"$HERE/check.sh"
[ -d "$ATRIUM/e2e/node_modules/puppeteer-core" ] || (cd "$ATRIUM/e2e" && npm ci --no-audit --no-fund >&2)

# Every suite unless named; a folder without tests yet (only its README) is then skipped, not failed.
all_suites=0
if [ ${#suites[@]} -eq 0 ]; then
	all_suites=1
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
# with_env <env file> <command...>: run the command with the file's assignments exported (if the file exists).
with_env() {
	local f="$1"
	shift
	(
		if [ -f "$f" ]; then
			set -a
			# shellcheck disable=SC1090
			. "$f"
			set +a
		fi
		exec "$@"
	)
}

failed=0
for n in $(seq 1 "$RUNS"); do
	echo "[e2e] run $n/$RUNS" >&2
	run_failed=0
	run_t0=$(now_ms)
	summary=()
	for suite in "${suites[@]}"; do
		shopt -s nullglob
		if [[ "$suite" == */*.mjs ]]; then
			# one file: `e2e.sh 22410 share/2-page.mjs`
			files=("$ATRIUM/e2e/$suite")
			any=("${files[@]}")
			suite="$(dirname "$suite")"
		else
			files=("$ATRIUM/e2e/$suite"/${ONLY:-*}.mjs)
			any=("$ATRIUM/e2e/$suite"/*.mjs)
		fi
		shopt -u nullglob
		if [ "$all_suites" = 1 ] && [ ${#any[@]} -eq 0 ]; then
			echo "[e2e] e2e/$suite has no tests yet, skipped" >&2
			summary+=("$(printf '%-4s  %6s s  %s (suite, no tests yet)' skip - "$suite")")
			continue
		fi
		[ ${#files[@]} -gt 0 ] || { echo "[e2e] no tests in e2e/$suite" >&2; run_failed=1; summary+=("FAIL  -      $suite (no tests)"); continue; }
		suite_t0=$(now_ms)
		suite_ok=1
		for f in "${files[@]}"; do
			name="$suite/$(basename "$f")"
			envf="${f%.mjs}.env"
			echo "[e2e] $name" >&2
			t0=$(now_ms)
			ok=1
			if ! with_env "$envf" "$HERE/backend.sh" "$PORT" start; then
				ok=0
			elif ! with_env "$envf" node "$f" "$BASE"; then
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

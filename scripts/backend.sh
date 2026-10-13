#!/usr/bin/env bash
# Start the prebuilt Kotlin backend serving this worktree's Atrium build, with `owc mock-llm` as the model.
#
#   atrium/scripts/backend.sh <port> [run|start|stop|status]
#
#   run    (default) foreground; Ctrl-C stops the server and the mock LLM
#   start  background; returns once GET /health answers; state in $STATE_DIR
#   stop   stop what `start` started (by PID) and delete its data dir
#   status print the PIDs and URLs
#
# Each start gets a fresh data dir (SQLite), the seeded admin, and the mock LLM on <port>+1 as the only OpenAI
# connection (the same environment as the conformance fixtures).
#
# Env:
#   ATRIUM_BACKEND   server install dir (default: the shared prebuilt build, see RUNNING.md)
#   ATRIUM_DIST      frontend build to serve (default: atrium/build/dist/js/productionExecutable)
#   OWC              owc binary (default: harness/target/release/owc)
#   ATRIUM_ADMIN_EMAIL / ATRIUM_ADMIN_PASSWORD / ATRIUM_ADMIN_NAME   seeded admin (admin@atrium.test / atrium-admin / Admin)
#   MOCK_LLM_ARGS    extra `owc mock-llm` flags (e.g. "--latency-ms 5")
#   ATRIUM_SECURITY_HEADERS=0   don't send the headers of scripts/security-headers.env (CSP, frame-ancestors, ...)
#   ATRIUM_DATABASE_URL  use this database instead of a fresh SQLite file (e.g. postgresql://postgres@127.0.0.1:P/owui)
#   ATRIUM_DB_RESET      a shell command run before each start to empty that database (see scripts/pg-fresh.sh)
#   Any other server env var (ENABLE_SIGNUP=true, DEFAULT_USER_ROLE=user, ...) is passed through.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
REPO="$(dirname "$ATRIUM")"
PORT="${1:?usage: backend.sh <port> [run|start|stop|status]}"
CMD="${2:-run}"
MOCK_PORT=$((PORT + 1))
STATE_DIR="${STATE_DIR:-${TMPDIR:-/tmp}/atrium-backend-$PORT}"

default_backend() {
	local shared
	shared="$(cd "$REPO/.." && pwd)/_shared/kotlin/build/install/owui-server"
	if [ -x "$shared/bin/owui-server" ]; then echo "$shared"; else echo "/mnt/nebula/excal/dev0/owui-port-worktrees/_shared/kotlin/build/install/owui-server"; fi
}
BACKEND="${ATRIUM_BACKEND:-$(default_backend)}"
DIST="${ATRIUM_DIST:-$ATRIUM/build/dist/js/productionExecutable}"
OWC="${OWC:-$REPO/harness/target/release/owc}"
ADMIN_EMAIL="${ATRIUM_ADMIN_EMAIL:-admin@atrium.test}"
ADMIN_PASSWORD="${ATRIUM_ADMIN_PASSWORD:-atrium-admin}"
ADMIN_NAME="${ATRIUM_ADMIN_NAME:-Admin}"

port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

stop_pids() {
	local f pid
	for f in "$STATE_DIR/server.pid" "$STATE_DIR/mock.pid"; do
		[ -f "$f" ] || continue
		pid="$(cat "$f")"
		kill "$pid" 2>/dev/null || true
		for _ in $(seq 1 100); do kill -0 "$pid" 2>/dev/null || break; sleep 0.1; done
		kill -9 "$pid" 2>/dev/null || true
		for _ in $(seq 1 50); do kill -0 "$pid" 2>/dev/null || break; sleep 0.1; done
		rm -f "$f"
	done
	# A process that just died may hold its listening socket a moment longer (seen under heavy load).
	for _ in $(seq 1 50); do port_busy "$PORT" || port_busy "$MOCK_PORT" || break; sleep 0.1; done
}

launch() {
	[ -x "$BACKEND/bin/owui-server" ] || { echo "backend.sh: no server at $BACKEND (set ATRIUM_BACKEND)" >&2; exit 1; }
	[ -x "$OWC" ] || { echo "backend.sh: no owc at $OWC (set OWC)" >&2; exit 1; }
	[ -f "$DIST/index.html" ] || { echo "backend.sh: no Atrium build at $DIST (run ./gradlew jsBrowserDistribution)" >&2; exit 1; }
	stop_pids
	if port_busy "$PORT" || port_busy "$MOCK_PORT"; then
		echo "backend.sh: port $PORT or $MOCK_PORT is already in use" >&2
		exit 1
	fi
	rm -rf "$STATE_DIR"
	mkdir -p "$STATE_DIR/data"
	# The production security headers (CSP, frame-ancestors, nosniff, ...), unless ATRIUM_SECURITY_HEADERS=0.
	if [ "${ATRIUM_SECURITY_HEADERS:-1}" != 0 ]; then
		set -a
		# shellcheck source=security-headers.env
		. "$HERE/security-headers.env"
		set +a
	fi
	if [ -n "${ATRIUM_DB_RESET:-}" ]; then
		sh -c "$ATRIUM_DB_RESET" >"$STATE_DIR/db-reset.log" 2>&1 || { echo "backend.sh: database reset failed:" >&2; tail -5 "$STATE_DIR/db-reset.log" >&2; exit 1; }
	fi
	# shellcheck disable=SC2086
	"$OWC" mock-llm --port "$MOCK_PORT" ${MOCK_LLM_ARGS:-} >"$STATE_DIR/mock.log" 2>&1 &
	echo $! >"$STATE_DIR/mock.pid"
	# The server lists the connection's models from the mock: have it answer first.
	for _ in $(seq 1 100); do
		curl -fs "http://127.0.0.1:$MOCK_PORT/v1/models" >/dev/null 2>&1 && break
		kill -0 "$(cat "$STATE_DIR/mock.pid")" 2>/dev/null || { echo "backend.sh: owc mock-llm exited:" >&2; tail -5 "$STATE_DIR/mock.log" >&2; stop_pids; exit 1; }
		sleep 0.1
	done
	env PORT="$PORT" HOST=127.0.0.1 DATA_DIR="$STATE_DIR/data" DATABASE_URL="${ATRIUM_DATABASE_URL:-sqlite:///$STATE_DIR/data/webui.db}" \
		WEBUI_SECRET_KEY="${WEBUI_SECRET_KEY:-atrium-test-secret}" GLOBAL_LOG_LEVEL="${GLOBAL_LOG_LEVEL:-WARNING}" \
		FRONTEND_BUILD_DIR="$DIST" \
		OPENAI_API_BASE_URLS="http://127.0.0.1:$MOCK_PORT/v1" OPENAI_API_KEYS=mock ENABLE_OLLAMA_API=false \
		WEBUI_ADMIN_EMAIL="$ADMIN_EMAIL" WEBUI_ADMIN_PASSWORD="$ADMIN_PASSWORD" WEBUI_ADMIN_NAME="$ADMIN_NAME" \
		"$BACKEND/bin/owui-server" >"$STATE_DIR/server.log" 2>&1 &
	echo $! >"$STATE_DIR/server.pid"
	for _ in $(seq 1 120); do
		if curl -fs "http://127.0.0.1:$PORT/health" >/dev/null 2>&1; then
			echo "backend.sh: http://127.0.0.1:$PORT (admin $ADMIN_EMAIL / $ADMIN_PASSWORD), mock LLM :$MOCK_PORT, data $STATE_DIR" >&2
			return 0
		fi
		if ! kill -0 "$(cat "$STATE_DIR/server.pid")" 2>/dev/null; then break; fi
		sleep 0.5
	done
	echo "backend.sh: the server did not start; last log lines:" >&2
	tail -20 "$STATE_DIR/server.log" >&2 || true
	stop_pids
	exit 1
}

case "$CMD" in
start)
	launch
	;;
run)
	launch
	trap 'stop_pids; rm -rf "$STATE_DIR"; exit 0' INT TERM
	trap 'stop_pids; rm -rf "$STATE_DIR"' EXIT
	echo "backend.sh: running; Ctrl-C to stop" >&2
	wait "$(cat "$STATE_DIR/server.pid")" || true
	;;
stop)
	stop_pids
	rm -rf "$STATE_DIR"
	;;
status)
	for f in server mock; do
		if [ -f "$STATE_DIR/$f.pid" ] && kill -0 "$(cat "$STATE_DIR/$f.pid")" 2>/dev/null; then
			echo "$f: pid $(cat "$STATE_DIR/$f.pid")"
		else
			echo "$f: stopped"
		fi
	done
	;;
*)
	echo "usage: backend.sh <port> [run|start|stop|status]" >&2
	exit 2
	;;
esac

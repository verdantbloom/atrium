#!/usr/bin/env bash
# Start atrium-server serving this repo's Atrium build, with `owc mock-llm` as its only model connection.
#
#   scripts/backend.sh <port> [run|start|stop|status]
#
#   run    (default) foreground; Ctrl-C stops the server and the mock LLM
#   restart  restart only the server of a `start` (same data; for reconnect tests)
#   start  background; returns once the server is ready and seeded; state in $STATE_DIR
#   stop   stop what `start` started (by PID) and delete its data dir
#   status print the PIDs and URLs
#
# Every start is a fresh server: a new SQLite data dir (or, with ATRIUM_DATABASE_URL, a Postgres database emptied by
# ATRIUM_DB_RESET first), `owc mock-llm` on <port>+1, and, through the API only:
#   - the admin, created with POST /api/v1/auth/setup (first-run setup);
#   - one OpenAI-compatible connection "Mock LLM" to the mock (models mock, mock-reasoner, mock-tools).
# The admin's session token (tokenDelivery: body) is written to $STATE_DIR/admin-token for test setup scripts.
#
# Env:
#   ATRIUM_SERVER        server install dir (default /mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server)
#   ATRIUM_DIST          frontend build to serve (default: build/dist/js/productionExecutable)
#   OWC                  owc binary (default /mnt/nebula/excal/dev0/clean-refs/tools/owc)
#   ATRIUM_ADMIN_EMAIL / ATRIUM_ADMIN_PASSWORD / ATRIUM_ADMIN_NAME   the admin (admin@atrium.test / atrium-admin / Admin)
#   MOCK_LLM_ARGS        extra `owc mock-llm` flags (default "--latency-ms 5"; e.g. "--latency-ms 40 --tokens 400")
#   ATRIUM_DATABASE_URL  postgresql://… instead of SQLite (see scripts/pg-fresh.sh); ATRIUM_DB_RESET empties it first
#   ATRIUM_RATE_AUTH / ATRIUM_RATE_RUNS   rate limits (default here 300/m each, so e2e sign-ins don't hit the
#                        production 10/m; set ATRIUM_RATE_AUTH=10/m to test the real limit)
#   ATRIUM_RATE_DEFAULT  the per-address limit of every other request (default here 6000/m instead of 600/m: an e2e
#                        test's browser and its own API seeding share 127.0.0.1, and screenshots reload pages)
#   ATRIUM_SECURITY_HEADERS=0   don't apply scripts/security-headers.env (Atrium's CSP as the server's header)
#   STATE_DIR            default ${TMPDIR:-/tmp}/atrium-backend-<port>
#   Any other ATRIUM_* server variable (spec/config.md) is passed through.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
PORT="${1:?usage: backend.sh <port> [run|start|restart|stop|status]}"
CMD="${2:-run}"
MOCK_PORT=$((PORT + 1))
STATE_DIR="${STATE_DIR:-${TMPDIR:-/tmp}/atrium-backend-$PORT}"
SERVER="${ATRIUM_SERVER:-/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server}"
DIST="${ATRIUM_DIST:-$ATRIUM/build/dist/js/productionExecutable}"
OWC="${OWC:-/mnt/nebula/excal/dev0/clean-refs/tools/owc}"
ADMIN_EMAIL="${ATRIUM_ADMIN_EMAIL:-admin@atrium.test}"
ADMIN_PASSWORD="${ATRIUM_ADMIN_PASSWORD:-atrium-admin}"
ADMIN_NAME="${ATRIUM_ADMIN_NAME:-Admin}"
BASE="http://127.0.0.1:$PORT"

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
	for _ in $(seq 1 50); do port_busy "$PORT" || port_busy "$MOCK_PORT" || break; sleep 0.1; done
}

fail() {
	echo "backend.sh: $*" >&2
	[ -f "$STATE_DIR/server.log" ] && tail -20 "$STATE_DIR/server.log" >&2
	stop_pids
	exit 1
}

# json_field <field>: read a top-level string field of the JSON on stdin.
json_field() { python3 -c "import json,sys; print(json.load(sys.stdin)[sys.argv[1]] or '')" "$1"; }

seed() {
	local setup token
	setup="$(curl -fsS -H 'Content-Type: application/json' -X POST "$BASE/api/v1/auth/setup" \
		-d "$(python3 -c 'import json,sys; print(json.dumps({"name": sys.argv[1], "email": sys.argv[2], "password": sys.argv[3], "tokenDelivery": "body"}))' "$ADMIN_NAME" "$ADMIN_EMAIL" "$ADMIN_PASSWORD")")" ||
		fail "POST /api/v1/auth/setup failed"
	token="$(printf '%s' "$setup" | json_field token)"
	[ -n "$token" ] || fail "setup returned no token"
	printf '%s' "$token" >"$STATE_DIR/admin-token"
	curl -fsS -o "$STATE_DIR/connection.json" -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
		-X POST "$BASE/api/v1/connections" \
		-d "{\"kind\":\"openai\",\"name\":\"Mock LLM\",\"baseUrl\":\"http://127.0.0.1:$MOCK_PORT/v1\",\"apiKey\":\"mock\",\"locality\":\"local\"}" ||
		fail "POST /api/v1/connections failed"
	for _ in $(seq 1 50); do
		if curl -fsS -H "Authorization: Bearer $token" "$BASE/api/v1/models" 2>/dev/null | grep -q '"id":"mock"'; then return 0; fi
		sleep 0.2
	done
	fail "the mock's models did not appear in GET /api/v1/models"
}

start_server() {
	env ATRIUM_PORT="$PORT" ATRIUM_HOST=127.0.0.1 ATRIUM_PUBLIC_URL="$BASE" \
		ATRIUM_DATA_DIR="$STATE_DIR/data" ATRIUM_DATABASE_URL="${ATRIUM_DATABASE_URL:-sqlite:$STATE_DIR/data/atrium.db}" \
		ATRIUM_SECRET_KEY="${ATRIUM_SECRET_KEY:-YXRyaXVtLWUyZS10ZXN0LXNlY3JldC1rZXktMzItYnl0ZXM=}" \
		ATRIUM_FRONTEND_DIR="$DIST" ATRIUM_LOG_FORMAT="${ATRIUM_LOG_FORMAT:-text}" ATRIUM_LOG_LEVEL="${ATRIUM_LOG_LEVEL:-warn}" \
		ATRIUM_RATE_AUTH="${ATRIUM_RATE_AUTH:-300/m}" ATRIUM_RATE_RUNS="${ATRIUM_RATE_RUNS:-300/m}" \
		ATRIUM_RATE_DEFAULT="${ATRIUM_RATE_DEFAULT:-6000/m}" \
		ATRIUM_SHUTDOWN_GRACE_SECONDS="${ATRIUM_SHUTDOWN_GRACE_SECONDS:-2}" \
		"$SERVER/bin/atrium-server" >"$STATE_DIR/server.log" 2>&1 &
	echo $! >"$STATE_DIR/server.pid"
	local ready=0
	for _ in $(seq 1 240); do
		if curl -fs "$BASE/health/ready" >/dev/null 2>&1; then ready=1; break; fi
		kill -0 "$(cat "$STATE_DIR/server.pid")" 2>/dev/null || break
		sleep 0.25
	done
	[ "$ready" = 1 ] || fail "the server did not become ready; last log lines:"
}

launch() {
	[ -x "$SERVER/bin/atrium-server" ] || { echo "backend.sh: no server at $SERVER (set ATRIUM_SERVER)" >&2; exit 1; }
	[ -x "$OWC" ] || { echo "backend.sh: no owc at $OWC (set OWC)" >&2; exit 1; }
	[ -f "$DIST/index.html" ] || { echo "backend.sh: no Atrium build at $DIST (run ./gradlew jsBrowserDistribution)" >&2; exit 1; }
	stop_pids
	if port_busy "$PORT" || port_busy "$MOCK_PORT"; then
		echo "backend.sh: port $PORT or $MOCK_PORT is already in use" >&2
		exit 1
	fi
	rm -rf "$STATE_DIR"
	mkdir -p "$STATE_DIR/data"
	if [ "${ATRIUM_SECURITY_HEADERS:-1}" != 0 ]; then
		set -a
		# shellcheck source=security-headers.env
		. "$HERE/security-headers.env"
		set +a
	fi
	if [ -n "${ATRIUM_DATABASE_URL:-}" ] && [ -n "${ATRIUM_DB_RESET:-}" ]; then
		(cd "$ATRIUM" && sh -c "$ATRIUM_DB_RESET") >"$STATE_DIR/db-reset.log" 2>&1 || { echo "backend.sh: database reset failed:" >&2; tail -5 "$STATE_DIR/db-reset.log" >&2; exit 1; }
	fi
	# shellcheck disable=SC2086
	"$OWC" mock-llm --port "$MOCK_PORT" ${MOCK_LLM_ARGS:---latency-ms 5} >"$STATE_DIR/mock.log" 2>&1 &
	echo $! >"$STATE_DIR/mock.pid"
	for _ in $(seq 1 100); do
		curl -fs "http://127.0.0.1:$MOCK_PORT/v1/models" >/dev/null 2>&1 && break
		kill -0 "$(cat "$STATE_DIR/mock.pid")" 2>/dev/null || { echo "backend.sh: owc mock-llm exited:" >&2; tail -5 "$STATE_DIR/mock.log" >&2; stop_pids; exit 1; }
		sleep 0.1
	done
	start_server
	seed
	echo "backend.sh: $BASE (admin $ADMIN_EMAIL / $ADMIN_PASSWORD), mock LLM :$MOCK_PORT, data $STATE_DIR" >&2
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
restart)
	# Restart the server only (same data, no seeding): it closes its sockets with 1012 and comes back.
	[ -f "$STATE_DIR/server.pid" ] || { echo "backend.sh: nothing started on $PORT" >&2; exit 1; }
	if [ "${ATRIUM_SECURITY_HEADERS:-1}" != 0 ]; then
		set -a
		. "$HERE/security-headers.env"
		set +a
	fi
	pid="$(cat "$STATE_DIR/server.pid")"
	kill "$pid" 2>/dev/null || true
	for _ in $(seq 1 150); do kill -0 "$pid" 2>/dev/null || break; sleep 0.1; done
	kill -9 "$pid" 2>/dev/null || true
	for _ in $(seq 1 50); do port_busy "$PORT" || break; sleep 0.1; done
	mv "$STATE_DIR/server.log" "$STATE_DIR/server.log.$(date +%s)"
	start_server
	echo "backend.sh: restarted $BASE" >&2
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
	echo "url: $BASE  mock: http://127.0.0.1:$MOCK_PORT/v1  state: $STATE_DIR"
	;;
*)
	echo "usage: backend.sh <port> [run|start|restart|stop|status]" >&2
	exit 2
	;;
esac

#!/usr/bin/env bash
# Nothing of the retired backend API may come back: its paths, its snake_case JSON fields, its socket.io transport and
# its socket event names. Atrium speaks only Atrium API v1 (atrium-server spec/: openapi.yaml, realtime.md,
# streaming.md). Checked over the app's code and styles, the unit tests, the e2e tests, the scripts, the design
# mock-up, the docs and the notices; the vendored copy of the new spec (scripts/api/openapi.yaml) and the generated
# client are the new API by definition, and ServerClientTest.kt is the unit test that asserts the generated client has none of the retired paths.
#
#   scripts/check-retired.sh          prints every hit and exits 1, or prints "ok"
#   scripts/check-retired.sh --list   prints the patterns
set -euo pipefail
ATRIUM="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# Paths of the retired API (the new API has none of these prefixes).
paths=(
	'/api/v1/auths' '/api/chat/completions' '/api/chat/completed' '/api/config' '/api/models' '/api/version'
	'/api/tasks' '/api/v1/chats/new' '/api/v1/chats/pinned' '/api/v1/chats/all' '/api/v1/chats/search'
	'/api/v1/chats/folder' '/api/v1/configs' '/api/v1/folders' '/api/v1/models/model' '/profile/image'
	'/api/v1/users/user/' '/api/v1/users/default' '/api/v1/users/search' '/api/v1/models/base' '/api/v1/utils'
	'/api/v1/functions' '/api/v1/pipelines' '/api/v1/tasks' '/openai/config' '/openai/urls' '/ollama/' '/ws/socket.io'
)
# JSON field names of the retired API that Atrium API v1 does not use anywhere (it is camelCase).
fields=(
	profile_image_url chat_id current_message_id folder_id share_id task_id task_ids created_at updated_at last_read_at
	unread_count write_access is_active base_model_id collection_name auth_trusted_header auto_redirect
	default_models default_prompt_suggestions enable_signup enable_login_form enable_websocket
)
# Transport and socket event names of the retired realtime protocol.
events=(
	'socket\.io' 'chat:completion' 'chat:message' 'chat:active' 'chat:title' 'chat:tags' 'chat:outlet'
	'request:chat:completion' 'execute:python' 'execute:tool' 'ydoc:document' 'ydoc:awareness' 'join-note'
	'join-channels' 'user-join' 'events:chat' 'events:channel' 'events:note'
)

if [ "${1:-}" = --list ]; then
	printf 'path   %s\n' "${paths[@]}"
	printf 'field  %s\n' "${fields[@]}"
	printf 'event  %s\n' "${events[@]}"
	exit 0
fi

where=(src scripts e2e webpack.config.d karma.config.d build.gradle.kts design docs licences README.md RUNNING.md CONVENTIONS.md
	NOTICES.md CLEAN-ROOM.md)
grep_args=(-rnI --exclude-dir=node_modules --exclude-dir=generated --exclude=openapi.yaml --exclude=check-retired.sh
	--exclude=package-lock.json --exclude=ServerClientTest.kt)
fail=0
report() {
	local kind="$1" hits="$2"
	[ -n "$hits" ] || return 0
	echo "check-retired.sh: retired API $kind:" >&2
	echo "$hits" >&2
	fail=1
}
cd "$ATRIUM"
for p in "${paths[@]}"; do report "path $p" "$(grep "${grep_args[@]}" -F -- "$p" "${where[@]}" || true)"; done
for f in "${fields[@]}"; do report "field $f" "$(grep "${grep_args[@]}" -w -- "$f" "${where[@]}" || true)"; done
for e in "${events[@]}"; do report "event $e" "$(grep "${grep_args[@]}" -E -- "$e" "${where[@]}" || true)"; done
[ "$fail" = 0 ] || exit 1
echo "check-retired.sh: ok (${#paths[@]} paths, ${#fields[@]} fields, ${#events[@]} event names)" >&2

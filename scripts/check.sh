#!/usr/bin/env bash
# Atrium's clean-room check (CLEAN-ROOM.md), run by `./gradlew check` (so by every build), e2e.sh and release.sh:
# - no name or term of the project the old backend was derived from, anywhere in the repo: its product name in any
#   spelling (`webui`, its abbreviation, its `WEBUI_*` settings), its terminal add-on, and its plugin nouns (valves;
#   "Functions" and "Pipes" as names; filters, pipes and actions as kinds of plugin). Scanned: the app, tests, e2e, scripts,
#   the design mock-up, docs, notices and the vendored API spec; not build output, dependencies, lockfiles or
#   reports/ (the development history, which records the audits that name these terms; it is not shipped);
# - the page's CSP and the header form agree;
# - none of the retired backend API is used (scripts/check-retired.sh).
#
#   scripts/check.sh
set -euo pipefail
ATRIUM="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ATRIUM"
excludes=(--exclude-dir=build --exclude-dir=node_modules --exclude-dir=.gradle --exclude-dir=.kotlin --exclude-dir=.git
	--exclude-dir=kotlin-js-store --exclude-dir=.tools --exclude-dir=reports --exclude=check.sh)
fail=0
scan() {
	local what="$1"
	shift
	local hits
	hits="$(grep -rnI "${excludes[@]}" "$@" . || true)"
	[ -n "$hits" ] || return 0
	echo "check.sh: $what:" >&2
	echo "$hits" >&2
	fail=1
}
# Case-insensitive: the product name (also inside identifiers such as WEBUI_SECRET_KEY or open-webui), its
# abbreviation, the terminal add-on and the plugin settings.
# release.sh reads this line (pattern='...') to scan the built site with the same expression.
pattern='open[ _-]?web[ _-]?ui|webui|owui|open[ _-]?terminal|\bvalves?\b'
scan "the origin project's name or terms" -iE "$pattern"
# The plugin nouns as names (capitalised: "Functions" in a nav, "Pipes"; so also any list of them), and filters,
# pipes or actions as kinds of plugin ("filter functions", "action plugins"). A filter control's own label is fine.
scan "the origin project's plugin nouns" -E '\b(Functions|Pipes?)\b'
scan "the origin project's plugin nouns" -iE '\b(filter|pipe|action)s? (functions?|plugins?)\b'
[ "$fail" = 0 ] || exit 1
# The page's <meta> CSP and the header form in security-headers.env must be the same policy (the header adds
# frame-ancestors, which a <meta> policy can't carry).
meta_csp="$(sed -n 's/.*http-equiv="Content-Security-Policy" content="\([^"]*\)".*/\1/p' "$ATRIUM/src/jsMain/resources/index.html")"
header_csp="$(sed -n 's/^ATRIUM_CSP="\(.*\)"$/\1/p' "$ATRIUM/scripts/security-headers.env")"
if [ -z "$meta_csp" ] || [ "$meta_csp; frame-ancestors 'none'" != "$header_csp" ]; then
	echo "check.sh: the CSP in index.html and scripts/security-headers.env differ:" >&2
	echo "  meta:   $meta_csp" >&2
	echo "  header: $header_csp" >&2
	exit 1
fi
# Nothing of the retired backend API (its paths, fields, realtime transport and event names) may come back.
"$ATRIUM/scripts/check-retired.sh"
echo "check.sh: ok" >&2

#!/usr/bin/env bash
# Atrium must not name the origin project of the old server anywhere in its UI, code, scripts or docs (clean room).
# design/ (the owner's mockup), build output and the vendored API spec copy are not part of the app. Also: the page's
# CSP and the header form agree, and none of the retired backend API is used (scripts/check-retired.sh).
#
#   atrium/scripts/check.sh
set -euo pipefail
ATRIUM="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
pattern='open[ _-]?web[ _-]?ui'
hits="$(grep -rniE "$pattern" "$ATRIUM" \
	--exclude-dir=build --exclude-dir=node_modules --exclude-dir=.gradle --exclude-dir=.kotlin --exclude-dir=design \
	--exclude-dir=kotlin-js-store --exclude-dir=.tools \
	--exclude=check.sh || true)"
if [ -n "$hits" ]; then
	echo "check.sh: the origin project's name appears:" >&2
	echo "$hits" >&2
	exit 1
fi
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

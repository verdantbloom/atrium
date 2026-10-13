#!/usr/bin/env bash
# Atrium must not name the server's origin project in its UI or code. The only allowed place is the licences page
# data (LicencesPage.kt). atrium/design/ (the owner's mockup) and build output are not part of the app.
#
#   atrium/scripts/check.sh
set -euo pipefail
ATRIUM="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
pattern='open[ _-]?web[ _-]?ui'
hits="$(grep -rniE "$pattern" "$ATRIUM" \
	--exclude-dir=build --exclude-dir=node_modules --exclude-dir=.gradle --exclude-dir=.kotlin --exclude-dir=design \
	--exclude-dir=kotlin-js-store \
	--exclude=LicencesPage.kt --exclude=check.sh || true)"
if [ -n "$hits" ]; then
	echo "check.sh: the origin project's name appears outside the licences data:" >&2
	echo "$hits" >&2
	exit 1
fi
# The page's <meta> CSP and the header form in security-headers.env must be the same policy (the header adds
# frame-ancestors, which a <meta> policy can't carry).
meta_csp="$(sed -n 's/.*http-equiv="Content-Security-Policy" content="\([^"]*\)".*/\1/p' "$ATRIUM/src/jsMain/resources/index.html")"
header_csp="$(sed -n 's/^CONTENT_SECURITY_POLICY="\(.*\)"$/\1/p' "$ATRIUM/scripts/security-headers.env")"
if [ -z "$meta_csp" ] || [ "$meta_csp; frame-ancestors 'none'" != "$header_csp" ]; then
	echo "check.sh: the CSP in index.html and scripts/security-headers.env differ:" >&2
	echo "  meta:   $meta_csp" >&2
	echo "  header: $header_csp" >&2
	exit 1
fi
echo "check.sh: ok" >&2

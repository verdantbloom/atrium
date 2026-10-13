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
echo "check.sh: ok" >&2

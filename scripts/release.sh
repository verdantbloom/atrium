#!/usr/bin/env bash
# Build the Atrium release tarball: the production bundle, checked, with its licences.
#
#   scripts/release.sh [--check] [--skip-build] [--smoke <port>]
#
# Output, in build/release/ (OUT_DIR):
#   atrium-<version>-<commit>.tar.gz             site/ (the static files: ATRIUM_FRONTEND_DIR), licences/,
#                                                security-headers.env, INSTALL.txt, BUILD-INFO.txt
#   atrium-<version>-<commit>-sourcemaps.tar.gz  the *.map files, same layout under site/ (for debugging only)
#   atrium-<version>-<commit>.sha256             checksums of both
#
# Steps: build (./gradlew jsBrowserDistribution, or `build` with --check: compile, ktlint, unit tests), the
# clean-room, CSP and retired-API checks (scripts/check.sh), the build's licence notices (scripts/dist.mjs writes them),
# every file index.html references present, the size budget, then the archives (deterministic: sorted entries, fixed
# owner, the commit's timestamp, gzip -n).
#
# Options:
#   --check          run ./gradlew build (compile, ktlint, unit tests in Chrome) instead of only the bundle
#   --skip-build     use the existing build/dist/js/productionExecutable
#   --smoke <port>   then serve the unpacked tarball with the prebuilt atrium-server (scripts/backend.sh <port>) and check
#                    that the app, a deep link, a lazy chunk, the fonts and the licence notices load
#
# Environment:
#   VERSION              default: the Gradle project version (build.gradle.kts)
#   OUT_DIR              default: build/release
#   BUDGET_INITIAL_JS    gzip bytes of atrium-<hash>.js, the only script on first load (default 1310720: 1.25 MiB)
#   BUDGET_INITIAL_CSS   gzip bytes of the stylesheets index.html links (default 98304: 96 KiB)
#   BUDGET_CHUNK         gzip bytes of any one lazily loaded chunk (default 262144: 256 KiB)
#   BUDGET_SITE          bytes of site/ uncompressed, without source maps or Pyodide (default 9437184: 9 MiB)
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
cd "$ATRIUM"

check=0
build=1
smoke=""
while [[ $# -gt 0 ]]; do
	case "$1" in
	--check) check=1; shift ;;
	--skip-build) build=0; shift ;;
	--smoke) smoke="${2:?--smoke needs a port}"; shift 2 ;;
	-h | --help) sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//'; exit 0 ;;
	*) echo "unknown option: $1" >&2; exit 2 ;;
	esac
done

log() { printf '[release] %s\n' "$*" >&2; }
die() { printf '[release] FAILED: %s\n' "$*" >&2; exit 1; }

gradle_version="$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)"
version="${VERSION:-$gradle_version}"
commit="$(git rev-parse --short=10 HEAD)"
dirty=""
[[ -z "$(git status --porcelain -- . ':!build' ':!e2e/node_modules')" ]] || dirty="-dirty"
name="atrium-$version-$commit$dirty"
out="${OUT_DIR:-$ATRIUM/build/release}"
work="$ATRIUM/build/release-work"
dist="$ATRIUM/build/dist/js/productionExecutable"
mtime="@$(git log -1 --format=%ct HEAD)"

tar_gz() { # <archive> <dir holding the top-level entry> <top-level entry> [tar options...]
	local archive="$1" dir="$2" top="$3"
	shift 3
	tar --sort=name --owner=0 --group=0 --numeric-owner --mtime="$mtime" "$@" -C "$dir" -cf - "$top" | gzip -n -9 >"$archive"
}
gz_size() { gzip -9 -c "$1" | wc -c; }
kib() { awk -v b="$1" 'BEGIN { printf "%.1f KiB", b / 1024 }'; }

# --- 1. Build and checks ---------------------------------------------------------------------------------------------
if [[ $build == 1 ]]; then
	task=jsBrowserDistribution
	[[ $check == 1 ]] && task=build
	log "$name: ./gradlew $task"
	./gradlew --console=plain -q "$task"
fi
entry="$(sed -n 's|.*<script src="/\(atrium-[0-9a-f]\{8\}\.js\)"></script>.*|\1|p' "$dist/index.html" 2>/dev/null)"
[[ -f "$dist/index.html" && -n "$entry" && -f "$dist/$entry" ]] || die "no finished production build in $dist (scripts/dist.mjs)"
[[ -f "$dist/licences/third-party.txt" && -f "$dist/licences/third-party.json" ]] || die "the build has no licence notices"

"$HERE/check.sh"

# Everything index.html loads must exist (absolute paths, served from the site root).
missing=0
while read -r ref; do
	[[ -f "$dist$ref" ]] || { log "index.html references a missing file: $ref"; missing=1; }
done < <(grep -oE '(href|src)="/[^"]*"' "$dist/index.html" | sed -E 's/^(href|src)="//; s/"$//')
[[ $missing == 0 ]] || die "index.html references missing files"

# --- 2. Size budget --------------------------------------------------------------------------------------------------
budget_js="${BUDGET_INITIAL_JS:-1310720}"
budget_css="${BUDGET_INITIAL_CSS:-98304}"
budget_chunk="${BUDGET_CHUNK:-262144}"
budget_site="${BUDGET_SITE:-9437184}"

js_gz="$(gz_size "$dist/$entry")"
css_gz=0
while read -r css; do
	css_gz=$((css_gz + $(gz_size "$dist$css")))
done < <(grep -oE 'href="/[^"]*\.css"' "$dist/index.html" | sed -E 's/^href="//; s/"$//')
chunk_max=0
chunk_max_name="-"
shopt -s nullglob
for c in "$dist"/chunks/*.js; do
	s="$(gz_size "$c")"
	if ((s > chunk_max)); then chunk_max=$s; chunk_max_name="chunks/$(basename "$c")"; fi
done
shopt -u nullglob
site_bytes="$(find "$dist" -type f ! -name '*.map' ! -path "$dist/pyodide/*" -printf '%s\n' | awk '{ s += $1 } END { print s + 0 }')"
chunks="$(find "$dist/chunks" -name '*.js' 2>/dev/null | wc -l)"

over=0
budget_row() { # <what> <bytes> <budget>
	local verdict=ok
	(($2 <= $3)) || { verdict=OVER; over=1; }
	printf '[release]   %-44s %12s   budget %12s   %s\n' "$1" "$(kib "$2")" "$(kib "$3")" "$verdict" >&2
}
log "size budget:"
budget_row "initial JS ($entry, gzip)" "$js_gz" "$budget_js"
budget_row "initial CSS (index.html stylesheets, gzip)" "$css_gz" "$budget_css"
budget_row "largest lazy chunk (gzip; $chunks chunks)" "$chunk_max" "$budget_chunk"
budget_row "site without source maps (raw)" "$site_bytes" "$budget_site"
[[ $over == 0 ]] || die "over the size budget (largest chunk: $chunk_max_name)"

# --- 3. Stage and pack -----------------------------------------------------------------------------------------------
rm -rf "$work"
mkdir -p "$work/$name/site" "$work/$name/licences" "$work/maps/$name/site" "$out"
# The files are the tested build, byte for byte. Source maps go to their own archive: unpacked over the same
# directory, they make the `sourceMappingURL` comments resolve again.
(cd "$dist" && find . -type f ! -name '*.map' -print0 | cpio -0pdm --quiet "$work/$name/site")
(cd "$dist" && find . -type f -name '*.map' -print0 | cpio -0pdm --quiet "$work/maps/$name/site")

cp "$dist/licences/third-party.txt" "$work/$name/licences/THIRD-PARTY-NOTICES.txt"
cp "$HERE/../NOTICES.md" "$work/$name/licences/NOTICES.md"
cp "$HERE/security-headers.env" "$work/$name/security-headers.env"

cat >"$work/$name/INSTALL.txt" <<EOF
Atrium $version ($commit$dirty)

Atrium is the web frontend of atrium-server (Atrium API v1). The server serves it from ATRIUM_FRONTEND_DIR, on the
same origin as the API, the realtime socket and the run streams.

  site/                  the static files: point ATRIUM_FRONTEND_DIR at this directory
  security-headers.env   ATRIUM_CSP, Atrium's Content-Security-Policy, in shell syntax: load it into the server's
                         environment (set -a; . ./security-headers.env; set +a) or send the same header from your
                         reverse proxy
  licences/              THIRD-PARTY-NOTICES.txt: every bundled library, the JetBrains Mono font and the Feather
                         icon geometry (also served at /licences/third-party.txt); NOTICES.md: the summary
  BUILD-INFO.txt         version, commit, sizes

Install next to an atrium-server install:

  tar -xzf $name.tar.gz
  set -a; . ./$name/security-headers.env; set +a
  ATRIUM_FRONTEND_DIR="\$PWD/$name/site" ATRIUM_SECRET_KEY=... ATRIUM_PUBLIC_URL=https://... <atrium-server>/bin/atrium-server

Updating Atrium is replacing site/; the server reads the files on each request, so open pages pick up the new
version on their next reload. Docs: docs/ADMIN.md in the source repository.
EOF

{
	echo "name: $name"
	echo "version: $version"
	echo "commit: $(git rev-parse HEAD)$dirty"
	echo "commit date: $(git log -1 --format=%cI HEAD)"
	echo "kotlin: $(sed -n 's/^kotlin = "\(.*\)"$/\1/p' gradle/libs.versions.toml)"
	echo "kotlin-wrappers: $(sed -n 's/^kotlin-wrappers = "\(.*\)"$/\1/p' gradle/libs.versions.toml)"
	echo "initial JS gzip bytes: $js_gz"
	echo "initial CSS gzip bytes: $css_gz"
	echo "largest chunk gzip bytes: $chunk_max"
	echo "lazy chunks: $chunks"
	echo "site bytes: $site_bytes"
	echo "files: $(find "$work/$name/site" -type f | wc -l)"
} >"$work/$name/BUILD-INFO.txt"

tar_gz "$out/$name.tar.gz" "$work" "$name"
tar_gz "$out/$name-sourcemaps.tar.gz" "$work/maps" "$name"
(cd "$out" && sha256sum -- "$name.tar.gz" "$name-sourcemaps.tar.gz" >"$name.sha256")

# The tarball as an operator unpacks it: the layout above, no source maps, and nowhere the name of the old server's
# origin project.
check_dir="$work/unpacked"
mkdir -p "$check_dir"
tar -xzf "$out/$name.tar.gz" -C "$check_dir"
site="$check_dir/$name/site"
for f in index.html "$entry" licences/third-party.txt licences/third-party.json favicon.svg; do [[ -f "$site/$f" ]] || die "tarball lacks site/$f"; done
[[ -z "$(find "$site" -name '*.map')" ]] || die "tarball contains source maps"
origin="$(sed -n "s/^pattern='\(.*\)'$/\1/p" "$HERE/check.sh")"
[[ -n "$origin" ]] || die "no name pattern in scripts/check.sh"
names="$(grep -rliE "$origin" "$site" | while read -r f; do
	# Long base64 runs are embedded data (decode tables, fonts): a case-insensitive name can occur in them by chance.
	perl -0777 -pe 's{[A-Za-z0-9+/=]{200,}}{}g' "$f" | grep -qiE "$origin" && echo "$f"
done || true)"
[[ -z "$names" ]] || die "the origin project's name appears in: $names"
log "$out/$name.tar.gz ($(kib "$(stat -c %s "$out/$name.tar.gz")"), $(find "$site" -type f | wc -l) files)"

# --- 4. Smoke test: the unpacked tarball served by the prebuilt backend ---------------------------------------------
if [[ -n "$smoke" ]]; then
	base="http://127.0.0.1:$smoke"
	stop() { "$HERE/backend.sh" "$smoke" stop >/dev/null 2>&1 || true; }
	trap stop EXIT
	ATRIUM_DIST="$site" "$HERE/backend.sh" "$smoke" start
	fetch() { # <path> <expected substring or -> : prints the body to a temp file and checks status 200
		local body="$work/smoke.body" code
		code="$(curl -sS -o "$body" -w '%{http_code}' "$base$1")"
		[[ "$code" == 200 ]] || die "smoke: GET $1 answered $code"
		[[ "$2" == - ]] || grep -qF -- "$2" "$body" || die "smoke: GET $1 lacks '$2'"
		log "smoke: GET $1 200"
	}
	fetch / "<script src=\"/$entry\"></script>"
	fetch /c/01920000-0000-7000-8000-000000000000 '<title>Atrium</title>'
	fetch "/$entry" -
	fetch "/$(cd "$site" && find chunks -name '*.js' | sort | head -1)" -
	fetch "/$(cd "$site" && find assets -name 'jetbrains-mono-latin-400-normal-*.woff2' | head -1)" -
	fetch /licences/third-party.txt 'SIL OPEN FONT LICENSE Version 1.1'
	headers="$(curl -sS -D - -o /dev/null "$base/")"
	grep -qi "^content-security-policy: default-src 'self'" <<<"$headers" || die "smoke: / is served without Atrium's CSP header"
	log "smoke: ok (CSP header present)"
	stop
	trap - EXIT
fi
rm -rf "$work"
log "done: $out"
ls -l "$out" >&2

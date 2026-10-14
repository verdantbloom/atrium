#!/usr/bin/env bash
# Pyodide (MPL-2.0, https://pyodide.org) for running Python in the browser: the Run button on code blocks and the code
# interpreter's `browser_code` requests (atrium-server spec/features/code.md). Atrium loads it from the same origin,
# `/pyodide/` by default (`<meta name="atrium-pyodide-base">` in index.html changes that); nothing comes from a CDN.
#
#   scripts/pyodide.sh fetch          download the pinned core package into .tools/pyodide/<version>/ (checked against
#                                     the registry's sha512), derive pyodide.asm.js, point .tools/pyodide/current at it
#   scripts/pyodide.sh link [dir]     serve it from a frontend build: a hard-linked copy in <dir>/pyodide/ (default dir:
#                                     build/dist/js/productionExecutable). Not a symlink: a rebuild empties <dir>, and
#                                     would delete the copy in .tools through a symlink.
#   scripts/pyodide.sh path           print the directory of the current copy (empty and exit 1 when missing)
#
# Atrium runs Python in a sandboxed iframe (opaque origin) whose worker can only load classic scripts from Atrium's own
# origin: an opaque origin gets no CORS answer for module scripts, and Atrium's CSP allows no blob: scripts and no eval.
# So the copy also has pyodide.asm.js, a classic-script form of the ES module pyodide.asm.mjs: `import.meta.url` becomes
# `self.__atriumPyodideAsmUrl` and the default export `self.__atriumCreatePyodideModule` (features/messagerender).
#
# The npm package is Pyodide's core (interpreter and standard library, ~14 MB). Packages such as numpy or matplotlib
# come from the full release (pyodide-<version>.tar.bz2 on GitHub): unpack it into the same folder to offer them.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ATRIUM="$(dirname "$HERE")"
VERSION="${PYODIDE_VERSION:-314.0.7}"
SHA512="${PYODIDE_SHA512:-0YvXxEhfEdpLfb/XkM2BFAeMROq0iMUX2bzzH9pOttyMcWkwq+HbE5uyuGD82LN7y2q+SNvi/6V5JEsOlD2R1A==}"
TOOLS="$ATRIUM/.tools/pyodide"
DEST="$TOOLS/$VERSION"

# classic <dir>: write <dir>/pyodide.asm.js from <dir>/pyodide.asm.mjs (it must have exactly 3 `import.meta.url` and
# 1 default export, else the conversion is out of date for this version).
classic() {
	python3 - "$1/pyodide.asm.mjs" "$1/pyodide.asm.js" <<'PY'
import sys
src = open(sys.argv[1], encoding="utf-8").read()
meta, export = "import.meta.url", "export default _createPyodideModule;"
if src.count(meta) != 3 or src.count("import.meta") != 3 or src.count(export) != 1:
    sys.exit("pyodide.sh: pyodide.asm.mjs has an unexpected shape; update the classic-script conversion")
out = src.replace(meta, "self.__atriumPyodideAsmUrl").replace(export, "self.__atriumCreatePyodideModule = _createPyodideModule;")
open(sys.argv[2], "w", encoding="utf-8").write(out)
PY
}

fetch() {
	if [ -f "$DEST/pyodide.mjs" ] && [ -f "$DEST/pyodide.asm.wasm" ]; then
		[ -f "$DEST/pyodide.asm.js" ] || classic "$DEST"
		ln -sfn "$VERSION" "$TOOLS/current"
		echo "pyodide.sh: Pyodide $VERSION is in $DEST" >&2
		return
	fi
	local tmp
	tmp="$(mktemp -d)"
	trap 'rm -rf "$tmp"' RETURN
	mkdir "$tmp/download" "$tmp/unpacked"
	echo "pyodide.sh: downloading pyodide@$VERSION from the npm registry" >&2
	curl -fsSL --retry 3 -o "$tmp/download/pyodide.tgz" "https://registry.npmjs.org/pyodide/-/pyodide-$VERSION.tgz"
	local got
	got="$(openssl dgst -sha512 -binary "$tmp/download/pyodide.tgz" | base64 -w0)"
	if [ "$got" != "$SHA512" ]; then
		echo "pyodide.sh: checksum mismatch for pyodide-$VERSION.tgz (got sha512-$got)" >&2
		exit 1
	fi
	tar -xzf "$tmp/download/pyodide.tgz" -C "$tmp/unpacked" --no-same-owner --no-same-permissions
	mkdir -p "$DEST"
	# Only the runtime files: the interpreter, the standard library, the lock file, and the licence notice.
	for f in pyodide.mjs pyodide.js pyodide.asm.mjs pyodide.asm.wasm python_stdlib.zip pyodide-lock.json package.json README.md; do
		[ -f "$tmp/unpacked/package/$f" ] && cp "$tmp/unpacked/package/$f" "$DEST/$f"
	done
	classic "$DEST"
	ln -sfn "$VERSION" "$TOOLS/current"
	echo "pyodide.sh: Pyodide $VERSION is in $DEST" >&2
}

link() {
	local dir="${1:-$ATRIUM/build/dist/js/productionExecutable}"
	[ -f "$TOOLS/current/pyodide.mjs" ] || { echo "pyodide.sh: no Pyodide yet; run scripts/pyodide.sh fetch" >&2; exit 1; }
	[ -f "$TOOLS/current/pyodide.asm.js" ] || classic "$TOOLS/current"
	[ -d "$dir" ] || { echo "pyodide.sh: no frontend build at $dir" >&2; exit 1; }
	local src
	src="$(cd "$TOOLS/current" && pwd -P)"
	[ -L "$dir/pyodide" ] && rm "$dir/pyodide"
	rm -rf "$dir/pyodide"
	mkdir -p "$dir/pyodide"
	cp -l "$src"/* "$dir/pyodide/" 2>/dev/null || cp "$src"/* "$dir/pyodide/"
	echo "pyodide.sh: $dir/pyodide/ has Pyodide $(basename "$src")" >&2
}

case "${1:-fetch}" in
fetch) fetch ;;
link) link "${2:-}" ;;
path)
	if [ -f "$TOOLS/current/pyodide.mjs" ]; then cd "$TOOLS/current" && pwd -P; else exit 1; fi
	;;
*)
	echo "usage: pyodide.sh fetch | link [dir] | path" >&2
	exit 2
	;;
esac

// Finish the production build in place (run by Gradle after `jsBrowserDistribution`, so by every build):
//
//   node scripts/dist.mjs [dist]        (default build/dist/js/productionExecutable)
//
// 1. Cache-busting names. The entry script becomes `atrium-<hash>.js` (with its source map and licence comments) and
//    the stylesheets index.html lists become one `css/atrium-<hash>.css`, in the same order; index.html points at
//    both. atrium-server caches files whose name carries a content hash for a year and revalidates index.html on every
//    load (features/platform.md rule 11), so a new release is picked up at once and nothing is fetched twice. Lazy
//    chunks (`chunks/<id>-<hash>.js`) and fonts (`assets/`) are hashed by webpack already. The Python sandbox's two
//    scripts keep fixed names (the app asks for them by name); they are revalidated on each use.
// 2. Third-party notices: licences/third-party.txt and third-party.json (scripts/licences.mjs).
// 3. Sizes: build/reports/bundle-sizes.txt (raw and gzip of everything the browser may load).
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { writeNotices } from './licences.mjs';

const ATRIUM = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DIST = path.resolve(process.argv[2] || path.join(ATRIUM, 'build/dist/js/productionExecutable'));
const fail = (msg) => {
  console.error(`dist.mjs: ${msg}`);
  process.exit(1);
};
const hash = (buf) => crypto.createHash('sha256').update(buf).digest('hex').slice(0, 8);
const rel = (f) => path.relative(DIST, f);

const indexFile = path.join(DIST, 'index.html');
if (!fs.existsSync(indexFile)) fail(`no build in ${DIST}`);
let index = fs.readFileSync(indexFile, 'utf8');
if (!index.includes('<script src="/atrium.js"></script>')) {
  // Already finished (the copy task was up to date): nothing to do but the notices and the report.
  if (!/<script src="\/atrium-[0-9a-f]{8}\.js"><\/script>/.test(index)) fail('index.html has no entry script');
} else {
  // --- Stylesheets: one file, in index.html's order -----------------------------------------------------------------
  const links = [...index.matchAll(/^[ \t]*<link rel="stylesheet" href="(\/[^"]+\.css)">\n/gm)];
  if (links.length < 2) fail('index.html lists no stylesheets');
  const css = links
    .map(([, href]) => {
      const f = path.join(DIST, href);
      if (!fs.existsSync(f)) fail(`index.html links ${href}, which is not in the build`);
      return `/* ${href} */\n${fs.readFileSync(f, 'utf8').trim()}\n`;
    })
    .join('\n');
  for (const old of fs.readdirSync(path.join(DIST, 'css')).filter((f) => /^atrium-[0-9a-f]{8}\.css$/.test(f))) {
    fs.rmSync(path.join(DIST, 'css', old));
  }
  const cssName = `/css/atrium-${hash(css)}.css`;
  fs.writeFileSync(path.join(DIST, cssName), css);
  for (const [, href] of links) fs.rmSync(path.join(DIST, href));
  // Keep the first link's place (and the comments around the list); drop the others.
  let first = true;
  index = index.replace(/^([ \t]*)<link rel="stylesheet" href="\/[^"]+\.css">\n/gm, (_, indent) => {
    if (!first) return '';
    first = false;
    return `${indent}<link rel="stylesheet" href="${cssName}">\n`;
  });
  index = index.replace(/^[ \t]*<!-- One stylesheet per feature[^\n]*-->\n/m, '');

  // --- Entry script ----------------------------------------------------------------------------------------------------
  const js = path.join(DIST, 'atrium.js');
  if (!fs.existsSync(js)) fail('no atrium.js in the build');
  for (const old of fs.readdirSync(DIST).filter((f) => /^atrium-[0-9a-f]{8}\.js/.test(f))) fs.rmSync(path.join(DIST, old));
  let code = fs.readFileSync(js, 'utf8');
  const name = `atrium-${hash(code)}.js`;
  code = code
    .replace('/*! For license information please see atrium.js.LICENSE.txt */', `/*! For license information please see ${name}.LICENSE.txt */`)
    .replace(/\/\/# sourceMappingURL=atrium\.js\.map\s*$/, `//# sourceMappingURL=${name}.map\n`);
  fs.writeFileSync(path.join(DIST, name), code);
  fs.rmSync(js);
  if (fs.existsSync(`${js}.map`)) {
    const map = JSON.parse(fs.readFileSync(`${js}.map`, 'utf8'));
    map.file = name;
    fs.writeFileSync(path.join(DIST, `${name}.map`), JSON.stringify(map));
    fs.rmSync(`${js}.map`);
  }
  if (fs.existsSync(`${js}.LICENSE.txt`)) fs.renameSync(`${js}.LICENSE.txt`, path.join(DIST, `${name}.LICENSE.txt`));
  index = index.replace('<script src="/atrium.js"></script>', `<script src="/${name}"></script>`);
  fs.writeFileSync(indexFile, index);
}

// --- Notices -----------------------------------------------------------------------------------------------------------
let notices;
try {
  notices = writeNotices(DIST);
} catch (e) {
  fail(e.message);
}

// --- Sizes -------------------------------------------------------------------------------------------------------------
function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = path.join(dir, e.name);
    return e.isDirectory() ? walk(p) : [p];
  });
}
const shipped = walk(DIST).filter((f) => !f.endsWith('.map') && !rel(f).startsWith('pyodide/'));
const size = (f) => {
  const b = fs.readFileSync(f);
  return { raw: b.length, gz: zlib.gzipSync(b, { level: 9 }).length };
};
const kb = (n) => `${(n / 1024).toFixed(1)} KiB`.padStart(11);
const groups = [
  ['Entry script (every page)', (f) => /^atrium-[0-9a-f]{8}\.js$/.test(rel(f))],
  ['Stylesheet (every page)', (f) => /^css\/atrium-[0-9a-f]{8}\.css$/.test(rel(f))],
  ['Lazy chunks (loaded when needed)', (f) => rel(f).startsWith('chunks/') && f.endsWith('.js')],
  ['Fonts and KaTeX assets', (f) => rel(f).startsWith('assets/')],
  ['Python sandbox scripts (on first Run)', (f) => rel(f).startsWith('features/') && f.endsWith('.js')],
  ['Other (index.html, notices, icons, licence comments)', () => true],
];
const seen = new Set();
const lines = ['Atrium production build: sizes (raw / gzip -9)', ''];
let total = { raw: 0, gz: 0 };
for (const [label, test] of groups) {
  const files = shipped.filter((f) => !seen.has(f) && test(f));
  files.forEach((f) => seen.add(f));
  const sizes = files.map((f) => ({ f, ...size(f) })).sort((a, b) => b.raw - a.raw);
  const sum = sizes.reduce((a, s) => ({ raw: a.raw + s.raw, gz: a.gz + s.gz }), { raw: 0, gz: 0 });
  total = { raw: total.raw + sum.raw, gz: total.gz + sum.gz };
  lines.push(`${label}: ${files.length} files, ${kb(sum.raw).trim()} / ${kb(sum.gz).trim()}`);
  if (files.length <= 20 && !label.startsWith('Other')) for (const s of sizes) lines.push(`  ${kb(s.raw)} ${kb(s.gz)}  ${rel(s.f)}`);
}
lines.push('', `Total: ${kb(total.raw).trim()} / ${kb(total.gz).trim()} (without source maps and without Pyodide)`);
const report = path.join(ATRIUM, 'build/reports/bundle-sizes.txt');
fs.mkdirSync(path.dirname(report), { recursive: true });
fs.writeFileSync(report, `${lines.join('\n')}\n`);
console.error(`dist.mjs: ${lines[2]}; ${lines[lines.length - 1]}`);
console.error(`dist.mjs: notices for ${notices.npm.length} npm packages, ${notices.kotlin.length} Kotlin libraries, ${notices.runtime.length} run-time components; sizes in ${path.relative(ATRIUM, report)}`);

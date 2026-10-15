// Atrium's third-party notices: every component Atrium ships or loads, with its licence. `scripts/dist.mjs` (run by
// `./gradlew jsBrowserDistribution`, so by every build) writes them into the build as `licences/third-party.txt` (the
// texts) and `licences/third-party.json` (the list the in-app /licences page shows); release.sh ships the text.
//
//   node scripts/licences.mjs [dist]    regenerate them in a build (default build/dist/js/productionExecutable)
//
// What is listed, and how it is found:
// - npm packages: exactly the ones with code in the production bundle, read from its source maps
//   (<dist>/**/*.map: every `node_modules/<pkg>/...` source), plus webpack's runtime. Each with its version, declared
//   licence and the licence file shipped in the package.
// - Kotlin libraries: the resolved `jsRuntimeClasspath` with the licences their POMs declare (the Gradle task
//   `atriumKotlinLicences` writes build/licences/kotlin.json; ATRIUM_KOTLIN_LICENCES points elsewhere).
// - Components loaded at run time from this server, not bundled: Pyodide (scripts/pyodide.sh), with the CPython it
//   contains.
// - Work adapted in Atrium's own code (licences/*.txt in this repo): Feather's icon geometry in core/ui/Icons.kt.
// - The licence comments webpack extracted from the bundle (*.LICENSE.txt), verbatim: they also cover code that a
//   package embeds from another project (DOMPurify carries Babel's regenerator runtime).
// The server's origin notice is not in this file: it is on the licences page and in the release tarball's
// licences/ (release.sh), so the app's own files never name the origin project (scripts/check.sh).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ATRIUM = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const NM = path.join(ATRIUM, 'build/js/node_modules');

const fail = (msg) => {
  throw new Error(`licences.mjs: ${msg}`);
};

function walk(dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = path.join(dir, e.name);
    return e.isDirectory() ? walk(p) : [p];
  });
}

/**
 * The notices of the build in `dist`: `{ text, json }` (third-party.txt and third-party.json). `kotlinJson`: the output
 * of the Gradle task `atriumKotlinLicences`.
 */
export function notices(dist, kotlinJson = process.env.ATRIUM_KOTLIN_LICENCES || path.join(ATRIUM, 'build/licences/kotlin.json')) {
  const distFiles = walk(dist);
  if (!distFiles.some((f) => /\/atrium(-[0-9a-f]{8})?\.js\.map$/.test(f))) fail(`no production build with source maps in ${dist} (./gradlew jsBrowserDistribution)`);

  // --- npm: the packages whose files are in the bundle -----------------------------------------------------------------
  // Package directories relative to build/js/node_modules. A nested copy (a/node_modules/b) that is installed is its own
  // entry; a nested path that isn't installed comes from a package's own source map (markdown-it's dist embeds
  // `entities`, and its map still says markdown-it/node_modules/entities), and is credited to the top-level package.
  const bundled = new Set(['webpack']); // the module loader webpack writes into every bundle (webpack:///webpack/...)
  for (const map of distFiles.filter((f) => f.endsWith('.map'))) {
    for (const src of JSON.parse(fs.readFileSync(map, 'utf8')).sources) {
      const first = src.indexOf('node_modules/');
      if (first < 0) continue;
      const rel = src.slice(first + 'node_modules/'.length);
      const last = rel.lastIndexOf('node_modules/');
      const outer = last < 0 ? '' : rel.slice(0, last + 'node_modules/'.length);
      const parts = rel.slice(outer.length).split('/');
      const name = parts[0].startsWith('@') ? `${parts[0]}/${parts[1]}` : parts[0];
      bundled.add(outer && fs.existsSync(path.join(NM, outer + name, 'package.json')) ? outer + name : name);
    }
  }

  const licenceFile = (dir) => fs.readdirSync(dir).filter((f) => /^(licen[cs]e|copying)([-.][\w.-]*)?$/i.test(f)).sort()[0];
  const npm = [...bundled].sort().map((rel) => {
    const dir = path.join(NM, rel);
    const pkgFile = path.join(dir, 'package.json');
    if (!fs.existsSync(pkgFile)) fail(`${rel} is in the bundle but not in ${NM}`);
    const pkg = JSON.parse(fs.readFileSync(pkgFile, 'utf8'));
    const name = pkg.name || rel;
    const licence = typeof pkg.license === 'string' ? pkg.license : pkg.license?.type;
    const file = licenceFile(dir);
    if (!licence || !file) fail(`${rel}: no declared licence or no licence file; add it by hand to this script`);
    const repo = typeof pkg.repository === 'string' ? pkg.repository : pkg.repository?.url;
    return {
      name,
      version: pkg.version,
      licence,
      homepage: (pkg.homepage || repo || '').replace(/^git\+/, ''),
      text: fs.readFileSync(path.join(dir, file), 'utf8').trim(),
    };
  }).sort((a, b) => a.name.localeCompare(b.name) || a.version.localeCompare(b.version));

  // --- Kotlin: the resolved jsRuntimeClasspath ------------------------------------------------------------------------
  if (!fs.existsSync(kotlinJson)) fail(`no ${kotlinJson} (./gradlew atriumKotlinLicences)`);
  const modules = JSON.parse(fs.readFileSync(kotlinJson, 'utf8'))
    .filter((m) => m.group !== 'atrium' && !m.name.endsWith('-bom'));
  const names = new Set(modules.map((m) => `${m.group}:${m.name}`));
  // Gradle metadata lists a library twice (`x` and its platform variant `x-js`): keep one row.
  const kotlin = modules.filter((m) => !(m.name.endsWith('-js') && names.has(`${m.group}:${m.name.slice(0, -3)}`)));
  for (const m of kotlin) {
    if (!m.licences.length) fail(`${m.group}:${m.name} declares no licence in its POM`);
    if (!m.licences.every((l) => /apache/i.test(l.name))) fail(`${m.group}:${m.name}: not Apache-2.0 (${JSON.stringify(m.licences)}); add its text`);
  }
  const apache = fs.readFileSync(path.join(NM, 'kotlin-web-helpers/LICENSE'), 'utf8').trim();
  if (!/Apache License\s+Version 2\.0/.test(apache)) fail('kotlin-web-helpers/LICENSE is not the Apache-2.0 text');

  // --- Loaded at run time from this server (not in the bundle) ---------------------------------------------------------
  const pyodideVersion = /VERSION="\$\{PYODIDE_VERSION:-([^}]+)\}"/.exec(fs.readFileSync(path.join(ATRIUM, 'scripts/pyodide.sh'), 'utf8'))?.[1];
  if (!pyodideVersion) fail('no pinned Pyodide version in scripts/pyodide.sh');
  // The Pyodide package declares MPL-2.0 but ships no licence file; the text is the MPL 2.0 as DOMPurify ships it.
  const mpl = fs.readFileSync(path.join(NM, 'dompurify/LICENSE-MPL'), 'utf8').trim();
  if (!/^Mozilla Public License Version 2\.0/.test(mpl)) fail('dompurify/LICENSE-MPL is not the MPL-2.0 text');
  const runtime = [
    {
      name: 'pyodide',
      version: pyodideVersion,
      licence: 'MPL-2.0',
      homepage: 'https://github.com/pyodide/pyodide',
      use: 'Python in the browser (loaded from /pyodide/ on first use)',
      text: mpl,
    },
    {
      name: 'CPython (inside Pyodide)',
      version: '3',
      licence: 'PSF-2.0',
      homepage: 'https://docs.python.org/3/license.html',
      use: 'the Python interpreter and standard library Pyodide is built from',
      text: 'Python Software Foundation License Version 2. The full text, with the history of the software and the\n' +
        'licences of the components it includes, is at https://docs.python.org/3/license.html.',
    },
  ];

  // --- Adapted in Atrium's own code (see NOTICES.md) ------------------------------------------------------------------
  const feather = fs.readFileSync(path.join(ATRIUM, 'licences/feather-MIT.txt'), 'utf8').trim();
  if (!/^The MIT License/.test(feather)) fail('licences/feather-MIT.txt is not the MIT text');
  const adapted = [
    {
      name: 'Feather',
      version: '4',
      licence: 'MIT',
      homepage: 'https://feathericons.com',
      use: 'the geometry of many of the line icons (core/ui/Icons.kt), redrawn as path data',
      text: feather,
    },
  ];

  // --- Licence comments kept in the bundle -----------------------------------------------------------------------------
  // One entry per distinct comment, sorted (chunk file names carry content hashes, so they are left out).
  const comments = [
    ...new Set(
      distFiles
        .filter((f) => f.endsWith('.LICENSE.txt'))
        .flatMap((f) => fs.readFileSync(f, 'utf8').split(/\n\s*\n(?=\/\*)/))
        .map((c) => c.trim())
        .filter(Boolean),
    ),
  ].sort();

  // --- Write -----------------------------------------------------------------------------------------------------------
  const rule = '='.repeat(100);
  const section = (title) => `${rule}\n${title}\n${rule}\n`;
  let out = 'Atrium: third-party notices\n';
  out += `${rule}\n\n`;
  out += 'Atrium bundles the components below. Each is listed with its licence text.\n';
  out += `Generated by scripts/licences.mjs: ${npm.length} npm packages, ${kotlin.length} Kotlin libraries, ${runtime.length} components loaded at run time, ${adapted.length} adapted in Atrium's code.\n\n`;
  out += section('Contents');
  out += 'Kotlin libraries (Apache License 2.0):\n';
  out += kotlin.map((m) => `  ${m.group}:${m.name} ${m.version}`).join('\n') + '\n';
  out += 'npm packages:\n';
  out += npm.map((p) => `  ${p.name} ${p.version} (${p.licence})`).join('\n') + '\n';
  out += 'Loaded at run time from this server:\n';
  out += runtime.map((p) => `  ${p.name} ${p.version} (${p.licence})`).join('\n') + '\n';
  out += "Adapted in Atrium's own code:\n";
  out += adapted.map((p) => `  ${p.name} ${p.version} (${p.licence}): ${p.use}`).join('\n') + '\n\n';
  out += section('Kotlin libraries: Apache License 2.0');
  for (const m of kotlin) out += `- ${m.group}:${m.name} ${m.version}${m.url ? `  ${m.url}` : ''}\n`;
  out += `\n${apache}\n\n`;
  for (const p of npm) {
    out += section(`${p.name} ${p.version} (${p.licence})${p.homepage ? `\n${p.homepage}` : ''}`);
    out += `${p.text}\n\n`;
  }
  for (const p of runtime) {
    out += section(`${p.name} ${p.version} (${p.licence}), loaded at run time\n${p.homepage}`);
    out += `${p.text}\n\n`;
  }
  for (const p of adapted) {
    out += section(`${p.name} ${p.version} (${p.licence}), adapted in Atrium's code\n${p.homepage}`);
    out += `${p.text}\n\n`;
  }
  out += section('Licence comments preserved in the bundled JavaScript');
  out += `${comments.join('\n\n')}\n`;

  const json = {
    kotlin: kotlin.map((m) => ({ name: `${m.group}:${m.name}`, version: m.version, licence: 'Apache-2.0', homepage: m.url || '' })),
    npm: npm.map((p) => ({ name: p.name, version: p.version, licence: p.licence, homepage: p.homepage })),
    runtime: runtime.map(({ text, ...p }) => p),
    adapted: adapted.map(({ text, ...p }) => p),
  };
  return { text: out, json };
}

/** Write the notices of `dist` into `dist/licences/`. */
export function writeNotices(dist) {
  const { text, json } = notices(dist);
  fs.mkdirSync(path.join(dist, 'licences'), { recursive: true });
  fs.writeFileSync(path.join(dist, 'licences/third-party.txt'), text);
  fs.writeFileSync(path.join(dist, 'licences/third-party.json'), `${JSON.stringify(json, null, 1)}\n`);
  return json;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === path.resolve(process.argv[1])) {
  const dist = path.resolve(process.argv[2] || path.join(ATRIUM, 'build/dist/js/productionExecutable'));
  try {
    const json = writeNotices(dist);
    console.error(`licences.mjs: ${json.npm.length} npm packages, ${json.kotlin.length} Kotlin libraries, ${json.runtime.length} run-time components -> ${path.relative(process.cwd(), path.join(dist, 'licences'))}`);
  } catch (e) {
    console.error(e.message);
    process.exit(1);
  }
}

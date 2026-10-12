// Regenerate src/jsMain/resources/licences/third-party.txt: the licence texts of everything Atrium ships.
//
//   node atrium/scripts/licences.mjs      (after ./gradlew kotlinNpmInstall or any build)
//
// npm: the runtime dependencies of build/js/packages/atrium/package.json and their dependencies (walked through
// build/js/node_modules). Kotlin libraries (Apache-2.0) are listed with the Apache text.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ATRIUM = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const NM = path.join(ATRIUM, 'build/js/node_modules');
const ROOT = JSON.parse(fs.readFileSync(path.join(ATRIUM, 'build/js/packages/atrium/package.json'), 'utf8'));
const OUT = path.join(ATRIUM, 'src/jsMain/resources/licences/third-party.txt');

const seen = new Map();
const queue = Object.keys(ROOT.dependencies || {});
while (queue.length) {
  const name = queue.shift();
  if (seen.has(name)) continue;
  const dir = path.join(NM, name);
  const pkgFile = path.join(dir, 'package.json');
  if (!fs.existsSync(pkgFile)) continue;
  const pkg = JSON.parse(fs.readFileSync(pkgFile, 'utf8'));
  const licenceFile = fs.readdirSync(dir).find((f) => /^(licen[cs]e|copying)(\.(md|txt))?$/i.test(f));
  seen.set(name, {
    name,
    version: pkg.version,
    licence: typeof pkg.license === 'string' ? pkg.license : pkg.license?.type || 'see text',
    text: licenceFile ? fs.readFileSync(path.join(dir, licenceFile), 'utf8').trim() : null,
    homepage: pkg.homepage || (typeof pkg.repository === 'string' ? pkg.repository : pkg.repository?.url) || '',
  });
  for (const dep of Object.keys(pkg.dependencies || {})) queue.push(dep);
}

const apache = fs.readFileSync(path.join(NM, 'kotlin-web-helpers/LICENSE'), 'utf8').trim();
const kotlinLibs = [
  'Kotlin standard library (org.jetbrains.kotlin:kotlin-stdlib-js)',
  'kotlinx.coroutines (org.jetbrains.kotlinx:kotlinx-coroutines-core)',
  'kotlinx.serialization (org.jetbrains.kotlinx:kotlinx-serialization-json)',
  'Kotlin Wrappers (org.jetbrains.kotlin-wrappers: kotlin-react, kotlin-react-dom, kotlin-browser, kotlin-web, kotlin-js)',
];

const rule = '='.repeat(100);
let out = `Atrium: third-party notices\n${rule}\n\nAtrium bundles the components below. Each is listed with its licence text.\n\n`;
out += `${rule}\nKotlin libraries: Apache License 2.0, Copyright JetBrains s.r.o. and contributors\n${rule}\n`;
out += kotlinLibs.map((l) => `- ${l}`).join('\n') + `\n\n${apache}\n\n`;
for (const p of [...seen.values()].sort((a, b) => a.name.localeCompare(b.name))) {
  out += `${rule}\n${p.name} ${p.version} (${p.licence})${p.homepage ? `\n${p.homepage}` : ''}\n${rule}\n`;
  out += `${p.text || `Licensed under ${p.licence}.`}\n\n`;
}
fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, out);
console.error(`licences.mjs: ${seen.size} npm packages + ${kotlinLibs.length} Kotlin libraries -> ${path.relative(process.cwd(), OUT)}`);

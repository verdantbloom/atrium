// Skills e2e (1/2), as the admin: Workspace › Skills on Atrium API v1 (atrium-server spec/features/skills.md). Empty
// state; create (validation, the id from the name; SKILL-1), a taken id (SKILL-3); the skill's page (instructions as
// Markdown, no files); files: add (SKILL-7), download (SKILL-8), delete (SKILL-11); edit (SKILL-6) and a stale save;
// turn off and on, search and filter (SKILL-19); export (SKILL-17); import a folder (SKILL-12) and a zip with a chosen
// id (SKILL-13), a refused zip (SKILL-14), a taken id on import (SKILL-3); delete (SKILL-24).
//
//   node e2e/skills/1-skills.mjs http://127.0.0.1:22446
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor, waitPath } from '../lib.mjs';
import { unzip, zip } from './zip.js';

const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../reports/ar-workspace', import.meta.url).pathname;
const FAILS = new URL('../../build/e2e-fail/skills', import.meta.url).pathname;
const DESKTOP_ONLY = { sizes: [['1440', { width: 1440, height: 900 }]] };
const shot = (name, opts) => shots(s, SHOTS, `skills-${name}`, opts);
const s = await launch(process.argv[2], { tag: 'skills', out: FAILS });
const { page } = s;
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-skills-'));
const downloads = path.join(tmp, 'downloads');
fs.mkdirSync(downloads);

// the whole page: dialogs render outside #main
const mainText = () => page.evaluate(() => document.body.innerText);
const expectText = (re, timeout = 15000) => waitFor(async () => re.test(await mainText()), { timeout, what: `text ${re}` });
const toast = (re) => waitFor(async () => (await page.$$eval('[data-testid="toast"], .ui-toast', (els) => els.map((e) => e.innerText))).some((t) => re.test(t)), { what: `toast ${re}` });
const rows = () => page.$$eval('[data-testid="skills-row"]', (els) => els.map((e) => e.dataset.slug));
const ROW = (slug) => `[data-testid="skills-row"][data-slug="${slug}"]`;

async function fill(sel, value) {
  await page.$eval(sel, (e) => e.select?.());
  await page.focus(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  if (value) await page.type(sel, value);
}

async function openList() {
  await s.goto('/workspace/skills', { waitFor: '[data-testid="skills-page"]' });
  await waitFor(async () => !(await page.$('[data-testid="skills-page"] .ui-skeleton')), { what: 'list loaded' });
  await s.idle();
}

/** A folder on disk ({ rel: content }) under a fresh temp dir; returns its path. */
function folder(name, files) {
  const dir = path.join(fs.mkdtempSync(path.join(tmp, 'f-')), name);
  for (const [rel, content] of Object.entries(files)) {
    fs.mkdirSync(path.dirname(path.join(dir, rel)), { recursive: true });
    fs.writeFileSync(path.join(dir, rel), content);
  }
  return dir;
}

async function openImport() {
  await page.click('[data-testid="skills-import-open"]');
  await page.waitForSelector('[data-testid="skills-import"]', { visible: true });
  await sleep(250);
}

let err;
try {
  const seed = await seeder(s.BASE);
  const skillBy = async (slug) => (await seed.call('GET', `/api/v1/skills?q=${encodeURIComponent(slug)}&limit=50`)).items.find((x) => x.slug === slug);
  const cdp = await page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });

  await s.step('the sidebar opens Skills; an empty list explains them', async () => {
    await signIn(s);
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await page.click('#main a[href="/workspace/skills"], [data-testid="sidebar"] a[href="/workspace/skills"]');
    await page.waitForSelector('[data-testid="skills-page"]', { visible: true });
    await expectText(/No skills yet/);
    await shot('empty');
    await axe(s, 'empty list');
  });

  let id;
  await s.step('SKILL-1 create: the problems first, then a skill with its id from the name', async () => {
    await page.click('[data-testid="skills-new"]');
    await waitPath(s, /^\/workspace\/skills\/new$/);
    await page.waitForSelector('#skill-name', { visible: true });
    await page.click('[data-testid="skill-save"]');
    await expectText(/Give the skill a name/);
    await page.type('#skill-name', 'Release notes');
    if ((await page.$eval('#skill-slug', (e) => e.value)) !== 'release-notes') throw new Error('the id did not follow the name');
    await page.type('#skill-description', 'Use when someone asks for release notes or a changelog.');
    await page.type('#skill-instructions', '# Steps\n\n1. Read the merged changes.\n2. Group them as **Added**, **Fixed**, **Changed**.');
    await page.type('#skill-tags', 'writing');
    await shot('editor', DESKTOP_ONLY);
    await axe(s, 'editor');
    await noSidewaysScroll(s, 'editor');
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await waitPath(s, /^\/workspace\/skills\/[0-9a-f-]{36}$/);
    id = new URL(page.url()).pathname.split('/').pop();
    await toast(/Skill Release notes created/);
    await page.waitForSelector('[data-testid="skill-instructions"] strong', { visible: true });
    const sk = await seed.call('GET', `/api/v1/skills/${id}`);
    const got = { slug: sk.slug, version: sk.version, myAccess: sk.myAccess, everyone: sk.access.everyone, files: sk.files.length, fileCount: sk.fileCount, tags: sk.tags.join() };
    const want = { slug: 'release-notes', version: 1, myAccess: 'owner', everyone: 'none', files: 0, fileCount: 0, tags: 'writing' };
    if (JSON.stringify(got) !== JSON.stringify(want)) throw new Error(`stored ${JSON.stringify(got)}`);
  });

  await s.step('SKILL-3 an id another skill uses is refused next to the id', async () => {
    await s.goto('/workspace/skills/new', { waitFor: '#skill-name' });
    await page.type('#skill-name', 'Release notes');
    await page.type('#skill-description', 'A second one.');
    await page.type('#skill-instructions', 'Again.');
    s.expectHttp(409, /^\/api\/v1\/skills$/, 'POST');
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await expectText(/Another skill already uses this id/);
    // ids the server would refuse are explained before sending (SKILL-4)
    await fill('#skill-slug', 'a--b');
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await waitFor(async () => !/Another skill already uses this id/.test(await mainText()) && /letters, digits and hyphens|hyphen/i.test(await mainText()), { what: 'slug rule shown' });
  });

  await s.step("the skill's page; SKILL-7 / SKILL-8 / SKILL-11 add a file, download it, delete it", async () => {
    await s.goto(`/workspace/skills/${id}`, { waitFor: '[data-testid="skill-page"]' });
    await s.idle();
    await expectText(/No files\./);
    await page.type('#skill-file-path', 'templates/report.md');
    const body = '# Release {{version}}\n\n## Added\n';
    const file = path.join(tmp, 'report.md');
    fs.writeFileSync(file, body);
    await (await page.$('[data-testid="skill-file-input"]')).uploadFile(file);
    await page.$eval('[data-testid="skill-file-save"]', (b) => b.click());
    await toast(/Saved templates\/report\.md/);
    await page.waitForSelector('[data-testid="skill-file"][data-path="templates/report.md"]', { visible: true });
    const f = (await seed.call('GET', `/api/v1/skills/${id}`)).files.find((x) => x.path === 'templates/report.md');
    if (f.mediaType !== 'text/markdown' || f.text !== true) throw new Error(`file ${JSON.stringify(f)}`);
    if ((await seed.call('GET', `/api/v1/skills/${id}`)).version !== 2) throw new Error('version did not grow');
    // the download link gives the exact bytes
    const href = await page.$eval('[data-testid="skill-file"][data-path="templates/report.md"] a', (a) => a.getAttribute('href'));
    const got = await fetch(new URL(href, s.BASE), { headers: { Authorization: `Bearer ${seed.token}` } });
    if ((await got.text()) !== body || !/attachment/.test(got.headers.get('content-disposition') || '')) throw new Error('download');
    await page.$eval('[data-testid="skill-file"][data-path="templates/report.md"] a', (a) => a.click());
    await waitFor(() => fs.existsSync(path.join(downloads, 'report.md')), { what: 'the downloaded file' });
    await shot('page', { prepare: () => page.waitForSelector('[data-testid="skill-file"]', { visible: true }) });
    await axe(s, 'skill page');
    await noSidewaysScroll(s, 'skill page');
    // a second file, then delete it
    fs.writeFileSync(path.join(tmp, 'notes.txt'), 'scratch');
    await page.type('#skill-file-path', 'notes.txt');
    await (await page.$('[data-testid="skill-file-input"]')).uploadFile(path.join(tmp, 'notes.txt'));
    await page.$eval('[data-testid="skill-file-save"]', (b) => b.click());
    await page.waitForSelector('[data-testid="skill-file"][data-path="notes.txt"]', { visible: true });
    await page.$eval('[data-testid="skill-file"][data-path="notes.txt"] [data-testid="skill-file-delete"]', (b) => b.click());
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(200);
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await toast(/File deleted/);
    await waitFor(async () => !(await page.$('[data-testid="skill-file"][data-path="notes.txt"]')), { what: 'file gone' });
    const after = await seed.call('GET', `/api/v1/skills/${id}`);
    if (after.fileCount !== 1) throw new Error(`fileCount ${after.fileCount}`);
  });

  await s.step('SKILL-6 edit the instructions; a save after someone else changed it is refused', async () => {
    await page.click('[data-testid="skill-edit"]');
    await page.waitForSelector('#skill-instructions', { visible: true });
    await s.idle();
    if (await page.$eval('#skill-slug', (e) => !e.disabled && !e.readOnly).catch(() => false)) throw new Error('the id can be changed after create');
    const text = '# Steps\n\n1. Read the merged changes.\n2. Write one line per change.\n';
    await fill('#skill-instructions', text);
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await waitPath(s, /^\/workspace\/skills\/[0-9a-f-]{36}$/);
    await toast(/Saved/);
    const sk = await seed.call('GET', `/api/v1/skills/${id}`);
    if (sk.instructions !== text) throw new Error(`instructions ${JSON.stringify(sk.instructions)}`);
    // stale: someone else saves first
    await page.click('[data-testid="skill-edit"]');
    await page.waitForSelector('#skill-description', { visible: true });
    await s.idle();
    await seed.call('PATCH', `/api/v1/skills/${id}`, { description: 'Changed elsewhere.' });
    s.expectHttp(412, new RegExp(`^/api/v1/skills/${id}$`), 'PATCH');
    await fill('#skill-description', 'Changed here.');
    await page.$eval('[data-testid="skill-save"]', (b) => b.click());
    await expectText(/Someone else changed this skill meanwhile/);
    if ((await seed.call('GET', `/api/v1/skills/${id}`)).description !== 'Changed elsewhere.') throw new Error('the stale save went through');
    await page.click('[data-testid="skill-reload"]');
    await waitFor(async () => (await page.$eval('#skill-description', (e) => e.value)) === 'Changed elsewhere.', { what: 'their version loaded' });
  });

  await s.step('SKILL-19 turn off and on; search and the on/off filter', async () => {
    await seed.call('POST', '/api/v1/skills', { slug: 'cite-sources', name: 'Cite sources', description: 'How we cite papers.', instructions: 'Number every source.' });
    await openList();
    await waitFor(async () => (await rows()).length === 2, { what: 'two skills' });
    await page.$eval(`${ROW('release-notes')} button[role="switch"]`, (b) => b.click());
    await waitFor(async () => (await skillBy('release-notes')).enabled === false, { what: 'turned off' });
    await waitFor(async () => /Off/.test(await page.$eval(ROW('release-notes'), (e) => e.innerText)), { what: 'Off tag' });
    await page.select('#skills-show', 'off');
    await waitFor(async () => JSON.stringify(await rows()) === '["release-notes"]', { what: 'only turned-off skills' });
    await page.select('#skills-show', 'all');
    await page.type('#skills-search', 'papers');
    await waitFor(async () => JSON.stringify(await rows()) === '["cite-sources"]', { what: 'search by description' });
    await fill('#skills-search', '');
    await waitFor(async () => (await rows()).length === 2, { what: 'search cleared' });
    await page.$eval(`${ROW('release-notes')} button[role="switch"]`, (b) => b.click());
    await waitFor(async () => (await skillBy('release-notes')).enabled === true, { what: 'turned on' });
    await shot('list', { prepare: () => page.waitForSelector('[data-testid="skills-row"]', { visible: true }) });
    await axe(s, 'list');
    await noSidewaysScroll(s, 'list');
  });

  let exported;
  await s.step('SKILL-17 export: a zip of the folder with SKILL.md and the files', async () => {
    await s.goto(`/workspace/skills/${id}`, { waitFor: '[data-testid="skill-export"]' });
    await s.idle();
    await page.click('[data-testid="skill-export"]');
    const name = await waitFor(() => fs.readdirSync(downloads).find((f) => f === 'release-notes.zip'), { what: 'the export' });
    await sleep(300);
    exported = unzip(fs.readFileSync(path.join(downloads, name)));
    const md = exported['release-notes/SKILL.md']?.toString('utf8') || '';
    if (!/^---\n[\s\S]*name: release-notes[\s\S]*\n---\n/.test(md) || !/Write one line per change/.test(md)) throw new Error(`SKILL.md: ${md.slice(0, 200)}`);
    if (!exported['release-notes/templates/report.md']) throw new Error(`entries ${Object.keys(exported)}`);
  });

  await s.step('SKILL-12 import a folder: its SKILL.md and files', async () => {
    await openList();
    await openImport();
    const dir = folder('weekly-report', {
      'SKILL.md': '---\nname: weekly-report\ndescription: Use for the weekly status report.\nlicense: MIT\n---\n# Weekly report\n\nList what shipped.\n',
      'ref/a.txt': 'Reference text.',
      '.DS_Store': 'junk',
    });
    await (await page.$('[data-testid="skills-import-folder-input"]')).uploadFile(dir);
    await page.waitForSelector('[data-testid="skills-import-picked"]', { visible: true });
    await shot('import', DESKTOP_ONLY);
    await axe(s, 'import dialog');
    await page.click('[data-testid="skills-import-submit"]');
    await toast(/Imported Weekly report/);
    const sk = await skillBy('weekly-report');
    const full = await seed.call('GET', `/api/v1/skills/${sk.id}`);
    if (full.name !== 'Weekly report' || full.files.map((f) => f.path).join() !== 'ref/a.txt' || !/List what shipped/.test(full.instructions)) {
      throw new Error(`imported ${JSON.stringify({ name: full.name, files: full.files.map((f) => f.path) })}`);
    }
    if (full.metadata?.license !== 'MIT') throw new Error('front matter keys lost');
  });

  await s.step('SKILL-13 / SKILL-3 import a zip: a taken id asks for another; SKILL-14 a refused zip says why', async () => {
    // the export of release-notes: its id is taken
    const file = path.join(tmp, 'release-notes.zip');
    fs.writeFileSync(file, zip(Object.entries(exported).map(([name, data]) => ({ name, data, deflate: true }))));
    await s.goto('/workspace/skills', { waitFor: '[data-testid="skills-page"]' });
    await openImport();
    await (await page.$('[data-testid="skills-import-zip-input"]')).uploadFile(file);
    await page.waitForSelector('[data-testid="skills-import-picked"]', { visible: true });
    s.expectHttp(409, /^\/api\/v1\/skills\/import$/, 'POST');
    await page.click('[data-testid="skills-import-submit"]');
    await expectText(/Another skill already uses this id/);
    await page.type('#skills-import-slug', 'release-notes-copy');
    await page.click('[data-testid="skills-import-submit"]');
    await toast(/Imported Release notes/);
    const copy = await skillBy('release-notes-copy');
    const full = await seed.call('GET', `/api/v1/skills/${copy.id}`);
    if (!/Write one line per change/.test(full.instructions) || full.files[0]?.path !== 'templates/report.md') throw new Error('the copy lost its content');
    // a zip with an entry outside its folder is refused with the server's reason
    const bad = path.join(tmp, 'evil.zip');
    fs.writeFileSync(bad, zip([{ name: 'SKILL.md', data: '---\nname: evil\ndescription: x\n---\nbody' }, { name: '../evil.txt', data: 'x' }]));
    await openList();
    await openImport();
    await (await page.$('[data-testid="skills-import-zip-input"]')).uploadFile(bad);
    await page.waitForSelector('[data-testid="skills-import-picked"]', { visible: true });
    s.expectHttp(422, /^\/api\/v1\/skills\/import$/, 'POST');
    await page.click('[data-testid="skills-import-submit"]');
    await page.waitForSelector('[data-testid="skills-import-error"]', { visible: true });
    const why = await page.$eval('[data-testid="skills-import-error"]', (e) => e.innerText);
    if (!/evil/.test(why)) throw new Error(`refusal: ${why}`);
    if (await skillBy('evil')) throw new Error('a refused zip created a skill');
    await page.keyboard.press('Escape');
  });

  await s.step('SKILL-24 delete a skill: its files are gone too', async () => {
    const copy = await skillBy('release-notes-copy');
    const fileUrl = `/api/v1/skills/${copy.id}/files/${encodeURIComponent('templates/report.md')}`;
    await openList();
    await page.$eval(`${ROW('release-notes-copy')} [data-testid="skills-row-delete"]`, (b) => b.click());
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await sleep(250);
    await axe(s, 'delete confirm');
    await page.click('[data-testid="confirm-dialog-confirm"]');
    await toast(/Skill deleted/);
    await waitFor(async () => !(await rows()).includes('release-notes-copy'), { what: 'row gone' });
    const r = await fetch(`${s.BASE}${fileUrl}`, { headers: { Authorization: `Bearer ${seed.token}` } });
    if (r.status !== 404) throw new Error(`file of a deleted skill: ${r.status}`);
    // its page says so
    s.expectHttp(404, new RegExp(`^/api/v1/skills/${copy.id}$`), 'GET');
    await s.goto(`/workspace/skills/${copy.id}`, { waitFor: '#main' });
    await expectText(/Skill not found/);
  });
} catch (e) {
  err = e;
}
await finish(s, err);

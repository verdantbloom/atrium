// Admin › Settings › Backup and Audit log on Atrium API v1: settings exported with and without secrets and with a
// passphrase, a restore checked first (dry run) and then applied, files that are not backups, the SQLite database
// download, and the audit log of all of it.
//
//   node e2e/admin-settings/8-backup-audit.mjs http://127.0.0.1:22460
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, click, count, expectToast, fill, openSection, setSwitch } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-backup', out: SHOTS });
const { page } = s;
const downloads = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-admin-dl-'));

/**
 * What the page saves: the download link's click is caught and the blob it points to is read back, so a test can
 * look at every file (Chrome itself stops repeated downloads from one page).
 */
async function catchDownloads() {
  await page.evaluate(() => {
    if (window.__saved) return;
    window.__saved = [];
    const blobs = new Map();
    const create = URL.createObjectURL;
    URL.createObjectURL = (b) => {
      const url = create.call(URL, b);
      blobs.set(url, b);
      return url;
    };
    const click = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      const b = this.download ? blobs.get(this.href) : null;
      if (!b) return click.call(this);
      const name = this.download;
      b.arrayBuffer().then((buf) => window.__saved.push({ name, bytes: Array.from(new Uint8Array(buf)) }));
    };
  });
}

/** Run `action`, then return the path of the file it saved (written to a temporary folder). */
async function download(action) {
  await catchDownloads();
  const before = await page.evaluate(() => window.__saved.length);
  await action();
  const f = await waitFor(() => page.evaluate((n) => window.__saved[n] || null, before), { timeout: 20000, what: 'a download' });
  const file = path.join(downloads, `${before}-${f.name}`);
  fs.writeFileSync(file, Buffer.from(f.bytes));
  return file;
}

/** Choose a backup file for the restore form. */
async function chooseFile(file) {
  const input = await page.$('[data-testid="as-backup-file"]');
  await input.uploadFile(file);
}

try {
  const seed = await seeder(s.BASE);
  await seed.settings('web-search', { providers: { brave: { apiKey: 'sk-brave-secret' } } });
  await seed.settings('general', { instanceName: 'Atrium Prod' });
  await signIn(s);

  let plainFile;
  let offered = false;
  await s.step('ADMIN-32 a backup with secrets in clear', async () => {
    await openSection(s, 'backup');
    plainFile = await download(() => click(s, '[data-testid="as-backup-export-run"]'));
    const doc = JSON.parse(fs.readFileSync(plainFile, 'utf8'));
    if (doc.format !== 'atrium.settings.v1' || doc.encrypted || !doc.sections.general) throw new Error(`file ${JSON.stringify(doc).slice(0, 200)}`);
    if (doc.sections.webSearch?.providers?.brave?.apiKey !== 'sk-brave-secret') throw new Error('secret not in clear');
    await shots(s, SHOTS, 'admin-settings-backup');
    await axe(s, 'backup');
    await noSidewaysScroll(s, 'backup');
  });

  await s.step('ADMIN-32 without secrets they are masked', async () => {
    await setSwitch(s, '[data-testid="as-backup-export"]', 'Include API keys and passwords', false);
    const f = await download(() => click(s, '[data-testid="as-backup-export-run"]'));
    const doc = JSON.parse(fs.readFileSync(f, 'utf8'));
    if (doc.sections.webSearch.providers.brave.apiKey !== '********') throw new Error('secret not masked');
    await setSwitch(s, '[data-testid="as-backup-export"]', 'Include API keys and passwords', true);
  });

  let lockedFile;
  await s.step('ADMIN-33 a backup locked with a passphrase', async () => {
    await fill(s, 'as-backup-passphrase', 'short');
    await click(s, '[data-testid="as-backup-export-run"]');
    await waitFor(() => page.$eval('[data-testid="as-backup-export"]', (e) => /at least 12 characters/i.test(e.innerText)), { what: 'passphrase too short' });
    await fill(s, 'as-backup-passphrase', 'correct horse battery');
    lockedFile = await download(() => click(s, '[data-testid="as-backup-export-run"]'));
    const doc = JSON.parse(fs.readFileSync(lockedFile, 'utf8'));
    if (!doc.encrypted || !doc.ciphertext || JSON.stringify(doc).includes('sk-brave-secret')) throw new Error('not encrypted');
  });

  await s.step('ADMIN-36 a file that is not a settings backup is refused before anything is sent', async () => {
    const junk = path.join(downloads, 'junk.json');
    fs.writeFileSync(junk, '{"hello": "world"}');
    await chooseFile(junk);
    await waitFor(() => page.$eval('[data-testid="as-backup-error"]', (e) => /isn't an Atrium settings backup/.test(e.innerText)).catch(() => false), { what: 'refused' });
  });

  await s.step('ADMIN-33 the locked backup: a wrong passphrase is refused, the right one opens it', async () => {
    s.expectHttp(422, /^\/api\/v1\/admin\/settings\/import$/, 'POST');
    await seed.settings('general', { instanceName: 'Changed since' });
    await chooseFile(lockedFile);
    await page.waitForSelector('#as-backup-import-passphrase', { visible: true });
    await fill(s, 'as-backup-import-passphrase', 'wrong passphrase!!');
    await click(s, '[data-testid="as-backup-check"]');
    await waitFor(() => page.$eval('[data-testid="as-backup-error"]', (e) => /doesn't open this file/.test(e.innerText)).catch(() => false), { what: 'wrong passphrase' });
    await fill(s, 'as-backup-import-passphrase', 'correct horse battery');
    await click(s, '[data-testid="as-backup-check"]');
    await page.waitForSelector('[data-testid="as-backup-preview"]');
  });

  await s.step('ADMIN-35 the dry run lists what would change and changes nothing; restoring applies it', async () => {
    const v0 = (await seed.call('GET', '/api/v1/admin/settings/general')).version;
    const general = await page.$eval('[data-testid="as-backup-preview"] [data-section="general"]', (e) => ({ status: e.dataset.status, text: e.innerText }));
    if (general.status !== 'changed' || !/instanceName/.test(general.text)) throw new Error(JSON.stringify(general));
    const unchanged = await count(s, '[data-testid="as-backup-preview"] [data-status="unchanged"]');
    if ((await seed.call('GET', '/api/v1/admin/settings/general')).version !== v0) throw new Error('the dry run changed a version');
    await click(s, '[data-testid="as-backup-apply"]');
    await expectToast(s, /Settings restored/);
    const after = await seed.call('GET', '/api/v1/admin/settings/general');
    if (after.instanceName !== 'Atrium Prod' || after.version !== v0 + 1) throw new Error(JSON.stringify(after));
    if (unchanged < 1) throw new Error('no unchanged section in the preview');
  });

  await s.step('ADMIN-38 the database download: a SQLite file, or a note where the server does not offer it', async () => {
    offered = (await (await fetch(`${s.BASE}/api/v1/instance`)).json()).features.database_export;
    const r = await seed.call('POST', '/api/v1/admin/database/export', undefined, undefined, { raw: true }).then(() => 200, (e) => e);
    if (offered) {
      const f = await download(() => click(s, '[data-testid="as-db-download"]'));
      const head = fs.readFileSync(f).subarray(0, 16).toString('latin1');
      if (!head.startsWith('SQLite format 3')) throw new Error(`not SQLite: ${JSON.stringify(head)}`);
    } else {
      // Postgres: the server answers 409 admin.database_not_sqlite and the page says why there is no button
      if (r.status !== 409 || r.code !== 'admin.database_not_sqlite') throw new Error(`export on Postgres: ${r.status} ${r.code}`);
      await waitFor(() => page.$eval('[data-testid="as-db"]', (e) => /PostgreSQL/.test(e.innerText)), { what: 'the note' });
      if (await page.$('[data-testid="as-db-download"]')) throw new Error('a download button although it is not offered');
    }
  });

  await s.step('PLAT-15 the audit log: settings changes, exports and imports, filtered by action', async () => {
    await openSection(s, 'audit');
    await page.waitForSelector('[data-testid="as-audit-entry"]');
    const actions = await page.$$eval('[data-testid="as-audit-entry"]', (es) => es.map((e) => e.dataset.action));
    const expected = ['settings.changed', 'settings.exported', 'settings.imported', ...(offered ? ['database.exported'] : [])];
    for (const a of expected) if (!actions.includes(a)) throw new Error(`no ${a} in ${actions}`);
    await fill(s, 'as-audit-action', 'settings.changed');
    await waitFor(async () => {
      const shown = await page.$$eval('[data-testid="as-audit-entry"]', (es) => es.map((e) => e.dataset.action));
      return shown.length > 0 && shown.every((a) => a === 'settings.changed');
    }, { what: 'filtered' });
    await page.click('[data-testid="as-audit-entry"] button');
    await waitFor(() => page.$eval('[data-testid="as-audit-entry"]', (e) => /section/.test(e.innerText)), { what: 'details' });
    const text = await page.$eval('[data-testid="as-audit-list"]', (e) => e.innerText);
    if (text.includes('sk-brave-secret') || text.includes('Atrium Prod')) throw new Error('a value is in the audit log');
    await sleep(200);
    await shots(s, SHOTS, 'admin-settings-audit');
    await axe(s, 'audit log');
    await noSidewaysScroll(s, 'audit log');
  });
} catch (e) {
  fs.rmSync(downloads, { recursive: true, force: true });
  await finish(s, e);
}
fs.rmSync(downloads, { recursive: true, force: true });
await finish(s);

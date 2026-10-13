// Admin › Settings › Interface (banners: check, add, order, the shell shows them; prompt suggestions) and Database
// (settings export and restore, a bad backup file, database download).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish, waitFor, sleep } from '../lib.mjs';
import { SHOTS, expectText, expectToast, openSection, fill, choose, activate, apiWait, scrollTo, apiOf } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-settings:interface', out: SHOTS });
const { page } = s;
const BANNERS = '[data-testid="as-banners-form"]';
const downloads = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-as-dl-'));

let err;
let call;
let suggestionsBefore;
try {
  call = apiOf(base, await apiToken(base));
  const cfg = async () => (await fetch(`${base}/api/config`, { headers: { Authorization: `Bearer ${await apiToken(base)}` } })).json();
  suggestionsBefore = (await cfg()).default_prompt_suggestions ?? [];

  await s.step('sign in and open Interface', async () => {
    await signIn(s);
    await openSection(s, 'interface');
    await expectText(s, /No banners/);
  });

  await s.step('banners: an empty banner is caught; two are added and ordered', async () => {
    await activate(s, '[data-testid="as-banner-add"]');
    await page.waitForSelector('#as-banner-0-content', { visible: true });
    await activate(s, '[data-testid="as-banners-save"]');
    await page.waitForSelector('[data-testid="as-banners-error"]', { visible: true });
    await expectText(s, /Write the announcement, or remove it/);
    await fill(s, '#as-banner-0-title', 'Maintenance');
    await fill(s, '#as-banner-0-content', 'Atrium is down **Sunday** from 2 to 4.');
    await choose(s, '[data-testid="as-banner-0"]', 'Kind', 'warning');
    await activate(s, '[data-testid="as-banner-add"]');
    await page.waitForSelector('#as-banner-1-content', { visible: true });
    await fill(s, '#as-banner-1-content', 'New models are available.');
    await activate(s, '[data-testid="as-banner-1"] button[aria-label="Move banner 2 up"]');
    await waitFor(async () => (await page.$eval('#as-banner-0-content', (e) => e.value)) === 'New models are available.', { what: 'moved up' });
    await activate(s, '[data-testid="as-banners-save"]');
    await expectToast(s, /Banners saved/);
    const list = await apiWait(() => call('GET', '/api/v1/configs/banners'), (l) => l.length === 2, 'two banners');
    if (list[0].content !== 'New models are available.' || list[1].title !== 'Maintenance' || list[1].type !== 'warning') throw new Error(JSON.stringify(list));
    if (list[0].title !== null && list[0].title !== undefined) throw new Error('an empty title should be left out');
  });

  await s.step('banners: the shell shows them on every page', async () => {
    await s.goto('/', { waitFor: '[data-testid="banners"]' });
    await expectText(s, /Maintenance/);
    await expectText(s, /New models are available\./);
    await openSection(s, 'interface');
    await shots(s, SHOTS, 'interface');
    await openSection(s, 'interface');
    await axe(s, 'interface');
    await noSidewaysScroll(s, 'interface');
  });

  await s.step('banners: remove them all', async () => {
    await openSection(s, 'interface');
    await activate(s, '[data-testid="as-banner-1-remove"]');
    await activate(s, '[data-testid="as-banner-0-remove"]');
    await expectText(s, /No banners/);
    await activate(s, '[data-testid="as-banners-save"]');
    await expectToast(s, /Banners saved/);
    await apiWait(() => call('GET', '/api/v1/configs/banners'), (l) => l.length === 0, 'no banners');
  });

  await s.step('prompt suggestions: checked, saved, visible in the public config', async () => {
    await scrollTo(s, '[data-testid="as-suggestions"]');
    await activate(s, '[data-testid="as-suggestion-add"]');
    await page.waitForSelector('#as-suggestion-0-title', { visible: true });
    await activate(s, '[data-testid="as-suggestions-save"]');
    await page.waitForSelector('[data-testid="as-suggestions-error"]', { visible: true });
    await expectText(s, /Give it a title\./);
    await expectText(s, /Write the prompt\./);
    await fill(s, '#as-suggestion-0-title', 'Plan a trip');
    await fill(s, '#as-suggestion-0-subtitle', 'to the coast');
    await fill(s, '#as-suggestion-0-content', 'Plan a three-day trip to the coast with train times.');
    await activate(s, '[data-testid="as-suggestions-save"]');
    await expectToast(s, /Suggestions saved/);
    const c = await apiWait(cfg, (x) => (x.default_prompt_suggestions || []).length === 1, 'suggestion saved');
    const sug = c.default_prompt_suggestions[0];
    if (JSON.stringify(sug.title) !== '["Plan a trip","to the coast"]' || !/three-day/.test(sug.content)) throw new Error(JSON.stringify(sug));
    await openSection(s, 'interface');
    if ((await page.$eval('#as-suggestion-0-title', (e) => e.value)) !== 'Plan a trip') throw new Error('not shown after reload');
    await scrollTo(s, '[data-testid="as-suggestions"]');
    await shots(s, SHOTS, 'interface-suggestions', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="as-suggestions"]', { visible: true });
        await scrollTo(s, '[data-testid="as-suggestions"]');
      },
    });
  });

  await s.step('database: export the settings as a file', async () => {
    const cdp = await page.createCDPSession();
    await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
    await openSection(s, 'database');
    await activate(s, '[data-testid="as-db-export"]');
    await expectToast(s, /Settings exported/);
    const file = await waitFor(() => fs.readdirSync(downloads).find((f) => /^atrium-settings-\d{4}-\d\d-\d\d\.json$/.test(f)), { what: 'export file' });
    const json = JSON.parse(fs.readFileSync(path.join(downloads, file), 'utf8'));
    if (typeof json !== 'object' || !('oauth.enable' in json)) throw new Error(`export: ${Object.keys(json).slice(0, 5)}`);
  });

  await s.step('database: a file that is not a backup is refused; a real one is restored', async () => {
    const bad = path.join(downloads, 'not-a-backup.json');
    fs.writeFileSync(bad, '[1, 2, 3]');
    const input = await page.$('[data-testid="as-db-import-file"]');
    await input.uploadFile(bad);
    await expectText(s, /isn't a settings backup/);
    const exported = path.join(downloads, fs.readdirSync(downloads).find((f) => f.startsWith('atrium-settings-')));
    const keys = Object.keys(JSON.parse(fs.readFileSync(exported, 'utf8'))).length;
    // the input is remounted after each pick (a second pick of the same element would not fire `change`)
    await (await page.$('[data-testid="as-db-import-file"]')).uploadFile(exported);
    await page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
    await expectText(s, new RegExp(`The file has ${keys} settings`));
    let sent = null;
    const onReq = (r) => {
      if (r.url().endsWith('/api/v1/configs/import') && r.method() === 'POST') sent = JSON.parse(r.postData());
    };
    page.on('request', onReq);
    await activate(s, '[data-testid="confirm-dialog-confirm"]');
    await expectToast(s, /Settings restored/);
    page.off('request', onReq);
    if (!sent || Object.keys(sent.config).length !== keys) throw new Error('import body');
  });

  await s.step('database: download the database file', async () => {
    await activate(s, '[data-testid="as-db-download"]');
    await expectToast(s, /Database downloaded/);
    const file = await waitFor(() => fs.readdirSync(downloads).find((f) => /^atrium-\d{4}-\d\d-\d\d\.db$/.test(f)), { what: 'db file', timeout: 30000 });
    const head = fs.readFileSync(path.join(downloads, file)).subarray(0, 15).toString('latin1');
    if (head !== 'SQLite format 3') throw new Error(`not a SQLite file: ${head}`);
    await shots(s, SHOTS, 'database');
    await openSection(s, 'database');
    await axe(s, 'database');
    await noSidewaysScroll(s, 'database');
    await sleep(50);
  });
} catch (e) {
  err = e;
} finally {
  try {
    await call('POST', '/api/v1/configs/banners', { banners: [] });
    if (suggestionsBefore) await call('POST', '/api/v1/configs/suggestions', { suggestions: suggestionsBefore });
  } catch (e) {
    console.error(`[admin-settings:interface] cleanup failed: ${e}`);
  }
  fs.rmSync(downloads, { recursive: true, force: true });
}
await finish(s, err);

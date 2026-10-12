// Shared steps for the knowledge e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { api, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-knowledge', import.meta.url).pathname;

/** A unique suffix per run (suites share one database when every suite runs on one backend). */
export const RUN = Math.random().toString(36).slice(2, 7);

/** Text of the main area. */
export const mainText = (s) => s.page.evaluate(() => document.querySelector('#main')?.innerText || document.body.innerText);

/** Wait until the main area's text matches `re`. */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await mainText(s)), { timeout, what: `text ${re}` });
}

/** Wait until the main area's text no longer matches `re`. */
export async function expectNoText(s, re, timeout = 15000) {
  await waitFor(async () => !re.test(await mainText(s)), { timeout, what: `no text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(
    () => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source),
    { timeout, what: `toast ${re}` },
  );
}

/** Text of an open dialog with this test id. */
export const dialogText = (s, id) => s.page.evaluate((tid) => document.querySelector(`[data-testid="${tid}"]`)?.innerText || '', id);

/** Wait until a dialog is open and settled (the kit fades it in; axe and screenshots need the final colours). */
export async function dialogOpen(s, id) {
  await s.page.waitForSelector(`[data-testid="${id}"]`, { visible: true });
  await sleep(250);
}

export async function dialogClosed(s, id) {
  await waitFor(async () => !(await s.page.$(`[data-testid="${id}"]`)), { what: `${id} closed` });
}

/** Names of the file rows (and folders) shown in the files panel. */
export const fileNames = (s) =>
  s.page.$$eval('[data-testid="knowledge-file"] .knowledge-row-name, [data-testid="knowledge-dir"] .knowledge-row-name', (els) => els.map((e) => e.textContent.trim()));

export const folderNames = (s) => s.page.$$eval('[data-testid="knowledge-dir"] .knowledge-row-name', (els) => els.map((e) => e.textContent.trim()));

/** Wait until the files panel lists exactly these names (folders and files), in any order, with no upload in flight. */
export async function expectFiles(s, names, timeout = 20000) {
  const want = [...names].sort().join('|');
  await waitFor(
    async () => {
      const busy = await s.page.$$eval('[data-testid="knowledge-upload"]', (els) => els.some((e) => e.dataset.state !== 'failed'));
      return !busy && (await fileNames(s)).sort().join('|') === want;
    },
    { timeout, what: `files [${names.join(', ')}]` },
  );
}

/** Click a row's "⋯" menu (by row test id and name) and choose a menu item by test id. */
export async function rowAction(s, rowId, name, itemId) {
  const handle = await waitFor(
    async () => {
      for (const h of await s.page.$$(`[data-testid="${rowId}"]`)) {
        const n = await h.$eval('.knowledge-row-name', (e) => e.textContent.trim()).catch(() => null);
        if (n === name) return h;
      }
      return null;
    },
    { what: `${rowId} ${name}` },
  );
  const menu = await handle.$('[aria-haspopup="menu"]');
  await menu.click();
  await s.page.waitForSelector(`[data-testid="${itemId}"]`, { visible: true });
  await s.page.click(`[data-testid="${itemId}"]`);
}

/** Open a folder row by name. */
export async function openFolder(s, name) {
  const handle = await waitFor(
    async () => {
      for (const h of await s.page.$$('[data-testid="knowledge-dir"]')) {
        if ((await h.$eval('.knowledge-row-name', (e) => e.textContent.trim())) === name) return h;
      }
      return null;
    },
    { what: `folder ${name}` },
  );
  await (await handle.$('.knowledge-row-main')).click();
  await waitFor(async () => (await s.page.$eval('[data-testid="knowledge-crumbs"]', (e) => e.innerText)).includes(name), { what: `in ${name}` });
  await s.idle();
}

/** A temp directory with these files ({ 'a.md': 'text', 'sub/b.md': 'text' }). Returns its path. */
export function tempTree(name, files) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-kn-'));
  const dir = path.join(root, name);
  for (const [rel, content] of Object.entries(files)) {
    const p = path.join(dir, rel);
    fs.mkdirSync(path.dirname(p), { recursive: true });
    fs.writeFileSync(p, content);
  }
  return dir;
}

/** Drop browser-made files on the files panel (a synthetic drag and drop). */
export async function dropFiles(s, files) {
  await s.page.evaluate((list) => {
    const make = () => {
      const dt = new DataTransfer();
      for (const f of list) dt.items.add(new File([f.content], f.name, { type: 'text/plain' }));
      return dt;
    };
    const el = document.querySelector('[data-testid="knowledge-files"]');
    el.dispatchEvent(new DragEvent('dragenter', { bubbles: true, cancelable: true, dataTransfer: make() }));
    el.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: make() }));
  }, files);
  await s.page.waitForSelector('.knowledge-drop', { visible: true });
  await s.page.evaluate((list) => {
    const dt = new DataTransfer();
    for (const f of list) dt.items.add(new File([f.content], f.name, { type: 'text/plain' }));
    document.querySelector('[data-testid="knowledge-files"]').dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: dt }));
  }, files);
}

/** Upload a file into a base from Node (seeding): multipart with `metadata.knowledge_id`, then wait until linked. */
export async function seedFile(base, token, kbId, name, content) {
  const form = new FormData();
  form.append('file', new Blob([content], { type: 'text/plain' }), name);
  form.append('metadata', JSON.stringify({ knowledge_id: kbId }));
  const r = await fetch(`${base}/api/v1/files/`, { method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: form });
  if (!r.ok) throw new Error(`seed upload ${name}: ${r.status} ${await r.text()}`);
  const file = await r.json();
  await waitFor(
    async () => {
      const page = await api(base, token, 'GET', `/api/v1/knowledge/${kbId}/files?query=${encodeURIComponent(name)}`);
      return page.items.some((f) => f.id === file.id);
    },
    { what: `seeded ${name} linked` },
  );
  return file;
}

/** A user with a password, created by the admin. */
export async function addUser(base, admin, who) {
  return api(base, admin, 'POST', '/api/v1/auths/add', { ...who, role: 'user' });
}

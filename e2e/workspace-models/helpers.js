// Shared steps of the workspace-models e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { sleep, waitFor } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots: reports/ar-workspace/workspace-models-<screen>-<size>.png (override the folder with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-workspace');
/** Failure screenshots go to a scratch folder, not the report. */
export const FAILS = path.resolve(HERE, '../../build/e2e-fail/workspace-models');
export const shotName = (screen) => `workspace-models-${screen}`;
export const PICTURE = path.resolve(HERE, '../../design/shot-empty.png');

/** The text of the main area. */
export const mainText = (s, page = s.page) => page.evaluate(() => document.querySelector('#main')?.innerText || document.body.innerText);

export async function expectText(s, re, { timeout = 15000, page = s.page } = {}) {
  await waitFor(async () => re.test(await mainText(s, page)), { timeout, what: `text ${re}` });
}

export async function expectNoText(s, re, { timeout = 15000, page = s.page } = {}) {
  await waitFor(async () => !re.test(await mainText(s, page)), { timeout, what: `no text ${re}` });
}

/** A toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), { timeout, what: `toast ${re}` });
}

/** Replace an input's or textarea's text by typing. */
export async function fill(s, sel, text, page = s.page) {
  await page.click(sel);
  await page.keyboard.down('Control');
  await page.keyboard.press('KeyA');
  await page.keyboard.up('Control');
  await page.keyboard.press('Backspace');
  if (text) await page.type(sel, text);
}

/** Pick `value` in the <select> `sel`. */
export async function choose(s, sel, value, page = s.page) {
  await page.waitForSelector(sel, { visible: true });
  await page.select(sel, value);
  await sleep(80);
}

export const valueOf = (s, sel, page = s.page) => page.$eval(sel, (e) => e.value);

/** The switch inside the element with test id `testId`. */
export const switchState = (s, testId, page = s.page) =>
  page.$eval(`[data-testid="${testId}"] button[role="switch"]`, (e) => e.getAttribute('aria-checked') === 'true');

export async function setSwitch(s, testId, on, page = s.page) {
  if ((await switchState(s, testId, page)) === on) return;
  await page.click(`[data-testid="${testId}"] button[role="switch"]`);
  await waitFor(async () => (await switchState(s, testId, page)) === on, { what: `switch ${testId} ${on}` });
}

export const rowSel = (id) => `[data-testid="workspace-models-row"][data-model-id="${id}"]`;
export const rowIds = (s, page = s.page) => page.$$eval('[data-testid="workspace-models-row"]', (els) => els.map((e) => e.getAttribute('data-model-id')));

/** Open the list and wait until it shows rows or an empty state. */
export async function openList(s, page = s.page) {
  if (page === s.page) await s.goto('/workspace/models', { waitFor: '[data-testid="workspace-models-page"]' });
  else await page.goto(s.BASE + '/workspace/models', { waitUntil: 'domcontentloaded' });
  await page.waitForSelector('[data-testid="workspace-models-page"]', { visible: true });
  await waitFor(async () => !(await page.$('[data-testid="workspace-models-page"] .ui-skeleton')), { what: 'list loaded' });
  if (page === s.page) await s.idle();
}

/** Open the editor of `id`. */
export async function openEditor(s, id) {
  await s.goto(`/workspace/models/edit/${encodeURIComponent(id)}`, { waitFor: '[data-testid="workspace-models-editor"]' });
  await s.page.waitForSelector('#workspace-models-name', { visible: true });
  await s.idle();
}

/**
 * Let the list settle first: a change reloads it ~300 ms later (the `models.changed` hint), which re-renders the rows
 * and closes an open menu.
 */
async function settled(s) {
  await sleep(450);
  await s.idle(300);
}

/** Choose an action from the row menu of model `id`. */
export async function rowAction(s, id, action) {
  await settled(s);
  // DOM clicks: the tag bar may appear while the list reloads and shift the row
  await s.page.$eval(`${rowSel(id)} [data-testid="workspace-models-row-menu"]`, (b) => b.click());
  await s.page.waitForSelector(`[data-testid="workspace-models-action-${action}"]`, { visible: true });
  await s.page.$eval(`[data-testid="workspace-models-action-${action}"]`, (b) => b.click());
}

/** The row menu of `id` offers these actions (test ids without the prefix). */
export async function rowActions(s, id) {
  await settled(s);
  await s.page.$eval(`${rowSel(id)} [data-testid="workspace-models-row-menu"]`, (b) => b.click());
  await s.page.waitForSelector('[data-testid="workspace-models-action-edit"]', { visible: true });
  const list = await s.page.$$eval('[data-testid^="workspace-models-action-"]', (els) => els.map((e) => e.dataset.testid.replace('workspace-models-action-', '')));
  await s.page.keyboard.press('Escape');
  await s.page.waitForSelector('[data-testid="workspace-models-action-edit"]', { hidden: true });
  return list;
}

export async function confirmDialog(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(200);
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
  await waitFor(async () => !(await s.page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'dialog closed' });
}

/** Click Save through the DOM (a toast in the corner may cover the button). */
export const save = (s, page = s.page) => page.$eval('[data-testid="workspace-models-save"]', (b) => b.click());

/** Save and wait for the list. */
export async function saveAndBack(s) {
  await save(s);
  await waitFor(async () => new URL(s.page.url()).pathname === '/workspace/models', { what: 'back on the list' });
  await s.idle();
}

/** Allow downloads into `dir`; returns a function that waits for a new file there and returns its path. */
export async function downloads(page, dir) {
  fs.mkdirSync(dir, { recursive: true });
  const cdp = await page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir });
  return async (before = new Set()) =>
    waitFor(
      () => {
        const f = fs.readdirSync(dir).find((n) => !before.has(n) && n.endsWith('.json'));
        return f ? path.join(dir, f) : null;
      },
      { what: 'a downloaded file' },
    );
}

/** Ids of models in a ModelPage-like list. */
export const ids = (page) => page.items.map((m) => m.id);

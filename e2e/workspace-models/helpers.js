// Shared steps for the workspace-models e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { api, clickText, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-workspace-models', import.meta.url).pathname;

export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

/** Wait until the page's text matches `re`. */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

/** Wait until the page's text no longer matches `re`. */
export async function expectNoText(s, re, timeout = 15000) {
  await waitFor(async () => !re.test(await bodyText(s)), { timeout, what: `no text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** Replace an input's text. */
export async function fill(s, sel, text) {
  await s.page.click(sel);
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

/** The form control labelled `label` (exact text of its <label>). */
export async function byLabel(s, label) {
  const handle = await s.page.evaluateHandle((text) => {
    const l = [...document.querySelectorAll('label')].find((x) => x.textContent.trim() === text);
    return l ? document.getElementById(l.htmlFor) : null;
  }, label);
  const el = handle.asElement();
  if (!el) throw new Error(`no control labelled "${label}"`);
  return el;
}

/** Pick `value` in the <select> labelled `label`. */
export async function choose(s, label, value) {
  const el = await byLabel(s, label);
  await el.select(value);
  await sleep(100);
}

/** The value of the control labelled `label`. */
export async function valueByLabel(s, label) {
  const el = await byLabel(s, label);
  return el.evaluate((e) => e.value);
}

/** The switch inside the element with test id `testId`. */
export const switchState = (s, testId) =>
  s.page.$eval(`[data-testid="${testId}"] button[role="switch"]`, (e) => e.getAttribute('aria-checked') === 'true');

export async function flip(s, testId) {
  const before = await switchState(s, testId);
  await s.page.click(`[data-testid="${testId}"] button[role="switch"]`);
  await waitFor(async () => (await switchState(s, testId)) !== before, { what: `switch ${testId} flips` });
}

/** The list row of model `id`. */
export const rowSel = (id) => `[data-testid="workspace-models-row"][data-model-id="${id}"]`;

/** Ids of the rows on the list, top to bottom. */
export const rowIds = (s) => s.page.$$eval('[data-testid="workspace-models-row"]', (els) => els.map((e) => e.getAttribute('data-model-id')));

/** Open the list page and wait for it to settle. */
export async function openList(s) {
  await s.goto('/workspace/models', { waitFor: '[data-testid="workspace-models-page"]' });
  await waitFor(async () => !(await s.page.$('.ui-skeleton')), { what: 'list loaded' });
  await s.idle();
}

/** Choose an action from the row menu of model `id`. */
export async function rowAction(s, id, action) {
  await s.page.click(`${rowSel(id)} [data-testid="workspace-models-row-menu"]`);
  await s.page.waitForSelector(`[data-testid="workspace-models-action-${action}"]`, { visible: true });
  await sleep(100);
  await s.page.click(`[data-testid="workspace-models-action-${action}"]`);
}

/** Confirm the open confirm dialog. */
export async function confirm(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(200);
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
  await waitFor(async () => !(await s.page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'dialog closed' });
}

/** A regular user for the sharing and permission checks. */
export const UMA = { name: 'Uma Reviewer', email: 'uma@atrium.test', password: 'uma-pass-123' };

/** Create `user` (role "user") unless it exists; returns `{id, ...}`. */
export async function ensureUser(base, adminToken, user) {
  const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(user.email)}`)).users.find((u) => u.email === user.email);
  if (found) return found;
  return api(base, adminToken, 'POST', '/api/v1/auths/add', { ...user, role: 'user' });
}

export { clickText };

// Helpers of the admin journey (admin.mjs). Not a test: e2e.sh only runs e2e/journeys/*.mjs.
import { api, apiToken, sleep, waitFor } from '../../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../../reports/atrium-journeys', import.meta.url).pathname;

/** A short tag that keeps one run's names apart. */
export const TAG = Date.now().toString(36).slice(-5);

export const tid = (id) => `[data-testid="${id}"]`;
/** Test ids of the admin-connections-models feature carry its prefix. */
export const acm = (id) => tid(`admin-connections-models-${id}`);

export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), { timeout, what: `toast ${re}` });
}

/** Wait for a kit modal and its fade-in (axe flags colours mid-fade). */
export async function dialog(s, sel) {
  await s.page.waitForSelector(sel, { visible: true });
  await sleep(300);
}

export const gone = (s, sel, what = `${sel} gone`) => waitFor(async () => !(await s.page.$(sel)), { what });

/** Replace a field's text. */
export async function fill(s, sel, text) {
  await s.page.waitForSelector(sel, { visible: true });
  await s.page.click(sel, { clickCount: 3 });
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

/** Click through `$eval` (toasts may cover buttons in the bottom-right corner). */
export const press = (s, sel) => s.page.$eval(sel, (b) => b.click());

/** The `aria-checked` state of the switch `sel` (a `[role="switch"]` itself). */
export const isOn = (s, sel) => s.page.$eval(sel, (b) => b.getAttribute('aria-checked') === 'true');

/** Click the switch `sel` and wait until it shows `on`. */
export async function setSwitch(s, sel, on) {
  if ((await isOn(s, sel)) === on) return;
  await s.page.$eval(sel, (b) => b.click());
  await waitFor(async () => (await isOn(s, sel)) === on, { what: `switch ${sel} = ${on}` });
}

/** Skeletons gone and the network quiet. */
export async function settled(s) {
  await waitFor(async () => !(await s.page.$('.ui-skeleton')), { what: 'page loaded' });
  await s.idle(300);
}

/** Reload the page (a full load) and wait for `sel`. */
export async function reload(s, sel) {
  await s.navigating(() => s.page.reload({ waitUntil: 'domcontentloaded' }));
  if (sel) await s.page.waitForSelector(sel, { visible: true, timeout: 20000 });
}

/** Ids `/api/models` offers to `user` (a fresh token each time: the list is per user). */
export async function modelIdsFor(base, user) {
  return (await api(base, await apiToken(base, user), 'GET', '/api/models?refresh=true')).data.map((m) => m.id);
}

/** The effective permissions of `user` as the server computes them. */
export async function permissionsOf(base, user) {
  return api(base, await apiToken(base, user), 'GET', '/api/v1/users/permissions');
}

/** Open the chat's model picker and return the offered model ids (then close it again). */
export async function pickerIds(s) {
  await s.page.waitForSelector(tid('model-picker'), { visible: true });
  await sleep(200);
  await s.page.click(tid('model-picker'));
  await s.page.waitForSelector('[data-testid="model-option"]', { visible: true });
  await sleep(150);
  const ids = await s.page.$$eval('[data-testid="model-option"]', (els) => els.map((e) => e.getAttribute('data-model')));
  await s.page.keyboard.press('Escape');
  await waitFor(async () => !(await s.page.$('[data-testid="model-option"]')), { what: 'picker closed' });
  return ids;
}

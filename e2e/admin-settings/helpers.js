// Shared steps for the admin-settings e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { api, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-admin-settings', import.meta.url).pathname;

/** Wait until the page's text matches `re`. */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await s.page.evaluate(() => document.body.innerText)), { timeout, what: `text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(
    () => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source),
    { timeout, what: `toast ${re}` },
  );
}

/** Open a settings section by URL (a full load) and wait for its panel to finish loading. */
export async function openSection(s, id) {
  await s.goto(id === 'general' ? '/admin/settings' : `/admin/settings?section=${id}`, { waitFor: `[data-testid="as-panel-${id}"]` });
  await waitFor(() => s.page.$eval(`[data-testid="as-panel-${id}"]`, (p) => !p.querySelector('[aria-busy="true"], .ui-skeleton')).catch(() => false), {
    what: `section ${id} loaded`,
  });
  await s.idle();
}

/** Replace an input's text. */
export async function fill(s, sel, text) {
  await s.page.waitForSelector(sel, { visible: true });
  await s.page.click(sel, { clickCount: 3 });
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

export const valueOf = (s, sel) => s.page.$eval(sel, (e) => e.value);

/** The toggle (role=switch) with accessible name `label`, inside `scope`. */
const switchSel = (scope, label) => `${scope} button[role="switch"][aria-label="${label}"]`;

export const toggleState = (s, scope, label) => s.page.$eval(switchSel(scope, label), (e) => e.getAttribute('aria-checked') === 'true');

/** Set a toggle to `on` (clicks only when it differs) and wait for it. */
export async function setToggle(s, scope, label, on) {
  if ((await toggleState(s, scope, label)) === on) return;
  await s.page.click(switchSel(scope, label));
  await waitFor(async () => (await toggleState(s, scope, label)) === on, { what: `toggle ${label} = ${on}` });
}

/** Choose `value` in the select labelled `label` inside `scope` (the kit's SelectField). */
export async function choose(s, scope, label, value) {
  const id = await s.page.evaluate(
    (scopeSel, text) => {
      const root = document.querySelector(scopeSel);
      const l = [...root.querySelectorAll('label')].find((x) => x.textContent.trim() === text && x.htmlFor);
      return l ? l.htmlFor : null;
    },
    scope,
    label,
  );
  if (!id) throw new Error(`no select labelled ${label} in ${scope}`);
  await s.page.select(`[id="${id}"]`, value);
  await sleep(100);
}

/** The value of the select labelled `label` inside `scope`. */
export async function chosen(s, scope, label) {
  return s.page.evaluate(
    (scopeSel, text) => {
      const root = document.querySelector(scopeSel);
      const l = [...root.querySelectorAll('label')].find((x) => x.textContent.trim() === text && x.htmlFor);
      return l ? document.getElementById(l.htmlFor).value : null;
    },
    scope,
    label,
  );
}

/** Activate a button from the keyboard (focus + Enter): proves it is keyboard-usable, and toasts can't cover it. */
export async function activate(s, sel) {
  await s.page.waitForSelector(`${sel}:not([disabled])`, { visible: true });
  await s.page.focus(sel);
  await s.page.keyboard.press('Enter');
}

/** Save form `id` and wait for the "Settings saved" toast (and the save bar to settle). */
export async function saveForm(s, id) {
  await activate(s, `[data-testid="as-${id}-save"]`);
  await expectToast(s, /Settings saved/);
  await waitFor(() => s.page.$eval(`[data-testid="as-${id}-save"]`, (b) => b.disabled), { what: `${id} saved (save disabled)` });
}

/** Press Save and expect the form to refuse (field errors), returning the error text under `fieldSel`. */
export async function saveRejected(s, id, fieldSel, re) {
  await activate(s, `[data-testid="as-${id}-save"]`);
  await s.page.waitForSelector(`[data-testid="as-${id}-error"]`, { visible: true });
  if (fieldSel) {
    await waitFor(() => s.page.$eval(fieldSel, (e) => e.getAttribute('aria-invalid') === 'true'), { what: `${fieldSel} invalid` });
    const msg = await s.page.$eval(fieldSel, (e) => e.closest('.ui-field').querySelector('.ui-field-error')?.textContent || '');
    if (re && !re.test(msg)) throw new Error(`error under ${fieldSel}: "${msg}" does not match ${re}`);
    return msg;
  }
  return null;
}

/** Wait until `fn()` (an API read) satisfies `pred`. */
export async function apiWait(fn, pred, what) {
  let last;
  await waitFor(
    async () => {
      last = await fn();
      return pred(last);
    },
    { what },
  ).catch((e) => {
    throw new Error(`${e.message}; last value: ${JSON.stringify(last).slice(0, 400)}`);
  });
  return last;
}

/** Scroll the shell's scrolling box so `sel` is in view (scrollIntoView would also shift the shell's fixed boxes). */
export async function scrollTo(s, sel) {
  await s.page.$eval(sel, (el) => {
    let p = el.parentElement;
    while (p && !(p.scrollHeight > p.clientHeight + 2 && getComputedStyle(p).overflowY !== 'visible')) p = p.parentElement;
    if (p) p.scrollTop += el.getBoundingClientRect().top - p.getBoundingClientRect().top - 80;
  });
  await sleep(150);
}

/** A seeding helper bound to a base URL and token. */
export const apiOf = (base, token) => (method, p, body) => api(base, token, method, p, body);

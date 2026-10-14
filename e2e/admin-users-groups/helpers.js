// Shared steps of the admin e2e suites (admin-users-groups, admin-connections-models, admin-settings). A .js module,
// so scripts/e2e.sh (which runs *.mjs) does not run it as a test.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { sleep, waitFor } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots of the admin task: reports/ar-admin/ (override with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-admin');

/** The page's text (dialogs included) matches `re` (waits). */
export async function expectText(s, re, timeout = 15000, page = s.page) {
  await waitFor(async () => re.test(await page.evaluate(() => document.body.innerText)), {
    timeout,
    what: `text ${re}`,
  });
}

/** A toast whose text matches `re` appears. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('[data-testid="toast"]', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** The switch (role=switch) named `name` (aria-label or its text) inside `scope`. */
const findSwitch = (s, scope, name) =>
  s.page.evaluateHandle(
    (sc, n) => [...document.querySelectorAll(`${sc} button[role="switch"]`)].find((b) => (b.getAttribute('aria-label') || b.textContent).trim() === n) || null,
    scope,
    name,
  );

export async function switchState(s, scope, name) {
  const h = await findSwitch(s, scope, name);
  const v = await h.evaluate((b) => (b ? b.getAttribute('aria-checked') === 'true' : null));
  if (v === null) throw new Error(`no switch "${name}" in ${scope}`);
  return v;
}

/** Turn the switch named `name` on or off (clicks only when it differs) and wait for it. */
export async function setSwitch(s, scope, name, on) {
  await waitFor(async () => (await (await findSwitch(s, scope, name)).evaluate((b) => !!b)), { what: `switch ${name}` });
  if ((await switchState(s, scope, name)) === on) return;
  // a switch is disabled while the page saves something else
  await waitFor(async () => (await (await findSwitch(s, scope, name)).evaluate((b) => b.getAttribute('aria-disabled') !== 'true')), { what: `switch ${name} enabled` });
  // the element's own click(): a toast may sit over the switch
  await (await findSwitch(s, scope, name)).evaluate((b) => b.click());
  await waitFor(async () => (await switchState(s, scope, name)) === on, { what: `switch ${name} = ${on}` });
}

/** Choose `value` in the native select `#id`. */
export async function choose(s, id, value) {
  await s.page.waitForSelector(`#${id}`, { visible: true });
  await s.page.select(`#${id}`, String(value));
}

/**
 * Replace the text of the field `#id` (empty `text` clears it). Focus and selection go through the DOM, so a toast
 * over the field can't take the click.
 */
export async function fill(s, id, text) {
  const el = await s.page.waitForSelector(`#${id}`, { visible: true });
  await el.evaluate((e) => {
    e.focus();
    try {
      e.select();
    } catch {}
  });
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.keyboard.type(text);
}

export const valueOf = (s, id) => s.page.$eval(`#${id}`, (e) => e.value);

/**
 * Click `sel` once it is visible. The element's own click() is used, so a toast that happens to sit over a dialog's
 * buttons does not take the click.
 */
export async function click(s, sel) {
  const el = await s.page.waitForSelector(sel, { visible: true });
  await el.evaluate((e) => e.click());
}

/** Wait until nothing matches `sel`. */
export const gone = (s, sel, timeout = 15000) => waitFor(async () => !(await s.page.$(sel)), { timeout, what: `${sel} gone` });

/** Confirm the open ConfirmDialog. */
export async function confirm(s) {
  await click(s, '[data-testid="confirm-dialog-confirm"]');
  await gone(s, '[data-testid="confirm-dialog-confirm"]');
}

/** Click the button whose text matches `re` inside `scope`. */
export async function clickButton(s, scope, re) {
  await waitFor(
    () =>
      s.page.evaluate(
        (sc, src) => {
          const b = [...document.querySelectorAll(`${sc} button, ${sc} a`)].find((x) => new RegExp(src).test(x.textContent.trim()) && !x.disabled);
          if (b) b.click();
          return !!b;
        },
        scope,
        re.source,
      ),
    { what: `button ${re} in ${scope}` },
  );
}

/** Count of elements matching `sel`. */
export const count = (s, sel) => s.page.$$eval(sel, (els) => els.length);

export { sleep };

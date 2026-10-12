// Shared steps for the settings-account e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { clickText, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-settings-account', import.meta.url).pathname;

/** Wait until the page's text matches `re`. */
export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await s.page.evaluate(() => document.body.innerText)), { timeout, what: `text ${re}` });
}

/** Wait until the page's text no longer matches `re`. */
export async function expectNoText(s, re, timeout = 15000) {
  await waitFor(async () => !re.test(await s.page.evaluate(() => document.body.innerText)), { timeout, what: `no text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(
    () => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source),
    { timeout, what: `toast ${re}` },
  );
}

/** Open the settings dialog from the account menu, on `tab` (clicks it when not the first). */
export async function openSettings(s, tab = 'account') {
  await s.page.click('[data-testid="user-menu"]');
  await clickText(s, '[role="menuitem"]', /^Settings$/);
  await s.page.waitForSelector('[data-testid="settings-dialog"]', { visible: true });
  if (tab !== 'account') await selectTab(s, tab);
  await s.page.waitForSelector(`[data-testid="settings-panel-${tab}"]`, { visible: true });
}

export async function selectTab(s, tab) {
  await s.page.click(`[data-testid="settings-tab-${tab}"]`);
  await s.page.waitForSelector(`[data-testid="settings-panel-${tab}"]`, { visible: true });
  await sleep(150);
}

/** The value of an input, by CSS selector. */
export const valueOf = (s, sel) => s.page.$eval(sel, (e) => e.value);

/** Replace an input's text. */
export async function fill(s, sel, text) {
  await s.page.click(sel);
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

/** Click a toggle (role=switch) inside the settings row labelled `label`, and wait for it to flip. */
export async function flipToggle(s, label) {
  const before = await toggleState(s, label);
  await s.page.click(`button[role="switch"][aria-label="${label}"]`);
  await waitFor(async () => (await toggleState(s, label)) !== before, { what: `toggle ${label} flips` });
  return !before;
}

export const toggleState = (s, label) => s.page.$eval(`button[role="switch"][aria-label="${label}"]`, (e) => e.getAttribute('aria-checked') === 'true');

/** Confirm the open confirm dialog. */
export async function confirmDialog(s) {
  await activate(s, '[data-testid="confirm-dialog-confirm"]');
}

/** Load `p` with a real page load (page.goto to a URL that differs only in its hash doesn't reload). */
export async function reloadAt(s, p, sel) {
  await s.goto(p);
  await s.navigating(() => s.page.reload({ waitUntil: 'domcontentloaded' }));
  if (sel) await s.page.waitForSelector(sel, { visible: true });
}

/** Activate a button from the keyboard (focus + Enter): also proves it is keyboard-usable, and toasts can't cover it. */
export async function activate(s, sel) {
  await s.page.waitForSelector(`${sel}:not([disabled])`, { visible: true });
  await s.page.focus(sel);
  await s.page.keyboard.press('Enter');
}

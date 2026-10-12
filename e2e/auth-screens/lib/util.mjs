// Small helpers shared by the auth-screens e2e files.
import fs from 'node:fs';
import path from 'node:path';
import { DESKTOP, sleep, waitFor } from '../../lib.mjs';

// 390×844 at 2x like lib.mjs's PHONE, but without `isMobile`/`hasTouch`: switching those makes Chrome reload the
// page, which would lose the state being photographed (an error, a notice). Atrium's layout depends on width only.
const PHONE_KEEP = { width: 390, height: 844, deviceScaleFactor: 2 };

/** Screenshots `<name>-1440.png` and `<name>-390.png` of the current state, without reloading the page. */
export async function shotsKeep(s, dir, name, page = s.page) {
  fs.mkdirSync(dir, { recursive: true });
  for (const [label, vp] of [['1440', DESKTOP], ['390', PHONE_KEEP]]) {
    await page.setViewport(vp);
    await sleep(350);
    await page.screenshot({ path: path.join(dir, `${name}-${label}.png`) });
  }
  await page.setViewport(DESKTOP);
  await sleep(200);
}

/** Visible text of the page's main area. */
export const mainText = (page) => page.evaluate(() => (document.querySelector('#main') || document.body).innerText || '');

export const expectText = (page, re, timeout = 15000) => waitFor(async () => re.test(await mainText(page)), { what: `text ${re}`, timeout });

/** Wait for a visible element by polling evaluations (also works in background tabs, unlike waitForSelector). */
export const waitShown = (page, sel, timeout = 15000) =>
  waitFor(() => page.evaluate((q) => !!document.querySelector(q)?.getClientRects().length, sel), { what: `${sel} shown`, timeout });

/** Replace an input's value through the keyboard (so React sees it). */
export async function fill(page, sel, value) {
  await page.focus(sel);
  await page.$eval(sel, (e) => e.select());
  await page.keyboard.press('Backspace');
  const left = await page.$eval(sel, (e) => e.value);
  if (left) throw new Error(`could not clear ${sel}`);
  if (value) await page.type(sel, value);
}

/** Text of the first `[role="alert"]` once it shows. */
export async function alertText(page) {
  await page.waitForSelector('[role="alert"]', { visible: true });
  return page.$eval('[role="alert"]', (e) => e.textContent);
}

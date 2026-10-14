// Shared helpers of the prompts-tools e2e files (a .js module, so scripts/e2e.sh, which runs *.mjs, does not run it).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { sleep, waitFor } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
/** Screenshots: reports/ar-workspace/prompts-tools-*.png (override the folder with ATRIUM_SHOTS). */
export const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../reports/ar-workspace');

/** The main area's visible text. */
export const mainText = (s, page = s.page) => page.evaluate(() => document.querySelector('#main')?.innerText || document.body.innerText);

/** Wait until the main area's text matches `re`. */
export async function expectText(s, re, timeout = 15000, page = s.page) {
  await waitFor(async () => re.test(await mainText(s, page)), { timeout, what: `text ${re}` });
}

/** Wait until the main area's text no longer matches `re`. */
export async function expectNoText(s, re, timeout = 15000) {
  await waitFor(async () => !re.test(await mainText(s)), { timeout, what: `no text ${re}` });
}

/** Wait for a toast whose text matches `re`. */
export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('[data-testid="toast"]', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), {
    timeout,
    what: `toast ${re}`,
  });
}

/** Close every toast (before screenshots). */
export async function clearToasts(s) {
  for (let i = 0; i < 10; i++) {
    const btn = await s.page.$('[data-testid="toast"] button');
    if (!btn) return;
    await btn.click().catch(() => {});
    await sleep(80);
  }
}

export const count = (s, sel) => s.page.$$eval(sel, (els) => els.length);

/** Replace the value of the input or textarea `sel` by typing (React sees every key). */
export async function fill(s, sel, value) {
  await s.page.waitForSelector(sel, { visible: true });
  await s.page.$eval(sel, (el) => {
    el.focus();
    el.select?.();
  });
  await s.page.keyboard.press('Backspace');
  if (value) await s.page.type(sel, value);
}

/** Set a textarea's long value at once (typing 2 KB is slow), firing React's input event. */
export async function paste(s, sel, value) {
  await s.page.waitForSelector(sel, { visible: true });
  await s.page.$eval(
    sel,
    (el, v) => {
      const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
      Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
    },
    value,
  );
}

/** Choose `value` in the select `sel`. */
export const choose = (s, sel, value) => s.page.select(sel, value);

/** Click the visible, enabled button or link whose accessible name (aria-label, else text) is `name` (string or RegExp). */
export async function clickNamed(s, name, scope = 'body', page = s.page) {
  const src = name instanceof RegExp ? name.source : `^${name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`;
  const handle = await waitFor(
    async () => {
      for (const h of await page.$$(`${scope} :is(button, a, [role="switch"])`)) {
        const ok = await h.evaluate((el, re) => {
          const vis = !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
          const label = (el.getAttribute('aria-label') || el.innerText || '').trim();
          return vis && !el.disabled && new RegExp(re).test(label);
        }, src);
        if (ok) return h;
      }
      return null;
    },
    { what: `control named ${name}` },
  );
  await handle.click();
}

/** Whether a visible control named `name` exists in `scope`. */
export async function hasNamed(s, name, scope = 'body') {
  return s.page.evaluate(
    (scopeSel, n) =>
      [...document.querySelectorAll(`${scopeSel} :is(button, a, [role="switch"])`)].some((el) => {
        const vis = !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
        return vis && (el.getAttribute('aria-label') || el.innerText || '').trim() === n;
      }),
    scope,
    name,
  );
}

/** `aria-checked` of the switch named `name` (null when missing). */
export const switchState = (s, name) =>
  s.page.evaluate((n) => {
    const el = [...document.querySelectorAll('[role="switch"]')].find((x) => (x.getAttribute('aria-label') || x.textContent || '').trim() === n);
    return el ? el.getAttribute('aria-checked') === 'true' : null;
  }, name);

/** Click the confirm button of the open confirm dialog and wait for it to close. */
export async function confirm(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(200);
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
  await waitFor(async () => (await count(s, '[data-testid="confirm-dialog-confirm"]')) === 0, { what: 'the confirm dialog to close' });
}

/** The text of the row `[data-testid=<testid>]` whose `data-<attr>` is `value`. */
export const rowText = (s, testid, attr, value) =>
  s.page.evaluate(
    (t, a, v) => [...document.querySelectorAll(`[data-testid="${t}"]`)].find((r) => r.dataset[a] === v)?.innerText ?? null,
    testid,
    attr,
    value,
  );

/** A CSS selector for the row `[data-testid=<testid>][data-<attr>="value"]`. */
export const rowSel = (testid, attr, value) => `[data-testid="${testid}"][data-${attr}="${value}"]`;

/** Upload `content` as a file through the hidden file input `sel`. */
export async function uploadFile(s, sel, name, content) {
  const fs = await import('node:fs');
  const os = await import('node:os');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-pt-'));
  const file = path.join(dir, name);
  fs.writeFileSync(file, content);
  const input = await s.page.$(sel);
  await input.uploadFile(file);
  await input.evaluate((el) => el.dispatchEvent(new Event('change', { bubbles: true })));
  return file;
}

/** Scroll the page and every scrolling box back to the top (before screenshots). */
export const toTop = (s) =>
  s.page.evaluate(() => {
    window.scrollTo(0, 0);
    for (const el of document.querySelectorAll('*')) if (el.scrollTop > 0) el.scrollTop = 0;
  });

/** Make Chrome save downloads into a fresh folder; returns a function that waits for the next file there. */
export async function captureDownloads(s) {
  const fs = await import('node:fs');
  const os = await import('node:os');
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'atrium-pt-dl-'));
  const cdp = await s.page.createCDPSession();
  await cdp.send('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: dir });
  return async (re) => {
    const name = await waitFor(() => fs.readdirSync(dir).find((f) => re.test(f) && !f.endsWith('.crdownload')), { what: `download ${re}` });
    await sleep(200);
    const text = fs.readFileSync(path.join(dir, name), 'utf8');
    fs.rmSync(path.join(dir, name));
    return { name, text };
  };
}

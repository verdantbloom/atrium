// Shared helpers for the prompts-tools e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-prompts-tools', import.meta.url).pathname;

/** The page's visible text. */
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
  await waitFor(
    () => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source),
    { timeout, what: `toast ${re}` },
  );
}

/** Number of elements matching `sel`. */
export const count = (s, sel) => s.page.$$eval(sel, (els) => els.length);

/** Replace the value of the input or textarea `sel` by typing (React sees every key). */
export async function fill(s, sel, value) {
  await s.page.waitForSelector(sel, { visible: true });
  await s.page.click(sel, { clickCount: 3 });
  await s.page.$eval(sel, (el) => el.select?.());
  await s.page.keyboard.press('Backspace');
  if (value) await s.page.type(sel, value);
}

/** The id of the control labelled `label` (exact text) inside `scope`. */
export async function idOfLabel(s, label, scope = 'body') {
  return waitFor(
    () =>
      s.page.evaluate(
        (scopeSel, text) => {
          const root = document.querySelector(scopeSel);
          const l = [...(root?.querySelectorAll('label') ?? [])].find((x) => x.textContent.trim() === text);
          return l?.htmlFor || null;
        },
        scope,
        label,
      ),
    { what: `a control labelled ${label}` },
  );
}

/** Choose `value` in the select labelled `label`. */
export async function selectByLabel(s, label, value, scope = 'body') {
  const id = await idOfLabel(s, label, scope);
  await s.page.select(`[id="${id}"]`, value);
}

/** Click the switch whose accessible name (aria-label or text) is `name`. */
export async function clickSwitch(s, name, scope = 'body') {
  const handle = await waitFor(
    async () => {
      for (const h of await s.page.$$(`${scope} [role="switch"]`)) {
        const n = await h.evaluate((el) => (el.getAttribute('aria-label') || el.textContent || '').trim());
        if (n === name) return h;
      }
      return null;
    },
    { what: `switch ${name}` },
  );
  await handle.click();
}

/** `aria-checked` of the switch named `name`. */
export async function switchState(s, name, scope = 'body') {
  return s.page.evaluate(
    (scopeSel, n) => {
      const el = [...document.querySelectorAll(`${scopeSel} [role="switch"]`)].find(
        (x) => (x.getAttribute('aria-label') || x.textContent || '').trim() === n,
      );
      return el ? el.getAttribute('aria-checked') === 'true' : null;
    },
    scope,
    name,
  );
}

/** Click the button (or link) whose accessible name is `name` (aria-label, else text). */
export async function clickNamed(s, name, scope = 'body', sel = 'button, a') {
  const handle = await waitFor(
    async () => {
      for (const h of await s.page.$$(`${scope} :is(${sel})`)) {
        const ok = await h.evaluate((el, n) => {
          const vis = !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
          const label = (el.getAttribute('aria-label') || el.innerText || '').trim();
          return vis && !el.disabled && label === n;
        }, name);
        if (ok) return h;
      }
      return null;
    },
    { what: `control named ${name}` },
  );
  await handle.click();
}

/** Click the confirm button of the open confirm dialog and wait for it to close. */
export async function confirm(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(200);
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
  await waitFor(async () => (await count(s, '[data-testid="confirm-dialog-confirm"]')) === 0, { what: 'the confirm dialog to close' });
}

/** Texts of the elements matching `sel`. */
export const texts = (s, sel) => s.page.$$eval(sel, (els) => els.map((e) => e.innerText.trim()));

/** The id of the user with `email`, created (role user) if missing. Suites may share one database. */
export async function ensureUser(api, base, token, { name, email, password }) {
  const found = await api(base, token, 'GET', `/api/v1/users/search?query=${encodeURIComponent(email)}`);
  const hit = found.users.find((u) => u.email === email);
  if (hit) return hit.id;
  return (await api(base, token, 'POST', '/api/v1/auths/add', { name, email, password, role: 'user' })).id;
}

/** The id of the group named `name`, created if missing; `members` are added. */
export async function ensureGroup(api, base, token, name, members = []) {
  const groups = await api(base, token, 'GET', '/api/v1/groups/');
  let g = groups.find((x) => x.name === name);
  if (!g) g = await api(base, token, 'POST', '/api/v1/groups/create', { name, description: `${name} (e2e)` });
  if (members.length) await api(base, token, 'POST', `/api/v1/groups/id/${g.id}/users/add`, { user_ids: members });
  return g.id;
}

/** Close every toast (before screenshots). */
export async function clearToasts(s) {
  for (let i = 0; i < 10; i++) {
    const btn = await s.page.$('.ui-toast button');
    if (!btn) return;
    await btn.click().catch(() => {});
    await sleep(60);
  }
}

/** Scroll the element `sel` to the top of its scrolling container. */
export const scrollToTop = (s, sel) =>
  s.page
    .$eval(sel, (el) => {
      // the nearest ancestor that scrolls (scrollIntoView would also shift overflow-hidden shell boxes)
      let p = el.parentElement;
      while (p && !(/(auto|scroll)/.test(getComputedStyle(p).overflowY) && p.scrollHeight > p.clientHeight)) p = p.parentElement;
      if (p) p.scrollTop += el.getBoundingClientRect().top - p.getBoundingClientRect().top - 16;
    })
    .catch(() => {});

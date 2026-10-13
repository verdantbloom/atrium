// Shared steps for the admin-users-groups e2e files (a .js module, so e2e.sh, which runs *.mjs, does not run it as a test).
import { api, apiToken, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-admin-users-groups', import.meta.url).pathname;

/** A short tag that keeps this run's data apart from other suites on the same database. */
export const TAG = Date.now().toString(36).slice(-6);

export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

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

/** Click through `$eval` (toasts can cover bottom-right buttons). */
export const press = (s, sel) => s.page.$eval(sel, (b) => b.click());

/** Wait for a dialog with the test id, then a moment for its fade-in (axe and screenshots). */
export async function dialog(s, testId) {
  await s.page.waitForSelector(`[data-testid="${testId}"]`, { visible: true });
  await sleep(250);
}

export async function dialogGone(s, testId) {
  await waitFor(async () => !(await s.page.$(`[data-testid="${testId}"]`)), { what: `${testId} closed` });
}

/** Emails of the rows in the users table, in order. */
export const rowEmails = (s) => s.page.$$eval('[data-testid="aug-user-row"]', (rows) => rows.map((r) => r.getAttribute('data-email')));

/** Wait until the table shows exactly `emails` (in that order). */
export async function expectRows(s, emails, what = 'rows') {
  await waitFor(async () => JSON.stringify(await rowEmails(s)) === JSON.stringify(emails), { what: `${what}: ${emails.join(', ')}` });
}

/** Wait until the table shows exactly `emails`, in any order. */
export async function expectRowSet(s, emails, what = 'rows') {
  const want = [...emails].sort().join(',');
  await waitFor(async () => (await rowEmails(s)).sort().join(',') === want, { what: `${what}: ${emails.join(', ')}` });
}

/** Open the row menu of `email` and pick the item with test id `item`. */
export async function rowAction(s, email, item) {
  const menu = `[data-testid="aug-user-row"][data-email="${email}"] [data-testid="aug-user-menu"]`;
  await s.page.waitForSelector(menu, { visible: true });
  await s.page.click(menu);
  await s.page.waitForSelector(`[data-testid="${item}"]`, { visible: true });
  await s.page.click(`[data-testid="${item}"]`);
}

/** Type into the users search box and wait for the list to settle. */
export async function search(s, text) {
  await fill(s, '#aug-users-search', text);
  await sleep(400);
  await s.idle(300);
}

/** Admin API session for seeding and checking (Node side). */
export async function adminApi(base) {
  const token = await apiToken(base);
  return (method, p, body) => api(base, token, method, p, body);
}

/** Create an account through the admin API. */
export async function addUser(call, { name, email, password = 'pass-1234', role = 'user' }) {
  return call('POST', '/api/v1/auths/add', { name, email, password, role });
}

/** Every user whose name or email contains `query`, in the server's order for `orderBy`/`direction`. */
export async function usersByQuery(call, query, orderBy, direction) {
  const out = [];
  for (let page = 1; ; page++) {
    const q = new URLSearchParams({ query, page: String(page) });
    if (orderBy) q.set('order_by', orderBy);
    if (direction) q.set('direction', direction);
    const r = await call('GET', `/api/v1/users/?${q}`);
    out.push(...r.users);
    if (!r.users.length || out.length >= r.total) return out;
  }
}

/** A finished two-message chat owned by the user with `token`. */
export async function seedChat(base, token, title, question, answer) {
  const now = Math.floor(Date.now() / 1000);
  const u = 'u-' + Math.random().toString(36).slice(2, 10);
  const a = 'a-' + Math.random().toString(36).slice(2, 10);
  const history = {
    currentId: a,
    messages: {
      [u]: { id: u, parentId: null, childrenIds: [a], role: 'user', content: question, timestamp: now, models: ['mock'] },
      [a]: { id: a, parentId: u, childrenIds: [], role: 'assistant', content: answer, model: 'mock', modelName: 'Mock', done: true, timestamp: now },
    },
  };
  return api(base, token, 'POST', '/api/v1/chats/new', { chat: { title, models: ['mock'], history, messages: [] } });
}

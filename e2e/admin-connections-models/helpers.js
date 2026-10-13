// Shared steps for the admin-connections-models e2e files (a .js module, so e2e.sh, which runs *.mjs, skips it).
import { api, sleep, waitFor } from '../lib.mjs';

export const SHOTS = process.env.ATRIUM_SHOTS || new URL('../../../reports/atrium-admin-connections-models', import.meta.url).pathname;
export const P = 'admin-connections-models';
export const tid = (id) => `[data-testid="${P}-${id}"]`;

/** The mock LLM runs on the backend's port + 1 (scripts/backend.sh); it speaks the OpenAI and Ollama APIs. */
export const mockPort = (base) => Number(new URL(base).port) + 1;
/** A port in our range where nothing listens (for failing checks). */
export const deadPort = (base) => Number(new URL(base).port) + 9;

export const bodyText = (s) => s.page.evaluate(() => document.body.innerText);

export async function expectText(s, re, timeout = 15000) {
  await waitFor(async () => re.test(await bodyText(s)), { timeout, what: `text ${re}` });
}

export async function expectNoText(s, re, timeout = 15000) {
  await waitFor(async () => !re.test(await bodyText(s)), { timeout, what: `no text ${re}` });
}

export async function expectToast(s, re, timeout = 15000) {
  await waitFor(() => s.page.$$eval('.ui-toast', (els, src) => els.some((e) => new RegExp(src).test(e.innerText)), re.source), { timeout, what: `toast ${re}` });
}

/** Replace an input's text. */
export async function fill(s, sel, text) {
  await s.page.click(sel, { clickCount: 3 });
  await s.page.keyboard.down('Control');
  await s.page.keyboard.press('a');
  await s.page.keyboard.up('Control');
  await s.page.keyboard.press('Backspace');
  if (text) await s.page.type(sel, text);
}

/** Click through `$eval` (toasts may cover buttons in the bottom-right corner). */
export const press = (s, sel) => s.page.$eval(sel, (b) => b.click());

/** The switch inside the element `sel`. */
export const switchOn = (s, sel) => s.page.$eval(`${sel} button[role="switch"]`, (e) => e.getAttribute('aria-checked') === 'true');

export async function flip(s, sel) {
  const before = await switchOn(s, sel);
  await s.page.$eval(`${sel} button[role="switch"]`, (b) => b.click());
  await waitFor(async () => (await switchOn(s, sel)) !== before, { what: `switch ${sel} flips` });
}

/** Wait until the open dialog has faded in (axe flags colours mid-fade). */
export async function dialog(s, id) {
  await s.page.waitForSelector(tid(id), { visible: true });
  await sleep(300);
}

export async function dialogClosed(s, id) {
  await waitFor(async () => !(await s.page.$(tid(id))), { what: `${id} closed` });
}

/** Confirm the open confirm dialog. */
export async function confirm(s) {
  await s.page.waitForSelector('[data-testid="confirm-dialog-confirm"]', { visible: true });
  await sleep(250);
  await s.page.click('[data-testid="confirm-dialog-confirm"]');
  await waitFor(async () => !(await s.page.$('[data-testid="confirm-dialog-confirm"]')), { what: 'confirm dialog closed' });
}

/** Wait for the page's skeletons to go and the network to settle. */
export async function settled(s) {
  await waitFor(async () => !(await s.page.$('.ui-skeleton')), { what: 'page loaded' });
  await s.idle();
}

export async function openConnections(s) {
  await s.goto('/admin/connections', { waitFor: tid('connections-page') });
  await settled(s);
}

export async function openModels(s) {
  await s.goto('/admin/models', { waitFor: tid('models-page') });
  await settled(s);
}

/** Go to a new chat without reloading (Ctrl+Shift+O), open the model picker, return the offered model ids in order. */
export async function pickerIds(s) {
  await s.page.keyboard.down('Control');
  await s.page.keyboard.down('Shift');
  await s.page.keyboard.press('O');
  await s.page.keyboard.up('Shift');
  await s.page.keyboard.up('Control');
  await s.page.waitForSelector('[data-testid="model-picker"]', { visible: true });
  await sleep(300);
  await s.page.click('[data-testid="model-picker"]');
  await s.page.waitForSelector('[data-testid^="model-option"]', { visible: true });
  await sleep(150);
  const ids = await s.page.$$eval('[data-testid^="model-option"]', (els) =>
    els.map((e) => e.getAttribute('data-model') || e.getAttribute('data-testid').replace(/^model-option-?/, '')).filter(Boolean),
  );
  await s.page.keyboard.press('Escape');
  await sleep(150);
  return ids;
}

/** Ids of the rows of a list (`conn-row` → data-url, `model-row` → data-model-id ...). */
export const rowAttrs = (s, row, attr) => s.page.$$eval(tid(row), (els, a) => els.map((e) => e.getAttribute(a)), attr);

export const connRow = (url) => `${tid('conn-row')}[data-url="${url}"]`;
export const modelRow = (id) => `${tid('model-row')}[data-model-id="${id}"]`;

/** Ids of `/api/models` for a token. */
export async function apiModelIds(base, token) {
  return (await api(base, token, 'GET', '/api/models?refresh=true')).data.map((m) => m.id);
}

/** A regular user for the access checks. */
export const ULA = { name: 'Ula Tester', email: 'ula@atrium.test', password: 'ula-pass-123' };

export async function ensureUser(base, adminToken, user) {
  const found = (await api(base, adminToken, 'GET', `/api/v1/users/search?query=${encodeURIComponent(user.email)}`)).users.find((u) => u.email === user.email);
  if (found) return found;
  return api(base, adminToken, 'POST', '/api/v1/auths/add', { ...user, role: 'user' });
}

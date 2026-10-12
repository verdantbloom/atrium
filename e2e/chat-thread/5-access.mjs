// chat-thread e2e (5/5): what a non-admin user sees: no models yet, other people's chats and missing chats, chat
// permissions turned off (edit, delete, regenerate, temporary), and temporary chats enforced by the admin.
import { launch, signIn, signOut, finish, waitFor, waitPath, shots, axe, noSidewaysScroll, apiToken, api } from '../lib.mjs';
import { SHOTS, sel, send, waitReply, makeHistory, seedChat } from './lib/thread.mjs';

const base = process.argv[2];
const s = await launch(base, { tag: 'chat-thread:access', out: SHOTS });
const { page } = s;
const uma = { email: `uma-${Date.now()}@atrium.test`, password: 'uma-pass-1', name: 'Uma' };

try {
  const admin = await apiToken(base);
  await api(base, admin, 'POST', '/api/v1/auths/add', { name: uma.name, email: uma.email, password: uma.password, role: 'user' });
  const adminChat = await seedChat(base, admin, { title: 'Admin only', history: makeHistory(1) });
  const setChatPermissions = async (chat) => {
    const perms = await api(base, admin, 'GET', '/api/v1/users/default/permissions');
    perms.chat = { ...perms.chat, ...chat };
    await api(base, admin, 'POST', '/api/v1/users/default/permissions', perms);
  };

  await s.step('sign in as a user without any model', () => signIn(s, uma));

  await s.step('no models: the empty chat says so and the composer is off', async () => {
    await s.goto('/', { waitFor: '[data-testid="chat-empty"]' });
    await page.waitForSelector('[data-testid="no-models"]', { visible: true });
    const text = await page.$eval('[data-testid="no-models"]', (e) => e.textContent);
    if (!/Ask an administrator/.test(text)) throw new Error(`notice: ${text}`);
    if (!(await page.$eval(sel.input, (e) => e.disabled))) throw new Error('the composer is enabled');
    await shots(s, SHOTS, 'no-models');
    await axe(s, 'no-models');
  });

  await s.step("someone else's chat and a missing chat show a clear message", async () => {
    s.expectHttp(401, new RegExp(`^/api/v1/chats/${adminChat}$`), 'GET');
    await s.goto(`/c/${adminChat}`);
    await page.waitForSelector('[data-testid="chat-thread-new"]', { visible: true });
    const body = await page.$eval('[data-testid="chat-unavailable"]', (e) => e.innerText);
    if (!/Chat unavailable/.test(body) || !/don't have access/.test(body)) throw new Error(`message: ${body}`);
    await shots(s, SHOTS, 'unavailable');
    await axe(s, 'unavailable');
    await noSidewaysScroll(s, 'unavailable');
    s.expectHttp(401, /^\/api\/v1\/chats\/00000000-0000-4000-8000-00000000beef$/, 'GET');
    s.expectHttp(404, /^\/api\/v1\/chats\/00000000-0000-4000-8000-00000000beef$/, 'GET');
    await s.goto('/c/00000000-0000-4000-8000-00000000beef', { waitFor: '[data-testid="chat-thread-new"]' });
    await page.click('[data-testid="chat-thread-new"]');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('[data-testid="chat-empty"]', { visible: true });
    // Still signed in.
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
  });

  await s.step('without edit, delete, regenerate and temporary permissions those controls are gone', async () => {
    await api(base, admin, 'POST', '/api/v1/models/create', {
      id: 'mock',
      base_model_id: null,
      name: 'mock',
      meta: {},
      params: {},
      access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }],
    });
    await setChatPermissions({ edit: false, delete_message: false, regenerate_response: false, temporary: false });
    await s.goto('/', { waitFor: `${sel.input}:not([disabled])` });
    if (await page.$('[data-testid="temporary-toggle"]')) throw new Error('temporary toggle shown');
    await send(s, 'Hello from a regular user');
    await waitReply(s, 1);
    for (const id of ['message-edit', 'message-delete', 'message-regenerate']) {
      if (await page.$(`[data-testid="${id}"]`)) throw new Error(`${id} is shown`);
    }
    if (!(await page.$('[data-testid="message-copy"]'))) throw new Error('copy is missing');
    await shots(s, SHOTS, 'restricted');
    await axe(s, 'restricted');
  });

  await s.step('temporary chats enforced: every new chat is temporary', async () => {
    await setChatPermissions({ temporary: true, temporary_enforced: true });
    const before = (await api(base, admin, 'GET', '/api/v1/chats/list/user/' + (await page.evaluate(() => fetch('/api/v1/auths/', { headers: { Authorization: 'Bearer ' + localStorage.getItem('atrium.token') } }).then((r) => r.json()).then((u) => u.id))))).length;
    await s.goto('/', { waitFor: '[data-testid="temporary-enforced"]' });
    await page.waitForSelector('[data-testid="temporary-notice"]', { visible: true });
    await send(s, 'Is this saved?');
    await waitReply(s, 1);
    if (new URL(page.url()).pathname !== '/') throw new Error(`moved to ${page.url()}`);
    const uid = await page.evaluate(() => fetch('/api/v1/auths/', { headers: { Authorization: 'Bearer ' + localStorage.getItem('atrium.token') } }).then((r) => r.json()).then((u) => u.id));
    const after = (await api(base, admin, 'GET', `/api/v1/chats/list/user/${uid}`)).length;
    if (after !== before) throw new Error('an enforced temporary chat was saved');
    await setChatPermissions({ edit: true, delete_message: true, regenerate_response: true, temporary: true, temporary_enforced: false });
  });

  await s.step('sign out', () => signOut(s));
} catch (err) {
  await finish(s, err);
}
await finish(s);

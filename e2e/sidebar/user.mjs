// E2E: the sidebar for a non-admin user whose role may not use projects (features.folders off): no Projects
// section and no "Move to project", no Admin in the user menu, the empty states, and the archived page.
import path from 'node:path';
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, finish, apiToken, api, waitFor, waitPath, sleep, waitStill } from '../lib.mjs';

const base = process.argv[2];
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve('reports/atrium-sidebar');
const s = await launch(base, { tag: 'sidebar-user', out: SHOTS });
const { page } = s;
const PANEL = '[data-testid="sidebar-panel"]';
const USER = { email: 'sam@atrium.test', password: 'sam-password-1', name: 'Sam Rivera' };

const admin = await apiToken(base);
await api(base, admin, 'POST', '/api/v1/auths/add', { name: USER.name, email: USER.email, password: USER.password, role: 'user' });
const defaults = await api(base, admin, 'GET', '/api/v1/users/default/permissions');
await api(base, admin, 'POST', '/api/v1/users/default/permissions', { ...defaults, features: { ...defaults.features, folders: false } });

try {
  await s.step('sign in as a user without projects', () => signIn(s, USER));

  await s.step('empty sidebar: hints, no projects', async () => {
    await page.waitForSelector(`${PANEL} [data-testid="sidebar-chats"]`, { visible: true });
    if (await page.$('[data-testid="sidebar-projects"]')) throw new Error('projects shown without the permission');
    const text = await page.$eval(PANEL, (e) => e.innerText);
    if (!/No chats yet/.test(text)) throw new Error(`empty state: ${text}`);
    if (!/Shift-click a chat to pin it/.test(text)) throw new Error('pinned hint missing');
    await s.idle();
    await shots(s, SHOTS, 'user-empty', {
      prepare: async (size) => {
        await page.waitForSelector(PANEL);
        if (size === '390') {
          await page.click('[data-testid="drawer-open"]');
          await page.waitForSelector('.shell[data-drawer="open"]');
          await page.mouse.move(380, 830);
          await waitStill(s, '[data-testid="user-menu"]');
        }
      },
    });
    await axe(s, 'user empty sidebar');
    await noSidewaysScroll(s, 'user empty sidebar');
  });

  await s.step('a chat row has no "Move to project"; the palette has no "New project"', async () => {
    const token = await apiToken(base, USER);
    const [chat] = await api(base, token, 'POST', '/api/v1/chats/import', {
      chats: [{ chat: { title: 'My first chat', models: ['mock'], history: { messages: {}, currentId: null }, messages: [] } }],
    });
    await s.goto('/', { waitFor: `${PANEL} a[data-chat-id="${chat.id}"]` });
    await page.hover(`${PANEL} a[data-chat-id="${chat.id}"]`);
    const menu = await page.evaluateHandle(
      (id) => document.querySelector(`a[data-chat-id="${id}"]`).closest('li').querySelector('[data-testid="sidebar-chat-menu"]'),
      chat.id,
    );
    await menu.click();
    await page.waitForSelector('[data-testid="sidebar-action-rename"]', { visible: true });
    if (await page.$('[data-testid="sidebar-action-move"]')) throw new Error('move to project offered without the permission');
    await page.keyboard.press('Escape');
    await page.keyboard.down('Control');
    await page.keyboard.press('KeyK');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="search-palette-input"]', { visible: true });
    await page.keyboard.type('project');
    await sleep(500);
    const rows = await page.$$eval('[data-testid="search-palette-row"]', (els) => els.map((e) => e.innerText));
    if (rows.some((r) => /New project/.test(r))) throw new Error('"New project" offered without the permission');
    await page.keyboard.press('Escape');
    await page.waitForSelector('[data-testid="search-palette"]', { hidden: true });
  });

  await s.step('user menu has no Admin', async () => {
    await page.click('[data-testid="user-menu"]');
    await page.waitForSelector('[data-testid="sign-out"]', { visible: true });
    const items = await page.$$eval('[role="menu"] [role="menuitem"]', (els) => els.map((e) => e.innerText.trim()));
    if (items.includes('Admin')) throw new Error(`user menu: ${items}`);
    if (!items.includes('Settings') || !items.includes('Sign out')) throw new Error(`user menu: ${items}`);
    await page.keyboard.press('Escape');
  });

  await s.step('archived page: empty state', async () => {
    await page.click('[data-testid="sidebar-archived"]');
    await waitPath(s, /^\/archived$/);
    await waitFor(() => page.$eval('[data-testid="archived-page"]', (e) => /No archived chats/.test(e.innerText)).catch(() => false), { what: 'empty state' });
    if (await page.$('[data-testid="archived-restore-all"]')) throw new Error('restore all offered with nothing archived');
    await axe(s, 'user archived');
  });

  await s.step('sign out clears the sidebar', async () => {
    await signOut(s);
    if (await page.$(PANEL)) throw new Error('sidebar still rendered after sign-out');
  });

  await api(base, admin, 'POST', '/api/v1/users/default/permissions', defaults);
  await finish(s);
} catch (err) {
  await api(base, admin, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
  await finish(s, err);
}

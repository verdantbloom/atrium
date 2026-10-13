// Foundation e2e: sign-in, the shell, every stub feature route, deep links, the default chat over the socket,
// the command palette and shortcuts, the dev kit (every library loads), the phone drawer, sign-out.
//
//   node e2e/foundation/foundation.mjs http://127.0.0.1:21200
// Screenshots go to $ATRIUM_SHOTS (default reports/atrium-foundation).
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { ADMIN, PHONE, DESKTOP, api, apiToken, axe, clickText, finish, launch, noSidewaysScroll, pathOf, shots, signIn, signOut, sleep, waitFor, waitPath, waitStill } from '../lib.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-foundation');
const base = process.argv[2];
const s = await launch(base, { tag: 'foundation', out: SHOTS });
const { page } = s;

const visibleText = (re) =>
  page.evaluate((src, flags) => new RegExp(src, flags).test(document.querySelector('#main')?.innerText || ''), re.source, re.flags);
const expectText = (re, what = String(re)) => waitFor(() => visibleText(re), { what });

try {
  await s.step('signed out: / redirects to the sign-in screen', async () => {
    await s.goto('/');
    await page.waitForSelector('#email', { visible: true });
    await waitPath(s, /^\/auth$/);
    await shots(s, SHOTS, 'auth');
    await axe(s, 'auth');
    await noSidewaysScroll(s, 'auth');
  });

  await s.step('signed out: a deep link keeps its target', async () => {
    await s.goto('/workspace/models');
    await page.waitForSelector('#email', { visible: true });
    const url = new URL(page.url());
    if (url.pathname !== '/auth' || url.searchParams.get('redirect') !== '/workspace/models') throw new Error(`unexpected ${page.url()}`);
  });

  await s.step('wrong password shows the server error', async () => {
    s.expectHttp(400, /^\/api\/v1\/auths\/signin$/, 'POST');
    await page.type('#email', ADMIN.email);
    await page.type('#password', 'not-the-password');
    await page.click('[data-testid="auth-submit"]');
    await page.waitForSelector('[role="alert"]', { visible: true });
    const msg = await page.$eval('[role="alert"]', (e) => e.textContent);
    if (!/incorrect/i.test(msg)) throw new Error(`unexpected error text: ${msg}`);
  });

  await s.step('sign in lands on the deep link', async () => {
    await page.$eval('#password', (e) => {
      e.select();
    });
    await page.keyboard.press('Backspace');
    await page.type('#password', ADMIN.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    });
    await waitPath(s, /^\/workspace\/models$/);
    await expectText(/Assistants built on a base model/);
  });

  await s.step('the shell renders (empty chat)', async () => {
    await page.click('[data-testid="nav-chat-thread.new"]');
    await waitPath(s, /^\/$/);
    await page.waitForSelector('#composer-input', { visible: true });
    await expectText(/Ask anything/);
    await waitFor(() => page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok'), { what: 'socket connected' });
    const model = await page.$eval('[data-testid="model-picker"]', (e) => e.textContent);
    if (!/mock/.test(model)) throw new Error(`model picker shows ${model}`);
    await s.idle();
    await shots(s, SHOTS, 'shell-empty');
    await axe(s, 'shell-empty');
    await noSidewaysScroll(s, 'shell-empty');
  });

  const stubPages = [
    ['/notes', /Write things down, share them/],
    ['/images', /Describe a picture/],
    ['/workspace', /Workspace/],
    ['/workspace/models', /Assistants built on a base model/],
    ['/workspace/knowledge', /Collections of documents a model can read from/],
    ['/workspace/prompts', /Text you use often/],
    ['/workspace/tools', /Tool servers let models take actions/],
    ['/settings/account', /Change the password you sign in with/],
    ['/settings/personalization', /Use memories in chats/],
    ['/admin/users', /Everyone who can sign in|on this server/],
    ['/admin/groups', /Groups give their members extra permissions/],
    ['/admin/connections', /Where models come from/],
    ['/admin/models', /Every model your connections offer/],
    ['/admin/settings', /These apply to everyone who uses this Atrium server/],
    // /s/<id> is the public shared page (no shell): covered by e2e/share.
    ['/licences', /JetBrains Mono/],
  ];
  await s.step('every stub feature route opens from a direct load (SPA fallback)', async () => {
    for (const [p, re] of stubPages) {
      await s.goto(p, { waitFor: '[data-testid="sidebar"]' });
      await expectText(re, `${p} content`);
      if (pathOf(s) !== p) throw new Error(`${p} ended at ${pathOf(s)}`);
    }
  });

  await s.step('in-app navigation: sidebar entries and frame tabs', async () => {
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await page.click('[data-testid="nav-notes"]');
    await waitPath(s, /^\/notes$/);
    await page.click('[data-testid="nav-images"]');
    await waitPath(s, /^\/images$/);
    await clickText(s, '[role="tab"]', /^workspace$/i);
    await page.click('[data-testid="nav-knowledge"]');
    await waitPath(s, /^\/workspace\/knowledge$/);
    await page.click('[data-testid="nav-admin-users"]');
    await waitPath(s, /^\/admin\/users$/);
    await page.click('[data-testid="frame-tab-groups"]');
    await waitPath(s, /^\/admin\/groups$/);
    await expectText(/Groups give their members extra permissions/);
    await shots(s, SHOTS, 'admin');
    await axe(s, 'admin');
    await page.click('[data-testid="user-menu"]');
    await clickText(s, '[role="menuitem"]', /^Settings$/);
    // settings opens as a dialog over the page on desktop (the screenshot at phone width shows the settings page)
    await page.waitForSelector('[data-testid="settings-dialog"]', { visible: true });
    await waitPath(s, /^\/admin\/groups$/);
    await shots(s, SHOTS, 'settings');
    await axe(s, 'settings');
    await noSidewaysScroll(s, 'settings');
    await clickText(s, '[role="tab"]', /^chats$/i);
  });

  await s.step('unknown pages show the 404 inside the shell', async () => {
    await s.goto('/no/such/page', { waitFor: '[data-testid="sidebar"]' });
    await expectText(/Page not found/);
    await shots(s, SHOTS, 'not-found');
    await axe(s, 'not-found');
  });

  let chatId;
  await s.step('default chat: send a message, the reply streams over the socket', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await page.click('#composer-input');
    await page.keyboard.type('Hello from the foundation test');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[data-testid="message-user"]', { visible: true });
    await waitFor(
      () => page.$$eval('[data-testid="message-assistant"]', (els) => els.length === 1 && els[0].innerText.trim().length > 10 && !els[0].querySelector('.seam-caret')),
      { timeout: 30000, what: 'a finished assistant reply' },
    );
    await waitPath(s, /^\/c\/[0-9a-f-]{36}$/);
    chatId = pathOf(s).split('/')[2];
    await page.waitForSelector(`a[href="/c/${chatId}"]`, { visible: true });
    await s.idle();
    await shots(s, SHOTS, 'shell-chat');
    await axe(s, 'shell-chat');
    await noSidewaysScroll(s, 'shell-chat');
  });

  await s.step('deep link to the chat reloads it from the server', async () => {
    const reply = await page.$eval('[data-testid="message-assistant"]', (e) => e.innerText.trim());
    await s.goto(`/c/${chatId}`, { waitFor: '[data-testid="message-assistant"]' });
    await waitFor(async () => (await page.$eval('[data-testid="message-assistant"]', (e) => e.innerText.trim())).startsWith(reply.split('\n')[0]), {
      what: 'the same reply after reload',
    });
    const token = await apiToken(base);
    const chat = await api(base, token, 'GET', `/api/v1/chats/${chatId}`);
    const assistant = Object.values(chat.chat.history.messages).find((m) => m.role === 'assistant');
    if (!assistant?.done || !assistant.content) throw new Error('the reply was not persisted');
  });

  await s.step('a chat that does not exist shows an error, not a crash', async () => {
    s.expectHttp(401, /^\/api\/v1\/chats\/00000000-0000-4000-8000-000000000000$/, 'GET');
    s.expectHttp(404, /^\/api\/v1\/chats\/00000000-0000-4000-8000-000000000000$/, 'GET');
    await s.goto('/c/00000000-0000-4000-8000-000000000000', { waitFor: '[data-testid="sidebar"]' });
    await expectText(/Chat unavailable/);
  });

  await s.step('command palette and shortcuts', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('licences');
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/licences$/);
    await page.keyboard.down('Control');
    await page.keyboard.down('Shift');
    await page.keyboard.press('KeyO');
    await page.keyboard.up('Shift');
    await page.keyboard.up('Control');
    await waitPath(s, /^\/$/);
  });

  await s.step('sidebar collapses to the rail and back', async () => {
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector('.shell[data-collapsed="true"]');
    await sleep(300);
    await page.screenshot({ path: path.join(SHOTS, 'shell-collapsed-1440.png') });
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector('.shell[data-collapsed="false"]');
  });

  await s.step('phones: the sidebar is an off-canvas drawer', async () => {
    await page.setViewport(PHONE);
    await sleep(300);
    const hidden = await page.$eval('.shell-side', (e) => getComputedStyle(e).visibility === 'hidden');
    if (!hidden) throw new Error('the drawer is visible before opening it');
    await page.click('[data-testid="drawer-open"]');
    await page.waitForSelector('.shell[data-drawer="open"]');
    await waitStill(s, '[data-testid="user-menu"]');
    await page.screenshot({ path: path.join(SHOTS, 'drawer-390.png') });
    await axe(s, 'drawer');
    await page.click('[data-testid="nav-notes"]');
    await waitPath(s, /^\/notes$/);
    await page.waitForSelector('.shell[data-drawer="closed"]');
    await page.setViewport(DESKTOP);
  });

  await s.step('dev kit: components and every bundled library', async () => {
    await s.goto('/dev/kit', { waitFor: '[data-testid="library-smoke"]' });
    await waitFor(() => page.$$eval('[data-lib]', (els) => els.length === 5), { what: '5 library results', timeout: 20000 });
    const libs = await page.$$eval('[data-lib]', (els) => els.map((e) => [e.dataset.lib, e.dataset.ok, e.innerText]));
    const bad = libs.filter(([, ok]) => ok !== 'true');
    if (bad.length) throw new Error(`libraries failed: ${JSON.stringify(bad)}`);
    await page.click('[data-testid="kit-open-modal"]');
    await page.waitForSelector('[data-testid="kit-modal"]', { visible: true });
    const focusedInside = await page.evaluate(() => document.querySelector('[data-testid="kit-modal"]').contains(document.activeElement));
    if (!focusedInside) throw new Error('focus did not move into the modal');
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[data-testid="kit-modal"]')), { what: 'modal closed' });
    await page.click('[data-testid="kit-menu"]');
    await page.waitForSelector('[role="menuitem"]', { visible: true });
    await page.keyboard.press('ArrowDown');
    const focused = await page.evaluate(() => document.activeElement?.textContent);
    if (!/Pin/.test(focused || '')) throw new Error(`arrow keys did not move in the menu (focus on ${focused})`);
    await page.keyboard.press('Escape');
    await waitFor(async () => !(await page.$('[role="menuitem"]')), { what: 'menu closed' });
    await page.evaluate(() => window.scrollTo(0, 0));
    await shots(s, SHOTS, 'devkit');
    await axe(s, 'devkit');
    await noSidewaysScroll(s, 'devkit');
  });

  await s.step('licences page', async () => {
    await s.goto('/licences', { waitFor: '.licences-list' });
    await shots(s, SHOTS, 'licences');
    await axe(s, 'licences');
  });

  await s.step('sign out returns to the sign-in screen', async () => {
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
    await waitPath(s, /^\/auth$/);
    // The token is gone: a protected deep link goes back to sign-in.
    await s.goto('/notes');
    await page.waitForSelector('#email', { visible: true });
  });

  await s.step('sign in again with the seeded admin', async () => {
    await signIn(s);
    await waitPath(s, /^\/notes$|^\/$/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}

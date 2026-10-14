// Foundation e2e (1/4): boot, sign-in, routing and guards, the shell (sidebar, top bar, banners, user menu, status
// bar), the command palette, the phone drawer, the dev kit and licences, sign-out. Atrium API v1 only.
//
//   node e2e/foundation/1-shell.mjs http://127.0.0.1:22410     (a backend from scripts/backend.sh)
import { DESKTOP, PHONE, axe, finish, launch, noSidewaysScroll, pathOf, retype, seeder, shots, signIn, signOut, sleep, waitFor, waitPath, waitStill } from '../lib.mjs';
import { SHOTS, expectMain, waitConnected } from './shared.js';

const s = await launch(process.argv[2], { tag: 'foundation-shell', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const ann = await seed.user({ name: 'Ann Lee' });

  await s.step('boot signed out: / goes to the sign-in page', async () => {
    await s.goto('/');
    await page.waitForSelector('#email', { visible: true });
    await waitPath(s, /^\/auth$/);
    await expectMain(s, /Sign in to Atrium/);
    await shots(s, SHOTS, 'sign-in');
    await axe(s, 'sign-in');
    await noSidewaysScroll(s, 'sign-in');
  });

  await s.step('a public page works signed out (licences)', async () => {
    await s.goto('/licences', { waitFor: '.licences-list' });
    await shots(s, SHOTS, 'licences');
    await axe(s, 'licences');
  });

  await s.step('a protected deep link keeps its target through sign-in', async () => {
    await s.goto('/settings');
    await page.waitForSelector('#email', { visible: true });
    if (!/redirect=%2Fsettings/.test(page.url())) throw new Error(`no redirect target in ${page.url()}`);
  });

  await s.step('a wrong password shows the server problem', async () => {
    s.expectHttp(401, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await page.type('#email', ann.email);
    await page.type('#password', 'not-the-password');
    await page.click('[data-testid="auth-submit"]');
    await page.waitForSelector('.ui-notice--error', { visible: true });
    await expectMain(s, /Wrong email or password/);
    await page.screenshot({ path: `${SHOTS}/sign-in-error-1440.png` });
  });

  await s.step('sign in lands on the deep link, with the shell connected', async () => {
    await retype(s, '#password', ann.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    });
    // /settings opens its first tab once features register tabs (e.g. /settings/account, /settings/shared).
    await waitPath(s, /^\/settings(\/[\w-]+)?$/);
    await waitConnected(s);
    await s.idle();
  });

  await s.step('the empty chat page: hero, composer, model picker; no admin item for a user', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await expectMain(s, /Ask anything/);
    await page.waitForSelector('[data-testid="model-picker"]', { visible: true });
    await page.click('[data-testid="user-menu"]');
    await page.waitForSelector('[data-testid="sign-out"]', { visible: true });
    const items = await page.$$eval('[role="menuitem"]', (els) => els.map((e) => e.textContent.trim()));
    if (items.some((t) => /^Admin/.test(t))) throw new Error(`a user sees the Admin item: ${items}`);
    await page.keyboard.press('Escape');
    await s.idle();
    await shots(s, SHOTS, 'shell-empty');
    await axe(s, 'shell-empty');
    await noSidewaysScroll(s, 'shell-empty');
  });

  await s.step('route guards: admin pages are refused, unknown pages are 404', async () => {
    await s.goto('/admin', { waitFor: '[data-testid="sidebar"]' });
    await expectMain(s, /Admins only/);
    await s.goto('/definitely/not/here', { waitFor: '[data-testid="sidebar"]' });
    await expectMain(s, /not found/i);
    await shots(s, SHOTS, 'not-found');
    await axe(s, 'not-found');
  });

  await s.step('a chat that does not exist shows "unavailable", not a crash', async () => {
    s.expectHttp(404, /^\/api\/v1\/chats\/01920000-0000-7000-8000-000000000000(\/thread)?$/, 'GET');
    s.expectRealtimeError('not_found'); // the page subscribes to chat:<id> and the server refuses it (realtime.md §4)
    await s.goto('/c/01920000-0000-7000-8000-000000000000', { waitFor: '[data-testid="sidebar"]' });
    await expectMain(s, /Chat unavailable/);
  });

  await s.step('banners: shown above the page, new ones arrive live, closing one sticks', async () => {
    const first = await seed.banner({ kind: 'warning', title: 'Maintenance', content: 'Tonight from **22:00**.', dismissible: true });
    await s.goto('/', { waitFor: '#composer-input' });
    await page.waitForSelector(`[data-testid="banner-${first.id}"]`, { visible: true });
    const live = await seed.banner({ kind: 'info', content: 'Live announcement', dismissible: false });
    await page.waitForSelector(`[data-testid="banner-${live.id}"]`, { visible: true, timeout: 10000 });
    await s.idle();
    await shots(s, SHOTS, 'banners');
    await axe(s, 'banners');
    await page.click(`[data-testid="banner-dismiss-${first.id}"]`);
    await waitFor(async () => !(await page.$(`[data-testid="banner-${first.id}"]`)), { what: 'banner closed' });
    await s.goto('/', { waitFor: `[data-testid="banner-${live.id}"]` });
    if (await page.$(`[data-testid="banner-${first.id}"]`)) throw new Error('the closed banner came back');
    await seed.call('DELETE', `/api/v1/banners/${live.id}`);
    await waitFor(async () => !(await page.$(`[data-testid="banner-${live.id}"]`)), { what: 'deleted banner gone (live)' });
  });

  await s.step('command palette (Mod+/) runs commands', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[data-testid="command-palette"]', { visible: true });
    await page.keyboard.type('licences');
    await page.keyboard.press('Enter');
    await waitPath(s, /^\/licences$/);
  });

  await s.step('sidebar collapses to the rail and back', async () => {
    await s.goto('/', { waitFor: '#composer-input' });
    await page.click('[data-testid="sidebar-collapse"]');
    await page.waitForSelector('.shell[data-collapsed="true"]');
    await sleep(300);
    await page.screenshot({ path: `${SHOTS}/shell-collapsed-1440.png` });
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
    await page.screenshot({ path: `${SHOTS}/drawer-390.png` });
    await axe(s, 'drawer');
    await page.setViewport(DESKTOP);
    await sleep(300);
  });

  await s.step('dev kit: components and every bundled library', async () => {
    await s.goto('/dev/kit', { waitFor: '[data-testid="library-smoke"]' });
    await waitFor(() => page.$$eval('[data-lib]', (els) => els.length === 5), { what: '5 library results', timeout: 20000 });
    const libs = await page.$$eval('[data-lib]', (els) => els.map((e) => [e.dataset.lib, e.dataset.ok, e.innerText]));
    const bad = libs.filter(([, ok]) => ok !== 'true');
    if (bad.length) throw new Error(`libraries failed: ${JSON.stringify(bad)}`);
    await page.evaluate(() => window.scrollTo(0, 0));
    await shots(s, SHOTS, 'devkit');
    await axe(s, 'devkit');
    await noSidewaysScroll(s, 'devkit');
  });

  await s.step('sign out returns to sign-in; the session is gone on the server', async () => {
    await s.goto('/', { waitFor: '[data-testid="user-menu"]' });
    await signOut(s);
    await waitPath(s, /^\/auth$/);
    const status = await page.evaluate(async () => (await fetch('/api/v1/me')).status);
    if (status !== 401) throw new Error(`GET /me after sign-out answered ${status}`);
    await s.goto('/settings');
    await page.waitForSelector('#email', { visible: true });
  });

  await s.step('an admin sees the admin item and frames', async () => {
    await signIn(s);
    await waitPath(s, /^\/$/);
    await s.goto('/settings', { waitFor: '[data-testid="sidebar"]' });
    await shots(s, SHOTS, 'settings');
    await axe(s, 'settings');
    await s.goto('/admin', { waitFor: '[data-testid="sidebar"]' });
    await expectMain(s, /Admin/);
    await shots(s, SHOTS, 'admin');
    await axe(s, 'admin');
    await s.goto('/workspace', { waitFor: '[data-testid="sidebar"]' });
    await axe(s, 'workspace');
    if (pathOf(s) !== '/workspace') throw new Error('workspace did not open');
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}

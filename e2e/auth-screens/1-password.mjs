// auth-screens e2e, part 1 (the shared backend of scripts/e2e.sh): email/password sign-in, show-password, errors,
// redirect back to the wanted page, sign-up when enabled (duplicate email, pending approval: check now, sign out,
// approval opens Atrium by itself), banners (markdown, dismiss, persisted), sign-out in every tab and sign-in in
// every tab, session expiry, a removed account, a non-admin on an admin page. Restores the server config it changes.
//
//   node e2e/auth-screens/1-password.mjs http://127.0.0.1:21250
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { ADMIN, api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { patchAdminConfig } from './lib/servers.mjs';
import { expectText as expectTextOn, fill as fillOn, shotsKeep, waitShown } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const base = process.argv[2];
const s = await launch(base, { tag: 'auth-screens/password', out: SHOTS });
const { page } = s;
const run = Date.now().toString(36);
const NEWBIE = { name: 'Nora Newcomer', email: `nora-${run}@atrium.test`, password: 'nora-password-1' };
const MEMBER = { name: 'Max Member', email: `max-${run}@atrium.test`, password: 'max-password-1' };
const GONE = { name: 'Gus Gone', email: `gus-${run}@atrium.test`, password: 'gus-password-1' };

const expectText = (re, p = page, timeout = 15000) => expectTextOn(p, re, timeout);
const fill = (sel, value, p = page) => fillOn(p, sel, value);
async function submitAndWait(selector, p = page) {
  await s.navigating(async () => {
    await p.click('[data-testid="auth-submit"]');
    await p.waitForSelector(selector, { visible: true, timeout: 20000 });
  });
}

let admin;
let restore = {};
try {
  admin = await apiToken(base);

  await s.step('sign-in screen', async () => {
    await s.goto('/auth', { waitFor: '#email' });
    await expectText(/Sign in/);
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-up offered while the server has it off');
    await shotsKeep(s, SHOTS, 'signin');
    await axe(s, 'signin');
    await noSidewaysScroll(s, 'signin', [320, 390, 768, 1024, 1440]);
  });

  await s.step('the password can be shown and hidden', async () => {
    await page.type('#password', 'secret');
    const type = () => page.$eval('#password', (e) => e.type);
    await page.click('[data-testid="password-toggle"]');
    if ((await type()) !== 'text') throw new Error('password not shown');
    const pressed = await page.$eval('[data-testid="password-toggle"]', (e) => e.getAttribute('aria-pressed'));
    if (pressed !== 'true') throw new Error(`toggle aria-pressed=${pressed}`);
    await page.click('[data-testid="password-toggle"]');
    if ((await type()) !== 'password') throw new Error('password not hidden again');
    await fill('#password', '');
  });

  await s.step('a wrong password shows the server error, keyboard only', async () => {
    s.expectHttp(400, /^\/api\/v1\/auths\/signin$/, 'POST');
    await page.focus('#email');
    await page.keyboard.type(ADMIN.email);
    await page.keyboard.press('Tab');
    await page.keyboard.type('not-the-password');
    await page.keyboard.press('Enter');
    await page.waitForSelector('[role="alert"]', { visible: true });
    const msg = await page.$eval('[role="alert"]', (e) => e.textContent);
    if (!/incorrect/i.test(msg)) throw new Error(`unexpected error: ${msg}`);
    await shotsKeep(s, SHOTS, 'signin-error');
  });

  await s.step('a deep link comes back after sign-in', async () => {
    await s.goto('/notes');
    await page.waitForSelector('#email', { visible: true });
    const u = new URL(page.url());
    if (u.pathname !== '/auth' || u.searchParams.get('redirect') !== '/notes') throw new Error(`at ${page.url()}`);
    await page.type('#email', ADMIN.email);
    await page.type('#password', ADMIN.password);
    await submitAndWait('[data-testid="sidebar"]');
    await waitPath(s, /^\/notes$/);
  });

  await s.step('banners: markdown, dismissible, kept dismissed', async () => {
    const now = Math.floor(Date.now() / 1000);
    await api(base, admin, 'POST', '/api/v1/configs/banners', {
      banners: [
        { id: `info-${run}`, type: 'info', title: 'Maintenance', content: 'Atrium restarts at **22:00** tonight. See [the status page](https://status.example.test).', dismissible: true, timestamp: now },
        { id: `warn-${run}`, type: 'warning', title: null, content: 'Uploads are paused while storage moves.', dismissible: false, timestamp: now },
      ],
    });
    await s.goto('/', { waitFor: '[data-testid="banners"]' });
    await page.waitForSelector(`[data-testid="banner-info-${run}"] strong`, { visible: true });
    const html = await page.$eval(`[data-testid="banner-info-${run}"]`, (e) => e.innerHTML);
    if (!/<strong>22:00<\/strong>/.test(html) || !/href="https:\/\/status\.example\.test"/.test(html)) throw new Error('banner markdown not rendered');
    if (await page.$(`[data-testid="banner-dismiss-warn-${run}"]`)) throw new Error('a non-dismissible banner has a close button');
    await s.idle();
    await shotsKeep(s, SHOTS, 'banners');
    await axe(s, 'banners');
    await noSidewaysScroll(s, 'banners');
    await page.click(`[data-testid="banner-dismiss-info-${run}"]`);
    await waitFor(async () => !(await page.$(`[data-testid="banner-info-${run}"]`)), { what: 'banner dismissed' });
    await s.goto('/', { waitFor: `[data-testid="banner-warn-${run}"]` });
    await s.idle();
    if (await page.$(`[data-testid="banner-info-${run}"]`)) throw new Error('dismissed banner came back after reload');
    await api(base, admin, 'POST', '/api/v1/configs/banners', { banners: [] });
  });

  await s.step('sign-out in one tab signs out every tab, sign-in signs them all in', async () => {
    const other = await s.browser.newPage();
    other.on('console', (m) => {
      if (m.type() === 'error') s.problems.push({ step: 'second tab', what: `console error: ${m.text()}` });
    });
    other.on('pageerror', (err) => s.problems.push({ step: 'second tab', what: `page error: ${err.message}` }));
    await other.setViewport({ width: 1440, height: 900 });
    await s.navigating(() => other.goto(`${base}/notes`, { waitUntil: 'domcontentloaded' }));
    await other.waitForSelector('[data-testid="sidebar"]', { visible: true });
    await page.bringToFront();
    await s.goto('/');
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    await signOut(s);
    // The second tab is in the background now: poll it with plain evaluations (no animation-frame waits).
    await s.navigating(() => waitShown(other, '#email', 10000));
    await expectText(/signed out in another tab/i, other);
    if (new URL(other.url()).searchParams.get('redirect') !== '/notes') throw new Error(`second tab at ${other.url()}`);
    // Sign in on the second tab: the first tab (on the sign-in screen) follows.
    await other.bringToFront();
    await other.type('#email', ADMIN.email);
    await other.type('#password', ADMIN.password);
    await s.navigating(async () => {
      await other.click('[data-testid="auth-submit"]');
      await other.waitForSelector('[data-testid="sidebar"]', { visible: true });
      await waitShown(page, '[data-testid="sidebar"]', 10000);
    });
    if (new URL(other.url()).pathname !== '/notes') throw new Error(`second tab landed on ${other.url()}`);
    await s.navigating(() => other.close());
    await page.bringToFront();
    await s.idle();
  });

  await s.step('sign-up when enabled; a taken email is refused', async () => {
    restore = { ...restore, ...(await patchAdminConfig(api, base, admin, { ENABLE_SIGNUP: true, DEFAULT_USER_ROLE: 'pending' })) };
    await signOut(s);
    await s.goto('/auth', { waitFor: '[data-testid="auth-switch"]' });
    await page.click('[data-testid="auth-switch"]');
    await page.waitForSelector('[data-testid="auth-signup-form"] #name', { visible: true });
    await expectText(/Create an account/);
    await shotsKeep(s, SHOTS, 'signup');
    await axe(s, 'signup');
    await noSidewaysScroll(s, 'signup');
    s.expectHttp(400, /^\/api\/v1\/auths\/signup$/, 'POST');
    await page.type('#name', 'Copy Cat');
    await page.type('#email', ADMIN.email);
    await page.type('#password', 'whatever-123');
    await page.click('[data-testid="auth-submit"]');
    await page.waitForSelector('[role="alert"]', { visible: true });
    const msg = await page.$eval('[role="alert"]', (e) => e.textContent);
    if (!/already registered/i.test(msg)) throw new Error(`unexpected error: ${msg}`);
  });

  await s.step('a new account waits for approval', async () => {
    await fill('#name', NEWBIE.name);
    await fill('#email', NEWBIE.email);
    await fill('#password', NEWBIE.password);
    await submitAndWait('[data-testid="pending-screen"]');
    await expectText(/Waiting for approval/);
    await expectText(new RegExp(NEWBIE.email.replace(/[.]/g, '\\.')));
    await page.waitForSelector('[data-testid="pending-admin"]', { visible: true });
    const contact = await page.$eval('[data-testid="pending-admin"] a', (e) => e.getAttribute('href'));
    if (contact !== `mailto:${ADMIN.email}`) throw new Error(`admin contact ${contact}`);
    await shotsKeep(s, SHOTS, 'pending');
    await axe(s, 'pending');
    await noSidewaysScroll(s, 'pending');
  });

  await s.step('pending: check now, then sign out', async () => {
    await page.click('[data-testid="pending-check"]');
    await waitFor(async () => /Still waiting/.test(await page.$eval('[data-testid="pending-status"]', (e) => e.textContent)), { what: 'still waiting' });
    await s.navigating(async () => {
      await page.click('[data-testid="pending-sign-out"]');
      await page.waitForSelector('#email', { visible: true });
    });
  });

  await s.step('pending: approval opens Atrium without a click', async () => {
    await page.type('#email', NEWBIE.email);
    await page.type('#password', NEWBIE.password);
    await submitAndWait('[data-testid="pending-screen"]');
    const tok = await apiToken(base, NEWBIE);
    const me = await api(base, tok, 'GET', '/api/v1/auths/');
    await api(base, admin, 'POST', `/api/v1/users/${me.id}/update`, { role: 'user' });
    await s.navigating(() => page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 }));
    await s.idle();
  });

  await s.step('a member sees "admins only" on an admin page', async () => {
    await s.goto('/admin', { waitFor: '[data-testid="sidebar"]' });
    await expectText(/Admins only/);
    await restoreConfig();
  });

  await s.step('an expired session returns to sign-in, then to the page', async () => {
    await api(base, admin, 'POST', '/api/v1/auths/add', { name: MEMBER.name, email: MEMBER.email, password: MEMBER.password, role: 'user' });
    restore = { ...restore, ...(await patchAdminConfig(api, base, admin, { JWT_EXPIRES_IN: '70s' })) };
    await signOut(s);
    await s.goto('/notes', { waitFor: '#email' });
    await page.type('#email', MEMBER.email);
    await page.type('#password', MEMBER.password);
    await submitAndWait('[data-testid="sidebar"]');
    await waitPath(s, /^\/notes$/);
    // The token lasts 70 s; Atrium ends the session a minute before it expires (checked every 15 s).
    await restoreConfig();
    await s.navigating(() => page.waitForSelector('#email', { visible: true, timeout: 40000 }));
    await expectText(/session expired/i);
    if (new URL(page.url()).searchParams.get('redirect') !== '/notes') throw new Error(`at ${page.url()}`);
    await shotsKeep(s, SHOTS, 'expired');
    await page.type('#email', MEMBER.email);
    await page.type('#password', MEMBER.password);
    await submitAndWait('[data-testid="sidebar"]');
    await waitPath(s, /^\/notes$/);
  });

  await s.step('a removed account is signed out on the next load', async () => {
    const gone = await api(base, admin, 'POST', '/api/v1/auths/add', { name: GONE.name, email: GONE.email, password: GONE.password, role: 'user' });
    await signOut(s);
    await signIn(s, GONE);
    s.expectHttp(401, /^\/api\//);
    await api(base, admin, 'DELETE', `/api/v1/users/${gone.id}`);
    await s.goto('/notes', { waitFor: '#email' });
    await expectText(/session has expired/i);
    const token = await page.evaluate(() => localStorage.getItem('atrium.token'));
    if (token) throw new Error('the stale token was kept');
  });

  await s.step('the foundation sign-in still works (admin)', async () => {
    await signIn(s);
    if (pathOf(s) !== '/') throw new Error(`landed on ${pathOf(s)}`);
    await signOut(s);
  });
} catch (err) {
  await cleanup();
  await finish(s, err);
}
await cleanup();
await finish(s);

async function restoreConfig() {
  if (Object.keys(restore).length) await patchAdminConfig(api, base, admin, restore);
  restore = {};
}

async function cleanup() {
  try {
    await restoreConfig();
    await api(base, admin, 'POST', '/api/v1/configs/banners', { banners: [] });
  } catch (e) {
    console.error(`[auth-screens/password] cleanup failed: ${e}`);
  }
  await sleep(10);
}

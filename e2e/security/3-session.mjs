// security: tokens and sessions. Where the token lives, that it never shows up in a URL or a log line, that signing
// out clears it everywhere (other tabs too), that a dead session (401) ends cleanly, and that `?redirect=` and the
// OAuth landing can't send anyone to another site.
//
//   node atrium/e2e/security/3-session.mjs http://127.0.0.1:21450
import { launch, signIn, signOut, finish, apiToken, api, waitFor, waitPath, pathOf, sleep, ADMIN } from '../lib.mjs';
import { armTraps, assertClean, signInVia } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-session' });
const { page } = s;
const run = Date.now().toString(36);

// Everything the page requests (HTTP and WebSocket URLs) and logs, to look for the token in it.
const urls = [];
const logs = [];
const cdp = await page.createCDPSession();
await cdp.send('Network.enable');
cdp.on('Network.requestWillBeSent', (e) => urls.push(e.request.url));
cdp.on('Network.webSocketCreated', (e) => urls.push(e.url));
page.on('console', (m) => logs.push(m.text()));

const token = () => page.evaluate(() => localStorage.getItem('atrium.token'));
const origin = new URL(BASE).origin;

let err;
try {
  await armTraps(page);

  await s.step('the token is in localStorage; the cookie is HttpOnly and SameSite', async () => {
    await signIn(s);
    const t = await token();
    if (!t || t.split('.').length !== 3) throw new Error(`no JWT in localStorage: ${t}`);
    const cookie = (await page.cookies()).find((c) => c.name === 'token');
    if (!cookie || !cookie.httpOnly || !['Lax', 'Strict'].includes(cookie.sameSite)) throw new Error(`cookie ${JSON.stringify(cookie)}`);
    if ((await page.evaluate(() => document.cookie)).includes(t)) throw new Error('the token is readable in document.cookie');
  });

  await s.step('the token never appears in a URL or a console line', async () => {
    // Exercise the app a little: chats, settings, the socket.
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await waitFor(() => page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok').catch(() => false), { what: 'socket connected' });
    await s.goto('/settings/account');
    await s.idle();
    const t = await token();
    const leaks = [...urls.filter((u) => u.includes(t) || /[?&#]token=/.test(u)), ...logs.filter((l) => l.includes(t))];
    if (leaks.length) throw new Error(`token leaked: ${leaks.map((l) => l.slice(0, 120)).join(' | ')}`);
    if (!urls.some((u) => u.includes('/ws/socket.io'))) throw new Error('no socket connection was seen');
  });

  await s.step('signing out clears the token, the cookie and other tabs', async () => {
    const other = await s.browser.newPage();
    await other.goto(`${BASE}/`, { waitUntil: 'domcontentloaded' });
    await other.waitForSelector('[data-testid="sidebar"]', { visible: true });
    const t = await token();
    // A background tab gets no animation frames (puppeteer's clicks and visibility checks need them).
    await page.bringToFront();
    await signOut(s);
    if (await token()) throw new Error('token still in localStorage');
    if ((await page.cookies()).some((c) => c.name === 'token' && c.value)) throw new Error('token cookie still set');
    // The other tab follows (storage event) and lands on the sign-in screen with a notice.
    await other.bringToFront();
    await other.waitForSelector('#email', { visible: true, timeout: 10000 });
    const notice = await other.evaluate(() => document.body.innerText);
    if (!/signed out in another tab/i.test(notice)) throw new Error(`other tab: ${notice.slice(0, 200)}`);
    await other.close();
    await page.bringToFront();
    // Back: the browser may restore the signed-in page from its back/forward cache; it must not show the old
    // session's screens (the app reloads it), and private pages lead to the sign-in screen. A poll the frozen page
    // had queued may still go out before the reload: the server refuses it (no token, no cookie).
    s.expectHttp(401, /^\/api\/v1\/configs\/banners$/);
    await s.navigating(async () => {
      await page.goBack().catch(() => {});
      await page.waitForSelector('#email', { visible: true, timeout: 15000 });
    });
    if (await page.$('[data-testid="sidebar"]')) throw new Error('the signed-in shell is back on screen after sign-out');
    await s.goto('/settings/account', { waitFor: '#email' });
    if (!/^\/auth/.test(pathOf(s))) throw new Error(`signed-out user reached ${pathOf(s)}`);
    // Without the token or the cookie, the server answers 401 to the page.
    s.expectHttp(401, /^\/api\/v1\/auths\/$/);
    const status = await page.evaluate(() => fetch('/api/v1/auths/', { credentials: 'same-origin' }).then((r) => r.status));
    if (status !== 401) throw new Error(`/api/v1/auths/ after sign-out: ${status}`);
    if (!t) throw new Error('no token before sign-out');
  });

  await s.step('?redirect= only goes to paths inside the app', async () => {
    const cases = [
      ['%2F%2Fevil.example', '/'],
      ['https%3A%2F%2Fevil.example', '/'],
      ['%2F%5Cevil.example', '/'],
      ['%2F%09%2Fevil.example', '/'],
      ['javascript%3Aalert(1)', '/'],
      ['%2Fnotes', '/notes'],
    ];
    // Signing in with the redirect.
    await signInVia(s, `?redirect=${cases[0][0]}`, ADMIN);
    if (new URL(page.url()).origin !== origin || pathOf(s) !== '/') throw new Error(`after sign-in: ${page.url()}`);
    // Already signed in: /auth sends you on at once.
    for (const [q, want] of cases) {
      await s.goto(`/auth?redirect=${q}`);
      await waitPath(s, new RegExp(`^${want.replace('/', '\\/')}$`));
      if (new URL(page.url()).origin !== origin) throw new Error(`${q} left the origin: ${page.url()}`);
    }
    await assertClean(s, 'redirects');
  });

  await s.step('the OAuth landing adopts a token from the fragment and drops it from the URL', async () => {
    await signOut(s);
    const t = await apiToken(BASE);
    await s.goto(`/auth?redirect=%2Fsettings%2Faccount#token=${t}`);
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    await s.idle();
    if (page.url().includes(t) || page.url().includes('token=')) throw new Error(`token still in the URL: ${page.url()}`);
    if ((await token()) !== t) throw new Error('the landing token was not adopted');
    // History doesn't keep it either.
    const entries = await cdp.send('Page.getNavigationHistory');
    if (entries.entries.slice(entries.currentIndex).some((e) => e.url.includes(t))) throw new Error('token in the current history entry');
  });

  await s.step('a session that dies (account removed) ends cleanly on the next request', async () => {
    const admin = await apiToken(BASE);
    const who = { name: 'Gone Soon', email: `gone-${run}@atrium.test`, password: 'gone-pass-1' };
    const user = await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...who, role: 'user' });
    await signOut(s);
    await signInVia(s, '', who);
    await api(BASE, admin, 'DELETE', `/api/v1/users/${user.id}`);
    // The next calls fail with 401; the app checks the session, signs out and says why.
    s.expectHttp(401, /^\/api\//);
    s.expectHttp(403, /^\/api\//);
    s.expectHttp(404, /^\/api\//);
    // Move inside the app (no reload): the page's own API calls meet the 401.
    await page.evaluate(() => {
      history.pushState(null, '', '/notes');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await page.waitForSelector('#email', { visible: true, timeout: 20000 });
    if (await token()) throw new Error('the dead token was kept');
    const text = await page.evaluate(() => document.body.innerText);
    if (!/session (has )?(ended|expired)|sign in again/i.test(text)) throw new Error(`no notice: ${text.slice(0, 200)}`);
    await assertClean(s, 'dead session');
  });
} catch (e) {
  err = e;
}
await finish(s, err);

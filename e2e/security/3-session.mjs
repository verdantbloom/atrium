// security: sessions. The session lives in an HttpOnly, SameSite cookie that scripts can't read; no token sits in
// storage, a URL or a console line; signing out ends the session for every tab (they go to sign-in with a notice), the
// back button doesn't bring the signed-in screens back, `?redirect=` can't send anyone to another site, and a session
// that dies (account removed) ends cleanly on the next request.
//
//   node e2e/security/3-session.mjs http://127.0.0.1:22610
import { ADMIN, finish, launch, pathOf, seeder, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import { armTraps, assertClean, signInVia } from './lib/sec.mjs';

const BASE = process.argv[2];
const s = await launch(BASE, { tag: 'security-session' });
const { page } = s;
const origin = new URL(BASE).origin;

// Everything the page requests (HTTP and WebSocket URLs) and logs, to look for the session in it.
const urls = [];
const logs = [];
const cdp = await page.createCDPSession();
await cdp.send('Network.enable');
cdp.on('Network.requestWillBeSent', (e) => urls.push(e.request.url));
cdp.on('Network.webSocketCreated', (e) => urls.push(e.url));
page.on('console', (m) => logs.push(m.text()));

const sessionCookie = async () => (await page.cookies()).find((c) => c.name === 'atrium_session');
const storage = () => page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));

let err;
try {
  const seed = await seeder(BASE);
  await armTraps(page);

  await s.step('the session cookie is HttpOnly and SameSite; scripts and storage hold no token', async () => {
    await signIn(s);
    const c = await sessionCookie();
    if (!c || !c.httpOnly || !['Lax', 'Strict'].includes(c.sameSite) || c.path !== '/') throw new Error(`cookie ${JSON.stringify(c)}`);
    if ((await page.evaluate(() => document.cookie)).includes(c.value)) throw new Error('the session is readable in document.cookie');
    const kept = await storage();
    if (kept.includes(c.value) || /ats_/.test(kept)) throw new Error(`a token in storage: ${kept.slice(0, 200)}`);
  });

  await s.step('the session never appears in a URL or a console line', async () => {
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    await waitFor(() => page.$eval('[data-testid="socket-status"]', (e) => e.dataset.state === 'ok').catch(() => false), { what: 'socket connected' });
    await s.goto('/settings/account');
    await s.idle();
    const v = (await sessionCookie()).value;
    const leaks = [...urls.filter((u) => u.includes(v) || /[?&#](token|session)=/.test(u)), ...logs.filter((l) => l.includes(v))];
    if (leaks.length) throw new Error(`session leaked: ${leaks.map((l) => l.slice(0, 120)).join(' | ')}`);
    if (!urls.some((u) => u.endsWith('/api/v1/realtime'))) throw new Error('no realtime connection was seen');
  });

  await s.step('signing out ends the session in every tab', async () => {
    const other = await s.browser.newPage();
    await other.goto(`${BASE}/`, { waitUntil: 'domcontentloaded' });
    await other.waitForSelector('[data-testid="sidebar"]', { visible: true });
    const before = (await sessionCookie()).value;
    // A background tab gets no animation frames (puppeteer's clicks and visibility checks need them).
    await page.bringToFront();
    // The other tab's next requests meet the ended session.
    s.expectHttp(401, /^\/api\/v1\//);
    await signOut(s);
    if ((await sessionCookie())?.value) throw new Error('the session cookie is still set');
    const r = await fetch(`${BASE}/api/v1/me`, { headers: { Cookie: `atrium_session=${before}` } });
    if (r.status !== 401) throw new Error(`the old session still works: ${r.status}`);
    await other.bringToFront();
    await other.waitForSelector('#email', { visible: true, timeout: 20000 });
    await waitFor(() => other.evaluate(() => /signed out in another tab/i.test(document.body.innerText)), { what: 'the notice in the other tab' }).catch(async (e) => {
      console.error(`[${s.tag}] other tab says: ${JSON.stringify(await other.evaluate(() => document.body.innerText))} at ${other.url()}`);
      throw e;
    });
    await other.close();
    await page.bringToFront();
    // Back: the browser may restore the signed-in page from its cache; it must not show the old session's screens.
    await s.navigating(async () => {
      await page.goBack().catch(() => {});
      await page.waitForSelector('#email', { visible: true, timeout: 15000 });
    });
    if (await page.$('[data-testid="sidebar"]')) throw new Error('the signed-in shell is back on screen after sign-out');
    await s.goto('/settings/account', { waitFor: '#email' });
    if (!/^\/auth/.test(pathOf(s))) throw new Error(`signed-out user reached ${pathOf(s)}`);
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

  await s.step('a session that dies (account removed) ends cleanly', async () => {
    const gone = await seed.user({ name: 'Gone Soon' });
    await signOut(s);
    await signInVia(s, '', gone);
    s.expectHttp(401, /^\/api\//);
    s.expectHttp(404, /^\/api\//);
    await seed.call('DELETE', `/api/v1/users/${gone.id}`);
    // The open page learns it from the realtime connection, or at its next request.
    await page.evaluate(() => {
      history.pushState(null, '', '/notes');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await page.waitForSelector('#email', { visible: true, timeout: 20000 });
    const text = await page.evaluate(() => document.body.innerText);
    if (!/session (has )?(ended|expired)|sign in again|been deleted/i.test(text)) throw new Error(`no notice: ${text.slice(0, 200)}`);
    if ((await sessionCookie())?.value) {
      const r = await page.evaluate(() => fetch('/api/v1/me').then((x) => x.status));
      if (r !== 401) throw new Error(`the dead session still answers ${r}`);
    }
    await assertClean(s, 'dead session');
  });
} catch (e) {
  err = e;
}
await finish(s, err);

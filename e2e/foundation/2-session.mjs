// Foundation e2e (2/4): the session store on Atrium API v1. Ending a session elsewhere signs the page out at once
// (session.revoked / close 4401), a 401 on any request returns to sign-in, deactivation, a pending account that is
// approved while it waits, and sign-out in one tab signing out the other.
//
//   node e2e/foundation/2-session.mjs http://127.0.0.1:22410
import { axe, finish, launch, seeder, shots, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, expectMain, waitConnected } from './shared.js';

const s = await launch(process.argv[2], { tag: 'foundation-session', out: SHOTS });
const { page } = s;
const onSignIn = (p = page) => p.waitForSelector('#email', { visible: true, timeout: 10000 });

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels();
  const ann = await seed.user({ name: 'Ann Lee' });
  const pat = await seed.user({ name: 'Pat New', role: 'pending' });

  await s.step('sign in as a user; the realtime connection is up', async () => {
    await signIn(s, ann);
    await waitConnected(s);
  });

  await s.step('"sign out everywhere" from another device ends this page at once', async () => {
    const t0 = Date.now();
    await seed.signOutEverywhere(ann);
    await s.navigating(() => onSignIn());
    const ms = Date.now() - t0;
    await expectMain(s, /You were signed out|session has ended/);
    await s.frame((f) => f.type === 'event' && f.event === 'session.revoked', { what: 'session.revoked' });
    console.error(`[${s.tag}] signed out ${ms} ms after the revocation`);
    if (ms > 5000) throw new Error(`took ${ms} ms`);
    await shots(s, SHOTS, 'session-ended');
    await axe(s, 'session-ended');
  });

  await s.step('a 401 on any request (no cookie any more) returns to sign-in', async () => {
    await signIn(s, ann);
    await waitConnected(s);
    s.expectHttp(401, /^\/api\/v1\/chats$/, 'GET');
    await page.deleteCookie({ name: 'atrium_session', url: s.BASE });
    // A bulk change elsewhere makes the sidebar reload its lists: that request has no session. (A single new chat
    // arrives whole in `chat.created`, so the sidebar adds it without a request.)
    await seed.chat({ title: 'Made elsewhere' }, ann);
    await seed.call('POST', '/api/v1/chats/archive-all', undefined, ann);
    await s.navigating(() => onSignIn());
    await expectMain(s, /sign in to continue/i);
  });

  await s.step('a deactivated account is signed out and cannot sign in', async () => {
    await signIn(s, ann);
    await waitConnected(s);
    await seed.call('PATCH', `/api/v1/users/${ann.id}`, { active: false });
    await s.navigating(() => onSignIn());
    // The server closes the socket (4401) before it publishes `session.revoked`, so the reason may never arrive
    // (backend gap ar-integrate-3): the page then says the session ended. Signing in again must say why.
    await expectMain(s, /deactivated|session has ended/);
    s.expectHttp(403, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await page.type('#email', ann.email);
    await page.type('#password', ann.password);
    await page.click('[data-testid="auth-submit"]');
    await page.waitForSelector('.ui-notice--error', { visible: true });
    await expectMain(s, /This account has been deactivated/);
    await seed.call('PATCH', `/api/v1/users/${ann.id}`, { active: true });
  });

  await s.step('a pending account waits, and gets in once an admin approves it', async () => {
    await s.goto('/auth', { waitFor: '#email' });
    await page.type('#email', pat.email);
    await page.type('#password', pat.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="pending"]', { visible: true });
    });
    await expectMain(s, /Waiting for approval/);
    await shots(s, SHOTS, 'pending');
    await axe(s, 'pending');
    await seed.call('PATCH', `/api/v1/users/${pat.id}`, { role: 'user' });
    // user.changed on the user's topic makes the page reload /me (else it polls every 15 s).
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    await waitConnected(s);
    await signOut(s);
  });

  await s.step('two tabs: signing out in one signs out the other', async () => {
    await signIn(s, ann);
    await waitConnected(s);
    const tab = await s.newPage();
    await tab.goto(`${s.BASE}/`, { waitUntil: 'domcontentloaded' });
    await tab.waitForSelector('[data-testid="sidebar"]', { visible: true });
    await waitConnected(s, tab);
    await page.bringToFront();
    await signOut(s);
    await waitFor(async () => !!(await tab.$('#email')), { what: 'the other tab on the sign-in page', timeout: 10000 });
    await waitFor(async () => new URL(tab.url()).pathname === '/auth', { what: 'other tab at /auth' });
    await tab.close();
    await waitPath(s, /^\/auth$/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}

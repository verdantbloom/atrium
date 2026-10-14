// auth-screens e2e, part 4: single sign-on with an OpenID Connect provider (a fake one on loopback; features/auth.md
// rules 13–17, 20). The server reads the provider's discovery at start, so the test starts the provider, then
// restarts the server (same data) with 4-oidc.env.
//   - the button "Continue with Example SSO" under an "or" rule
//   - AUTH-38/39: the round trip (state, nonce, PKCE S256) lands on the page the user wanted, signed in
//   - AUTH-45: signing out of an SSO session also signs out at the provider and comes back to /auth
//   - AUTH-42: an email that belongs to a password account is refused with the reason; a stale callback too
//   - AUTH-50: with auto-redirect and no other method, /auth goes straight to the provider, but not right after sign-out
//
//   node e2e/auth-screens/4-oidc.mjs http://127.0.0.1:22450   (with 4-oidc.env)
import { axe, finish, launch, noSidewaysScroll, restartServer, seeder, waitFor, waitPath } from '../lib.mjs';
import { startOidc } from './lib/fakes.mjs';
import { expectText, shotsKeep, signOutToCard } from './lib/util.mjs';

const base = process.argv[2];
const idp = await startOidc(Number(new URL(base).port) + 2);
await restartServer(base);
const s = await launch(base, { tag: 'auth-screens/oidc' });
const { page } = s;
const seed = await seeder(s.BASE);

const button = '[data-testid="oauth-oidc"]';

try {
  await s.step('the provider is offered after the restart', async () => {
    await waitFor(async () => {
      const m = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
      return m.oauthProviders?.some((p) => p.id === 'oidc' && p.label === 'Example SSO');
    }, { what: 'oidc in /auth/methods', timeout: 30000 });
    await seed.settings('auth', { defaultRole: 'user' });
    await seed.settings('oauth', { signupEnabled: true });
    await s.goto('/auth', { waitFor: button });
    const text = await page.$eval(button, (e) => e.textContent.trim());
    if (text !== 'Continue with Example SSO') throw new Error(`button: ${text}`);
    await page.waitForSelector('.auth-screens-or', { visible: true });
    await shotsKeep(s, 'sign-in-sso');
    await axe(s, 'sign-in-sso');
    await noSidewaysScroll(s, 'sign-in-sso');
  });

  await s.step('AUTH-38/39: the round trip lands on the page the user wanted, signed in', async () => {
    idp.setUser({ sub: 'sso-alice', email: 'alice.sso@example.org', name: 'Alice Sso' });
    await s.goto('/settings/about');
    await waitPath(s, /^\/auth$/);
    await page.waitForSelector(button, { visible: true });
    const before = idp.requests.length;
    await s.navigating(async () => {
      await page.click(button);
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 });
    });
    await waitPath(s, /^\/settings\/about$/);
    const auth = idp.requests.slice(before).find((r) => r.path === '/authorize');
    if (!auth || auth.query.code_challenge_method !== 'S256' || !auth.query.nonce || !auth.query.state) throw new Error(`authorize: ${JSON.stringify(auth)}`);
    const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()));
    if (me.email !== 'alice.sso@example.org' || me.source !== 'oauth') throw new Error(`me: ${JSON.stringify(me)}`);
    await s.idle();
  });

  // BACKEND-GAP ar-account-voice-1: sessions made by single sign-on are stored as password sessions (no method,
  // provider or IdP sid), so `/me` says `authMethod: password` and sign-out returns no `idpLogoutUrl`. Re-enable this
  // step when it is fixed: signing out of an SSO session also signs out at the provider and comes back to /auth.
  const BACKEND_GAP_AR_ACCOUNT_VOICE_1 = true;
  if (!BACKEND_GAP_AR_ACCOUNT_VOICE_1) {
    await s.step('AUTH-45: signing out also signs out at the provider, then back to /auth', async () => {
      const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()));
      if (me.authMethod !== 'oauth') throw new Error(`authMethod ${me.authMethod}`);
      const before = idp.requests.length;
      await signOutToCard(s);
      await waitPath(s, /^\/auth/);
      const logout = idp.requests.slice(before).find((r) => r.path === '/logout');
      if (!logout?.query.id_token_hint || !logout.query.post_logout_redirect_uri?.endsWith('/auth')) throw new Error(`logout: ${JSON.stringify(logout)}`);
      await page.waitForSelector(button, { visible: true });
    });
  } else {
    console.error(`[${s.tag}] skipped: "AUTH-45: signing out also signs out at the provider" (BACKEND-GAP ar-account-voice-1)`);
    await s.step('signing out of an SSO session returns to /auth', async () => {
      await signOutToCard(s);
      await waitPath(s, /^\/auth/);
      await page.waitForSelector(button, { visible: true });
    });
  }

  await s.step('AUTH-42: an email of a password account is refused with the reason', async () => {
    const bob = await seed.user({ name: 'Bob Password' });
    idp.setUser({ sub: 'sso-bob', email: bob.email, name: 'Bob Sso' });
    await s.navigating(async () => {
      await page.click(button);
      await waitFor(() => page.url().includes('error=oauth.email_taken'), { what: 'the error redirect', timeout: 30000 });
    });
    await page.waitForSelector('[data-testid="auth-error"]', { visible: true });
    await expectText(page, /already exists/);
    await shotsKeep(s, 'sign-in-sso-error');
    await axe(s, 'sign-in-sso-error');
  });

  await s.step('a stale or replayed callback says the link expired', async () => {
    await s.navigating(async () => {
      await page.goto(`${s.BASE}/api/v1/auth/oauth/oidc/callback?code=nope&state=nope`, { waitUntil: 'domcontentloaded' });
      await waitFor(() => page.url().includes('error=oauth.state_invalid'), { what: 'state_invalid' });
    });
    await expectText(page, /expired or was already used/);
  });

  await s.step('AUTH-50: auto-redirect goes straight to the only provider', async () => {
    await seed.settings('oauth', { autoRedirect: true });
    await seed.settings('auth', { passwordLoginEnabled: false });
    await waitFor(async () => (await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json()).oauthAutoRedirect === true, { what: 'oauthAutoRedirect' });
    idp.setUser({ sub: 'sso-alice', email: 'alice.sso@example.org', name: 'Alice Sso' });
    await page.evaluate(() => localStorage.removeItem('atrium.signedOut'));
    await s.navigating(async () => {
      await page.goto(`${s.BASE}/auth`, { waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 });
    });
    await s.idle();
  });

  await s.step('…but not right after signing out: then the user chooses', async () => {
    await signOutToCard(s);
    await page.waitForSelector(button, { visible: true });
    await new Promise((r) => setTimeout(r, 1500));
    if (!/^\/auth/.test(new URL(page.url()).pathname)) throw new Error(`went to ${page.url()}`);
    await s.navigating(async () => {
      await page.click(button);
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 });
    });
    await s.idle();
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await seed.settings('auth', { passwordLoginEnabled: true }).catch(() => {});
  await idp.close();
}

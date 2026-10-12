// auth-screens e2e, part 4 (the fake OIDC provider + a variant backend with OAuth configured): provider buttons, the
// full redirect round trip landing back on the page the user wanted, sign-out through the provider's logout page, a
// refused sign-in (`/auth?error=`), and sign-up with the password asked twice.
//
//   node e2e/auth-screens/4-oauth.mjs http://127.0.0.1:21250    (IdP on the base port + 2, variant on + 5)
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, waitFor, waitPath } from '../lib.mjs';
import { patchAdminConfig, startIdp, startVariant } from './lib/servers.mjs';
import { alertText, expectText, shotsKeep } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const base = process.argv[2];
const idp = await startIdp(base);
const oidcEnv = {
  OAUTH_CLIENT_ID: 'owui-oidc',
  OAUTH_CLIENT_SECRET: 'oidc-secret',
  OPENID_PROVIDER_URL: `${idp.url}/oidc/.well-known/openid-configuration`,
  OAUTH_PROVIDER_NAME: 'Fake IdP',
  ENABLE_OAUTH_SIGNUP: 'true',
  DEFAULT_USER_ROLE: 'user',
};
const variant = await startVariant(base, { ...oidcEnv, GITHUB_CLIENT_ID: 'atrium-gh', GITHUB_CLIENT_SECRET: 'gh-secret', ENABLE_SIGNUP_PASSWORD_CONFIRMATION: 'true' });
const s = await launch(variant.base, { tag: 'auth-screens/oauth', out: SHOTS });
const { page } = s;
const claims = (c) => `&approve=1&claims=${encodeURIComponent(JSON.stringify(c))}`;

/** Click a provider button and wait for the provider's own page; returns its URL. */
async function toProvider(id) {
  await s.navigating(async () => {
    await Promise.all([page.waitForNavigation({ waitUntil: 'domcontentloaded' }), page.click(`[data-testid="oauth-${id}"]`)]);
  });
  const url = page.url();
  if (!url.startsWith(`${idp.url}/oidc/authorize?`)) throw new Error(`not at the provider: ${url}`);
  return url;
}

/** The provider answers (approve with claims, or an error) and sends the browser back through the server. */
async function providerAnswers(authorizeUrl, extra, waitSel) {
  await s.navigating(async () => {
    await page.goto(authorizeUrl + extra, { waitUntil: 'domcontentloaded' });
    await page.waitForSelector(waitSel, { visible: true, timeout: 20000 });
  });
  await s.idle();
}

try {
  await s.step('provider buttons next to the form', async () => {
    await s.goto('/notes', { waitFor: '[data-testid="oauth-oidc"]' });
    if (new URL(page.url()).searchParams.get('redirect') !== '/notes') throw new Error(`at ${page.url()}`);
    const labels = await page.$$eval('.auth-screens-oauth a', (as) => as.map((a) => a.textContent.trim()));
    if (labels.join('|') !== 'Continue with Fake IdP|Continue with GitHub') throw new Error(`buttons: ${labels.join('|')}`);
    await page.waitForSelector('#email', { visible: true });
    await shotsKeep(s, SHOTS, 'oauth');
    await axe(s, 'oauth');
    await noSidewaysScroll(s, 'oauth');
  });

  await s.step('the OIDC round trip signs in and lands on the wanted page', async () => {
    const at = await toProvider('oidc');
    await expectText(page, /fake IdP/);
    await providerAnswers(at, claims({ sub: 'carla', email: 'Carla@IdP.test', name: 'Carla Cloud' }), '[data-testid="sidebar"]');
    await waitPath(s, /^\/notes$/);
    const { cookie, token } = await page.evaluate(() => ({ cookie: document.cookie, token: localStorage.getItem('atrium.token') }));
    if (!token) throw new Error('no session token stored');
    if (/(^|; )token=/.test(cookie)) throw new Error('the readable token cookie was left behind');
    const who = await page.$eval('[data-testid="user-menu"]', (e) => e.textContent);
    if (!/Carla Cloud/.test(who)) throw new Error(`signed in as ${who}`);
  });

  await s.step('signing out goes through the provider\'s logout page', async () => {
    await page.click('[data-testid="user-menu"]');
    await page.waitForSelector('[data-testid="sign-out"]', { visible: true });
    await s.navigating(async () => {
      await page.click('[data-testid="sign-out"]');
      await waitFor(() => page.url().startsWith(`${idp.url}/oidc/logout`), { what: 'provider logout page' });
    });
    await s.goto('/auth', { waitFor: '[data-testid="oauth-oidc"]' });
    const token = await page.evaluate(() => localStorage.getItem('atrium.token'));
    if (token) throw new Error('token kept after sign-out');
  });

  await s.step('a refused sign-in comes back with the server\'s message', async () => {
    const at = await toProvider('oidc');
    await providerAnswers(at, '&approve=1&error=access_denied', '[role="alert"]');
    if (new URL(page.url()).pathname !== '/auth' || !new URL(page.url()).searchParams.get('error')) throw new Error(`at ${page.url()}`);
    const msg = await alertText(page);
    if (!/incorrect/i.test(msg)) throw new Error(`unexpected error: ${msg}`);
    await shotsKeep(s, SHOTS, 'oauth-error');
  });

  await s.step('sign-up asks for the password twice', async () => {
    const admin = await apiToken(variant.base);
    await patchAdminConfig(api, variant.base, admin, { ENABLE_SIGNUP: true });
    await s.goto('/auth?mode=signup', { waitFor: '#confirm-password' });
    if (await page.$('[data-testid="oauth-oidc"]')) throw new Error('providers shown while creating an account');
    await page.type('#name', 'Dana Double');
    await page.type('#email', 'dana@atrium.test');
    await page.type('#password', 'dana-password-1');
    await page.type('#confirm-password', 'dana-password-2');
    await page.click('[data-testid="auth-submit"]');
    await page.waitForSelector('#confirm-password-err', { visible: true });
    const err = await page.$eval('#confirm-password-err', (e) => e.textContent);
    if (!/don't match/.test(err)) throw new Error(`confirm error: ${err}`);
    const invalid = await page.$eval('#confirm-password', (e) => e.getAttribute('aria-invalid'));
    if (invalid !== 'true') throw new Error('the mismatch is not marked invalid');
    await shotsKeep(s, SHOTS, 'signup-confirm');
    await axe(s, 'signup-confirm');
    await page.$eval('#confirm-password', (e) => e.select());
    await page.keyboard.press('Backspace');
    await page.type('#confirm-password', 'dana-password-1');
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await s.idle();
  });

} catch (err) {
  await s.close();
  await variant.stop();
  await idp.stop();
  await finish(s, err);
}
await s.close();
await variant.stop();
await idp.stop();
await finish(s);

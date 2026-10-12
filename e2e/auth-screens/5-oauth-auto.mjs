// auth-screens e2e, part 5 (the fake OIDC provider + a variant backend whose only provider has auto-redirect on):
// opening Atrium goes straight to the provider and comes back to the wanted page; when the provider refuses, the
// sign-in screen stays (with the message and the button) instead of bouncing back.
//
//   node e2e/auth-screens/5-oauth-auto.mjs http://127.0.0.1:21250    (IdP on the base port + 2, variant on + 5)
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, sleep, waitFor, waitPath } from '../lib.mjs';
import { startIdp, startVariant } from './lib/servers.mjs';
import { alertText, shotsKeep } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const base = process.argv[2];
const idp = await startIdp(base);
const variant = await startVariant(base, {
  OAUTH_CLIENT_ID: 'owui-oidc',
  OAUTH_CLIENT_SECRET: 'oidc-secret',
  OPENID_PROVIDER_URL: `${idp.url}/oidc/.well-known/openid-configuration`,
  OAUTH_PROVIDER_NAME: 'Fake IdP',
  ENABLE_OAUTH_SIGNUP: 'true',
  DEFAULT_USER_ROLE: 'user',
});
const s = await launch(variant.base, { tag: 'auth-screens/oauth-auto', out: SHOTS });
const { page } = s;
const atProvider = () => page.url().startsWith(`${idp.url}/oidc/authorize?`);

try {
  await s.step('auto-redirect turned on through the admin API', async () => {
    const admin = await apiToken(variant.base);
    const cfg = await api(variant.base, admin, 'POST', '/api/v1/auths/admin/config/oauth', { OAUTH_AUTO_REDIRECT: true });
    if (cfg.OAUTH_AUTO_REDIRECT !== true) throw new Error('auto-redirect not stored');
  });

  await s.step('a single provider opens straight away and returns to the page', async () => {
    await s.navigating(async () => {
      await page.goto(`${variant.base}/notes`, { waitUntil: 'domcontentloaded' });
      await waitFor(atProvider, { what: 'sent to the provider' });
    });
    const claims = encodeURIComponent(JSON.stringify({ sub: 'erik', email: 'erik@idp.test', name: 'Erik Auto' }));
    await s.navigating(async () => {
      await page.goto(`${page.url()}&approve=1&claims=${claims}`, { waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await waitPath(s, /^\/notes$/);
    await s.idle();
  });

  await s.step('when the provider refuses, the sign-in screen stays', async () => {
    await page.evaluate(() => localStorage.clear());
    await s.navigating(async () => {
      await page.goto(`${variant.base}/auth`, { waitUntil: 'domcontentloaded' });
      await waitFor(atProvider, { what: 'sent to the provider' });
    });
    await s.navigating(async () => {
      await page.goto(`${page.url()}&approve=1&error=access_denied`, { waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[role="alert"]', { visible: true, timeout: 20000 });
    });
    await sleep(1500);
    if (new URL(page.url()).origin !== variant.base) throw new Error(`redirected again: ${page.url()}`);
    const msg = await alertText(page);
    if (!/incorrect/i.test(msg)) throw new Error(`unexpected error: ${msg}`);
    await page.waitForSelector('[data-testid="oauth-oidc"]', { visible: true });
    await shotsKeep(s, SHOTS, 'oauth-auto-error');
    await axe(s, 'oauth-auto-error');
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

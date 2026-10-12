// auth-screens e2e, part 6 (a variant backend behind a "proxy" that sets a trusted email header; the browser adds
// the headers itself): no form, Atrium signs in by itself and lands on the wanted page; after signing out it waits
// for "Continue" instead of bouncing straight back in; without the header the server's refusal is shown with a retry.
//
//   node e2e/auth-screens/6-trusted-header.mjs http://127.0.0.1:21250    (the variant runs on the base port + 5)
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, waitPath } from '../lib.mjs';
import { startVariant } from './lib/servers.mjs';
import { alertText, expectText, shotsKeep } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const variant = await startVariant(process.argv[2], {
  WEBUI_AUTH_TRUSTED_EMAIL_HEADER: 'X-Forwarded-Email',
  WEBUI_AUTH_TRUSTED_NAME_HEADER: 'X-Forwarded-Name',
  DEFAULT_USER_ROLE: 'user',
});
const s = await launch(variant.base, { tag: 'auth-screens/trusted', out: SHOTS });
const { page } = s;
const PROXY = { 'X-Forwarded-Email': 'tess@corp.test', 'X-Forwarded-Name': 'Tess%20Trusted' };

/** Sign out from the account menu; trusted-header mode then shows "Continue" (no form). */
async function signOutHere() {
  await page.click('[data-testid="user-menu"]');
  await page.waitForSelector('[data-testid="sign-out"]', { visible: true });
  await s.navigating(async () => {
    await page.click('[data-testid="sign-out"]');
    await page.waitForSelector('[data-testid="auth-continue"]', { visible: true });
  });
}

try {
  await s.step('behind the proxy, Atrium signs in by itself', async () => {
    await page.setExtraHTTPHeaders(PROXY);
    await s.navigating(async () => {
      await page.goto(`${variant.base}/notes`, { waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await waitPath(s, /^\/notes$/);
    const who = await page.$eval('[data-testid="user-menu"]', (e) => e.textContent);
    if (!/Tess Trusted/.test(who)) throw new Error(`signed in as ${who}`);
    await s.idle();
  });

  await s.step('after signing out it waits for Continue', async () => {
    await signOutHere();
    await expectText(page, /signed out/);
    if (await page.$('#email')) throw new Error('a password form is shown in trusted-header mode');
    await shotsKeep(s, SHOTS, 'trusted');
    await axe(s, 'trusted');
    await noSidewaysScroll(s, 'trusted');
    await s.navigating(async () => {
      await page.click('[data-testid="auth-continue"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await s.idle();
  });

  await s.step('without the header the refusal is shown with a retry', async () => {
    await signOutHere();
    await page.setExtraHTTPHeaders({});
    s.expectHttp(400, /^\/api\/v1\/auths\/signin$/, 'POST');
    await s.goto('/auth');
    const msg = await alertText(page);
    if (!/trusted header/i.test(msg)) throw new Error(`unexpected error: ${msg}`);
    const label = await page.$eval('[data-testid="auth-continue"]', (e) => e.textContent.trim());
    if (label !== 'Try again') throw new Error(`retry button says ${label}`);
    await expectText(page, /Couldn't sign you in/);
    await shotsKeep(s, SHOTS, 'trusted-error');
    await axe(s, 'trusted-error');
    // The proxy is back: retrying works.
    await page.setExtraHTTPHeaders(PROXY);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-continue"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await s.idle();
  });
} catch (err) {
  await s.close();
  await variant.stop();
  await finish(s, err);
}
await s.close();
await variant.stop();
await finish(s);

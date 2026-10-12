// auth-screens e2e, part 3 (a variant backend with no account at all): first run asks for the administrator, the
// new account is an admin, and afterwards the screen is a normal sign-in with sign-up closed.
//
//   node e2e/auth-screens/3-onboarding.mjs http://127.0.0.1:21250    (the variant runs on the base port + 5)
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { axe, finish, launch, noSidewaysScroll, signOut, waitPath } from '../lib.mjs';
import { startVariant } from './lib/servers.mjs';
import { expectText, shotsKeep } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const variant = await startVariant(process.argv[2], {}, { seedAdmin: false });
const s = await launch(variant.base, { tag: 'auth-screens/onboarding', out: SHOTS });
const { page } = s;
const OWNER = { name: 'Olga Owner', email: 'olga@atrium.test', password: 'olga-password-1' };

try {
  await s.step('a new server asks for its administrator', async () => {
    await s.goto('/', { waitFor: '#name' });
    await waitPath(s, /^\/auth$/);
    await expectText(page, /Set up Atrium/);
    await expectText(page, /administrator/);
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-in offered while there are no accounts');
    const label = await page.$eval('[data-testid="auth-submit"]', (e) => e.textContent.trim());
    if (label !== 'Create admin account') throw new Error(`submit says ${label}`);
    await shotsKeep(s, SHOTS, 'onboarding');
    await axe(s, 'onboarding');
    await noSidewaysScroll(s, 'onboarding');
  });

  await s.step('the first account is the administrator', async () => {
    await page.type('#name', OWNER.name);
    await page.type('#email', OWNER.email);
    await page.type('#password', OWNER.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await s.idle();
    await s.goto('/admin', { waitFor: '[data-testid="sidebar"]' });
    const text = await page.evaluate(() => document.querySelector('#main').innerText);
    if (/Admins only/.test(text)) throw new Error('the first account is not an admin');
  });

  await s.step('afterwards: a normal sign-in, sign-up closed', async () => {
    await signOut(s);
    await expectText(page, /Sign in/);
    if (/Set up Atrium/.test(await page.evaluate(() => document.body.innerText))) throw new Error('still onboarding');
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-up still offered');
  });
} catch (err) {
  await s.close();
  await variant.stop();
  await finish(s, err);
}
await s.close();
await variant.stop();
await finish(s);

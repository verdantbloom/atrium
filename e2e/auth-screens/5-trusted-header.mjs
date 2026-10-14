// auth-screens e2e, part 5: sign-in through an authenticating proxy (trusted header; features/auth.md rule 11).
// The browser sends the proxy's header itself (puppeteer extra headers); 5-trusted-header.env trusts loopback.
//   - AUTH-47: opening Atrium signs the person in without a form
//   - after sign-out the screen waits with "Continue" (the user stays out until they click), next to the email form
//   - AUTH-48: when the proxy names someone else, the old session ends and the new person is signed in
//   - without the header, "Continue" explains that the proxy didn't say who you are
//
//   node e2e/auth-screens/5-trusted-header.mjs http://127.0.0.1:22450   (with 5-trusted-header.env)
import { axe, finish, launch, noSidewaysScroll, seeder, sleep, waitFor, waitPath } from '../lib.mjs';
import { authError, expectText, shotsKeep, signOutToCard } from './lib/util.mjs';

const s = await launch(process.argv[2], { tag: 'auth-screens/trusted-header' });
const { page } = s;
const seed = await seeder(s.BASE);
const as = (email, name) => page.setExtraHTTPHeaders(email ? { 'X-Forwarded-Email': email, 'X-Forwarded-Name': name } : {});
const meEmail = () => page.evaluate(async () => (await (await fetch('/api/v1/me')).json()).email);

try {
  await s.step('AUTH-47: opening Atrium behind the proxy signs the person in, no form', async () => {
    await seed.settings('auth', { defaultRole: 'user' });
    const m = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (!m.trustedHeader) throw new Error('trustedHeader is off');
    await as('carol@corp.example', 'Carol Proxy');
    await s.navigating(async () => {
      await page.goto(`${s.BASE}/`, { waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    if ((await meEmail()) !== 'carol@corp.example') throw new Error('signed in as someone else');
    const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()));
    if (me.name !== 'Carol Proxy' || me.source !== 'trusted_header') throw new Error(`me: ${JSON.stringify(me)}`);
    await s.idle();
  });

  await s.step('after sign-out the screen waits with Continue', async () => {
    await signOutToCard(s);
    await page.waitForSelector('[data-testid="auth-continue"]', { visible: true });
    await sleep(800);
    if (!/^\/auth/.test(new URL(page.url()).pathname)) throw new Error('signed in again by itself');
    await page.waitForSelector('#email', { visible: true });
    await shotsKeep(s, 'sign-in-proxy');
    await axe(s, 'sign-in-proxy');
    await noSidewaysScroll(s, 'sign-in-proxy');
  });

  await s.step('Continue signs in as the person the proxy names', async () => {
    await s.navigating(async () => {
      await page.click('[data-testid="auth-continue"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    if ((await meEmail()) !== 'carol@corp.example') throw new Error('wrong person');
    await s.idle();
  });

  await s.step('AUTH-48: when the proxy names someone else, they are signed in instead', async () => {
    await as('dave@corp.example', 'Dave Proxy');
    // The old cookie with another person's header: the server ends that session (401 session_expired).
    s.expectHttp(401, /^\/api\/v1\//);
    await s.navigating(async () => {
      await page.reload({ waitUntil: 'domcontentloaded' });
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await waitFor(async () => (await meEmail()) === 'dave@corp.example', { what: 'dave signed in' });
    await s.idle();
  });

  await s.step('without the header, Continue says the proxy did not say who you are', async () => {
    await signOutToCard(s);
    await as(null);
    await page.waitForSelector('[data-testid="auth-continue"]', { visible: true });
    s.expectHttp(401, /^\/api\/v1\/auth\/trusted-header\/sign-in$/, 'POST');
    await page.click('[data-testid="auth-continue"]');
    const text = await authError(page);
    if (!/didn't say who you are/.test(text)) throw new Error(`error: ${text}`);
    await waitPath(s, /^\/auth/);
    await expectText(page, /Continue/);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}

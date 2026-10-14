// auth-screens e2e, part 2: first-run setup on a server without any account (features/auth.md rule 2, AUTH-1).
// The e2e backend is replaced by a bare server on the same port (no seeded admin; on Postgres the database is emptied).
//   - /auth shows "Set up Atrium" with name, email and the password twice; a mismatch is caught in the browser
//   - a too-short password is refused by the server and the reason shown on the form
//   - setup signs the new admin in; afterwards setup is no longer offered and sign-ups are closed
//
//   node e2e/auth-screens/2-setup.mjs http://127.0.0.1:22450
import { api, apiToken, axe, finish, launch, noSidewaysScroll, signOut, waitFor } from '../lib.mjs';
import { authError, bareServer, expectText, fill, shotsKeep } from './lib/util.mjs';

const base = process.argv[2];
const bare = await bareServer(base);
const s = await launch(base, { tag: 'auth-screens/setup' });
const { page } = s;
const admin = { name: 'First Admin', email: 'first.admin@atrium.test', password: 'first-admin-pw' };

try {
  await s.step('a server without accounts offers setup', async () => {
    const methods = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (!methods.setupRequired) throw new Error('setupRequired is false on an empty server');
    await s.goto('/', { waitFor: '[data-testid="auth-setup-form"]' });
    await expectText(page, /Set up Atrium/);
    await expectText(page, /administrator/);
    for (const sel of ['#name', '#email', '#password', '#confirm-password']) await page.waitForSelector(sel, { visible: true });
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-up offered during setup');
    await shotsKeep(s, 'setup');
    await axe(s, 'setup');
    await noSidewaysScroll(s, 'setup');
  });

  await s.step('a mismatch is caught, a short password is refused by the server', async () => {
    await fill(page, '#name', admin.name);
    await fill(page, '#email', admin.email);
    await fill(page, '#password', 'short');
    await fill(page, '#confirm-password', 'shorter');
    await page.click('[data-testid="auth-submit"]');
    await expectText(page, /The passwords don't match/);
    await fill(page, '#confirm-password', 'short');
    s.expectHttp(422, /^\/api\/v1\/auth\/setup$/, 'POST');
    await page.click('[data-testid="auth-submit"]');
    const text = await authError(page);
    if (!/Password/i.test(text)) throw new Error(`error: ${text}`);
  });

  await s.step('AUTH-1: setup creates the admin and signs them in', async () => {
    await fill(page, '#password', admin.password);
    await fill(page, '#confirm-password', admin.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()).role);
    if (me !== 'admin') throw new Error(`role ${me}`);
    await s.idle();
  });

  await s.step('afterwards setup is gone and sign-ups are closed', async () => {
    const methods = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (methods.setupRequired || methods.signupEnabled) throw new Error(`methods: ${JSON.stringify(methods)}`);
    const token = await apiToken(s.BASE, admin);
    const auth = await api(s.BASE, token, 'GET', '/api/v1/admin/settings/auth');
    if (auth.signupEnabled !== false) throw new Error('signupEnabled is not false');
    await signOut(s);
    await waitFor(async () => !(await page.$('[data-testid="auth-setup-form"]')) && !!(await page.$('[data-testid="auth-signin-form"]')), { what: 'plain sign-in' });
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await bare.stop();
}

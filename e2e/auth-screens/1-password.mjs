// auth-screens e2e, part 1: email and password on atrium-server (features/auth.md).
//   - a wrong password shows the server's reason (AUTH-8); a deep link survives sign-in; sign-out returns to /auth
//   - sign-up when the admin opens it (AUTH-3, AUTH-4): confirmation asked twice, the waiting screen with the admin's
//     title, message and contact (rule 10), "Check now", approval opens Atrium by itself (USER-7)
//   - a taken email (AUTH-6), a deactivated account (AUTH-10), sign-ups closed, sign-in turned off (rule 1)
//
//   node e2e/auth-screens/1-password.mjs http://127.0.0.1:22450
import { axe, finish, launch, noSidewaysScroll, seeder, signOut, uniq, waitFor, waitPath } from '../lib.mjs';
import { authError, expectText, fill, shotsKeep } from './lib/util.mjs';

const s = await launch(process.argv[2], { tag: 'auth-screens/password' });
const { page } = s;
const seed = await seeder(s.BASE);

async function openAuth(query = '') {
  await s.goto(`/auth${query}`, { waitFor: '[data-testid="auth-card"] h1' });
  await s.idle(300);
}

async function submitSignIn(email, password) {
  await fill(page, '#email', email);
  await fill(page, '#password', password);
  await page.click('[data-testid="auth-submit"]');
}

try {
  const bob = await seed.user({ name: 'Bob Password' });

  await s.step('the sign-in screen offers email and password only', async () => {
    await openAuth();
    await expectText(page, /Sign in/);
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-up offered while it is closed');
    if (await page.$('[data-testid="auth-ldap-form"], [data-testid^="oauth-"], [data-testid="auth-continue"]')) throw new Error('a method that is off is shown');
    await shotsKeep(s, 'sign-in');
    await axe(s, 'sign-in');
    await noSidewaysScroll(s, 'sign-in');
  });

  await s.step('AUTH-8: a wrong password shows the reason and keeps the form', async () => {
    s.expectHttp(401, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await submitSignIn(bob.email, 'not-the-password');
    const text = await authError(page);
    if (!/Wrong email or password/.test(text)) throw new Error(`error: ${text}`);
    // An unknown email reads the same (the server does not reveal which accounts exist).
    s.expectHttp(401, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await submitSignIn(`nobody.${uniq()}@atrium.test`, 'whatever-pw');
    await waitFor(async () => /Wrong email or password/.test(await authError(page)), { what: 'same message for an unknown email' });
    await shotsKeep(s, 'sign-in-error');
  });

  await s.step('a deep link is kept through sign-in, and the error goes away', async () => {
    await s.goto('/settings/about');
    await waitPath(s, /^\/auth$/);
    if (!page.url().includes('redirect=%2Fsettings%2Fabout')) throw new Error(`no redirect in ${page.url()}`);
    await page.waitForSelector('#email', { visible: true });
    await s.navigating(async () => {
      await submitSignIn(bob.email, bob.password);
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    await waitPath(s, /^\/settings\/about$/);
    await page.waitForSelector('[data-testid="settings-about"]', { visible: true });
  });

  await s.step('sign-out returns to the sign-in screen and the session is gone', async () => {
    await signOut(s);
    await waitPath(s, /^\/auth/);
    const me = await page.evaluate(async () => (await fetch('/api/v1/me')).status);
    if (me !== 401) throw new Error(`GET /me after sign-out: ${me}`);
  });

  const pendingTitle = 'Hang tight';
  const pendingMessage = 'An admin checks new accounts every morning.\nWe will email you.';
  await s.step('AUTH-3: sign-up appears when the admin opens it, with the password asked twice', async () => {
    await seed.settings('auth', { signupEnabled: true, defaultRole: 'pending', signupPasswordConfirmation: true, pendingTitle, pendingMessage });
    await openAuth();
    await page.waitForSelector('[data-testid="auth-switch"]', { visible: true });
    await page.click('[data-testid="auth-switch"]');
    await waitFor(() => page.url().includes('mode=signup'), { what: 'sign-up mode in the URL' });
    await page.waitForSelector('[data-testid="auth-signup-form"] #confirm-password', { visible: true });
    await expectText(page, /Create an account/);
    await shotsKeep(s, 'sign-up');
    await axe(s, 'sign-up');
    await noSidewaysScroll(s, 'sign-up');
  });

  const dana = { name: 'Dana Reyes', email: `dana.${uniq()}@atrium.test`, password: 'dana-password-1' };
  await s.step('mismatched passwords are caught before the server sees them', async () => {
    await fill(page, '#name', dana.name);
    await fill(page, '#email', dana.email);
    await fill(page, '#password', dana.password);
    await fill(page, '#confirm-password', 'something-else');
    await page.click('[data-testid="auth-submit"]');
    await expectText(page, /The passwords don't match/);
  });

  await s.step('AUTH-4: sign-up lands on the waiting screen with the admin\'s words and contact', async () => {
    await fill(page, '#confirm-password', dana.password);
    await s.navigating(async () => {
      await page.click('[data-testid="auth-submit"]');
      await page.waitForSelector('[data-testid="pending-screen"]', { visible: true, timeout: 20000 });
    });
    const title = await page.$eval('[data-testid="pending-title"]', (e) => e.textContent);
    if (title !== pendingTitle) throw new Error(`title: ${title}`);
    const message = await page.$eval('[data-testid="pending-message"]', (e) => e.innerText);
    if (!message.includes('every morning') || !message.includes('\n')) throw new Error(`message: ${JSON.stringify(message)}`);
    const contact = await page.$eval('[data-testid="pending-admin"]', (e) => e.textContent);
    if (!contact.includes('admin@atrium.test')) throw new Error(`contact: ${contact}`);
    await expectText(page, new RegExp(dana.email.replace(/\./g, '\\.')));
    await page.click('[data-testid="pending-check"]');
    await waitFor(async () => /Still waiting/.test(await page.$eval('[data-testid="pending-status"]', (e) => e.textContent)), { what: 'still waiting' });
    await shotsKeep(s, 'pending');
    await axe(s, 'pending');
    await noSidewaysScroll(s, 'pending');
  });

  await s.step('USER-7: approval by an admin opens Atrium by itself', async () => {
    const found = await seed.call('GET', `/api/v1/users?q=${encodeURIComponent(dana.email)}`);
    const id = found.items[0].id;
    await seed.call('PATCH', `/api/v1/users/${id}`, { role: 'user' });
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 30000 });
    await s.idle();
  });

  await s.step('AUTH-6: signing up with a taken email (another letter case) says so', async () => {
    await signOut(s);
    await openAuth('?mode=signup');
    await page.waitForSelector('[data-testid="auth-signup-form"]', { visible: true });
    await fill(page, '#name', 'Dana Again');
    await fill(page, '#email', dana.email.toUpperCase());
    await fill(page, '#password', 'another-password');
    await fill(page, '#confirm-password', 'another-password');
    s.expectHttp(409, /^\/api\/v1\/auth\/sign-up$/, 'POST');
    await page.click('[data-testid="auth-submit"]');
    const text = await authError(page);
    if (!/already exists/.test(text)) throw new Error(`error: ${text}`);
  });

  await s.step('sign-ups closed: no sign-up link, and the sign-up URL shows sign-in', async () => {
    await seed.settings('auth', { signupEnabled: false });
    await openAuth('?mode=signup');
    await page.waitForSelector('[data-testid="auth-signin-form"]', { visible: true });
    if (await page.$('[data-testid="auth-switch"]')) throw new Error('sign-up offered while closed');
  });

  await s.step('AUTH-10: a deactivated account is told so (and a wrong password still reads as wrong)', async () => {
    const eve = await seed.user({ name: 'Eve Gone' });
    await seed.call('PATCH', `/api/v1/users/${eve.id}`, { active: false });
    s.expectHttp(403, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await submitSignIn(eve.email, eve.password);
    const text = await authError(page);
    if (!/deactivated/.test(text)) throw new Error(`error: ${text}`);
    s.expectHttp(401, /^\/api\/v1\/auth\/sign-in$/, 'POST');
    await submitSignIn(eve.email, 'wrong-password');
    await waitFor(async () => /Wrong email or password/.test(await authError(page)), { what: 'wrong password message' });
  });

  await s.step('rule 1: with every method off the screen says sign-in is turned off', async () => {
    await seed.settings('auth', { passwordLoginEnabled: false });
    try {
      await openAuth();
      await expectText(page, /Sign-in is turned off/);
      if (await page.$('#email')) throw new Error('a form is shown');
      await shotsKeep(s, 'sign-in-off');
      await axe(s, 'sign-in-off');
    } finally {
      await seed.settings('auth', { passwordLoginEnabled: true });
    }
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}

// auth-screens e2e, part 3: directory (LDAP) sign-in against a fake LDAP directory on loopback (features/auth.md
// rule 12). The admin turns LDAP on through `PATCH /admin/settings/ldap`.
//   - the sign-in screen offers Email | <label> as keyboard tabs; the choice is remembered
//   - AUTH-36: a wrong directory password reads as wrong; AUTH-35: a username with filter characters is escaped
//   - AUTH-34: a directory user signs in, the account has source ldap and the directory email; a second sign-in reuses it
//   - a directory account without email is told so; with password sign-in off only the directory form is shown
//
//   node e2e/auth-screens/3-ldap.mjs http://127.0.0.1:22450   (with 3-ldap.env)
import { axe, finish, launch, noSidewaysScroll, seeder, waitFor } from '../lib.mjs';
import { LDAP_ADMIN, LDAP_BASE, LDAP_PEOPLE, startLdap } from './lib/fakes.mjs';
import { authError, expectText, fill, shotsKeep, signOutToCard } from './lib/util.mjs';

const base = process.argv[2];
const ldapPort = Number(new URL(base).port) + 3;
const s = await launch(base, { tag: 'auth-screens/ldap' });
const { page } = s;
const seed = await seeder(s.BASE);
const ldap = await startLdap(ldapPort);
const label = 'Example directory';

async function ldapSignIn(user, password) {
  await fill(page, '#ldap-user', user);
  await fill(page, '#ldap-password', password);
  await page.click('[data-testid="auth-ldap-submit"]');
}

try {
  await s.step('the admin turns LDAP on', async () => {
    await seed.settings('auth', { defaultRole: 'user' });
    await seed.settings('ldap', {
      enabled: true,
      label,
      host: '127.0.0.1',
      port: ldapPort,
      tlsMode: 'none',
      bindDn: LDAP_ADMIN.dn,
      bindPassword: LDAP_ADMIN.password,
      searchBase: LDAP_BASE,
      usernameAttribute: 'uid',
      emailAttribute: 'mail',
      nameAttribute: 'cn',
    });
    const methods = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (methods.ldap?.label !== label) throw new Error(`methods: ${JSON.stringify(methods)}`);
  });

  await s.step('the sign-in screen offers Email | directory as tabs, by keyboard too', async () => {
    await s.goto('/auth', { waitFor: '[role="tablist"]' });
    const tabs = await page.$$eval('[role="tab"]', (els) => els.map((e) => e.textContent.trim()));
    if (tabs.join('|') !== `Email|${label}`) throw new Error(`tabs: ${tabs}`);
    await page.focus('[role="tab"][aria-selected="true"]');
    await page.keyboard.press('ArrowRight');
    await page.waitForSelector('[data-testid="auth-ldap-form"] #ldap-user', { visible: true });
    await expectText(page, /Use your Example directory account/);
    await shotsKeep(s, 'sign-in-ldap');
    await axe(s, 'sign-in-ldap');
    await noSidewaysScroll(s, 'sign-in-ldap');
  });

  await s.step('AUTH-36: a wrong directory password reads as wrong', async () => {
    s.expectHttp(401, /^\/api\/v1\/auth\/ldap\/sign-in$/, 'POST');
    await ldapSignIn('alice', 'not-her-password');
    const text = await authError(page);
    if (!/Wrong email or password/.test(text)) throw new Error(`error: ${text}`);
  });

  await s.step('AUTH-35: filter characters in the username are escaped and match nobody', async () => {
    const before = ldap.requests.length;
    s.expectHttp(401, /^\/api\/v1\/auth\/ldap\/sign-in$/, 'POST');
    await ldapSignIn('a*)(uid=*', 'whatever');
    await authError(page);
    const searches = ldap.requests.slice(before).filter((r) => r.op === 'search');
    if (!searches.length) throw new Error('the directory saw no search');
    const f = searches.at(-1).filter;
    if (!f.includes('a\\2a\\29\\28uid=\\2a')) throw new Error(`filter not escaped: ${f}`);
  });

  await s.step('AUTH-34: a directory user signs in; the account comes from LDAP', async () => {
    await s.navigating(async () => {
      await ldapSignIn('alice', LDAP_PEOPLE.alice.password);
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    const me = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()));
    if (me.source !== 'ldap' || me.email !== LDAP_PEOPLE.alice.mail || me.name !== LDAP_PEOPLE.alice.cn) throw new Error(`me: ${JSON.stringify(me)}`);
    await s.idle();
  });

  await s.step('the choice is remembered, and a second sign-in reuses the account', async () => {
    const first = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()).id);
    await signOutToCard(s);
    await page.waitForSelector('[data-testid="auth-ldap-form"]', { visible: true });
    await s.navigating(async () => {
      await ldapSignIn('alice', LDAP_PEOPLE.alice.password);
      await page.waitForSelector('[data-testid="sidebar"]', { visible: true, timeout: 20000 });
    });
    const again = await page.evaluate(async () => (await (await fetch('/api/v1/me')).json()).id);
    if (again !== first) throw new Error('a second account was made');
    await s.idle();
    await signOutToCard(s);
  });

  await s.step('a directory account without an email is told so', async () => {
    await page.waitForSelector('[data-testid="auth-ldap-form"]', { visible: true });
    s.expectHttp(403, /^\/api\/v1\/auth\/ldap\/sign-in$/, 'POST');
    await ldapSignIn('nomail', LDAP_PEOPLE.nomail.password);
    const text = await authError(page);
    if (!/no email address/.test(text)) throw new Error(`error: ${text}`);
  });

  await s.step('with password sign-in off only the directory form is shown', async () => {
    await seed.settings('auth', { passwordLoginEnabled: false });
    try {
      await page.evaluate(() => localStorage.removeItem('atrium.auth.method'));
      await s.goto('/auth', { waitFor: '[data-testid="auth-ldap-form"]' });
      if (await page.$('[role="tablist"]') || await page.$('#email')) throw new Error('the email form is still offered');
      await waitFor(async () => /Sign in with Example directory/.test(await page.$eval('[data-testid="auth-ldap-submit"]', (e) => e.textContent)), { what: 'directory button' });
      await axe(s, 'sign-in-ldap-only');
    } finally {
      await seed.settings('auth', { passwordLoginEnabled: true });
    }
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
} finally {
  await ldap.close();
}

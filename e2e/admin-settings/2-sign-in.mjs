// Admin › Settings › Sign-in on Atrium API v1: what the sign-in page offers, sign-ups and the role of new accounts,
// default groups, session lengths, the waiting screen, LDAP (test before saving, the bind password and its address),
// single sign-on options.
//
//   node e2e/admin-settings/2-sign-in.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, uniq, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, expectText, fieldError, fill, formError, openSection, save, setSwitch, switchState } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-sign-in', out: SHOTS });
const { page } = s;
const methodOn = (id) => page.$eval(`[data-testid="as-method-${id}"]`, (r) => /\bOn\b/.test(r.innerText));
// a port of this task's range where nothing listens: the LDAP test must fail to connect
const closedPort = String(Number(new URL(s.BASE).port) + 9);

try {
  const seed = await seeder(s.BASE);
  const team = await seed.group({ name: 'Newcomers' });
  await signIn(s);

  await s.step('the sign-in methods on offer: email and password only', async () => {
    await openSection(s, 'auth');
    if (!(await methodOn('password')) || (await methodOn('ldap')) || (await methodOn('oauth')) || (await methodOn('trusted'))) throw new Error('methods');
    await expectText(s, /No providers are configured/);
    await shots(s, SHOTS, 'admin-settings-sign-in');
    await axe(s, 'sign-in settings');
    await noSidewaysScroll(s, 'sign-in settings');
  });

  await s.step('sign-ups on, new accounts are users and join a default group (USER-5)', async () => {
    await setSwitch(s, '[data-testid="as-auth-accounts"]', 'Allow sign-ups', true);
    await choose(s, 'as-auth-defaultrole', 'user');
    await click(s, `[data-testid="as-auth-group-${team.id}"]`);
    await save(s, 'auth');
    const methods = await (await fetch(`${s.BASE}/api/v1/auth/methods`)).json();
    if (!methods.signupEnabled) throw new Error('sign-up is not offered');
    const email = `signup.${uniq()}@atrium.test`;
    const r = await fetch(`${s.BASE}/api/v1/auth/sign-up`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: 'Sign Up', email, password: 'sign-up-password', tokenDelivery: 'body' }),
    });
    if (r.status !== 201 && r.status !== 200) throw new Error(`sign-up: ${r.status} ${await r.text()}`);
    const u = (await seed.call('GET', `/api/v1/users?q=${encodeURIComponent(email)}`)).items[0];
    if (u.role !== 'user' || !u.groups.some((g) => g.id === team.id)) throw new Error(`new account: ${u.role} ${JSON.stringify(u.groups)}`);
    await waitFor(() => methodOn('password'), { what: 'methods refreshed' });
  });

  await s.step('session lengths: the latest sign-out must not come before the idle one', async () => {
    await choose(s, 'as-auth-sessionttlseconds-unit', '86400');
    await fill(s, 'as-auth-sessionttlseconds', '10');
    await fill(s, 'as-auth-sessionabsolutemaxttlseconds', '2');
    await click(s, '[data-testid="as-auth-save"]');
    await waitFor(async () => /at least as long/.test((await fieldError(s, 'as-auth-sessionabsolutemaxttlseconds')) || ''), { what: 'max < idle refused' });
    await fill(s, 'as-auth-sessionabsolutemaxttlseconds', '30');
    await save(s, 'auth');
    const st = await seed.call('GET', '/api/v1/admin/settings/auth');
    if (st.sessionAbsoluteMaxTtlSeconds <= st.sessionTtlSeconds) throw new Error(JSON.stringify(st));
  });

  await s.step('the waiting screen: a title and a message for pending accounts', async () => {
    await fill(s, 'as-auth-pendingtitle', 'Almost there');
    await fill(s, 'as-auth-pendingmessage', 'An admin approves new accounts every morning.');
    await save(s, 'auth');
    const st = await seed.call('GET', '/api/v1/admin/settings/auth');
    if (st.pendingTitle !== 'Almost there') throw new Error(st.pendingTitle);
  });

  await s.step('LDAP: a connection test with unsaved values shows where it stopped', async () => {
    await fill(s, 'as-ldap-host', '127.0.0.1');
    await fill(s, 'as-ldap-port', closedPort);
    await fill(s, 'as-ldap-searchbase', 'ou=people,dc=example,dc=com');
    await click(s, '[data-testid="as-ldap-test-run"]');
    await page.waitForSelector('[data-testid="as-ldap-test-result"]', { timeout: 30000 });
    await waitFor(() => page.$eval('[data-testid="as-ldap-test-result"]', (r) => /stopped at a failed step/.test(r.innerText)), { what: 'failed step' });
    await page.screenshot({ path: `${SHOTS}/admin-settings-ldap-test-1440.png` });
  });

  await s.step('LDAP on: the sign-in page offers it', async () => {
    await setSwitch(s, '[data-testid="as-ldap-form"]', 'LDAP sign-in', true);
    await fill(s, 'as-ldap-bindpassword', 'bind-secret');
    await save(s, 'ldap');
    const st = await seed.call('GET', '/api/v1/admin/settings/ldap');
    if (!st.enabled || st.host !== '127.0.0.1' || st.bindPassword !== '********') throw new Error(JSON.stringify(st));
    await waitFor(() => methodOn('ldap'), { what: 'LDAP listed' });
    if (!(await switchState(s, '[data-testid="as-ldap-form"]', 'LDAP sign-in'))) throw new Error('switch');
  });

  await s.step('a saved bind password is not sent to a new address without typing it again', async () => {
    await fill(s, 'as-ldap-host', 'ldap.elsewhere.example');
    await click(s, '[data-testid="as-ldap-save"]');
    await waitFor(async () => /Type the bind password again/.test((await fieldError(s, 'as-ldap-bindpassword')) || ''), { what: 'password again' });
    await fill(s, 'as-ldap-host', '127.0.0.1');
    await setSwitch(s, '[data-testid="as-ldap-form"]', 'LDAP sign-in', false);
    await save(s, 'ldap');
  });

  await s.step('single sign-on options: at least one allowed domain', async () => {
    await fill(s, 'as-oauth-alloweddomains', '');
    await click(s, '[data-testid="as-oauth-save"]');
    await formError(s, 'oauth', /need attention/);
    await fill(s, 'as-oauth-alloweddomains', 'example.com, atrium.test');
    await setSwitch(s, '[data-testid="as-oauth-form"]', 'Link to existing accounts by email', true);
    await save(s, 'oauth');
    const st = await seed.call('GET', '/api/v1/admin/settings/oauth');
    if (JSON.stringify(st.allowedDomains) !== '["example.com","atrium.test"]' || !st.mergeByEmail) throw new Error(JSON.stringify(st));
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

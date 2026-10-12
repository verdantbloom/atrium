// auth-screens e2e, part 2 (the shared backend + the fake LDAP directory from harness/fakes/idp): with LDAP on, the
// sign-in screen offers Email | LDAP (keyboard tabs), a wrong directory password shows the server's message, a
// directory account signs in (new accounts wait for approval), the choice is remembered, and with the email form
// off only the LDAP form is shown. Restores the server config it changes.
//
//   node e2e/auth-screens/2-ldap.mjs http://127.0.0.1:21250
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { api, apiToken, axe, finish, launch, noSidewaysScroll } from '../lib.mjs';
import { patchAdminConfig, startIdp } from './lib/servers.mjs';
import { alertText, expectText, shotsKeep } from './lib/util.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SHOTS = process.env.ATRIUM_SHOTS || path.resolve(HERE, '../../../reports/atrium-auth-screens');
const base = process.argv[2];
const s = await launch(base, { tag: 'auth-screens/ldap', out: SHOTS });
const { page } = s;

let idp;
let admin;
let prevServer;
let prevEnabled;
let prevForm;
try {
  admin = await apiToken(base);
  idp = await startIdp(base);

  await s.step('LDAP turned on through the admin API', async () => {
    prevServer = await api(base, admin, 'GET', '/api/v1/auths/admin/config/ldap/server');
    prevEnabled = (await api(base, admin, 'GET', '/api/v1/auths/admin/config/ldap')).ENABLE_LDAP;
    await api(base, admin, 'POST', '/api/v1/auths/admin/config/ldap/server', {
      label: 'Example directory',
      host: '127.0.0.1',
      port: idp.ldapPort,
      attribute_for_mail: 'mail',
      attribute_for_username: 'uid',
      app_dn: 'cn=admin,dc=example,dc=org',
      app_dn_password: 'adminpass',
      search_base: 'ou=people,dc=example,dc=org',
      search_filters: '(|(objectClass=inetOrgPerson)(objectClass=person))',
      use_tls: false,
      validate_cert: false,
    });
    await api(base, admin, 'POST', '/api/v1/auths/admin/config/ldap', { enable_ldap: true });
  });

  await s.step('the sign-in screen offers Email and LDAP', async () => {
    await s.goto('/auth', { waitFor: '[role="tablist"]' });
    const selected = await page.$eval('[role="tab"][aria-selected="true"]', (e) => e.textContent.trim());
    if (selected !== 'Email') throw new Error(`selected tab ${selected}`);
    await page.waitForSelector('#email', { visible: true });
    // Keyboard: arrow keys move between the methods.
    await page.focus('[role="tab"][aria-selected="true"]');
    await page.keyboard.press('ArrowRight');
    await page.waitForSelector('#ldap-user', { visible: true });
    const now = await page.$eval('[role="tab"][aria-selected="true"]', (e) => e.textContent.trim());
    if (now !== 'LDAP') throw new Error(`selected tab after ArrowRight: ${now}`);
    const panel = await page.$eval('[role="tabpanel"]', (e) => e.getAttribute('aria-labelledby'));
    if (panel !== 'auth-method-tab-Ldap') throw new Error(`tab panel labelled by ${panel}`);
    await expectText(page, /directory account/);
    await shotsKeep(s, SHOTS, 'ldap');
    await axe(s, 'ldap');
    await noSidewaysScroll(s, 'ldap');
  });

  await s.step('a wrong directory password is refused', async () => {
    s.expectHttp(400, /^\/api\/v1\/auths\/ldap$/, 'POST');
    await page.type('#ldap-user', 'alice');
    await page.type('#ldap-password', 'wrong');
    await page.keyboard.press('Enter');
    const msg = await alertText(page);
    if (!/LDAP authentication failed/.test(msg)) throw new Error(`unexpected error: ${msg}`);
    await shotsKeep(s, SHOTS, 'ldap-error');
  });

  await s.step('a directory account signs in (and waits for approval)', async () => {
    await page.$eval('#ldap-password', (e) => e.select());
    await page.keyboard.press('Backspace');
    await page.type('#ldap-password', 'alicepw');
    await s.navigating(async () => {
      await page.click('[data-testid="auth-ldap-submit"]');
      await page.waitForSelector('[data-testid="pending-screen"]', { visible: true, timeout: 20000 });
    });
    await expectText(page, /alice@ldap\.test/);
    await s.navigating(async () => {
      await page.click('[data-testid="pending-sign-out"]');
      await page.waitForSelector('#ldap-user', { visible: true });
    });
  });

  await s.step('the LDAP choice is remembered', async () => {
    await s.goto('/auth', { waitFor: '#ldap-user' });
    const selected = await page.$eval('[role="tab"][aria-selected="true"]', (e) => e.textContent.trim());
    if (selected !== 'LDAP') throw new Error(`selected tab ${selected}`);
  });

  await s.step('with the email form off, only LDAP is offered', async () => {
    prevForm = await patchAdminConfig(api, base, admin, { ENABLE_LOGIN_FORM: false });
    await s.goto('/auth', { waitFor: '#ldap-user' });
    if (await page.$('[role="tablist"]')) throw new Error('method tabs shown without the email form');
    if (await page.$('#email')) throw new Error('email form shown while it is off');
    await shotsKeep(s, SHOTS, 'ldap-only');
    await axe(s, 'ldap-only');
    await patchAdminConfig(api, base, admin, prevForm);
    prevForm = null;
  });
} catch (err) {
  await cleanup();
  await finish(s, err);
}
await cleanup();
await finish(s);

async function cleanup() {
  try {
    if (prevForm) await patchAdminConfig(api, base, admin, prevForm);
    if (prevEnabled !== undefined) await api(base, admin, 'POST', '/api/v1/auths/admin/config/ldap', { enable_ldap: prevEnabled });
    // The server refuses an empty search base, which a fresh server has: then LDAP just stays off.
    if (prevServer?.search_base) await api(base, admin, 'POST', '/api/v1/auths/admin/config/ldap/server', prevServer);
  } catch (e) {
    console.error(`[auth-screens/ldap] cleanup failed: ${e}`);
  }
  await idp?.stop();
}

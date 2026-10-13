// Admin › Settings › Authentication: sign-in method status, LDAP (checks, save, the status follows) and OAuth behaviour.
import { launch, signIn, shots, axe, noSidewaysScroll, apiToken, finish, sleep } from '../lib.mjs';
import { SHOTS, expectText, openSection, fill, setToggle, saveForm, saveRejected, apiWait, scrollTo, apiOf } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-settings:auth', out: SHOTS });
const { page } = s;
const P = '[data-testid="as-panel-auth"]';
const LDAP = '[data-testid="as-ldap-form"]';

/** The On/Off tag of a sign-in method row. */
const methodState = (label) =>
  page.$$eval(
    '.admin-settings-status-row',
    (rows, l) => rows.find((r) => r.querySelector('.admin-settings-row-label')?.textContent === l)?.querySelector('.ui-tag')?.textContent,
    label,
  );

let err;
let call;
let ldapBefore;
let serverBefore;
let oauthBefore;
try {
  call = apiOf(base, await apiToken(base));
  ldapBefore = await call('GET', '/api/v1/auths/admin/config/ldap');
  serverBefore = await call('GET', '/api/v1/auths/admin/config/ldap/server');
  oauthBefore = await call('GET', '/api/v1/auths/admin/config/oauth');

  await s.step('sign in; the sign-in methods show what the server offers', async () => {
    await signIn(s);
    await openSection(s, 'auth');
    await expectText(s, /Sign-in methods/);
    if ((await methodState('Email and password')) !== 'On') throw new Error('email/password should be on');
    if ((await methodState('LDAP')) !== 'Off') throw new Error('LDAP should be off');
    await expectText(s, /No providers are configured on the server/);
    await expectText(s, /WEBUI_AUTH_TRUSTED_EMAIL_HEADER/);
  });

  await s.step('LDAP: turning it on needs the directory details', async () => {
    await scrollTo(s, LDAP);
    await setToggle(s, LDAP, 'LDAP sign-in', true);
    await saveRejected(s, 'ldap', '#as-ldap-server-search_base', /Search base is required/);
    await fill(s, '#as-ldap-server-port', 'abc');
    await fill(s, '#as-ldap-server-search_base', 'ou=people,dc=atrium,dc=test');
    await saveRejected(s, 'ldap', '#as-ldap-server-port', /whole number/);
    const now = await call('GET', '/api/v1/auths/admin/config/ldap');
    if (now.ENABLE_LDAP) throw new Error('LDAP was turned on despite the errors');
  });

  await s.step('LDAP: save; the status and the public config follow', async () => {
    await fill(s, '#as-ldap-server-port', '636');
    await fill(s, '#as-ldap-server-host', 'ldap.atrium.test');
    await fill(s, '#as-ldap-server-app_dn', 'cn=atrium,dc=atrium,dc=test');
    await fill(s, '#as-ldap-server-app_dn_password', 'bind-secret');
    if ((await page.$eval('#as-ldap-server-app_dn_password', (e) => e.type)) !== 'password') throw new Error('the bind password is shown');
    await saveForm(s, 'ldap');
    const server = await apiWait(
      () => call('GET', '/api/v1/auths/admin/config/ldap/server'),
      (x) => x.host === 'ldap.atrium.test' && x.port === 636 && x.search_base === 'ou=people,dc=atrium,dc=test',
      'LDAP server saved',
    );
    if (server.app_dn_password !== 'bind-secret' || server.attribute_for_mail !== 'mail') throw new Error(JSON.stringify(server));
    await apiWait(() => call('GET', '/api/v1/auths/admin/config/ldap'), (x) => x.ENABLE_LDAP === true, 'LDAP on');
    await apiWait(async () => (await (await fetch(`${base}/api/config`)).json()).features.enable_ldap, (x) => x === true, 'public config');
    await page.waitForFunction(
      () => [...document.querySelectorAll('.admin-settings-status-row')].some((r) => r.innerText.startsWith('LDAP') && r.querySelector('.ui-tag')?.textContent === 'On'),
    );
  });

  await s.step('OAuth: allowed domains save (only the changed setting is sent)', async () => {
    await scrollTo(s, '[data-testid="as-oauth-form"]');
    let sent = null;
    const onReq = (r) => {
      if (r.url().endsWith('/api/v1/auths/admin/config/oauth') && r.method() === 'POST') sent = JSON.parse(r.postData());
    };
    page.on('request', onReq);
    await fill(s, '#as-oauth-oauth_allowed_domains', 'atrium.test, example.org');
    await setToggle(s, '[data-testid="as-oauth-form"]', 'Create accounts on first sign-in', !oauthBefore.ENABLE_OAUTH_SIGNUP);
    await saveForm(s, 'oauth');
    page.off('request', onReq);
    if (!sent || Object.keys(sent).sort().join() !== 'ENABLE_OAUTH_SIGNUP,OAUTH_ALLOWED_DOMAINS') throw new Error(`sent ${JSON.stringify(sent)}`);
    await apiWait(
      () => call('GET', '/api/v1/auths/admin/config/oauth'),
      (x) => /atrium\.test/.test(x.OAUTH_ALLOWED_DOMAINS) && x.ENABLE_OAUTH_SIGNUP === !oauthBefore.ENABLE_OAUTH_SIGNUP,
      'oauth saved',
    );
  });

  await s.step('screenshots, accessibility, no sideways scroll', async () => {
    await openSection(s, 'auth');
    await shots(s, SHOTS, 'auth');
    await openSection(s, 'auth');
    await scrollTo(s, LDAP);
    await shots(s, SHOTS, 'auth-ldap', { prepare: async () => { await page.waitForSelector(LDAP, { visible: true }); await scrollTo(s, LDAP); } });
    await openSection(s, 'auth');
    await axe(s, 'auth');
    await noSidewaysScroll(s, 'auth');
    await sleep(100);
  });
} catch (e) {
  err = e;
} finally {
  try {
    if (serverBefore) await call('POST', '/api/v1/auths/admin/config/ldap/server', { ...serverBefore, search_base: serverBefore.search_base || 'dc=atrium' });
    if (ldapBefore) await call('POST', '/api/v1/auths/admin/config/ldap', { enable_ldap: !!ldapBefore.ENABLE_LDAP });
    if (oauthBefore) {
      await call('POST', '/api/v1/auths/admin/config/oauth', {
        OAUTH_ALLOWED_DOMAINS: oauthBefore.OAUTH_ALLOWED_DOMAINS,
        ENABLE_OAUTH_SIGNUP: oauthBefore.ENABLE_OAUTH_SIGNUP,
      });
    }
  } catch (e) {
    console.error(`[admin-settings:auth] cleanup failed: ${e}`);
  }
}
await finish(s, err);

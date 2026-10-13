// Settings for a regular user whose permissions are cut down, the password change, and the phone page.
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, pathOf, clickText, clickRetry, waitStill, PHONE, DESKTOP } from '../lib.mjs';
import { SHOTS, expectText, expectToast, openSettings, selectTab, reloadAt, activate } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'settings-account:restricted', out: SHOTS });
const { page } = s;
const ROBIN = { name: 'Robin', email: 'robin@atrium.test', password: 'robin-pass-1' };
const NEW_PASSWORD = 'robin-pass-2';

const signinStatus = async (password) =>
  (
    await fetch(`${base}/api/v1/auths/signin`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: ROBIN.email, password }),
    })
  ).status;

let err;
let token;
let defaults;
try {
  token = await apiToken(base);
  await api(base, token, 'POST', '/api/v1/auths/add', { ...ROBIN, role: 'user' });
  const cfg = await api(base, token, 'GET', '/api/v1/auths/admin/config');
  await api(base, token, 'POST', '/api/v1/auths/admin/config', { ...cfg, ENABLE_API_KEYS: true });
  defaults = await api(base, token, 'GET', '/api/v1/users/default/permissions');
  const cut = structuredClone(defaults);
  Object.assign(cut.chat, { export: false, import: false, delete: false, system_prompt: false });
  cut.settings = { ...cut.settings, interface: false };
  cut.features = { ...cut.features, api_keys: false };
  await api(base, token, 'POST', '/api/v1/users/default/permissions', cut);

  await s.step('sign in as a regular user', () => signIn(s, ROBIN));

  await s.step('what the user may not do is explained, not hidden', async () => {
    await reloadAt(s, '/', '#composer-input');
    await openSettings(s);
    await expectText(s, /Your account isn't allowed to create API keys/);
    await selectTab(s, 'general');
    await expectText(s, /Your administrator manages some interface settings/);
    const enter = await page.$eval('button[role="switch"][aria-label="Send with Enter"]', (e) => e.getAttribute('aria-disabled'));
    if (enter !== 'true') throw new Error('Send with Enter should be locked');
    await selectTab(s, 'prompt');
    await expectText(s, /doesn't allow custom system prompts/);
    await selectTab(s, 'chats');
    await expectText(s, /turned off chat export/);
    await expectText(s, /turned off chat import/);
    await expectText(s, /turned off deleting chats/);
    for (const id of ['export', 'import', 'delete-all']) {
      if (!(await page.$eval(`[data-testid="settings-chats-${id}"]`, (e) => e.disabled))) throw new Error(`${id} should be disabled`);
    }
    if (await page.$eval('[data-testid="settings-chats-archive-all"]', (e) => e.disabled)) throw new Error('archive all is allowed');
    await shots(s, SHOTS, 'restricted-chats');
    await axe(s, 'restricted-chats');
  });

  await s.step('password: a wrong current password shows the server message', async () => {
    s.expectHttp(400, /^\/api\/v1\/auths\/update\/password$/, 'POST');
    await reloadAt(s, '/#settings/account', '#settings-password-current');
    await page.type('#settings-password-current', 'not-my-password');
    await page.type('#settings-password-new', NEW_PASSWORD);
    await page.type('#settings-password-confirm', NEW_PASSWORD);
    await activate(s, '[data-testid="settings-password-save"]');
    await expectText(s, /The password provided is incorrect/);
  });

  await s.step('password: mismatched new passwords are caught before sending', async () => {
    await reloadAt(s, '/#settings/account', '#settings-password-current');
    await page.type('#settings-password-current', ROBIN.password);
    await page.type('#settings-password-new', NEW_PASSWORD);
    await page.type('#settings-password-confirm', 'something-else');
    await activate(s, '[data-testid="settings-password-save"]');
    await expectText(s, /The passwords don't match\./);
    const invalid = await page.$eval('#settings-password-confirm', (e) => e.getAttribute('aria-invalid'));
    if (invalid !== 'true') throw new Error('the field is not marked invalid');
  });

  await s.step('password: change it; the old one stops working', async () => {
    await reloadAt(s, '/#settings/account', '#settings-password-current');
    await page.type('#settings-password-current', ROBIN.password);
    await page.type('#settings-password-new', NEW_PASSWORD);
    await page.type('#settings-password-confirm', NEW_PASSWORD);
    await activate(s, '[data-testid="settings-password-save"]');
    await expectToast(s, /Password changed/);
    if ((await page.$eval('#settings-password-new', (e) => e.value)) !== '') throw new Error('the form was not cleared');
    if ((await signinStatus(NEW_PASSWORD)) !== 200) throw new Error('the new password does not work');
    if ((await signinStatus(ROBIN.password)) !== 400) throw new Error('the old password still works');
    await shots(s, SHOTS, 'restricted-account', {
      prepare: () => page.$eval('[data-testid="settings-password"]', (e) => e.scrollIntoView({ block: 'start' })),
    });
  });

  await s.step('phone: settings is a page with the tabs on top', async () => {
    await page.setViewport(PHONE);
    await reloadAt(s, '/', '#composer-input');
    await page.click('[data-testid="drawer-open"]');
    await waitStill(s, '[data-testid="user-menu"]');
    await openSettingsPhone();
    await waitFor(() => pathOf(s) === '/settings/account', { what: 'the settings page' });
    if (await page.$('[data-testid="settings-dialog"]')) throw new Error('phones should get the page, not the dialog');
    await page.waitForSelector('[data-testid="settings-profile"]', { visible: true });
    await clickRetry(s, '[data-testid="frame-tab-general"]');
    await waitFor(() => pathOf(s) === '/settings/general', { what: 'the General page' });
    await page.waitForSelector('[data-testid="settings-general-chat"]', { visible: true });
    await axe(s, 'phone-settings');
    // a dialog link opened on a phone becomes the page
    await s.goto('/#settings/about');
    await waitFor(() => pathOf(s) === '/settings/about', { what: 'the About page' });
    await page.waitForSelector('[data-testid="settings-about"]', { visible: true });
    await page.setViewport(DESKTOP);
    await noSidewaysScroll(s, 'phone-settings-page', [320, 390, 760]);
  });

  await s.step('sign out', () => signOut(s));
} catch (e) {
  err = e;
}
if (defaults && token) await api(base, token, 'POST', '/api/v1/users/default/permissions', defaults).catch(() => {});
await finish(s, err);

async function openSettingsPhone() {
  await clickRetry(s, '[data-testid="user-menu"]');
  await clickText(s, '[role="menuitem"]', /^Settings$/);
}

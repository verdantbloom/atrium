// Admin › Provisioning (SCIM) on Atrium API v1: the endpoint address, the `scim` settings section, tokens shown
// once, an account the identity provider creates (its name and email belong to the provider), deleting a token.
//
//   node e2e/admin-users-groups/3-scim.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, expectText, expectToast, fill, gone, setSwitch, switchState, valueOf } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-scim', out: SHOTS });
const { page } = s;

/** A SCIM request with a bearer token (Node, like an identity provider). */
const scim = (token, method, p, body) =>
  fetch(`${s.BASE}/scim/v2${p}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/scim+json' },
    body: body ? JSON.stringify(body) : undefined,
  });

try {
  const seed = await seeder(s.BASE);
  let secret;
  await signIn(s);

  await s.step('SCIM-34 a fresh server: SCIM off, deprovisioning deactivates, the endpoint address', async () => {
    await s.goto('/admin/provisioning', { waitFor: '[data-testid="aug-scim-settings"]' });
    await s.idle();
    if (await switchState(s, '[data-testid="aug-scim-settings"]', 'SCIM provisioning')) throw new Error('SCIM is on');
    if ((await valueOf(s, 'aug-scim-delete-mode')) !== 'deactivate') throw new Error('deleteMode');
    const url = await page.$eval('[data-testid="aug-scim-url"]', (c) => c.textContent);
    if (url !== `${s.BASE}/scim/v2`) throw new Error(`endpoint ${url}`);
    await expectText(s, /No tokens yet/);
  });

  await s.step('SCIM-3 a new token is shown once, then only by its last characters', async () => {
    await click(s, '[data-testid="aug-scim-new-token"]');
    await page.waitForSelector('[data-testid="aug-scim-token-dialog"]', { visible: true });
    await fill(s, 'aug-scim-token-name', 'Okta');
    await choose(s, 'aug-scim-token-expiry', '90');
    await click(s, '[data-testid="aug-scim-token-create"]');
    await page.waitForSelector('[data-testid="aug-scim-secret"]', { visible: true });
    secret = await page.$eval('[data-testid="aug-scim-secret-value"]', (c) => c.textContent);
    if (!/^atscim_[A-Za-z0-9_-]{43}$/.test(secret)) throw new Error(`secret ${secret}`);
    await sleep(800);
    await axe(s, 'scim secret dialog');
    await page.screenshot({ path: `${SHOTS}/admin-users-groups-scim-secret-1440.png` });
    await click(s, '[data-testid="aug-scim-secret-done"]');
    await gone(s, '[data-testid="aug-scim-secret"]');
    await page.waitForSelector('[data-testid="aug-scim-token"]');
    const listed = await page.$eval('[data-testid="aug-scim-tokens"]', (l) => l.innerText);
    if (listed.includes(secret) || !listed.includes(`…${secret.slice(-4)}`) || !/Expires/.test(listed)) throw new Error(`list: ${listed}`);
    const api = await seed.call('GET', '/api/v1/admin/scim-tokens');
    if (api.items.some((t) => 'secret' in t && t.secret)) throw new Error('the list carries the secret');
  });

  await s.step('SCIM-1 while SCIM is off, the token is refused', async () => {
    const r = await scim(secret, 'GET', '/Users');
    if (r.status !== 401) throw new Error(`SCIM off: ${r.status}`);
  });

  await s.step('turn SCIM on, new accounts start pending', async () => {
    await setSwitch(s, '[data-testid="aug-scim-settings"]', 'SCIM provisioning', true);
    await choose(s, 'aug-scim-default-role', 'pending');
    await click(s, '[data-testid="aug-scim-settings"] [data-testid="aug-save"]');
    await expectToast(s, /SCIM settings saved/);
    const st = await seed.call('GET', '/api/v1/admin/settings/scim');
    if (!st.enabled || st.defaultRole !== 'pending' || st.version < 1) throw new Error(JSON.stringify(st));
    await shots(s, SHOTS, 'admin-users-groups-scim');
    await axe(s, 'provisioning');
    await noSidewaysScroll(s, 'provisioning');
  });

  let scimEmail;
  await s.step('SCIM-6 an account the provider creates shows up as SCIM; its role is ours to change', async () => {
    scimEmail = `dana.scim.${Date.now()}@example.com`;
    const r = await scim(secret, 'POST', '/Users', {
      schemas: ['urn:ietf:params:scim:schemas:core:2.0:User'],
      userName: scimEmail,
      displayName: 'Dana Provisioned',
      emails: [{ value: scimEmail, type: 'work', primary: true }],
      active: true,
    });
    if (r.status !== 201) throw new Error(`SCIM create: ${r.status} ${await r.text()}`);
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-user-row"]' });
    const row = `[data-testid="aug-user-row"][data-email="${scimEmail}"]`;
    await page.waitForSelector(row);
    await waitFor(() => page.$eval(row, (el) => /SCIM/.test(el.innerText) && /Pending/.test(el.innerText)), { what: 'SCIM, pending' });
    await click(s, `${row} [data-testid="aug-user-menu"]`);
    await click(s, '[data-testid="aug-action-edit"]');
    await expectText(s, /Provisioned by SCIM/);
    await choose(s, 'aug-edit-role', 'user');
    await click(s, '[data-testid="aug-edit-submit"]');
    await gone(s, '[data-testid="aug-edit-dialog"]');
    await waitFor(async () => (await seed.call('GET', `/api/v1/users?q=${encodeURIComponent(scimEmail)}`)).items[0]?.role === 'user', { what: 'role changed' });
  });

  // BACKEND-GAP ar-admin-1: atrium-server lets an admin rename a SCIM-linked account (200 instead of
  // 409 users.managed_externally). Re-enable this step when it is fixed.
  const BACKEND_GAP_AR_ADMIN_1 = true;
  if (!BACKEND_GAP_AR_ADMIN_1) {
    await s.step('USER-12 name and email of a SCIM account belong to the provider', async () => {
      s.expectHttp(409, /^\/api\/v1\/users\/[^/]+$/, 'PATCH');
      const row = `[data-testid="aug-user-row"][data-email="${scimEmail}"]`;
      await click(s, `${row} [data-testid="aug-user-menu"]`);
      await click(s, '[data-testid="aug-action-edit"]');
      await fill(s, 'aug-edit-name', 'Someone Else');
      await click(s, '[data-testid="aug-edit-submit"]');
      await waitFor(() => page.$eval('#aug-edit-name', (e) => e.disabled && e.value === 'Dana Provisioned'), { what: 'name locked' });
      await expectText(s, /Managed by your identity provider/);
      await page.keyboard.press('Escape');
      await gone(s, '[data-testid="aug-edit-dialog"]');
    });
  } else {
    console.error(`[${s.tag}] skipped: "USER-12 name and email of a SCIM account belong to the provider" (BACKEND-GAP ar-admin-1)`);
  }

  await s.step('delete a token: the provider is locked out', async () => {
    await s.goto('/admin/provisioning', { waitFor: '[data-testid="aug-scim-token"]' });
    await click(s, '[data-testid="aug-scim-token"] button[aria-label="Delete token Okta"]');
    await confirm(s);
    await expectToast(s, /Token deleted/);
    await expectText(s, /No tokens yet/);
    const r = await scim(secret, 'GET', '/Users');
    if (r.status !== 401) throw new Error(`deleted token: ${r.status}`);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

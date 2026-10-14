// Admin › Groups on Atrium API v1: create with members and permissions, rename, permissions (and what everyone
// already has), members one by one and in bulk, a stale edit (412), a SCIM group (managed elsewhere), the default
// permissions with the built-in reset, delete.
//
//   node e2e/admin-users-groups/2-groups.mjs http://127.0.0.1:22460
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, click, confirm, expectText, expectToast, fill, gone } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-groups', out: SHOTS });
const { page } = s;
const perm = (key) => `[data-perm="${key}"] button[role="switch"]`;
const permOn = (key) => page.$eval(perm(key), (b) => b.getAttribute('aria-checked') === 'true');
const memberRow = (email) => `[data-testid="aug-member-row"][data-email="${email}"]`;

async function openGroup(id, tab = 'details') {
  await s.goto(`/admin/groups?group=${id}&tab=${tab}`, { waitFor: '[data-testid="aug-group-title"]' });
  await s.idle();
}

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock']);
  const ann = await seed.user({ name: 'Ann Archer' });
  const bob = await seed.user({ name: 'Bob Baker' });
  const cyd = await seed.user({ name: 'Cyd Carter' });
  const dee = await seed.user({ name: 'Dee Dalton' });
  const eve = await seed.user({ name: 'Eve Evans' });
  let research;

  await signIn(s);

  await s.step('GROUP-1 create a group with two members and a permission', async () => {
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-groups"]' });
    await click(s, '[data-testid="aug-new-group"]');
    await page.waitForSelector('[data-testid="aug-new-group-dialog"]', { visible: true });
    await fill(s, 'aug-group-name', 'Research');
    await fill(s, 'aug-group-description', 'Builds the knowledge bases');
    for (const u of [ann, bob]) {
      await fill(s, 'aug-group-members-search', u.name.split(' ')[0]);
      await click(s, `[data-testid="aug-pick"][data-email="${u.email}"]`);
    }
    await waitFor(() => page.$eval('[data-testid="aug-picked"]', (p) => /Ann Archer/.test(p.innerText) && /Bob Baker/.test(p.innerText)), { what: 'two picked' });
    await click(s, '[data-testid="aug-new-group-perms-toggle"]');
    await page.waitForSelector(perm('workspace.knowledge'));
    await page.$eval(perm('workspace.knowledge'), (b) => b.click());
    await waitFor(() => permOn('workspace.knowledge'), { what: 'knowledge on' });
    await click(s, '[data-testid="aug-new-group-submit"]');
    await gone(s, '[data-testid="aug-new-group-dialog"]');
    await expectToast(s, /Created Research/);
    await page.waitForSelector('[data-testid="aug-member-list"]');
    const groups = (await seed.call('GET', '/api/v1/groups?limit=50')).items;
    research = groups.find((g) => g.name === 'Research');
    if (!research || research.memberCount !== 2 || research.source !== 'manual' || research.version !== 1 || research.permissions['workspace.knowledge'] !== true) {
      throw new Error(`created: ${JSON.stringify(research)}`);
    }
  });

  await s.step('GROUP-2 a name that differs only in letter case is taken', async () => {
    s.expectHttp(409, /^\/api\/v1\/groups$/, 'POST');
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-groups"]' });
    await click(s, '[data-testid="aug-new-group"]');
    await fill(s, 'aug-group-name', 'research');
    await click(s, '[data-testid="aug-new-group-submit"]');
    await waitFor(() => page.$eval('[data-testid="aug-new-group-dialog"]', (d) => /already has this name/.test(d.innerText)), { what: 'name taken' });
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="aug-new-group-dialog"]');
    await page.waitForSelector(`[data-testid="aug-group-row"][data-group-id="${research.id}"]`);
    await shots(s, SHOTS, 'admin-users-groups-groups');
    await axe(s, 'groups list');
    await noSidewaysScroll(s, 'groups list');
  });

  await s.step('rename and describe the group', async () => {
    await click(s, `[data-testid="aug-group-row"][data-group-id="${research.id}"]`);
    await page.waitForSelector('[data-testid="aug-group-title"]');
    await click(s, '#aug-group-tab-details');
    await fill(s, 'aug-edit-group-name', 'Research team');
    await click(s, '[data-testid="aug-group-save"]');
    await expectToast(s, /Group saved/);
    await waitFor(() => page.$eval('[data-testid="aug-group-title"]', (h) => h.textContent === 'Research team'), { what: 'renamed' });
  });

  await s.step('GROUP-5 a stale save is refused (412) and the latest version is shown', async () => {
    s.expectHttp(412, new RegExp(`^/api/v1/groups/${research.id}$`), 'PATCH');
    await fill(s, 'aug-edit-group-description', 'My edit');
    const g = await seed.call('GET', `/api/v1/groups/${research.id}`);
    await seed.call('PATCH', `/api/v1/groups/${research.id}`, { description: 'Their edit' }, undefined, { headers: { 'If-Match': `"${g.version}"` } });
    await click(s, '[data-testid="aug-group-save"]');
    await expectToast(s, /Someone else changed this group/);
    await waitFor(async () => (await page.$eval('#aug-edit-group-description', (e) => e.value)) === 'Their edit', { what: 'latest shown' });
  });

  await s.step('GROUP-3 a permission given to the group lets members build models', async () => {
    const before = await seed.call('POST', '/api/v1/models', { kind: 'custom', id: `helper-${Date.now()}`, name: 'Helper', baseModelId: 'mock' }, ann).then(() => 'ok', (e) => e.code);
    if (before !== 'permission_denied') throw new Error(`before: ${before}`);
    await click(s, '#aug-group-tab-permissions');
    await page.waitForSelector('[data-testid="aug-group-perms"]');
    // keys the defaults already grant are marked
    await waitFor(() => page.$eval('[data-perm="chat.share"]', (el) => /Everyone has this/.test(el.innerText)), { what: 'Everyone has this' });
    await page.$eval(perm('workspace.models'), (b) => b.click());
    await waitFor(() => permOn('workspace.models'), { what: 'models on' });
    await shots(s, SHOTS, 'admin-users-groups-group-permissions', {
      prepare: async () => {
        await page.waitForSelector('[data-testid="aug-group-perms"]');
      },
    });
    // the screenshots reloaded the page: switch it on again and save
    if (!(await permOn('workspace.models'))) await page.$eval(perm('workspace.models'), (b) => b.click());
    await axe(s, 'group permissions');
    await click(s, '[data-testid="aug-save"]');
    await expectToast(s, /Permissions saved/);
    const g = await seed.call('GET', `/api/v1/groups/${research.id}`);
    if (g.permissions['workspace.models'] !== true || g.permissions['workspace.knowledge'] !== true) throw new Error(`perms ${JSON.stringify(g.permissions)}`);
    await waitFor(
      () => seed.call('POST', '/api/v1/models', { kind: 'custom', id: `helper-${Date.now()}`, name: 'Helper', baseModelId: 'mock' }, ann).then(() => true, () => false),
      { timeout: 65000, interval: 1000, what: 'member can build a model' },
    );
  });

  await s.step('GROUP-6 members: switch someone on and off', async () => {
    await click(s, '#aug-group-tab-members');
    await page.waitForSelector(memberRow(cyd.email));
    await page.$eval(`${memberRow(cyd.email)} button[role="switch"]`, (b) => b.click());
    await waitFor(() => page.$eval(memberRow(cyd.email), (r) => r.dataset.member === 'true'), { what: 'cyd in' });
    await waitFor(async () => (await seed.call('GET', `/api/v1/groups/${research.id}`)).memberCount === 3, { what: '3 members' });
    await page.$eval(`${memberRow(cyd.email)} button[role="switch"]`, (b) => b.click());
    await waitFor(async () => (await seed.call('GET', `/api/v1/groups/${research.id}`)).memberCount === 2, { what: '2 members' });
  });

  await s.step('GROUP-9 everyone is listed, members first', async () => {
    await s.goto(`/admin/groups?group=${research.id}&tab=members`, { waitFor: '[data-testid="aug-member-list"]' });
    const flags = await page.$$eval('[data-testid="aug-member-row"]', (rs) => rs.map((r) => r.dataset.member));
    const firstOut = flags.indexOf('false');
    if (flags.slice(0, 2).some((f) => f !== 'true') || flags.slice(firstOut).includes('true')) throw new Error(`order ${flags}`);
  });

  await s.step('GROUP-7 add several people at once', async () => {
    for (const u of [dee, eve]) await page.$eval(`${memberRow(u.email)} input[type="checkbox"]`, (c) => c.click());
    await page.waitForSelector('[data-testid="aug-bulk"]');
    await click(s, '[data-testid="aug-bulk-add"]');
    await expectToast(s, /Added 2 people/);
    await waitFor(async () => (await seed.call('GET', `/api/v1/groups/${research.id}`)).memberCount === 4, { what: '4 members' });
    await expectText(s, /4 people in this group/);
    await shots(s, SHOTS, 'admin-users-groups-group-members');
    await axe(s, 'group members');
    await noSidewaysScroll(s, 'group members');
  });

  await s.step('GROUP-8 a SCIM group: name and members belong to the provider, permissions stay editable', async () => {
    await seed.settings('scim', { enabled: true });
    const tok = await seed.call('POST', '/api/v1/admin/scim-tokens', { name: 'IdP' });
    const r = await fetch(`${s.BASE}/scim/v2/Groups`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${tok.secret}`, 'Content-Type': 'application/scim+json' },
      body: JSON.stringify({ schemas: ['urn:ietf:params:scim:schemas:core:2.0:Group'], displayName: 'Sales (IdP)', members: [] }),
    });
    if (r.status !== 201) throw new Error(`SCIM group: ${r.status} ${await r.text()}`);
    const scimGroup = (await seed.call('GET', '/api/v1/groups?limit=50')).items.find((g) => g.name === 'Sales (IdP)');
    await openGroup(scimGroup.id);
    await expectText(s, /kept in step by SCIM/);
    if (!(await page.$eval('#aug-edit-group-name', (e) => e.disabled))) throw new Error('name is editable');
    await click(s, '#aug-group-tab-members');
    await page.waitForSelector('[data-testid="aug-member-list"]');
    const toggles = await page.$$eval('[data-testid="aug-member-row"] button[role="switch"]', (bs) => bs.every((b) => b.getAttribute('aria-disabled') === 'true'));
    if (!toggles) throw new Error('member switches are enabled');
    await click(s, '#aug-group-tab-permissions');
    await page.$eval(perm('workspace.prompts'), (b) => b.click());
    await click(s, '[data-testid="aug-save"]');
    await expectToast(s, /Permissions saved/);
  });

  await s.step('GROUP-12 default permissions: switch one off for everyone', async () => {
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-defaults-open"]' });
    await click(s, '[data-testid="aug-defaults-open"]');
    await page.waitForSelector('[data-testid="aug-defaults-editor"]');
    await expectText(s, /of \d+ on/);
    await page.$eval(perm('chat.temporary'), (b) => b.click());
    await waitFor(async () => !(await permOn('chat.temporary')), { what: 'temporary off' });
    await click(s, '[data-testid="aug-save"]');
    await expectToast(s, /Default permissions saved/);
    await waitFor(async () => (await seed.call('GET', '/api/v1/me', undefined, cyd)).permissions['chat.temporary'] === false, { what: '/me shows it off' });
    await shots(s, SHOTS, 'admin-users-groups-defaults');
    await axe(s, 'default permissions');
  });

  await s.step('GROUP-11 back to the built-in defaults', async () => {
    await page.waitForSelector('[data-testid="aug-defaults-builtin"]');
    await click(s, '[data-testid="aug-defaults-builtin"]');
    await waitFor(() => permOn('chat.temporary'), { what: 'built-in loaded' });
    await click(s, '[data-testid="aug-save"]');
    await expectToast(s, /Default permissions saved/);
    const builtIn = (await seed.call('GET', '/api/v1/permissions/defaults?builtIn=true')).permissions;
    const now = (await seed.call('GET', '/api/v1/permissions/defaults')).permissions;
    const diff = Object.keys(builtIn).filter((k) => builtIn[k] !== now[k]);
    if (diff.length) throw new Error(`differs from built-in: ${diff}`);
  });

  await s.step('GROUP-10 delete the group: its permissions go with it', async () => {
    await openGroup(research.id);
    await click(s, '[data-testid="aug-group-delete"]');
    await confirm(s);
    await expectToast(s, /Deleted Research team/);
    await page.waitForSelector('[data-testid="aug-groups"]');
    await gone(s, `[data-testid="aug-group-row"][data-group-id="${research.id}"]`);
    const missing = await seed.call('GET', `/api/v1/groups/${research.id}`).then(() => false, (e) => e.status === 404);
    if (!missing) throw new Error('group still there');
  });

  await s.step('a deleted group shows "doesn\'t exist"', async () => {
    s.expectHttp(404, new RegExp(`^/api/v1/groups/${research.id}$`), 'GET');
    await s.goto(`/admin/groups?group=${research.id}`);
    await expectText(s, /This group doesn't exist/);
    await sleep(200);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

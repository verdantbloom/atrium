// Admin → Groups: list, create, rename, members, permissions, default permissions, delete.
import { apiToken, api, axe, finish, launch, noSidewaysScroll, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, TAG, addUser, adminApi, dialog, dialogGone, expectNoText, expectText, expectToast, fill, press } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-groups', out: SHOTS });
const { page } = s;
const mail = (who) => `${who}-g${TAG}@atrium.test`;
const gil = { name: `Gil ${TAG}`, email: mail('gil') };
const hana = { name: `Hana ${TAG}`, email: mail('hana') };
const GROUP = `Research ${TAG}`;
let call;
let originalDefaults;
let groupId;

/** The switch of `section.key` inside the editor with test id `editor`. */
const toggleSel = (editor, perm) => `[data-testid="${editor}"] [data-perm="${perm}"] [role="switch"]`;
const isOn = (editor, perm) => page.$eval(toggleSel(editor, perm), (b) => b.getAttribute('aria-checked') === 'true');
const effective = async (who) => api(s.BASE, await apiToken(s.BASE, { email: who.email, password: 'pass-1234' }), 'GET', '/api/v1/users/permissions');

try {
  await s.step('seed two people and remember the default permissions', async () => {
    call = await adminApi(s.BASE);
    gil.id = (await addUser(call, gil)).id;
    hana.id = (await addUser(call, hana)).id;
    originalDefaults = await call('GET', '/api/v1/users/default/permissions');
  });

  await s.step('sign in and open Admin → Groups', async () => {
    await signIn(s);
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-groups"]' });
    await page.waitForSelector('[data-testid="aug-defaults-open"]', { visible: true });
    await expectText(s, /Default permissions/);
    const existing = await call('GET', '/api/v1/groups/');
    if (existing.length === 0) {
      await expectText(s, /No groups yet/);
      await shots(s, SHOTS, 'groups-empty');
      await page.waitForSelector('[data-testid="aug-groups"]', { visible: true });
      await axe(s, 'groups-empty');
    }
  });

  await s.step('create a group (name required)', async () => {
    await page.click('[data-testid="aug-new-group"]');
    await dialog(s, 'aug-new-group-dialog');
    await page.click('[data-testid="aug-new-group-submit"]');
    await expectText(s, /Give the group a name\./);
    await page.type('#aug-group-name', GROUP);
    await page.type('#aug-group-description', 'People who try things first');
    await shots(s, SHOTS, 'groups-new', {
      prepare: async () => {
        if (await page.$('[data-testid="aug-new-group-dialog"]')) return;
        await page.waitForSelector('[data-testid="aug-new-group"]', { visible: true });
        await page.click('[data-testid="aug-new-group"]');
        await dialog(s, 'aug-new-group-dialog');
        await page.type('#aug-group-name', GROUP);
        await page.type('#aug-group-description', 'People who try things first');
      },
    });
    if (!(await page.$('[data-testid="aug-new-group-dialog"]'))) {
      await page.waitForSelector('[data-testid="aug-new-group"]', { visible: true });
      await page.click('[data-testid="aug-new-group"]');
      await dialog(s, 'aug-new-group-dialog');
      await page.type('#aug-group-name', GROUP);
      await page.type('#aug-group-description', 'People who try things first');
    }
    await axe(s, 'groups-new');
    await page.click('[data-testid="aug-new-group-submit"]');
    await dialogGone(s, 'aug-new-group-dialog');
    await expectToast(s, new RegExp(`Created ${GROUP}`));
    // lands on the new group's members
    await waitFor(() => new URL(page.url()).searchParams.get('tab') === 'members', { what: 'members tab' });
    groupId = new URL(page.url()).searchParams.get('group');
    const g = (await call('GET', '/api/v1/groups/')).find((x) => x.id === groupId);
    if (!g || g.name !== GROUP || g.description !== 'People who try things first') throw new Error(`created: ${JSON.stringify(g)}`);
  });

  const membersView = async () => {
    await page.waitForSelector('[data-testid="aug-group-title"]', { visible: true });
    if ((await page.$eval('#aug-members-search', (e) => e.value).catch(() => null)) === null) {
      await page.click('#aug-group-tab-members');
    }
    await page.waitForSelector('#aug-members-search', { visible: true });
    if ((await page.$eval('#aug-members-search', (e) => e.value)) !== TAG) await fill(s, '#aug-members-search', TAG);
    await waitFor(async () => (await page.$$('[data-testid="aug-member-row"]')).length >= 2, { what: 'member rows' });
    await s.idle(300);
  };
  const memberSwitch = (email) => `[data-testid="aug-member-row"][data-email="${email}"] [role="switch"]`;

  await s.step('add and remove members', async () => {
    await membersView();
    await page.click(memberSwitch(gil.email));
    await waitFor(async () => (await page.$eval(memberSwitch(gil.email), (b) => b.getAttribute('aria-checked'))) === 'true', { what: 'gil on' });
    await page.click(memberSwitch(hana.email));
    await waitFor(async () => (await page.$eval(memberSwitch(hana.email), (b) => b.getAttribute('aria-checked'))) === 'true', { what: 'hana on' });
    await expectText(s, /2 people in this group/);
    await waitFor(async () => (await call('GET', '/api/v1/groups/')).find((x) => x.id === groupId)?.member_count === 2, { what: 'server: 2 members' });
    await page.click(memberSwitch(hana.email));
    await expectText(s, /1 person in this group/);
    await waitFor(async () => (await call('GET', '/api/v1/groups/')).find((x) => x.id === groupId)?.member_count === 1, { what: 'server: 1 member' });
    // members come first once the list reloads
    await page.reload({ waitUntil: 'domcontentloaded' });
    await membersView();
    const first = await page.$eval('[data-testid="aug-member-row"]', (r) => r.getAttribute('data-email'));
    if (first !== gil.email) throw new Error(`first row ${first}`);
    await shots(s, SHOTS, 'group-members', { prepare: membersView });
    await membersView();
    await axe(s, 'group-members');
    await noSidewaysScroll(s, 'group-members');
  });

  await s.step('rename the group and change its description', async () => {
    await page.click('#aug-group-tab-details');
    await page.waitForSelector('#aug-edit-group-name', { visible: true });
    await fill(s, '#aug-edit-group-name', `${GROUP} lab`);
    await fill(s, '#aug-edit-group-description', 'Early access to new things');
    await page.click('[data-testid="aug-group-save"]');
    await expectToast(s, /Group saved/);
    await waitFor(async () => (await page.$eval('[data-testid="aug-group-title"]', (e) => e.textContent)) === `${GROUP} lab`, { what: 'title' });
    const g = (await call('GET', '/api/v1/groups/')).find((x) => x.id === groupId);
    if (g.name !== `${GROUP} lab` || g.description !== 'Early access to new things') throw new Error(`renamed: ${JSON.stringify(g)}`);
    const open = async () => {
      await page.waitForSelector('[data-testid="aug-group-title"]', { visible: true });
      if (!(await page.$('#aug-edit-group-name'))) await page.click('#aug-group-tab-details');
      await page.waitForSelector('#aug-edit-group-name', { visible: true });
    };
    await shots(s, SHOTS, 'group-details', { prepare: open });
    await open();
    await axe(s, 'group-details');
  });

  await s.step("group permissions add to the members' rights", async () => {
    const open = async () => {
      await page.waitForSelector('[data-testid="aug-group-title"]', { visible: true });
      if (!(await page.$('[data-testid="aug-group-perms"]'))) await page.click('#aug-group-tab-permissions');
      await page.waitForSelector('[data-testid="aug-group-perms"]', { visible: true });
    };
    await open();
    if (await isOn('aug-group-perms', 'workspace.models')) throw new Error('new group already grants models');
    // switches everyone has are marked
    await page.waitForSelector('[data-testid="aug-group-perms"] [data-perm="chat.delete"] .admin-users-groups-perm-note');
    await page.click(toggleSel('aug-group-perms', 'workspace.models'));
    await page.click(toggleSel('aug-group-perms', 'workspace.prompts'));
    await expectText(s, /Unsaved changes/);
    // discard brings the saved state back
    await page.click('[data-testid="aug-discard"]');
    await expectNoText(s, /Unsaved changes/);
    if (await isOn('aug-group-perms', 'workspace.models')) throw new Error('discard kept the change');
    await page.click(toggleSel('aug-group-perms', 'workspace.models'));
    await page.focus(toggleSel('aug-group-perms', 'workspace.knowledge'));
    await page.keyboard.press('Space');
    await waitFor(() => isOn('aug-group-perms', 'workspace.knowledge'), { what: 'keyboard toggle' });
    await press(s, '[data-testid="aug-save"]');
    await expectToast(s, /Permissions saved/);
    const g = (await call('GET', '/api/v1/groups/')).find((x) => x.id === groupId);
    if (g.permissions?.workspace?.models !== true || g.permissions?.workspace?.knowledge !== true || g.permissions?.workspace?.prompts !== false) {
      throw new Error(`group permissions: ${JSON.stringify(g.permissions?.workspace)}`);
    }
    if ((await effective(gil)).workspace.models !== true) throw new Error('member did not get workspace.models');
    if ((await effective(hana)).workspace.models === true && originalDefaults.workspace.models !== true) throw new Error('non-member got workspace.models');
    await shots(s, SHOTS, 'group-permissions', { prepare: open });
    await open();
    await axe(s, 'group-permissions');
    await noSidewaysScroll(s, 'group-permissions');
  });

  await s.step('default permissions for everyone', async () => {
    const open = async () => {
      if (!(await page.$('[data-testid="aug-defaults-editor"]'))) await s.goto('/admin/groups?group=default');
      await page.waitForSelector('[data-testid="aug-defaults-editor"]', { visible: true });
    };
    await s.goto('/admin/groups', { waitFor: '[data-testid="aug-defaults-open"]' });
    await expectText(s, new RegExp(`${GROUP} lab`));
    await expectText(s, /1 member/);
    await shots(s, SHOTS, 'groups-list');
    await page.waitForSelector('[data-testid="aug-defaults-open"]', { visible: true });
    await axe(s, 'groups-list');
    await noSidewaysScroll(s, 'groups-list');
    await page.click('[data-testid="aug-defaults-open"]');
    await open();
    await expectText(s, /Admins can always do everything/);
    const before = await isOn('aug-defaults-editor', 'chat.delete');
    if (before !== originalDefaults.chat.delete) throw new Error('editor does not show the stored value');
    await page.click(toggleSel('aug-defaults-editor', 'chat.delete'));
    await press(s, '[data-testid="aug-save"]');
    await expectToast(s, /Default permissions saved/);
    const after = await call('GET', '/api/v1/users/default/permissions');
    if (after.chat.delete !== !before) throw new Error('chat.delete not saved');
    if ((await effective(hana)).chat.delete !== !before) throw new Error('a user without groups did not follow the default');
    // "All off" for a section, then the built-in defaults, then save
    const featuresAllOff = '[data-section="features"] .admin-users-groups-perm-head .ui-btn:last-of-type';
    await page.click(featuresAllOff);
    if (await isOn('aug-defaults-editor', 'features.notes')) throw new Error('all off left notes on');
    await page.click('[data-testid="aug-defaults-builtin"]');
    const builtin = await call('GET', '/api/v1/users/default/permissions/defaults');
    await waitFor(async () => (await isOn('aug-defaults-editor', 'features.notes')) === builtin.features.notes, { what: 'built-in values' });
    await shots(s, SHOTS, 'defaults', { prepare: open });
    await open();
    await axe(s, 'defaults');
    await noSidewaysScroll(s, 'defaults');
  });

  await s.step('delete the group', async () => {
    await s.goto(`/admin/groups?group=${groupId}`, { waitFor: '[data-testid="aug-group-title"]' });
    await page.click('#aug-group-tab-details');
    await page.click('[data-testid="aug-group-delete"]');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await expectText(s, new RegExp(`Delete ${GROUP} lab\\?`));
    await press(s, '[role="dialog"] .ui-btn--danger');
    await expectToast(s, new RegExp(`Deleted ${GROUP} lab`));
    await page.waitForSelector('[data-testid="aug-defaults-open"]', { visible: true });
    if ((await call('GET', '/api/v1/groups/')).some((x) => x.id === groupId)) throw new Error('group still exists');
    if ((await effective(gil)).workspace.models === true && originalDefaults.workspace.models !== true) throw new Error('ex-member kept workspace.models');
  });
} catch (err) {
  if (call && originalDefaults) await call('POST', '/api/v1/users/default/permissions', originalDefaults).catch(() => {});
  await finish(s, err);
}
await call('POST', '/api/v1/users/default/permissions', originalDefaults);
await finish(s);

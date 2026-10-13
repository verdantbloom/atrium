// Admin → Users: table, search, sort, paging, role filter, approve/reject, add, edit, delete, a user's chats.
import { ADMIN, apiToken, axe, finish, launch, noSidewaysScroll, shots, signIn, sleep, waitFor } from '../lib.mjs';
import {
  SHOTS,
  TAG,
  addUser,
  adminApi,
  dialog,
  dialogGone,
  expectNoText,
  expectRowSet,
  expectRows,
  expectText,
  expectToast,
  fill,
  press,
  rowAction,
  rowEmails,
  search,
  seedChat,
  usersByQuery,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-users', out: SHOTS });
const { page } = s;
const mail = (who) => `${who}-${TAG}@atrium.test`;
const people = {
  ada: { name: `Ada ${TAG}`, email: mail('ada') },
  bo: { name: `Bo ${TAG}`, email: mail('bo'), role: 'pending' },
  cy: { name: `Cy ${TAG}`, email: mail('cy'), role: 'pending' },
  dee: { name: `Dee ${TAG}`, email: mail('dee') },
};
const BULK = 32;
let call;

try {
  await s.step('seed accounts and a chat through the API', async () => {
    call = await adminApi(s.BASE);
    for (const p of Object.values(people)) p.id = (await addUser(call, p)).id;
    for (let i = 0; i < BULK; i++) {
      await addUser(call, { name: `Bulk ${TAG} ${String(i).padStart(2, '0')}`, email: `bulk-${TAG}-${String(i).padStart(2, '0')}@atrium.test` });
    }
    const token = await apiToken(s.BASE, { email: people.ada.email, password: 'pass-1234' });
    await seedChat(s.BASE, token, `Trip plan ${TAG}`, 'Where should we go in spring?', 'Somewhere with **blossoms**.');
  });

  await s.step('sign in as admin and open Admin → Users', async () => {
    await signIn(s);
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-users-table"]' });
    await expectText(s, /Users/);
    // newest first by default: the server's own first page
    const first = (await call('GET', '/api/v1/users/')).users.map((u) => u.email);
    await expectRows(s, first, 'default order');
    const all = await call('GET', '/api/v1/users/all');
    await expectText(s, new RegExp(`${all.total} accounts on this server`));
    await waitFor(() => page.$('[data-testid="aug-pending-notice"]'), { what: 'pending notice' });
    await shots(s, SHOTS, 'users-list');
    await page.waitForSelector('[data-testid="aug-users-table"]', { visible: true });
    await axe(s, 'users-list');
    await noSidewaysScroll(s, 'users-list');
  });

  await s.step('search by name and by email, and the no-match state', async () => {
    await search(s, `Ada ${TAG}`);
    await expectRows(s, [people.ada.email], 'search by name');
    await search(s, `dee-${TAG}@`);
    await expectRows(s, [people.dee.email], 'search by email');
    await search(s, `nobody-${TAG}`);
    await expectText(s, /No users match/);
    await shots(s, SHOTS, 'users-no-match', { prepare: () => search(s, `nobody-${TAG}`) });
    await page.waitForSelector('#aug-users-search', { visible: true });
  });

  await s.step('sort by the column headers (and the phone sort menu)', async () => {
    await search(s, TAG);
    await page.click('[data-testid="aug-sort-name"]');
    let want = (await usersByQuery(call, TAG, 'name', 'asc')).slice(0, 30).map((u) => u.email);
    await expectRows(s, want, 'name A to Z');
    const th = await page.$eval('[data-testid="aug-sort-name"]', (b) => b.closest('th').getAttribute('aria-sort'));
    if (th !== 'ascending') throw new Error(`aria-sort ${th}`);
    await page.click('[data-testid="aug-sort-name"]');
    want = (await usersByQuery(call, TAG, 'name', 'desc')).slice(0, 30).map((u) => u.email);
    await expectRows(s, want, 'name Z to A');
    // keyboard: the email header is a button
    await page.focus('[data-testid="aug-sort-email"]');
    await page.keyboard.press('Enter');
    want = (await usersByQuery(call, TAG, 'email', 'asc')).slice(0, 30).map((u) => u.email);
    await expectRows(s, want, 'email A to Z');
    // the select shown on phones drives the same sort
    await page.select('.admin-users-groups-sort-select select', 'role:asc');
    want = (await usersByQuery(call, TAG, 'role', 'asc')).slice(0, 30).map((u) => u.email);
    await expectRows(s, want, 'role A to Z');
  });

  await s.step('page through 32 matching accounts', async () => {
    await page.select('.admin-users-groups-sort-select select', 'email:asc');
    await search(s, `bulk-${TAG}`);
    await waitFor(async () => (await page.$eval('[data-testid="aug-range"]', (e) => e.textContent)) === `1–30 of ${BULK}`, { what: 'range page 1' });
    const first = await rowEmails(s);
    if (first.length !== 30 || first[0] !== `bulk-${TAG}-00@atrium.test`) throw new Error(`page 1: ${first.length} rows, first ${first[0]}`);
    await page.click('[data-testid="aug-next"]');
    await expectRows(s, [`bulk-${TAG}-30@atrium.test`, `bulk-${TAG}-31@atrium.test`], 'page 2');
    await expectText(s, /Page 2 of 2/);
    await page.click('[data-testid="aug-prev"]');
    await waitFor(async () => (await rowEmails(s)).length === 30, { what: 'back on page 1' });
  });

  // shots() reloads the page (phone emulation): every screen below has an idempotent `open` used for both sizes and after.
  const pendingView = async (n) => {
    if (!(await page.$('[data-testid="aug-users-table"]'))) await page.waitForSelector('[data-testid="aug-users-table"]', { visible: true });
    if ((await page.$eval('[data-testid="aug-filter-pending"]', (b) => b.getAttribute('aria-pressed'))) !== 'true') {
      await search(s, TAG);
      await page.click('[data-testid="aug-filter-pending"]');
    }
    await waitFor(async () => (await rowEmails(s)).length === n, { what: `${n} pending rows` });
  };

  await s.step('filter by role: pending accounts only', async () => {
    await search(s, TAG);
    await page.click('[data-testid="aug-show-pending"]');
    await expectRows(s, [people.bo.email, people.cy.email], 'pending only (email A to Z)');
    const pressed = await page.$eval('[data-testid="aug-filter-pending"]', (b) => b.getAttribute('aria-pressed'));
    if (pressed !== 'true') throw new Error('pending chip not pressed');
    await shots(s, SHOTS, 'users-pending', { prepare: () => pendingView(2) });
    await pendingView(2);
    await expectRowSet(s, [people.cy.email, people.bo.email], 'pending only again');
    await axe(s, 'users-pending');
  });

  await s.step('approve a pending account', async () => {
    await page.click(`[data-testid="aug-user-row"][data-email="${people.bo.email}"] [data-testid="aug-approve"]`);
    await expectToast(s, new RegExp(`${people.bo.name} can sign in now`));
    await expectRows(s, [people.cy.email], 'one left pending');
    const u = (await call('GET', `/api/v1/users/?query=${encodeURIComponent(people.bo.email)}`)).users[0];
    if (u.role !== 'user') throw new Error(`role is ${u.role}`);
  });

  await s.step('reject a pending account', async () => {
    const open = async () => {
      if (await page.$('[role="dialog"]')) return;
      await pendingView(1);
      await rowAction(s, people.cy.email, 'aug-action-reject');
      await page.waitForSelector('[role="dialog"]', { visible: true });
      await sleep(250);
    };
    await open();
    await expectText(s, new RegExp(`Reject ${people.cy.name}\\?`));
    await shots(s, SHOTS, 'users-reject', { prepare: open });
    await open();
    await axe(s, 'users-reject');
    await press(s, '[role="dialog"] .ui-btn--danger');
    await expectToast(s, new RegExp(`Rejected ${people.cy.name}`));
    await waitFor(async () => (await call('GET', `/api/v1/users/?query=${encodeURIComponent(people.cy.email)}`)).total === 0, { what: 'cy removed' });
    await expectText(s, /No users match/);
  });

  await s.step('add a user: validation, then a working account', async () => {
    const open = async () => {
      if (await page.$('[data-testid="aug-add-dialog"]')) return;
      await page.waitForSelector('[data-testid="aug-add-user"]', { visible: true });
      await page.click('[data-testid="aug-add-user"]');
      await dialog(s, 'aug-add-dialog');
      await page.click('[data-testid="aug-add-submit"]');
      await expectText(s, /Enter a name\./);
      await expectText(s, /Enter an email address\./);
      await expectText(s, /Enter a password\./);
      await page.type('#aug-add-name', `Eve ${TAG}`);
      await page.type('#aug-add-email', 'not-an-email');
      await page.type('#aug-add-password', 'eve-pass-1');
      await page.click('[data-testid="aug-add-submit"]');
      await expectText(s, /doesn't look like an email address/);
    };
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-users-table"]' });
    await open();
    await shots(s, SHOTS, 'users-add', { prepare: open });
    await open();
    await axe(s, 'users-add');
    await fill(s, '#aug-add-email', mail('eve'));
    await page.keyboard.press('Enter');
    await dialogGone(s, 'aug-add-dialog');
    await expectToast(s, new RegExp(`Added Eve ${TAG}`));
    await search(s, mail('eve'));
    await expectRows(s, [mail('eve')], 'new user listed');
    await apiToken(s.BASE, { email: mail('eve'), password: 'eve-pass-1' });
  });

  await s.step('adding an email that is taken shows the server message', async () => {
    s.expectHttp(400, /^\/api\/v1\/auths\/add$/, 'POST');
    await page.click('[data-testid="aug-add-user"]');
    await dialog(s, 'aug-add-dialog');
    await page.type('#aug-add-name', 'Copy');
    await page.type('#aug-add-email', people.ada.email);
    await page.type('#aug-add-password', 'whatever-1');
    await page.click('[data-testid="aug-add-submit"]');
    await page.waitForSelector('[data-testid="aug-add-dialog"] [role="alert"]', { visible: true });
    await expectText(s, /already registered/i);
    await page.keyboard.press('Escape');
    await dialogGone(s, 'aug-add-dialog');
  });

  await s.step('edit a user: name, email, role and password', async () => {
    const open = async () => {
      if (await page.$('[data-testid="aug-edit-dialog"]')) return;
      await search(s, people.dee.email);
      await expectRows(s, [people.dee.email]);
      await rowAction(s, people.dee.email, 'aug-action-edit');
      await dialog(s, 'aug-edit-dialog');
    };
    await open();
    if ((await page.$eval('#aug-edit-name', (e) => e.value)) !== people.dee.name) throw new Error('name not prefilled');
    await shots(s, SHOTS, 'users-edit', { prepare: open });
    await open();
    await axe(s, 'users-edit');
    await fill(s, '#aug-edit-name', `Deirdre ${TAG}`);
    await fill(s, '#aug-edit-email', mail('deirdre'));
    await page.select('[data-testid="aug-edit-dialog"] select', 'admin');
    await page.type('#aug-edit-password', 'new-pass-99');
    await page.click('[data-testid="aug-edit-submit"]');
    await dialogGone(s, 'aug-edit-dialog');
    await expectToast(s, new RegExp(`Saved Deirdre ${TAG}`));
    const u = (await call('GET', `/api/v1/users/?query=${encodeURIComponent(mail('deirdre'))}`)).users[0];
    if (!u || u.name !== `Deirdre ${TAG}` || u.role !== 'admin') throw new Error(`after edit: ${JSON.stringify(u)}`);
    await apiToken(s.BASE, { email: mail('deirdre'), password: 'new-pass-99' });
    // back to a plain user (so later suites see one admin)
    await call('POST', `/api/v1/users/${u.id}/update`, { role: 'user' });
  });

  await s.step('your own role cannot be changed, and you cannot delete yourself', async () => {
    await search(s, ADMIN.email);
    await expectRows(s, [ADMIN.email]);
    await rowAction(s, ADMIN.email, 'aug-action-edit');
    await dialog(s, 'aug-edit-dialog');
    const disabled = await page.$eval('[data-testid="aug-edit-dialog"] select', (e) => e.disabled);
    if (!disabled) throw new Error('own role select is enabled');
    await expectText(s, /You can't change your own role/);
    await page.keyboard.press('Escape');
    await dialogGone(s, 'aug-edit-dialog');
    await page.click(`[data-testid="aug-user-row"][data-email="${ADMIN.email}"] [data-testid="aug-user-menu"]`);
    await page.waitForSelector('[data-testid="aug-action-edit"]', { visible: true });
    if (await page.$('[data-testid="aug-action-delete"]')) throw new Error('delete offered for yourself');
    await page.keyboard.press('Escape');
  });

  await s.step("read a user's chats", async () => {
    const openList = async () => {
      if (await page.$('[data-testid="aug-chats-dialog"]')) return;
      await search(s, people.ada.email);
      await expectRows(s, [people.ada.email]);
      await rowAction(s, people.ada.email, 'aug-action-chats');
      await dialog(s, 'aug-chats-dialog');
      await waitFor(() => page.$('[data-testid="aug-chat-row"]'), { what: 'chat row' });
    };
    const openChat = async () => {
      if (await page.$('[data-testid="aug-transcript"]')) return;
      await openList();
      await page.click('[data-testid="aug-chat-row"]');
      await page.waitForSelector('[data-testid="aug-transcript"]', { visible: true });
      await sleep(200);
    };
    await openList();
    await expectText(s, new RegExp(`Chats of ${people.ada.name}`));
    await expectText(s, new RegExp(`Trip plan ${TAG}`));
    await shots(s, SHOTS, 'users-chats', { prepare: openList });
    await openList();
    await axe(s, 'users-chats');
    await openChat();
    await expectText(s, /Where should we go in spring\?/);
    await expectText(s, /blossoms/);
    await shots(s, SHOTS, 'users-chat-transcript', { prepare: openChat });
    await openChat();
    await axe(s, 'users-chat-transcript');
    await page.click('[data-testid="aug-chat-back"]');
    await page.waitForSelector('[data-testid="aug-chat-row"]', { visible: true });
    await fill(s, '#aug-chats-search', 'nothing-like-this');
    await expectText(s, /No chats match/);
    await page.keyboard.press('Escape');
    await dialogGone(s, 'aug-chats-dialog');
  });

  await s.step('delete a user', async () => {
    await search(s, mail('eve'));
    await expectRows(s, [mail('eve')]);
    await rowAction(s, mail('eve'), 'aug-action-delete');
    await page.waitForSelector('[role="dialog"]', { visible: true });
    await expectText(s, new RegExp(`Delete Eve ${TAG}\\?`));
    await press(s, '[role="dialog"] .ui-btn--danger');
    await expectToast(s, new RegExp(`Deleted Eve ${TAG}`));
    await expectText(s, /No users match/);
    if ((await call('GET', `/api/v1/users/?query=${encodeURIComponent(mail('eve'))}`)).total !== 0) throw new Error('eve still exists');
  });

  await s.step('a sign-up while the page is open shows up when the tab is visible again', async () => {
    await search(s, TAG);
    await page.click('[data-testid="aug-filter-pending"]');
    await expectText(s, /Nobody is waiting|No users match/);
    await addUser(call, { name: `Fay ${TAG}`, email: mail('fay'), role: 'pending' });
    await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
    await expectRows(s, [mail('fay')], 'new pending row');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);

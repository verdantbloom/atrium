// Admin › Users on Atrium API v1: the table (paging, counts, search, filters, sort), add, edit, approve, password
// reset, deactivate / reactivate, self rules, delete with and without hand-over, a user's chats, live updates.
//
//   node e2e/admin-users-groups/1-users.mjs http://127.0.0.1:22460
import { ADMIN, apiToken, axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, sleep, waitFor } from '../lib.mjs';
import { SHOTS, choose, click, confirm, count, expectText, expectToast, fill, gone } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-users', out: SHOTS });
const { page } = s;
if (process.env.DBG) page.on('request', (r) => { if (r.url().includes('/api/v1/users/')) console.error('REQ', r.method(), r.url().slice(-50), r.postData() || ''); });
const row = (email) => `[data-testid="aug-user-row"][data-email="${email}"]`;
const rowEmails = () => page.$$eval('[data-testid="aug-user-row"]', (rs) => rs.map((r) => r.dataset.email));

/** Open the actions menu of a row and pick an action. */
async function action(email, testId) {
  await click(s, `${row(email)} [data-testid="aug-user-menu"]`);
  await click(s, `[data-testid="${testId}"]`);
}

try {
  const seed = await seeder(s.BASE);
  await seed.shareModels(['mock']);
  // people may write prompts (USER-13, USER-14 hand prompts over)
  await seed.call('PATCH', '/api/v1/permissions/defaults', { permissions: { 'workspace.prompts': true } });
  // 34 more accounts (35 with the admin): two pages of 30.
  const people = [];
  for (let i = 0; i < 31; i++) people.push(await seed.user({ name: `Person ${String(i).padStart(2, '0')}` }));
  const dan = await seed.user({ name: 'Dan Smith' });
  const danPending = await seed.user({ name: 'Dana Waiting', role: 'pending' });
  const heir = await seed.user({ name: 'Hana Heir' });
  const all = 35;

  await signIn(s);

  await s.step('USER-1 the table: 30 per page, the role counts, paging', async () => {
    await s.goto('/admin/users', { waitFor: '[data-testid="aug-user-row"]' });
    await waitFor(async () => (await count(s, '[data-testid="aug-user-row"]')) === 30, { what: '30 rows' });
    await expectText(s, new RegExp(`1–30 of ${all}`));
    await expectText(s, new RegExp(`${all} accounts on this server`));
    const chips = await page.$eval('[data-testid="aug-filter-all"]', (b) => b.textContent);
    if (!chips.includes(String(all))) throw new Error(`All chip: ${chips}`);
    await click(s, '[data-testid="aug-next"]');
    await waitFor(async () => (await count(s, '[data-testid="aug-user-row"]')) === all - 30, { what: 'page 2' });
    await expectText(s, new RegExp(`31–${all} of ${all}`));
    await click(s, '[data-testid="aug-prev"]');
    await waitFor(async () => (await count(s, '[data-testid="aug-user-row"]')) === 30, { what: 'page 1 again' });
  });

  await s.step('USER-2 search by name or email, then filter by role', async () => {
    await fill(s, 'aug-users-search', 'dan');
    await waitFor(async () => (await rowEmails()).length === 2, { what: 'two Dan rows' });
    const emails = await rowEmails();
    if (!emails.includes(dan.email) || !emails.includes(danPending.email)) throw new Error(`search: ${emails}`);
    await click(s, '[data-testid="aug-filter-pending"]');
    await waitFor(async () => JSON.stringify(await rowEmails()) === JSON.stringify([danPending.email]), { what: 'only the pending Dana' });
    await click(s, '[data-testid="aug-filter-all"]');
    await fill(s, 'aug-users-search', '');
    await waitFor(async () => (await count(s, '[data-testid="aug-user-row"]')) === 30, { what: 'everyone again' });
  });

  await s.step('USER-3 sorting by name follows the server order', async () => {
    await click(s, '[data-testid="aug-sort-name"]');
    const expected = (await seed.call('GET', '/api/v1/users?sort=name&limit=30')).items.map((u) => u.email);
    await waitFor(async () => JSON.stringify(await rowEmails()) === JSON.stringify(expected), { what: 'name order' });
    const aria = await page.$eval('[data-testid="aug-sort-name"]', (b) => b.closest('th').getAttribute('aria-sort'));
    if (aria !== 'ascending') throw new Error(`aria-sort ${aria}`);
    await click(s, '[data-testid="aug-sort-createdAt"]');
  });

  await shots(s, SHOTS, 'admin-users-groups-users');
  await axe(s, 'users table');
  await noSidewaysScroll(s, 'users table');

  const newEmail = `nora.new.${Date.now()}@atrium.test`;
  await s.step('USER-5 add a user; they can sign in with the starting password', async () => {
    // The screenshots reload the page (phone viewport), so they come first.
    await click(s, '[data-testid="aug-add-user"]');
    await page.waitForSelector('[data-testid="aug-add-dialog"]', { visible: true });
    await shots(s, SHOTS, 'admin-users-groups-add-user', {
      prepare: async () => {
        if (!(await page.$('[data-testid="aug-add-dialog"]'))) await click(s, '[data-testid="aug-add-user"]');
        await page.waitForSelector('[data-testid="aug-add-dialog"]', { visible: true });
      },
    });
    await sleep(800);
    await axe(s, 'add user dialog');
    if (!(await page.$('[data-testid="aug-add-dialog"]'))) await click(s, '[data-testid="aug-add-user"]');
    await fill(s, 'aug-add-name', 'Nora New');
    await fill(s, 'aug-add-email', newEmail);
    await fill(s, 'aug-add-password', 'nora-start-pw');
    await click(s, '[data-testid="aug-add-submit"]');
    await gone(s, '[data-testid="aug-add-dialog"]');
    await expectToast(s, /Nora New/);
    await page.waitForSelector(row(newEmail));
    const u = (await seed.call('GET', `/api/v1/users?q=${encodeURIComponent(newEmail)}`)).items[0];
    if (u.source !== 'local' || !u.active || u.role !== 'user') throw new Error(`created as ${JSON.stringify(u)}`);
    await apiToken(s.BASE, { email: newEmail, password: 'nora-start-pw' });
  });

  await s.step('USER-6 an email that differs only in letter case is refused', async () => {
    s.expectHttp(409, /^\/api\/v1\/users$/, 'POST');
    await click(s, '[data-testid="aug-add-user"]');
    await fill(s, 'aug-add-name', 'Nora Twin');
    await fill(s, 'aug-add-email', newEmail.toUpperCase());
    await fill(s, 'aug-add-password', 'another-pw-123');
    await click(s, '[data-testid="aug-add-submit"]');
    await waitFor(() => page.$eval('[data-testid="aug-add-dialog"]', (d) => /already uses this email/.test(d.innerText)), { what: 'email taken' });
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="aug-add-dialog"]');
  });

  await s.step('USER-20 a new pending account shows up live: "N people are waiting"', async () => {
    await page.waitForSelector('[data-testid="aug-pending-notice"]');
    await expectText(s, /1 person is waiting/);
    await seed.user({ name: 'Walter Waiting', role: 'pending' });
    await expectText(s, /2 people are waiting/, 10000);
    await s.frame((f) => f.event === 'user.created' && f.topic === 'admin');
  });

  await s.step('USER-7 approve a pending account: it can use Atrium', async () => {
    const tok = await apiToken(s.BASE, danPending);
    const before = await fetch(`${s.BASE}/api/v1/chats`, { headers: { Authorization: `Bearer ${tok}` } });
    if (before.status !== 403) throw new Error(`pending GET /chats: ${before.status}`);
    await click(s, '[data-testid="aug-show-pending"]');
    await page.waitForSelector(row(danPending.email));
    await action(danPending.email, 'aug-action-approve');
    await expectToast(s, /can sign in now/);
    await waitFor(async () => (await fetch(`${s.BASE}/api/v1/chats`, { headers: { Authorization: `Bearer ${tok}` } })).status === 200, { what: 'approved' });
    await gone(s, row(danPending.email));
    await click(s, '[data-testid="aug-filter-all"]');
  });

  await s.step('edit: rename and make an admin, then a user again', async () => {
    await fill(s, 'aug-users-search', dan.email);
    await page.waitForSelector(row(dan.email));
    await action(dan.email, 'aug-action-edit');
    await page.waitForSelector('[data-testid="aug-edit-dialog"]', { visible: true });
    await fill(s, 'aug-edit-name', 'Daniel Smith');
    await choose(s, 'aug-edit-role', 'admin');
    await click(s, '[data-testid="aug-edit-submit"]');
    await gone(s, '[data-testid="aug-edit-dialog"]');
    await waitFor(() => page.$eval(row(dan.email), (r) => /Daniel Smith/.test(r.innerText) && /Admin/.test(r.innerText)), { what: 'renamed admin' });
    await action(dan.email, 'aug-action-edit');
    await choose(s, 'aug-edit-role', 'user');
    await click(s, '[data-testid="aug-edit-submit"]');
    await gone(s, '[data-testid="aug-edit-dialog"]');
    await waitFor(() => page.$eval(row(dan.email), (r) => !/Admin/.test(r.innerText)), { what: 'user again' });
  });

  await s.step('USER-11 a new password ends their sessions and works for sign-in', async () => {
    const oldTok = await apiToken(s.BASE, dan);
    await action(dan.email, 'aug-action-edit');
    await fill(s, 'aug-edit-password', 'dan-new-password');
    await click(s, '[data-testid="aug-edit-submit"]');
    await gone(s, '[data-testid="aug-edit-dialog"]');
    await waitFor(async () => (await fetch(`${s.BASE}/api/v1/me`, { headers: { Authorization: `Bearer ${oldTok}` } })).status === 401, { what: 'old session ended' });
    await apiToken(s.BASE, { email: dan.email, password: 'dan-new-password' });
    dan.password = 'dan-new-password';
  });

  await s.step('USER-10 deactivate: they cannot sign in; reactivate: they can', async () => {
    await action(dan.email, 'aug-action-deactivate');
    await confirm(s);
    await waitFor(() => page.$eval(row(dan.email), (r) => /Deactivated/.test(r.innerText)), { what: 'deactivated tag' });
    const r = await fetch(`${s.BASE}/api/v1/auth/sign-in`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: dan.email, password: dan.password, tokenDelivery: 'body' }),
    });
    const body = await r.json();
    if (r.status !== 403 || body.code !== 'account_deactivated') throw new Error(`deactivated sign-in: ${r.status} ${body.code}`);
    await action(dan.email, 'aug-action-reactivate');
    await expectToast(s, /can sign in again/);
    await waitFor(() => page.$eval(row(dan.email), (r) => !/Deactivated/.test(r.innerText)), { what: 'active again' });
    await apiToken(s.BASE, dan);
  });

  await s.step('USER-8 your own role, active state and account are not yours to change', async () => {
    await fill(s, 'aug-users-search', 'admin@atrium');
    await page.waitForSelector(row(ADMIN.email));
    await click(s, `${row(ADMIN.email)} [data-testid="aug-user-menu"]`);
    for (const id of ['aug-action-deactivate', 'aug-action-delete']) {
      const disabled = await page.$eval(`[data-testid="${id}"]`, (b) => b.disabled || b.getAttribute('aria-disabled') === 'true');
      if (!disabled) throw new Error(`${id} is enabled for yourself`);
    }
    await click(s, '[data-testid="aug-action-edit"]');
    const roleDisabled = await page.$eval('#aug-edit-role', (e) => e.disabled);
    if (!roleDisabled) throw new Error('own role is editable');
    await page.waitForSelector('[data-testid="aug-identities"]');
    await expectText(s, /Sign-in identities/);
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="aug-edit-dialog"]');
    await fill(s, 'aug-users-search', '');
  });

  await s.step("a user's chats: the list and one transcript", async () => {
    const chat = await seed.chat({ title: 'Quarterly plan', message: 'Summarise the plan' }, people[0]);
    await fill(s, 'aug-users-search', people[0].email);
    await page.waitForSelector(row(people[0].email));
    await action(people[0].email, 'aug-action-chats');
    await page.waitForSelector('[data-testid="aug-chats-dialog"]', { visible: true });
    await click(s, '[data-testid="aug-chat-row"]');
    await page.waitForSelector('[data-testid="aug-transcript"]');
    await waitFor(() => page.$eval('[data-testid="aug-transcript"]', (t) => /Summarise the plan/.test(t.innerText)), { what: 'transcript' });
    await sleep(800); // the dialog's fade-in
    await axe(s, 'user chats');
    await page.screenshot({ path: `${SHOTS}/admin-users-groups-user-chats-1440.png` });
    await page.keyboard.press('Escape');
    await gone(s, '[data-testid="aug-chats-dialog"]');
    if (!chat.id) throw new Error('no chat');
  });

  await s.step('USER-14 delete and hand over: prompts go to the heir, chats are gone', async () => {
    const leaver = people[1];
    const prompt = await seed.prompt({ name: 'Weekly report' }, leaver);
    const chat = await seed.chat({ title: 'Leaver chat' }, leaver);
    await fill(s, 'aug-users-search', leaver.email);
    await page.waitForSelector(row(leaver.email));
    await action(leaver.email, 'aug-action-delete');
    await page.waitForSelector('[data-testid="aug-delete-dialog"]', { visible: true });
    await fill(s, 'aug-transfer-search', 'Hana');
    await click(s, `[data-testid="aug-pick"][data-email="${heir.email}"]`);
    await page.waitForSelector('[data-testid="aug-picked"]');
    await page.screenshot({ path: `${SHOTS}/admin-users-groups-delete-1440.png` });
    await click(s, '[data-testid="aug-delete-submit"]');
    await gone(s, '[data-testid="aug-delete-dialog"]');
    await gone(s, row(leaver.email));
    const p = await seed.call('GET', `/api/v1/prompts/${prompt.id}`);
    if (p.owner?.id !== heir.id) throw new Error(`prompt owner ${JSON.stringify(p.owner)}`);
    const gone404 = await seed.call('GET', `/api/v1/chats/${chat.id}`).then(() => false, (e) => e.status === 404);
    if (!gone404) throw new Error('the chat is still there');
  });

  await s.step('USER-13 delete without hand-over: their prompts are gone', async () => {
    const leaver = people[2];
    const prompt = await seed.prompt({ name: 'Gone prompt' }, leaver);
    await fill(s, 'aug-users-search', leaver.email);
    await page.waitForSelector(row(leaver.email));
    await action(leaver.email, 'aug-action-delete');
    await click(s, '[data-testid="aug-delete-submit"]');
    await gone(s, '[data-testid="aug-delete-dialog"]');
    await gone(s, row(leaver.email));
    const gone404 = await seed.call('GET', `/api/v1/prompts/${prompt.id}`).then(() => false, (e) => e.status === 404);
    if (!gone404) throw new Error('the prompt is still there');
  });

  await s.step('a user deleted elsewhere leaves the table live (user.deleted)', async () => {
    await fill(s, 'aug-users-search', 'Person 1');
    const victim = people[10];
    await page.waitForSelector(row(victim.email));
    await seed.call('DELETE', `/api/v1/users/${victim.id}`);
    await gone(s, row(victim.email), 10000);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

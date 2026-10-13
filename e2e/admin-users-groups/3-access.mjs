// Someone without admin rights gets a clear refusal on the admin pages and sees no admin entries.
import { axe, finish, launch, shots, signIn } from '../lib.mjs';
import { SHOTS, TAG, addUser, adminApi, expectText } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-access', out: SHOTS });
const { page } = s;
const ivy = { name: `Ivy ${TAG}`, email: `ivy-a${TAG}@atrium.test`, password: 'pass-1234' };

try {
  await s.step('seed a regular user', async () => {
    const call = await adminApi(s.BASE);
    await addUser(call, ivy);
  });

  await s.step('sign in as the regular user', async () => {
    await signIn(s, ivy);
  });

  await s.step('Admin → Users refuses, without calling admin endpoints', async () => {
    const adminCalls = [];
    page.on('request', (r) => {
      const p = new URL(r.url()).pathname;
      if (/^\/api\/v1\/(users\/(all)?$|groups\/|auths\/add)/.test(p) || p === '/api/v1/users/') adminCalls.push(p);
    });
    await s.goto('/admin/users', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Admins only/);
    await expectText(s, /You need an administrator account/);
    await s.goto('/admin/groups?group=default', { waitFor: '[data-testid="sidebar"]' });
    await expectText(s, /Admins only/);
    if (adminCalls.length) throw new Error(`admin endpoints called: ${adminCalls.join(', ')}`);
    if (await page.$('[data-testid="aug-users"], [data-testid="aug-groups"], [data-testid="aug-defaults"]')) throw new Error('admin page rendered');
    await shots(s, SHOTS, 'not-admin');
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    await axe(s, 'not-admin');
  });

  await s.step('no admin entries in the sidebar or the command palette', async () => {
    await s.goto('/', { waitFor: '[data-testid="sidebar"]' });
    if (await page.$('[data-testid="nav-admin-users"]')) throw new Error('admin entry in the sidebar');
    await page.keyboard.down('Control');
    await page.keyboard.press('/');
    await page.keyboard.up('Control');
    await page.waitForSelector('[role="dialog"] input', { visible: true });
    await page.type('[role="dialog"] input', 'permissions');
    const text = await page.$eval('[role="dialog"]', (d) => d.innerText);
    if (/Edit default permissions|Review pending users/.test(text)) throw new Error('admin commands offered to a user');
    await page.keyboard.press('Escape');
  });
} catch (err) {
  await finish(s, err);
}
await finish(s);

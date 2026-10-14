// Admin › Users, Groups and Provisioning are for admins: a user sees "Admins only" and no admin entries, and the
// server refuses the admin API to them (USER-4, GROUP-16).
//
//   node e2e/admin-users-groups/4-access.mjs http://127.0.0.1:22460
import { finish, launch, seeder, signIn } from '../lib.mjs';
import { SHOTS, expectText } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-ug-access', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  const user = await seed.user({ name: 'Una User' });

  await s.step('USER-4 / GROUP-16 the admin API refuses a user', async () => {
    for (const [method, p] of [
      ['GET', '/api/v1/users'],
      ['GET', '/api/v1/groups'],
      ['GET', '/api/v1/permissions/defaults'],
      ['GET', '/api/v1/admin/scim-tokens'],
      ['GET', '/api/v1/admin/settings/scim'],
    ]) {
      const status = await seed.call(method, p, undefined, user).then(() => 200, (e) => e.status);
      if (status !== 403) throw new Error(`${method} ${p}: ${status}`);
    }
  });

  await signIn(s, user);

  await s.step('a user gets "Admins only" on every admin page and no admin entries', async () => {
    for (const p of ['/admin/users', '/admin/groups', '/admin/provisioning']) {
      await s.goto(p, { waitFor: '[data-testid="sidebar"]' });
      await expectText(s, /Admins only/);
      if (await page.$('[data-testid="aug-users"], [data-testid="aug-groups"], [data-testid="aug-scim"]')) throw new Error(`${p} rendered for a user`);
    }
    const adminLinks = await page.$$eval('a[href^="/admin"]', (as) => as.length);
    if (adminLinks) throw new Error(`${adminLinks} admin links for a user`);
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

// Server settings are for admins (ADMIN-1, ADMIN-14, PLAT-16): a user sees "Admins only" and the API refuses them.
//
//   node e2e/admin-settings/6-access.mjs http://127.0.0.1:22460
import { finish, launch, seeder, signIn } from '../lib.mjs';
import { SHOTS, expectText } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-settings-access', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  const user = await seed.user({ name: 'Una User' });

  await s.step('ADMIN-1 every section at once, each with its version and locks, for admins only', async () => {
    const all = await seed.call('GET', '/api/v1/admin/settings');
    for (const k of ['general', 'interface']) {
      const sec = all.sections[k];
      if (!sec || !('version' in sec) || !('updatedAt' in sec) || !('updatedBy' in sec) || !Array.isArray(sec.lockedFields)) throw new Error(`${k}: ${JSON.stringify(sec)}`);
    }
    for (const p of ['/api/v1/admin/settings', '/api/v1/admin/settings/general', '/api/v1/banners?scope=all', '/api/v1/admin/audit-log', '/api/v1/admin/webhooks']) {
      const status = await seed.call('GET', p, undefined, user).then(() => 200, (e) => e.status);
      if (status !== 403) throw new Error(`${p}: ${status}`);
    }
  });

  await signIn(s, user);

  await s.step('a user gets "Admins only" on the settings page', async () => {
    for (const p of ['/admin/settings', '/admin/settings?section=webhooks', '/admin/settings?section=audit']) {
      await s.goto(p, { waitFor: '[data-testid="sidebar"]' });
      await expectText(s, /Admins only/);
      if (await page.$('[data-testid="admin-settings"]')) throw new Error(`${p} rendered for a user`);
    }
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

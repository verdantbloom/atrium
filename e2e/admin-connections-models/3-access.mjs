// Connections and models are for admins (CONN-2, MODEL-7); a user's model picker offers exactly the models an
// admin let them use.
//
//   node e2e/admin-connections-models/3-access.mjs http://127.0.0.1:22460
import { finish, launch, seeder, signIn, waitFor } from '../lib.mjs';
import { SHOTS, click, expectText } from '../admin-users-groups/helpers.js';

const s = await launch(process.argv[2], { tag: 'admin-cm-access', out: SHOTS });
const { page } = s;

try {
  const seed = await seeder(s.BASE);
  const user = await seed.user({ name: 'Una User' });
  // the admin lets everyone use one model, nothing else
  await seed.call('PATCH', '/api/v1/models/mock-reasoner', { access: { everyone: 'read', grants: [] } });

  await s.step('CONN-2 / MODEL-7 the admin API refuses a user', async () => {
    const tries = [
      ['GET', '/api/v1/connections'],
      ['POST', '/api/v1/connections/check', { kind: 'openai', baseUrl: 'https://example.com/v1', auth: { type: 'none' } }],
      ['PATCH', '/api/v1/models/mock-reasoner', { name: 'Mine' }],
      ['GET', '/api/v1/admin/settings/models'],
      ['PUT', '/api/v1/models/order', { modelIds: [] }],
    ];
    for (const [method, p, body] of tries) {
      const status = await seed.call(method, p, body, user).then(() => 200, (e) => e.status);
      if (status !== 403) throw new Error(`${method} ${p}: ${status}`);
    }
  });

  await signIn(s, user);

  await s.step('a user gets "Admins only" on the connections and models pages', async () => {
    for (const p of ['/admin/connections', '/admin/models']) {
      await s.goto(p, { waitFor: '[data-testid="sidebar"]' });
      await expectText(s, /Admins only/);
      if (await page.$('[data-testid="admin-connections-models-connections-page"], [data-testid="admin-connections-models-models-page"]')) {
        throw new Error(`${p} rendered for a user`);
      }
    }
  });

  await s.step("the user's model picker offers exactly the model the admin shared", async () => {
    await s.goto('/', { waitFor: '[data-testid="model-picker"]' });
    await click(s, '[data-testid="model-picker"]');
    const names = await waitFor(
      async () => {
        const items = await page.$$eval('[role="menuitem"], [role="menuitemradio"], [role="option"]', (els) => els.map((e) => e.innerText.trim()));
        return items.length ? items : null;
      },
      { what: 'picker items' },
    );
    if (!names.some((n) => n.startsWith('mock-reasoner')) || names.some((n) => /^mock(-tools)?(\s|$)/.test(n))) throw new Error(`picker: ${JSON.stringify(names)}`);
    await page.keyboard.press('Escape');
  });
} catch (e) {
  await finish(s, e);
}
await finish(s);

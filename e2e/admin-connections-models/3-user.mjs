// A regular user: the admin pages say they are for admins only (and the API refuses), and a model an admin shares
// with everyone appears in the user's model picker.
import { launch, signIn, shots, axe, apiToken, api, finish, waitFor } from '../lib.mjs';
import { SHOTS, expectText, ensureUser, ULA, pickerIds, apiModelIds } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'admin-connections-user', out: SHOTS });
const { page } = s;

let err;
let token;
try {
  token = await apiToken(base);
  await ensureUser(base, token, ULA);
  const ulaToken = await apiToken(base, ULA);
  for (const p of ['/openai/config', '/ollama/config', '/api/v1/configs/models', '/api/v1/evaluations/config']) {
    const r = await fetch(base + p, { headers: { Authorization: `Bearer ${ulaToken}` } });
    if (r.status !== 401) throw new Error(`${p} answered ${r.status} to a user`);
  }

  await s.step('sign in as a regular user', () => signIn(s, ULA));

  await s.step('the admin pages are for admins only', async () => {
    for (const p of ['/admin/connections', '/admin/models']) {
      await s.goto(p);
      await expectText(s, /Admins only/);
      if (await page.$('[data-testid="admin-connections-models-connections-page"], [data-testid="admin-connections-models-models-page"]')) throw new Error(`${p} rendered for a user`);
    }
    await shots(s, SHOTS, 'user-forbidden');
    await axe(s, 'user-forbidden');
  });

  await s.step('a model shared with everyone shows up in the picker', async () => {
    await s.goto('/', { waitFor: '[data-testid="model-picker"]' });
    if ((await apiModelIds(base, ulaToken)).includes('mock')) throw new Error('mock already shared');
    await api(base, token, 'POST', '/api/v1/models/model/access/update', { id: 'mock', access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }] });
    // the user's app reads the list again on reload
    await s.goto('/', { waitFor: '[data-testid="model-picker"]' });
    await waitFor(async () => (await pickerIds(s)).includes('mock'), { what: 'mock in the picker', timeout: 10000 });
  });
} catch (e) {
  err = e;
} finally {
  if (token) await api(base, token, 'POST', '/api/v1/models/model/delete', { id: 'mock' }).catch(() => {});
}
await finish(s, err);

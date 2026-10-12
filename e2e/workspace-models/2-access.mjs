// Workspace › Models as a regular user: only shared models are listed; read-only models can't be changed; a write
// grant allows editing; without the workspace permission there is no "New model"; with it the user builds their
// own model, but may not share it with everyone.
import { launch, signIn, signOut, shots, axe, noSidewaysScroll, apiToken, api, finish, waitFor, pathOf, waitPath } from '../lib.mjs';
import { SHOTS, expectText, expectNoText, expectToast, fill, choose, rowSel, rowIds, openList, ensureUser, UMA, byLabel } from './helpers.js';

const base = process.argv[2];
const s = await launch(base, { tag: 'workspace-models-access', out: SHOTS });
const { page } = s;
const save = () => page.$eval('[data-testid="workspace-models-save"]', (b) => b.click());

/** Set `workspace.models` for every user (default permissions take the whole tree). */
async function allowModels(token, on) {
  const cur = await api(base, token, 'GET', '/api/v1/users/default/permissions');
  cur.workspace = { ...cur.workspace, models: on };
  await api(base, token, 'POST', '/api/v1/users/default/permissions', cur);
}

const SEEDED = ['wm-team-helper', 'wm-edit-me', 'wm-secret'];
let err;
try {
  const token = await apiToken(base);
  const uma = await ensureUser(base, token, UMA);
  await allowModels(token, false);
  const make = (id, name, grants, extra = {}) =>
    api(base, token, 'POST', '/api/v1/models/create', {
      id,
      name,
      base_model_id: 'mock',
      meta: { description: `${name} for the team`, tags: ['team'], ...extra },
      params: { system: `Secret instructions of ${name}`, temperature: 0.2 },
      access_grants: grants,
    });
  await make('wm-team-helper', 'Team helper', [{ principal_type: 'user', principal_id: '*', permission: 'read' }]);
  await make('wm-edit-me', 'Edit me', [
    { principal_type: 'user', principal_id: uma.id, permission: 'read' },
    { principal_type: 'user', principal_id: uma.id, permission: 'write' },
  ]);
  await make('wm-secret', 'Admins only', []);

  await s.step('sign in as a regular user', () => signIn(s, UMA));

  await s.step('the list shows only shared models, and no way to create one', async () => {
    await openList(s);
    await expectText(s, /You can use the models shared with you/);
    const ids = await rowIds(s);
    if (!ids.includes('wm-team-helper') || !ids.includes('wm-edit-me') || ids.includes('wm-secret')) throw new Error(`rows ${ids}`);
    for (const t of ['workspace-models-new', 'workspace-models-import', 'workspace-models-export']) if (await page.$(`[data-testid="${t}"]`)) throw new Error(`${t} shown`);
    if (!/Read only/.test(await page.$eval(rowSel('wm-team-helper'), (e) => e.innerText))) throw new Error('read-only tag');
    if (/Read only/.test(await page.$eval(rowSel('wm-edit-me'), (e) => e.innerText))) throw new Error('a writable model marked read only');
    // a reader's menu has no edit, hide, turn off or delete
    await page.click(`${rowSel('wm-team-helper')} [data-testid="workspace-models-row-menu"]`);
    await page.waitForSelector('[data-testid="workspace-models-action-edit"]', { visible: true });
    for (const a of ['hide', 'toggle', 'delete', 'clone']) if (await page.$(`[data-testid="workspace-models-action-${a}"]`)) throw new Error(`${a} offered to a reader`);
    if (!/View/.test(await page.$eval('[data-testid="workspace-models-action-edit"]', (e) => e.innerText))) throw new Error('reader sees "Edit"');
    await page.keyboard.press('Escape');
    await shots(s, SHOTS, 'user-list');
    await axe(s, 'user-list');
    await noSidewaysScroll(s, 'user-list');
  });

  await s.step('a read-only model opens as a view without its instructions', async () => {
    await openList(s);
    await page.click(`${rowSel('wm-team-helper')} [data-testid="workspace-models-row-link"]`);
    await waitPath(s, /^\/workspace\/models\/edit\/wm-team-helper$/);
    await expectText(s, /You can use this model but not change it/);
    await waitFor(async () => (await page.$eval('#workspace-models-name', (e) => e.value).catch(() => '')) === 'Team helper', { what: 'model loaded' });
    if (!(await page.$eval('#workspace-models-name', (e) => e.disabled))) throw new Error('name editable');
    if (await page.$('#workspace-models-system')) throw new Error('instructions shown to a reader');
    if (await page.$('#workspace-models-param-temperature')) throw new Error('parameters shown to a reader');
    if (await page.$('[data-testid="workspace-models-save"]')) throw new Error('save offered to a reader');
    await page.waitForSelector('[data-testid="workspace-models-chat"]', { visible: true });
    await shots(s, SHOTS, 'user-readonly', { prepare: () => page.waitForSelector('#workspace-models-name', { visible: true }) });
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await axe(s, 'user-readonly');
  });

  await s.step('a write grant allows editing, but not sharing with everyone', async () => {
    await s.goto('/workspace/models/edit/wm-edit-me', { waitFor: '#workspace-models-name' });
    await waitFor(async () => (await page.$eval('#workspace-models-system', (e) => e.value)) === 'Secret instructions of Edit me', { what: 'instructions for an editor' });
    const who = await byLabel(s, 'Who can use it');
    if (!(await who.evaluate((e) => e.disabled))) throw new Error('"everyone" offered without the permission');
    await expectText(s, /Sharing with everyone is turned off for your account/);
    await fill(s, '#workspace-models-description', 'Edited by Uma');
    await s.navigating(async () => {
      await save();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /Model saved/);
    const m = await api(base, token, 'GET', '/api/v1/models/model?id=wm-edit-me');
    if (m.meta.description !== 'Edited by Uma' || m.params.system !== 'Secret instructions of Edit me' || m.access_grants.length !== 2) throw new Error(`after edit ${JSON.stringify(m)}`);
  });

  await s.step('without the workspace permission, the new-model page says so', async () => {
    await s.goto('/workspace/models/new', { waitFor: '[data-testid="workspace-models-editor"]' });
    await expectText(s, /You can't create models/);
    await axe(s, 'user-cant-create');
  });

  await s.step('with the permission, the user creates a private model of their own', async () => {
    await allowModels(token, true);
    await s.goto('/workspace/models', { waitFor: '[data-testid="workspace-models-page"]' });
    // permissions come with the session: sign in again
    await signOut(s);
    await signIn(s, UMA);
    await openList(s);
    await expectNoText(s, /You can use the models shared with you/);
    await page.click('[data-testid="workspace-models-new"]');
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await page.type('#workspace-models-name', 'Uma helper');
    // base models are private until an admin shares one
    await expectText(s, /No base models are shared with you yet/);
    await api(base, token, 'POST', '/api/v1/models/model/access/update', {
      id: 'mock',
      access_grants: [{ principal_type: 'user', principal_id: '*', permission: 'read' }],
    });
    await s.goto('/workspace/models/new', { waitFor: '#workspace-models-name' });
    await page.type('#workspace-models-name', 'Uma helper');
    await waitFor(async () => (await (await byLabel(s, 'Base model')).evaluate((e) => [...e.options].some((o) => o.value === 'mock'))), {
      what: 'mock offered as a base model',
    });
    await choose(s, 'Base model', 'mock');
    if (!(await (await byLabel(s, 'Who can use it')).evaluate((e) => e.disabled))) throw new Error('"everyone" offered without the permission');
    await s.navigating(async () => {
      await save();
      await waitPath(s, /^\/workspace\/models$/);
    });
    await expectToast(s, /Model created/);
    await page.waitForSelector(rowSel('uma-helper'), { visible: true });
    await choose(s, 'Show', 'Mine');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === '["uma-helper"]', { what: 'only my model' });
    const m = await api(base, token, 'GET', '/api/v1/models/model?id=uma-helper');
    if (m.user_id !== uma.id || m.access_grants.length !== 0) throw new Error(`created ${JSON.stringify(m)}`);
    if (pathOf(s) !== '/workspace/models') throw new Error('not on the list');
  });

  await s.step('clean up', async () => {
    await allowModels(token, false);
    // 'mock': the row that shared the base model
    for (const id of [...SEEDED, 'uma-helper', 'mock']) await api(base, token, 'POST', '/api/v1/models/model/delete', { id });
  });
} catch (e) {
  err = e;
}
await finish(s, err);

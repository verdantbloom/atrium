// Workspace › Models for people other than the admin, on Atrium API v1 (atrium-server spec/features/models.md
// rules 19–27, permissions.md §4): the owner shares a model in the access editor (a group can use it, a person can
// edit it), a reader sees a read-only view without the instructions (MODEL-4), a writer edits but can't change access,
// a person without `workspace.models` can't create (MODEL-1), a builder creates a private model of their own
// (MODEL-1, MODEL-18), a stranger gets "not found", and deleting a model removes it for the people it was shared with
// (MODEL-22).
import { axe, finish, launch, noSidewaysScroll, seeder, shots, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import {
  FAILS,
  SHOTS,
  choose,
  confirmDialog,
  expectNoText,
  expectText,
  expectToast,
  fill,
  openEditor,
  openList,
  rowIds,
  rowSel,
  saveAndBack,
  shotName,
  valueOf,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'workspace-models-access', out: FAILS });
const { page } = s;
const SECRET = 'Answer only from the team handbook.';

let err;
try {
  const seed = await seeder(s.BASE);
  const model = (id) => seed.call('GET', `/api/v1/models/${encodeURIComponent(id)}`);
  // people use the base model `mock`; Uma builds models (group permission), Ben only uses what is shared with him
  await seed.shareModels(['mock']);
  const uma = await seed.user({ name: 'Uma Builder' });
  const ben = await seed.user({ name: 'Ben Reader' });
  const me = await seed.call('GET', '/api/v1/me');
  const builders = await seed.group({ name: 'Builders', memberIds: [uma.id, me.id], permissions: { 'workspace.models': true } });
  await seed.call('POST', '/api/v1/models', { kind: 'custom', id: 'team-notes', name: 'Team notes', baseModelId: 'mock', systemPrompt: SECRET, description: 'Writes up meetings.' });
  await seed.call('POST', '/api/v1/models', { kind: 'custom', id: 'admin-private', name: 'Admin private', baseModelId: 'mock' });

  await s.step('the owner shares a model: the group can use it, a person can edit it', async () => {
    await signIn(s);
    await openEditor(s, 'team-notes');
    await page.type('#workspace-models-access-search', 'Build');
    await page.waitForSelector('[data-testid="workspace-models-access-results"] [data-testid="workspace-models-access-add"]', { visible: true });
    await page.click('[data-testid="workspace-models-access-results"] [data-testid="workspace-models-access-add"]');
    await page.type('#workspace-models-access-search', 'Ben R');
    await page.waitForSelector('[data-testid="workspace-models-access-results"] [data-testid="workspace-models-access-add"]', { visible: true });
    await page.click('[data-testid="workspace-models-access-results"] [data-testid="workspace-models-access-add"]');
    await waitFor(() => page.$$eval('[data-testid="workspace-models-access-row"]', (els) => els.length === 2), { what: 'two grants listed' });
    // Ben may edit: the second row's level
    const levels = await page.$$('[data-testid="workspace-models-access-list"] [data-testid="workspace-models-access-row"] select');
    await levels[1].select('write');
    await saveAndBack(s);
    await expectToast(s, /Model saved/);
    const m = await model('team-notes');
    const grants = m.access.grants.map((g) => `${g.principalType}:${g.principalId}:${g.level}`).sort();
    const want = [`group:${builders.id}:read`, `user:${ben.id}:write`].sort();
    if (JSON.stringify(grants) !== JSON.stringify(want)) throw new Error(`grants ${JSON.stringify(grants)}`);
    if (m.access.everyone !== 'none') throw new Error(`everyone ${m.access.everyone}`);
    await signOut(s);
  });

  await s.step('MODEL-1 without workspace.models: shared models only, no way to create', async () => {
    await signIn(s, ben);
    await openList(s);
    await waitFor(async () => JSON.stringify(await rowIds(s)) === JSON.stringify(['team-notes']), { what: 'only the shared model' });
    if (await page.$('[data-testid="workspace-models-new"]')) throw new Error('"New model" offered without the permission');
    await s.goto('/workspace/models/new', { waitFor: '[data-testid="workspace-models-page"], #main' });
    await expectText(s, /You can't create models/);
    await axe(s, 'cannot create');
  });

  await s.step('a writer edits the model but cannot change who has access', async () => {
    await openEditor(s, 'team-notes');
    // a write grant shows the instructions (MODEL-4: writers get the stored values)
    if ((await valueOf(s, '#workspace-models-system')) !== SECRET) throw new Error('the writer does not see the instructions');
    if (!(await page.$eval('#workspace-models-access-everyone', (e) => e.disabled))) throw new Error('a writer can change access');
    await expectText(s, /Only the owner can change who has access/);
    if (await page.$('[data-testid="workspace-models-delete"]')) throw new Error('a writer may delete');
    await fill(s, '#workspace-models-description', 'Writes up meetings and decisions.');
    await saveAndBack(s);
    await expectToast(s, /Model saved/);
    const m = await model('team-notes');
    if (m.description !== 'Writes up meetings and decisions.') throw new Error('the writer could not save');
    if (m.access.grants.length !== 2) throw new Error('access changed');
    await signOut(s);
  });

  await s.step('MODEL-4 a reader sees a read-only view without the instructions', async () => {
    await signIn(s, uma);
    await openList(s);
    await waitFor(async () => (await rowIds(s)).includes('team-notes'), { what: 'the shared model listed' });
    await openEditor(s, 'team-notes');
    await expectText(s, /You can use this model but not change it/);
    if ((await valueOf(s, '#workspace-models-system').catch(() => '')) === SECRET) throw new Error('a reader sees the instructions');
    if (await page.$('[data-testid="workspace-models-save"]')) throw new Error('a reader can save');
    if (await page.$('#workspace-models-access-search')) throw new Error('a reader can share');
    await shots(s, SHOTS, shotName('reader'), { prepare: () => page.waitForSelector('#workspace-models-name', { visible: true }) });
    await axe(s, 'reader view');
    await noSidewaysScroll(s, 'reader view');
  });

  await s.step('MODEL-1 MODEL-18 a builder creates a private model; "Mine" lists only theirs', async () => {
    await openList(s);
    await page.click('[data-testid="workspace-models-new"]');
    await waitPath(s, /^\/workspace\/models\/new$/);
    await page.waitForSelector('#workspace-models-name', { visible: true });
    await page.type('#workspace-models-name', 'Uma helper');
    await choose(s, '#workspace-models-base', 'mock');
    // a private model: nobody else is added and "everyone" stays off
    if ((await valueOf(s, '#workspace-models-access-everyone')) !== 'none') throw new Error('a new model is not private');
    await saveAndBack(s);
    await expectToast(s, /Model created/);
    const m = await model('uma-helper').catch(() => null);
    if (!m) throw new Error('the model was not created');
    const mine = await seed.call('GET', '/api/v1/models/uma-helper', undefined, uma);
    if (mine.owner?.id !== uma.id || mine.myAccess !== 'owner' || mine.access.everyone !== 'none' || mine.access.grants.length) {
      throw new Error(`created ${JSON.stringify({ owner: mine.owner, myAccess: mine.myAccess, access: mine.access })}`);
    }
    await choose(s, '#workspace-models-ownership', 'Mine');
    await waitFor(async () => JSON.stringify(await rowIds(s)) === JSON.stringify(['uma-helper']), { what: 'only my model' });
    await choose(s, '#workspace-models-ownership', 'All');
    await signOut(s);
  });

  await s.step('a stranger gets "not found" for a private model', async () => {
    await signIn(s, ben);
    s.expectHttp(404, /^\/api\/v1\/models\/uma-helper$/, 'GET');
    await s.goto('/workspace/models/edit/uma-helper', { waitFor: '#main' });
    await expectText(s, /Model not found/);
    await expectText(s, /isn't shared with you/);
  });

  await s.step('MODEL-22 deleting a model removes it for the people it was shared with', async () => {
    await openList(s);
    await waitFor(async () => (await rowIds(s)).includes('team-notes'), { what: 'the shared model listed' });
    // the owner deletes it on another device; the open list follows the models.changed hint
    await seed.call('DELETE', '/api/v1/models/team-notes');
    await waitFor(async () => !(await rowIds(s)).includes('team-notes'), { what: 'the deleted model gone from the list' });
    await expectText(s, /Models people share with you show up here/);
    s.expectHttp(404, /^\/api\/v1\/models\/team-notes$/, 'GET');
    await s.goto('/workspace/models/edit/team-notes', { waitFor: '#main' });
    await expectText(s, /Model not found/);
    await signOut(s);
  });

  await s.step('the owner deletes from the editor after confirming', async () => {
    await signIn(s);
    await openEditor(s, 'admin-private');
    await page.click('[data-testid="workspace-models-delete"]');
    await confirmDialog(s);
    await waitPath(s, /^\/workspace\/models$/);
    await expectToast(s, /deleted/i);
    await waitFor(async () => !(await page.$(rowSel('admin-private'))), { what: 'row gone' });
    await expectNoText(s, /Admin private/);
    if (await model('admin-private').then(() => true, (e) => (e.status === 404 ? false : Promise.reject(e)))) throw new Error('still stored');
  });
} catch (e) {
  err = e;
}
await finish(s, err);

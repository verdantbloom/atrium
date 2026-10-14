// Knowledge e2e (2/2), people other than the admin, on Atrium API v1 (atrium-server spec/features/knowledge.md,
// permissions.md §4): a group member reads a shared base (KB-3: "Read only", no changes, the server refuses them),
// sees a file the owner adds arrive live, loses access live; a writer uploads and edits but can't change access;
// a stranger and a base that doesn't exist get "not found"; deletion while open is shown; a person without
// `workspace.knowledge` has no create button (KB-1), and with it from a group creates a private base without the
// "Everyone" option (KB-2).
//
//   node e2e/knowledge/2-users.mjs http://127.0.0.1:22444
import path from 'node:path';
import { axe, finish, launch, noSidewaysScroll, pathOf, seeder, shots, signIn, signOut, waitFor, waitPath } from '../lib.mjs';
import {
  FAILS,
  SHOTS,
  baseFiles,
  dialogClosed,
  dialogOpen,
  expectFiles,
  expectText,
  rowAction,
  seedFile,
  shotName,
  tempTree,
  useMockEmbeddings,
  waitReady,
} from './helpers.js';

const s = await launch(process.argv[2], { tag: 'knowledge-users', out: FAILS });
const { page } = s;
const cardNames = () => page.$$eval('[data-testid="knowledge-card"] .knowledge-card-title', (els) => els.map((e) => e.innerText));
let err;

try {
  const seed = await seeder(s.BASE);
  await useMockEmbeddings(seed);
  const lee = await seed.user({ name: 'Lee Reader' });
  const robin = await seed.user({ name: 'Robin Builder' });
  const ned = await seed.user({ name: 'Ned Stranger' });
  const me = await seed.call('GET', '/api/v1/me');
  const readers = await seed.group({ name: 'Kn Readers', memberIds: [lee.id, me.id] });
  await seed.group({ name: 'Kn Builders', memberIds: [robin.id], permissions: { 'workspace.knowledge': true } });
  const grant = (type, id, level) => ({ principalType: type, principalId: id, level });
  const policies = await seed.call('POST', '/api/v1/knowledge-bases', {
    name: 'Kn Policies',
    description: 'Company policies (read only for the readers)',
    access: { everyone: 'none', grants: [grant('group', readers.id, 'read')] },
  });
  const team = await seed.call('POST', '/api/v1/knowledge-bases', {
    name: 'Kn Team notes',
    description: 'Lee can edit these',
    access: { everyone: 'none', grants: [grant('user', lee.id, 'write')] },
  });
  const secret = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Kn Admin only', description: 'Private' });
  await seedFile(seed, policies.id, 'leave.md', 'Everyone gets 25 days of leave per year.');
  await waitReady(seed, policies.id);

  await s.step('KB-1 / KB-3 without the permission: no create button; shared bases listed as "Read only"', async () => {
    await signIn(s, lee);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    await expectText(s, /Creating your own needs permission from an admin/);
    if (await page.$('[data-testid="knowledge-new"]')) throw new Error('create offered without permission');
    if (await page.$('[data-testid="knowledge-external-new"]')) throw new Error('external bases offered to a user');
    await waitFor(async () => JSON.stringify((await cardNames()).sort()) === JSON.stringify(['Kn Policies', 'Kn Team notes']), { what: 'the two shared bases' });
    const card = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Kn Policies'))?.innerText || '');
    if (!/Read only/.test(card) || !/by Admin/.test(card) || !/1 file/.test(card)) throw new Error(`card: ${card}`);
    // the server's view (KB-3): read access, no access list, the audience
    const shared = (await seed.call('GET', '/api/v1/knowledge-bases?ownership=shared', undefined, lee)).items.find((k) => k.id === policies.id);
    if (shared.myAccess !== 'read' || shared.access !== null || shared.audience.grantCount !== 1) throw new Error(`shared ${JSON.stringify(shared)}`);
    await axe(s, 'user list');
    await shots(s, SHOTS, shotName('user-list'), { prepare: () => page.waitForSelector('[data-testid="knowledge-card"]', { visible: true }) });
    await noSidewaysScroll(s, 'user list');
  });

  await s.step('KB-3 a read-only base: files and text, no changes; a file the owner adds arrives live', async () => {
    await s.goto(`/workspace/knowledge/${policies.id}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    await expectFiles(s, ['leave.md']);
    await page.waitForSelector('[data-testid="knowledge-read-only"]', { visible: true });
    for (const id of ['knowledge-add-files', 'knowledge-access', 'knowledge-menu', 'knowledge-add-menu', 'knowledge-file-check']) {
      if (await page.$(`[data-testid="${id}"]`)) throw new Error(`${id} shown on a read-only base`);
    }
    await page.waitForSelector('[data-testid="knowledge-chat"]', { visible: true });
    await rowAction(s, 'knowledge-file', 'leave.md', 'knowledge-file-view');
    await dialogOpen(s, 'knowledge-file-viewer');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-file-text"]', (e) => e.innerText).catch(() => '')).includes('25 days'), { what: 'text' });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-file-viewer');
    // the server refuses a reader's change (KB-3)
    const refused = await seed.call('PATCH', `/api/v1/knowledge-bases/${policies.id}`, { description: 'x' }, lee).then(() => null, (e) => e.status);
    if (refused !== 403) throw new Error(`a reader's PATCH: ${refused ?? 'accepted'}`);
    // the owner adds a file: the open page follows the knowledge:<id> topic
    await seedFile(seed, policies.id, 'holidays.md', 'Public holidays follow the regional calendar.');
    await expectFiles(s, ['leave.md', 'holidays.md']);
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-file"][data-name="holidays.md"]', (e) => e.dataset.status).catch(() => null)) === 'ready', {
      timeout: 30000,
      what: 'the new file ready',
    });
    await axe(s, 'read-only base');
    await shots(s, SHOTS, shotName('user-readonly'), { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
  });

  await s.step('a writer uploads and edits details, but access stays with the owner', async () => {
    await s.goto(`/workspace/knowledge/${team.id}`, { waitFor: '[data-testid="knowledge-add-files"]' });
    await s.idle();
    const dir = tempTree('lee', { 'standup.md': 'Standup is at 9:30 every weekday.' });
    await (await page.$('[data-testid="knowledge-file-input"]')).uploadFile(path.join(dir, 'standup.md'));
    await expectFiles(s, ['standup.md']);
    await waitReady(seed, team.id);
    if (await page.$('[data-testid="knowledge-access"]')) throw new Error('a writer is offered the access dialog');
    await page.click('[data-testid="knowledge-menu"]');
    await page.waitForSelector('[data-testid="knowledge-edit"]', { visible: true });
    if (await page.$('[data-testid="knowledge-delete"]')) throw new Error('a writer may delete');
    await page.click('[data-testid="knowledge-edit"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    await page.$eval('#knowledge-description', (e) => e.select());
    await page.type('#knowledge-description', 'Notes of the team, kept by Lee.');
    await page.click('[data-testid="knowledge-form-save"]');
    await dialogClosed(s, 'knowledge-form-dialog');
    const t = await seed.call('GET', `/api/v1/knowledge-bases/${team.id}`);
    if (t.description !== 'Notes of the team, kept by Lee.' || (await baseFiles(seed, team.id)).length !== 1) throw new Error('the writer could not change it');
    // KB-5: a writer sending access is refused
    const refused = await seed.call('PATCH', `/api/v1/knowledge-bases/${team.id}`, { access: { everyone: 'read', grants: [] } }, lee).then(() => null, (e) => e.status);
    if (refused !== 403) throw new Error(`a writer's access change: ${refused ?? 'accepted'}`);
  });

  await s.step('access taken away while the page is open: it says so', async () => {
    await s.goto(`/workspace/knowledge/${policies.id}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    // the page may still be reading when access goes: those reads answer 404
    s.expectHttp(404, new RegExp(`^/api/v1/knowledge-bases/${policies.id}`), 'GET');
    await seed.call('PATCH', `/api/v1/knowledge-bases/${policies.id}`, { access: { everyone: 'none', grants: [] } });
    await expectText(s, /You no longer have access to this knowledge base/, 20000);
  });

  await s.step('deleted while the page is open: it says so', async () => {
    const scratch = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'Kn Scratch', access: { everyone: 'none', grants: [grant('user', lee.id, 'read')] } });
    await s.goto(`/workspace/knowledge/${scratch.id}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    s.expectHttp(404, new RegExp(`^/api/v1/knowledge-bases/${scratch.id}`), 'GET');
    await seed.call('DELETE', `/api/v1/knowledge-bases/${scratch.id}`);
    await expectText(s, /This knowledge base was deleted/, 20000);
    await expectText(s, /Its owner deleted it while you had it open/);
    await axe(s, 'deleted while open');
    await signOut(s);
  });

  await s.step('KB-3 a stranger and a base that does not exist: "not found", still signed in', async () => {
    await signIn(s, ned);
    s.expectHttp(404, new RegExp(`^/api/v1/knowledge-bases/${secret.id}$`), 'GET');
    await s.goto(`/workspace/knowledge/${secret.id}`, { waitFor: '.ui-empty' });
    await expectText(s, /Knowledge base not found/);
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    if (pathOf(s) !== `/workspace/knowledge/${secret.id}`) throw new Error(`moved to ${pathOf(s)}`);
    const ghost = '01a00000-0000-7000-8000-00000000abcd';
    s.expectHttp(404, new RegExp(`^/api/v1/knowledge-bases/${ghost}$`), 'GET');
    await s.goto(`/workspace/knowledge/${ghost}`, { waitFor: '.ui-empty' });
    await expectText(s, /Knowledge base not found/);
    await axe(s, 'not found');
    await shots(s, SHOTS, shotName('not-found'), { prepare: () => page.waitForSelector('.ui-empty', { visible: true }) });
    await signOut(s);
  });

  await s.step('KB-1 / KB-2 with the permission from a group: empty state, then a private base ("Everyone" not offered)', async () => {
    await signIn(s, robin);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-empty-new"]' });
    await s.idle();
    await expectText(s, /No knowledge bases yet/);
    await axe(s, 'empty list');
    await page.click('[data-testid="knowledge-empty-new"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    if (!(await page.$eval('[data-testid="knowledge-create-everyone-read"]', (e) => e.disabled))) throw new Error('"Everyone" offered without sharing.knowledge_public');
    await expectText(s, /Sharing with everyone needs permission from an admin/).catch(async () => {
      const t = await page.$eval('[data-testid="knowledge-form-dialog"]', (e) => e.innerText);
      if (!/Sharing with everyone needs permission from an admin/.test(t)) throw new Error('no reason shown');
    });
    // the server refuses it too (KB-2)
    const refused = await seed.call('POST', '/api/v1/knowledge-bases', { name: 'x', access: { everyone: 'read', grants: [] } }, robin).then(() => null, (e) => e);
    if (refused?.status !== 422 || !refused.problem.errors.some((f) => f.field === 'access.everyone' && f.code === 'not_allowed')) {
      throw new Error(`public create: ${refused?.status ?? 'accepted'}`);
    }
    await page.type('#knowledge-name', 'Robin recipes');
    await s.navigating(async () => {
      await page.click('[data-testid="knowledge-form-save"]');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    await page.waitForSelector('[data-testid="knowledge-add-files"]', { visible: true });
    await expectText(s, /Robin recipes/);
    await expectText(s, /Private/);
    const mine = await seed.call('GET', `/api/v1/knowledge-bases/${pathOf(s).split('/').pop()}`, undefined, robin);
    if (mine.owner.id !== robin.id || mine.access.everyone !== 'none' || mine.access.grants.length) throw new Error(`created ${JSON.stringify(mine)}`);
    await signOut(s);
  });
} catch (e) {
  err = e;
}
await finish(s, err);

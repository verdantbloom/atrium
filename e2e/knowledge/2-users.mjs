// Knowledge e2e (regular users): a user without the knowledge permission (no create, read-only base, a base they
// may edit, no access, a base that doesn't exist) and a user whose group grants it (empty state, create without the
// public-sharing permission).
//
//   node e2e/knowledge/2-users.mjs http://127.0.0.1:21300
import path from 'node:path';
import { api, apiToken, axe, finish, launch, noSidewaysScroll, pathOf, shots, signIn, signOut, sleep, waitFor, waitPath } from '../lib.mjs';
import { SHOTS, dialogClosed, dialogOpen, dialogText, expectFiles, expectText, rowAction, seedFile, tempTree } from './helpers.js';

const s = await launch(process.argv[2], { tag: 'knowledge-users', out: SHOTS });
const { page } = s;
const BASE = s.BASE;

const LEE = { name: 'Lee Reader', email: 'kn-lee@atrium.test', password: 'lee-pass-1' };
const ROBIN = { name: 'Robin Builder', email: 'kn-robin@atrium.test', password: 'robin-pass-1' };

let admin;
let lee;
let readKb;
let writeKb;
let privateKb;

const cardNames = () => page.$$eval('[data-testid="knowledge-card"] .knowledge-card-title', (els) => els.map((e) => e.innerText));

try {
  await s.step('seed: two users, a builders group, three bases', async () => {
    admin = await apiToken(BASE);
    lee = (await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...LEE, role: 'user' })).id;
    const robin = (await api(BASE, admin, 'POST', '/api/v1/auths/add', { ...ROBIN, role: 'user' })).id;
    const group = await api(BASE, admin, 'POST', '/api/v1/groups/create', { name: 'Kn Builders', description: 'May build knowledge' });
    await api(BASE, admin, 'POST', `/api/v1/groups/id/${group.id}/update`, {
      name: 'Kn Builders',
      description: 'May build knowledge',
      permissions: { workspace: { knowledge: true } },
    });
    await api(BASE, admin, 'POST', `/api/v1/groups/id/${group.id}/users/add`, { user_ids: [robin] });
    readKb = (
      await api(BASE, admin, 'POST', '/api/v1/knowledge/create', {
        name: 'Kn Policies',
        description: 'Company policies (read only for Lee)',
        access_grants: [{ principal_type: 'user', principal_id: lee, permission: 'read' }],
      })
    ).id;
    writeKb = (
      await api(BASE, admin, 'POST', '/api/v1/knowledge/create', {
        name: 'Kn Team notes',
        description: 'Lee can edit these',
        access_grants: [
          { principal_type: 'user', principal_id: lee, permission: 'read' },
          { principal_type: 'user', principal_id: lee, permission: 'write' },
        ],
      })
    ).id;
    privateKb = (await api(BASE, admin, 'POST', '/api/v1/knowledge/create', { name: 'Kn Admin only', description: 'Private' })).id;
    await seedFile(BASE, admin, readKb, 'leave.md', 'Everyone gets 25 days of leave per year.');
  });

  await s.step('without the permission: no create button, shared bases listed', async () => {
    await signIn(s, LEE);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-card"]' });
    await s.idle();
    await expectText(s, /Creating your own needs permission from an admin/);
    if (await page.$('[data-testid="knowledge-new"]')) throw new Error('create offered without permission');
    if (await page.$('[data-testid="knowledge-external-new"]')) throw new Error('external sources offered to a user');
    // Other suites may have public bases; ours: the two shared ones, never the private one.
    await waitFor(async () => {
      const names = await cardNames();
      return names.includes('Kn Policies') && names.includes('Kn Team notes') && !names.includes('Kn Admin only');
    }, { what: 'the two shared bases' });
    const policies = await page.$$eval('[data-testid="knowledge-card"]', (els) => els.find((e) => e.innerText.includes('Kn Policies'))?.innerText || '');
    if (!/Read only/.test(policies) || !/by Admin/.test(policies) || !/1 file/.test(policies)) throw new Error(`card: ${policies}`);
    await axe(s, 'user list');
    await shots(s, SHOTS, 'user-list', { prepare: () => page.waitForSelector('[data-testid="knowledge-card"]', { visible: true }) });
    await noSidewaysScroll(s, 'user list');
  });

  await s.step('a read-only base: files and text, no changes', async () => {
    await s.goto(`/workspace/knowledge/${readKb}`, { waitFor: '[data-testid="knowledge-files"]' });
    await s.idle();
    await expectFiles(s, ['leave.md']);
    await expectText(s, /Only people with edit access can change it/);
    for (const id of ['knowledge-add-files', 'knowledge-access', 'knowledge-menu', 'knowledge-add-menu']) {
      if (await page.$(`[data-testid="${id}"]`)) throw new Error(`${id} shown on a read-only base`);
    }
    await page.waitForSelector('[data-testid="knowledge-chat"]', { visible: true });
    await rowAction(s, 'knowledge-file', 'leave.md', 'knowledge-file-view');
    await dialogOpen(s, 'knowledge-file-viewer');
    await waitFor(async () => (await page.$eval('[data-testid="knowledge-file-text"]', (e) => e.innerText).catch(() => '')).includes('25 days'), { what: 'text' });
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-file-viewer');
    // The file menu offers only "View text".
    await rowAction(s, 'knowledge-file', 'leave.md', 'knowledge-file-view');
    await dialogOpen(s, 'knowledge-file-viewer');
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-file-viewer');
    if (await page.$('[data-testid="knowledge-file-remove"]')) throw new Error('remove offered');
    await axe(s, 'read-only base');
    await shots(s, SHOTS, 'user-readonly', { prepare: () => page.waitForSelector('[data-testid="knowledge-file"]', { visible: true }) });
  });

  await s.step('a base the user may edit: upload and access work', async () => {
    await s.goto(`/workspace/knowledge/${writeKb}`, { waitFor: '[data-testid="knowledge-add-files"]' });
    await s.idle();
    const dir = tempTree('lee', { 'standup.md': 'Standup is at 9:30 every weekday.' });
    await (await page.$('[data-testid="knowledge-file-input"]')).uploadFile(path.join(dir, 'standup.md'));
    await expectFiles(s, ['standup.md']);
    await page.waitForSelector('[data-testid="knowledge-access"]', { visible: true });
    await page.click('[data-testid="knowledge-access"]');
    await dialogOpen(s, 'knowledge-access-dialog');
    // No public-sharing permission: "Everyone can read" is shown but disabled, with the reason.
    const disabled = await page.$eval('[data-testid="knowledge-access-public"]', (e) => e.disabled);
    if (!disabled) throw new Error('public sharing offered without permission');
    if (!/needs permission from an admin/.test(await dialogText(s, 'knowledge-access-dialog'))) throw new Error('no reason shown');
    await waitFor(async () => /Lee Reader/.test(await dialogText(s, 'knowledge-access-dialog')), { what: 'own grant listed' });
    await axe(s, 'user access dialog');
    await page.keyboard.press('Escape');
    await dialogClosed(s, 'knowledge-access-dialog');
  });

  await s.step('no access: a clear message, no sign-out', async () => {
    s.expectHttp(401, new RegExp(`/api/v1/knowledge/${privateKb}$`), 'GET');
    await s.goto(`/workspace/knowledge/${privateKb}`, { waitFor: '.ui-empty' });
    await expectText(s, /You don't have access to this knowledge base/);
    await sleep(500);
    await page.waitForSelector('[data-testid="sidebar"]', { visible: true });
    if (pathOf(s) !== `/workspace/knowledge/${privateKb}`) throw new Error(`moved to ${pathOf(s)}`);
    await axe(s, 'denied');
    await shots(s, SHOTS, 'denied', { prepare: () => page.waitForSelector('.ui-empty', { visible: true }) });
  });

  await s.step('a base that does not exist', async () => {
    const ghost = '00000000-0000-4000-8000-00000000abcd';
    s.expectHttp(404, new RegExp(`/api/v1/knowledge/${ghost}$`), 'GET');
    await s.goto(`/workspace/knowledge/${ghost}`, { waitFor: '.ui-empty' });
    await expectText(s, /This knowledge base doesn't exist/);
    await signOut(s);
  });

  await s.step('with the permission from a group: empty state, then create (no public option)', async () => {
    await signIn(s, ROBIN);
    await s.goto('/workspace/knowledge', { waitFor: '[data-testid="knowledge-list-page"]' });
    await s.idle();
    // Other suites on the same database may have public bases: then "Created by me" is the empty view.
    await waitFor(async () => (await page.$('[data-testid="knowledge-empty-new"]')) || (await page.$('[data-testid="knowledge-card"]')), { what: 'list loaded' });
    if (await page.$('[data-testid="knowledge-empty-new"]')) {
      await expectText(s, /No knowledge bases yet/);
    } else {
      await (await page.$$('.knowledge-tools select'))[0].select('mine');
      await page.waitForSelector('[data-testid="knowledge-empty-new"]', { visible: true });
      await expectText(s, /You haven't created a knowledge base yet/);
    }
    await axe(s, 'empty list');
    await shots(s, SHOTS, 'empty', {
      prepare: async () => {
        await waitFor(async () => (await page.$('[data-testid="knowledge-empty-new"]')) || (await page.$('[data-testid="knowledge-card"]')), { what: 'list loaded' });
        if (!(await page.$('[data-testid="knowledge-empty-new"]'))) await (await page.$$('.knowledge-tools select'))[0].select('mine');
        await page.waitForSelector('[data-testid="knowledge-empty-new"]', { visible: true });
      },
    });
    if (!(await page.$('[data-testid="knowledge-empty-new"]'))) {
      await (await page.$$('.knowledge-tools select'))[0].select('mine');
      await page.waitForSelector('[data-testid="knowledge-empty-new"]', { visible: true });
    }
    await page.click('[data-testid="knowledge-empty-new"]');
    await dialogOpen(s, 'knowledge-form-dialog');
    const pub = await page.$eval('[data-testid="knowledge-create-public"]', (e) => e.disabled);
    if (!pub) throw new Error('public offered without sharing.public_knowledge');
    await page.type('#knowledge-name', 'Robin recipes');
    await s.navigating(async () => {
      await page.keyboard.press('Enter');
      await waitPath(s, /^\/workspace\/knowledge\/[0-9a-f-]{36}$/);
    });
    await page.waitForSelector('[data-testid="knowledge-add-files"]', { visible: true });
    await expectText(s, /Robin recipes/);
    await expectText(s, /Private/);
    const mine = await api(BASE, admin, 'GET', `/api/v1/knowledge/${pathOf(s).split('/').pop()}`);
    if (mine.user_id === undefined || mine.description !== '') throw new Error(`created: ${JSON.stringify(mine)}`);
    await signOut(s);
  });

  await finish(s);
} catch (err) {
  await finish(s, err);
}
